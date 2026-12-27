package dev.howard.colorosenhance.dock;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.PowerManager;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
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
    final DesktopBlur blur;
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
    private FolderPlate expanded;
    private String lastPanelReason;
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
        blur = new DesktopBlur(ws);
        power = ws.getContext().getSystemService(PowerManager.class);
        lock = ws.getContext().getSystemService(KeyguardManager.class);
    }

    void attach() throws ReflectiveOperationException {
        Context context = workspace.getContext();
        LauncherBuild.resolve(context);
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
        // Page clips are temporary. Keep a confirmed preview parked within
        // the existing slot budget rather than rebuilding it on every swipe.
        if (!shown || !v.getGlobalVisibleRect(visible)) return 0;
        return hierarchyAlpha(v);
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
            if (openApi!=null || hooks.on(FOLDER_GLASS)) blur.update();
            boolean layout = dirty;
            if (layout) {
                dirty = false;
                sampledFolderMask = false;
                DesktopRim oldMask=folderRim;
                discover(workspace, 0);
                if (folderRim!=oldMask) folders.forEach(View::invalidate);
                if (openApi != null) {
                    try {
                        selectPanel(findPanel(root));
                    }
                    catch (IllegalAccessException e) {
                        closePanel();
                        openApi = null;
                        hooks.disable(OPEN_FOLDER_GLASS, e);
                    }
                }
            }
            if (previews != null && hooks.on(FOLDER_GLASS)) previews.update(this,layout,hooks.container);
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
                if (folderApi != null && folders.add(g)) g.invalidate();
                if (previews==null || !hooks.on(FOLDER_GLASS)) continue;
                for (int j = 0; j < g.getChildCount(); j++)
                    if (g.getChildAt(j) instanceof ImageView image) previews.discover(image);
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

    record OpenFolder(Class<?> type, Field content, Field background, Field animation) {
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

        ViewGroup contentForPages(ViewGroup pages, View window) throws IllegalAccessException {
            if (pages.getRootView()!=window || !(pages.getParent() instanceof ViewGroup target)
                    || !(target.getParent() instanceof View folder) || folder.getClass()!=type
                    || content.get(folder)!=target) return null;
            return target;
        }
    }

    private ViewGroup findPanel(View v) throws IllegalAccessException {
        if (v == workspace || !(v instanceof ViewGroup group) || v.getVisibility()!=View.VISIBLE) return null;
        if (v.getClass() == openApi.type) {
            ViewGroup target=(ViewGroup) openApi.content.get(v);
            return target!=null && target.getParent()==v && target.isShown() ? target : null;
        }
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            ViewGroup match = findPanel(group.getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private void selectPanel(ViewGroup next) {
        if (panel!=null && panel.root==next) return;
        closePanel();
        panel=next==null ? null : new FolderPanel(next);
        lastPanelReason=null;
    }

    private void skipPanel(String reason) {
        closePanel();
        if (reason.equals(lastPanelReason)) return;
        lastPanelReason=reason;
        DiagnosticReporter.detail(OPEN_FOLDER_GLASS,State.WAITING,"panel="+reason+
                " size="+panel.root.getWidth()+"x"+panel.root.getHeight());
    }

    private void updatePanel() {
        if (panel==null) return;
        try {
            View target = panel.root;
            // Window focus can belong to the shade while Launcher is still visible.
            // The host handles screen-off, keyguard and window visibility separately.
            if (target.getRootView()!=root || !target.isShown() ||
                    target.getParent()==null || target.getParent().getClass()!=openApi.type) {
                selectPanel(null);
                return;
            }
            if (!target.getGlobalVisibleRect(visible)) { skipPanel("clipped"); return; }
            var bg = (ImageView) openApi.background.get(target.getParent());
            var animation = (ImageView) openApi.animation.get(target.getParent());
            if (bg == null || animation == null) { skipPanel("missing-background"); return; }
            if ((bg.isShown() && bg.getAlpha()>0) || (animation.isShown() && animation.getAlpha()>0)) {
                skipPanel("native-background");
                return;
            }
            float opacity=panel.opacity();
            if (opacity<=0) { skipPanel("transparent"); return; }
            float r=panel.radius(bg,animation);
            int h=panel.height(bg,hooks.container);
            if (!DesktopLens.valid(target.getWidth(),h,r)) {
                skipPanel(r>0 ? "bounds" : "radius");
                return;
            }
            if (expanded != null && !expanded.matches(target,r,h)) closePanel();
            if (expanded == null) expanded=FolderPlate.open(target,r,h);
            expanded.sync(blur,panel.titleAlpha(),opacity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            closePanel();
            openApi = null;
            hooks.disable(OPEN_FOLDER_GLASS, error);
        }
    }

    FolderPanel movingPanel(ViewGroup pages) {
        if (openApi==null || !active) return null;
        if (panel==null || pages.getParent()!=panel.root) {
            // A reused folder may start drawing after the last global layout. Bind
            // only the actual pager of an ordinary folder, outside its draw pass.
            try {
                ViewGroup target=openApi.contentForPages(pages,root);
                if (target!=null && target.isShown()) {
                    selectPanel(target);
                    target.postInvalidateOnAnimation();
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError error) {
                selectPanel(null);
                openApi=null;
                hooks.disable(OPEN_FOLDER_GLASS,error);
            }
            return null;
        }
        return expanded!=null && expanded.ready() && panel.betweenPages(pages) ? panel : null;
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
        blur.clear();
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
