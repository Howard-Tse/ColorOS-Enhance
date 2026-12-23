package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;

/** Only the card behind a closed folder's thumbnails is replaced. */
final class FolderPreviewGlass {
    final Method draw;
    private final Method radius, info, spanX, spanY;
    private final Field cover;
    private final Class<?> icon, workspace;
    private final IdentityHashMap<ImageView, Preview> previews = new IdentityHashMap<>();

    FolderPreviewGlass(ClassLoader loader) throws ReflectiveOperationException {
        String base = "com.android.launcher3.";
        Class<?> image = Class.forName(base + "folder.FolderRoundImageView", false, loader);
        icon = Class.forName(base + "folder.FlexibleFolderIcon", false, loader);
        workspace = Class.forName(base + "Workspace", false, loader);
        Class<?> item = Class.forName(base + "model.data.ItemInfo", false, loader);
        draw = image.getDeclaredMethod("onDraw", Canvas.class);
        radius = image.getDeclaredMethod("getMRadius");
        cover = image.getDeclaredField("mDrawCoverDrawable");
        cover.setAccessible(true);
        info = icon.getMethod("getInfo");
        spanX = item.getMethod("getSpanX");
        spanY = item.getMethod("getSpanY");
        if (!ImageView.class.isAssignableFrom(image) || draw.getReturnType() != void.class
                || radius.getReturnType() != float.class || cover.getType() != boolean.class
                || !item.isAssignableFrom(info.getReturnType()) || spanX.getReturnType() != int.class
                || spanY.getReturnType() != int.class) throw new NoSuchMethodException("Folder preview");
    }

    static boolean supported(int x, int y, String drawable) {
        if (x != y || (x != 1 && x != 2)) return false;
        return "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable".equals(drawable);
    }

    private static final class Preview {
        boolean visible, confirmed;
        DesktopLens lens;
        void release() {
            if (lens != null) lens.close();
            lens = null;
            confirmed = false;
        }

        void hide(float alpha) {
            if (alpha == 0 && lens != null && lens.ready()) {
                confirmed = true;
                lens.park();
            } else release();
        }
    }

    private boolean belongs(ImageView view) {
        if (!icon.isInstance(view.getParent())) return false;
        for (var parent = view.getParent(); parent != null; parent = parent.getParent())
            if (workspace.isInstance(parent)) return true;
        return false;
    }

    boolean draw(ImageView view, Canvas canvas, DesktopGlassHost host) throws ReflectiveOperationException {
        if (!belongs(view) || !canvas.isHardwareAccelerated() || !view.isAttachedToWindow()) return false;
        Preview preview = previews.computeIfAbsent(view, ignored -> new Preview());
        float alpha = host.coverage(view);
        preview.visible = alpha > 0;
        if (!preview.visible) {
            preview.hide(alpha);
            return false;
        }
        Drawable drawable = view.getDrawable();
        if (cover.getBoolean(view) || drawable == null || drawable.getAlpha() <= 0) {
            preview.release();
            return false;
        }
        Object folder = info.invoke(view.getParent());
        if (folder == null || !supported((int) spanX.invoke(folder), (int) spanY.invoke(folder),
                drawable.getClass().getName())) {
            preview.release();
            return false;
        }
        float r = (float) radius.invoke(view);
        if (preview.lens != null && !preview.lens.matches(view, r)) preview.release();
        float opacity = alpha * (drawable.getAlpha() / 255f);
        if (preview.lens == null) {
            int count = 0;
            for (Preview p : previews.values()) if (p.lens != null) count++;
            if (count >= 8) return false;
            preview.lens = new DesktopLens(view, r, DiagnosticPoint.FOLDER_GLASS, view.getHeight(), opacity);
        } else preview.lens.opacity(opacity);
        // Only a verified lens on this same image can take over immediately.
        // Its new marker and the thumbnails arrive in the same frame.
        if (preview.lens.paint(canvas)) preview.confirmed = true;
        return preview.confirmed && !preview.lens.failed();
    }

    void update(DesktopGlassHost host) {
        for (var it = previews.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            ImageView image = entry.getKey();
            Preview preview = entry.getValue();
            boolean attached = image.isAttachedToWindow() && belongs(image);
            float alpha = attached ? host.coverage(image) : -1;
            boolean visible = alpha > 0;
            if (!attached) it.remove();
            if (!visible) preview.hide(alpha);
            else if (preview.visible && preview.lens != null && image.getDrawable() != null) {
                // An ancestor can animate without re-recording the image.
                try { preview.lens.opacity(alpha * (image.getDrawable().getAlpha() / 255f)); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    preview.release();
                    image.invalidate();
                }
            }
            if (visible != preview.visible) image.invalidate();
            preview.visible = visible;
        }
    }

    void clear() {
        previews.forEach((v,p) -> { p.release(); v.invalidate(); });
        previews.clear();
    }
}
