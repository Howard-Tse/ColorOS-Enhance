package dev.howard.colorosenhance.dock;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.PowerManager;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.WeakHashMap;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;
import static dev.howard.colorosenhance.dock.DesktopGlassHooks.BASE;

/** Window ownership and visibility for the workspace. No timers or callbacks while idle. */
final class DesktopGlassHost implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnWindowFocusChangeListener,
        ViewTreeObserver.OnWindowVisibilityChangeListener {
    private final DesktopGlassHooks hooks;
    private final ViewGroup workspace;
    private final View root;
    private final FolderPreviewGlass previews;
    private DesktopCards cards;
    private final Rect visible = new Rect();
    private final PowerManager power;
    private final KeyguardManager lock;
    private final IdentityHashMap<View, DesktopRim> icons = new IdentityHashMap<>();
    private DesktopRim.Icons iconApi;
    private final Set<View> folders = Collections.newSetFromMap(new WeakHashMap<>());
    private DesktopRim.Icons folderApi;
    private DesktopRim folderRim;
    private boolean sampledFolderMask;
    private OpenFolder openApi;
    private FolderPanel panel;
    private DesktopLens expanded;
    private boolean registered, active, dirty = true;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) suspend();
            workspace.invalidate();
        }
    };

    DesktopGlassHost(DesktopGlassHooks hooks, ViewGroup ws, FolderPreviewGlass previews, DesktopCards cards) {
        this.hooks = hooks;
        this.workspace = ws;
        this.previews = previews;
        this.cards = hooks.on(WIDGET_RIM) || hooks.on(SUGGEST_GLASS) ? cards : null;
        root = ws.getRootView();
        power = ws.getContext().getSystemService(PowerManager.class);
        lock = ws.getContext().getSystemService(KeyguardManager.class);
    }

    void attach() throws ReflectiveOperationException {
        Context context = workspace.getContext();
        String name = context.getPackageName();
        try {
            if (!"com.android.launcher".equals(name) || context.getPackageManager().getPackageInfo(name,
                    PackageManager.PackageInfoFlags.of(0)).getLongVersionCode() != 170060003L)
                throw new NoSuchMethodException("Workspace renderer");
        } catch (PackageManager.NameNotFoundException e) { throw new ReflectiveOperationException(e); }
        if (hooks.on(ICON_RIM)) {
            try { iconApi = new DesktopRim.Icons(hooks.bubble); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError e) { hooks.disable(ICON_RIM, e); }
        }
        if (hooks.on(FOLDER_ICON_RIM)) {
            try { folderApi = iconApi != null ? iconApi : new DesktopRim.Icons(hooks.bubble); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError e) { hooks.disable(FOLDER_ICON_RIM, e); }
        }
        if (hooks.on(OPEN_FOLDER_GLASS)) {
            try { openApi = new OpenFolder(hooks.bubble.getClassLoader()); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError e) { hooks.disable(OPEN_FOLDER_GLASS, e); }
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        registered = true;
        workspace.addOnAttachStateChangeListener(this);
        var tree = root.getViewTreeObserver();
        tree.addOnGlobalLayoutListener(this);
        tree.addOnPreDrawListener(this);
        tree.addOnWindowFocusChangeListener(this);
        tree.addOnWindowVisibilityChangeListener(this);
        workspace.invalidate();
        // A cached workspace can skip the first traversal after a live preference change.
        root.postInvalidateOnAnimation();
    }

    // Negative means the target left the supported scene. At zero, keep only
    // previously confirmed resources and disconnect the RenderThread marker.
    float coverage(View v) {
        if (!active || v.getRootView() != root) return -1;
        boolean shown = v.isShown();
        if (!shown && panel != null) return 0;
        if (!v.getGlobalVisibleRect(visible)) return -1;
        return shown ? hierarchyAlpha(v) : 0;
    }

    static float hierarchyAlpha(View v) {
        float alpha = 1;
        for (View a = v; a != null; a = a.getParent() instanceof View parent ? parent : null) {
            if (!(a.getScaleX() > 0 && a.getScaleY() > 0) || a.getRotation() != 0 ||
                    a.getRotationX() != 0 || a.getRotationY() != 0) return -1;
            alpha *= a.getAlpha();
        }
        return Float.isFinite(alpha) ? Math.clamp(alpha, 0f, 1f) : -1;
    }

    private boolean available() {
        Display display = root.getDisplay();
        return workspace.isAttachedToWindow() && root.getWindowVisibility() == View.VISIBLE
                && display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY
                && display.getRotation() == Surface.ROTATION_0 && root.getWidth() < root.getHeight()
                && (active || DockWallpaperLayer.unlocked(power, lock));
    }

    @Override public boolean onPreDraw() {
        try {
            if (!available()) {
                if (root.getWindowVisibility() != View.VISIBLE) pauseLenses();
                else suspend();
                return true;
            }
            active = true;
            boolean layout = dirty;
            if (layout) {
                dirty = false;
                sampledFolderMask = false;
                discover(workspace, 0);
                if (openApi != null) {
                    try {
                        ViewGroup next = findPanel(root);
                        if (next==null) panel=null;
                        else if (panel==null || panel.root!=next) panel=new FolderPanel(next);
                    }
                    catch (IllegalAccessException e) {
                        closePanel();
                        openApi = null;
                        hooks.disable(OPEN_FOLDER_GLASS, e);
                    }
                }
            }
            if (previews != null && hooks.on(FOLDER_GLASS)) previews.update(this);
            if (openApi != null) updatePanel();
            if (iconApi != null) updateIcons(layout);
            if (cards != null) {
                try { cards.update(this, hooks.on(WIDGET_RIM), hooks.on(SUGGEST_GLASS)); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    cards = null;
                    hooks.disableCards(error);
                }
            }
        } catch (RuntimeException | LinkageError error) { hooks.stop(error); }
        return true;
    }

    private void discover(ViewGroup parent, int depth) {
        if (depth > 4) return;
        boolean row = hooks.container.isInstance(parent);
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (!row) {
                if (child instanceof ViewGroup g) discover(g, depth + 1);
                continue;
            }
            if (child.getClass() == hooks.bubble) {
                if (iconApi != null) icons.putIfAbsent(child, null);
                if (folderApi != null && !sampledFolderMask) {
                    try {
                        DesktopRim mask = folderApi.resolve(child, folderRim, FOLDER_ICON_RIM);
                        if (mask != null) {
                            folderRim = mask;
                            sampledFolderMask = true;
                        }
                    }
                    catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        hooks.disable(FOLDER_ICON_RIM, e);
                        disableFolderIcons();
                    }
                }
            }
            if (cards != null && child instanceof ViewGroup card) cards.discover(card);
            if ((folderApi != null || hooks.on(FOLDER_GLASS)) && child instanceof ViewGroup g &&
                    child.getClass().getName().equals(BASE + "folder.FlexibleFolderIcon")) {
                if (folderApi != null) {
                    folders.add(g);
                    g.invalidate();
                }
                if (!hooks.on(FOLDER_GLASS)) continue;
                for (int j = 0; j < g.getChildCount(); j++)
                    if (g.getChildAt(j) instanceof ImageView image) image.invalidate();
            }
        }
    }

    void drawFolderIcons(FolderIconRims rims, Object manager, Canvas canvas, ArrayList<?> slots, Boolean snapshot)
            throws IllegalAccessException {
        rims.draw(manager, canvas, slots, snapshot, workspace, folderRim);
    }

    void disableFolderIcons() {
        folderApi = null;
        clearFolderIcons();
    }

    private void clearFolderIcons() {
        folderRim = null;
        folders.forEach(View::invalidate);
        folders.clear();
    }

    private void updateIcons(boolean layout) {
        try {
            for (var it = icons.entrySet().iterator(); it.hasNext();) {
                var e = it.next();
                View v = e.getKey();
                DesktopRim old = e.getValue();
                if (!v.isAttachedToWindow() || !hooks.container.isInstance(v.getParent()) || v.getRootView() != root) {
                    if (old != null) v.getOverlay().remove(old);
                    it.remove();
                    continue;
                }
                // The overlay belongs to the icon. Parent visibility, transforms and alpha
                // already apply to it, including the first frame of the home animation.
                DesktopRim next = !layout && old != null && iconApi.shown(v) ? old : iconApi.resolve(v, old);
                if (next != null) iconApi.updateBadge(v, next);
                if (old == next) continue;
                if (old != null) v.getOverlay().remove(old);
                if (next != null) v.getOverlay().add(next);
                e.setValue(next);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.disable(ICON_RIM, error);
            iconApi = null;
            clearIcons();
        }
    }

    private record OpenFolder(Class<?> type, Field content, Field background, Field animation) {
        OpenFolder(ClassLoader loader) throws ReflectiveOperationException {
            this(Class.forName(BASE + "folder.OplusFolder", false, loader));
        }
        OpenFolder(Class<?> type) throws ReflectiveOperationException {
            this(type, field(type, "mFolderContentRoot", ViewGroup.class),
                    field(type, "mContentBackground", ImageView.class),
                    field(type, "mContentAnimationBackground", ImageView.class));
        }
        static Field field(Class<?> type, String key, Class<?> expected) throws ReflectiveOperationException {
            Field f = type.getDeclaredField(key);
            if (!expected.isAssignableFrom(f.getType())) throw new NoSuchFieldException(key);
            f.setAccessible(true);
            return f;
        }
    }

    private ViewGroup findPanel(View v) throws IllegalAccessException {
        if (v == workspace || !(v instanceof ViewGroup group)) return null;
        if (v.getClass() == openApi.type) return (ViewGroup) openApi.content.get(v);
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            ViewGroup match = findPanel(group.getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private void updatePanel() {
        try {
            View target = panel==null ? null : panel.root;
            if (target==null || !root.hasWindowFocus() || target.getRootView()!=root ||
                    !target.isShown() || !target.getGlobalVisibleRect(visible) ||
                    target.getParent()==null || target.getParent().getClass()!=openApi.type) {
                closePanel();
                return;
            }
            var bg = (ImageView) openApi.background.get(target.getParent());
            var animation = (ImageView) openApi.animation.get(target.getParent());
            if (bg == null || animation == null || bg.getAlpha() != 0 || animation.getVisibility() == View.VISIBLE) {
                closePanel();
                return;
            }
            var d = bg.getBackground();
            if (d instanceof InsetDrawable inset) d = inset.getDrawable();
            float r = d instanceof GradientDrawable gradient ? gradient.getCornerRadius() : 0;
            if (r <= 0 && animation.getBackground() instanceof GradientDrawable other) r = other.getCornerRadius();
            int h=panel.height(bg);
            float opacity=panel.opacity();
            if (opacity<=0 || !DesktopLens.valid(target.getWidth(),h,r)) { closePanel(); return; }
            if (expanded != null && !expanded.matches(target,r,h)) closePanel();
            if (expanded == null) {
                expanded = new DesktopLens(target,r,OPEN_FOLDER_GLASS,h,opacity);
                target.getOverlay().add(expanded);
            } else expanded.opacity(opacity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            closePanel();
            openApi = null;
            hooks.disable(OPEN_FOLDER_GLASS, error);
        }
    }

    FolderPanel movingPanel(ViewGroup pages) {
        return expanded!=null && expanded.ready() && panel!=null && panel.betweenPages(pages) ? panel : null;
    }

    private void closePanel() {
        if (expanded != null) expanded.close();
        expanded = null;
    }

    private void clearIcons() {
        icons.forEach((v, rim) -> { if (rim != null) v.getOverlay().remove(rim); });
        icons.clear();
    }

    private void pauseLenses() {
        active = false;
        dirty = true;
        closePanel();
        panel = null;
        if (previews != null) previews.clear();
        if (cards != null) cards.pauseLenses();
    }

    private void suspend() {
        pauseLenses();
        clearIcons();
        clearFolderIcons();
        if (cards != null) cards.clear();
    }

    void close() {
        workspace.removeOnAttachStateChangeListener(this);
        var tree = root.getViewTreeObserver();
        if (tree.isAlive()) {
            tree.removeOnGlobalLayoutListener(this);
            tree.removeOnPreDrawListener(this);
            tree.removeOnWindowFocusChangeListener(this);
            tree.removeOnWindowVisibilityChangeListener(this);
        }
        if (registered) workspace.getContext().unregisterReceiver(receiver);
        suspend();
    }
    @Override public void onGlobalLayout() { dirty = true; }
    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { hooks.stop(null); }
    @Override public void onWindowFocusChanged(boolean focus) {
        // The shade and the returning app own focus while the launcher is visible.
        if (!focus && !DockWallpaperLayer.unlocked(power, lock)) suspend();
        else workspace.invalidate();
    }
    @Override public void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) pauseLenses();
        else workspace.invalidate();
    }
}
