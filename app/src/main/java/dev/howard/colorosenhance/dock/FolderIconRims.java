package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

import static dev.howard.colorosenhance.dock.DesktopGlassHooks.BASE;

/** The big folder draws its badges after the base manager finishes drawing the preview. */
final class FolderIconRims {
    private static final String FOLDER = BASE + "folder.";
    final Method draw, caller;
    private final Class<?> big, slot;
    private final Field owner, intrinsic, x, y, scale, alpha, hidden, drawable;

    FolderIconRims(ClassLoader loader) throws ReflectiveOperationException {
        this(Class.forName(FOLDER + "PreviewItemManager", false, loader),
                Class.forName(FOLDER + "big.BigFolderPreviewItemManager", false, loader),
                Class.forName(FOLDER + "PreviewItemDrawingParams", false, loader));
    }

    FolderIconRims(Class<?> base, Class<?> big, Class<?> slot) throws ReflectiveOperationException {
        this.big = big;
        this.slot = slot;
        draw = method(base);
        caller = method(big);
        if (!base.isAssignableFrom(big)) throw new NoSuchMethodException("Folder manager");
        owner = field(base, "mIcon", ViewGroup.class);
        intrinsic = field(base, "mIntrinsicIconSize", float.class);
        x = field(slot, "transX", float.class);
        y = field(slot, "transY", float.class);
        scale = field(slot, "scale", float.class);
        alpha = field(slot, "alpha", int.class);
        hidden = field(slot, "hidden", boolean.class);
        drawable = field(slot, "drawable", Drawable.class);
    }

    private static Method method(Class<?> type) throws NoSuchMethodException {
        var m = type.getDeclaredMethod("drawParams", Canvas.class, int.class, ArrayList.class, Boolean.class);
        if (m.getReturnType() != void.class) throw new NoSuchMethodException("Folder preview");
        return m;
    }

    private static Field field(Class<?> type, String name, Class<?> expected) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        if (!expected.isAssignableFrom(f.getType())) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }

    void draw(Object manager, Canvas canvas, ArrayList<?> slots, Boolean snapshot,
              ViewGroup workspace, DesktopRim rim) throws IllegalAccessException {
        if (rim == null || !big.isInstance(manager) || Boolean.TRUE.equals(snapshot)
                || canvas == null || !canvas.isHardwareAccelerated() || slots == null) return;
        View folder = (View)owner.get(manager);
        if (folder == null || !folder.isAttachedToWindow() || !belongs(folder, workspace)) return;
        float size = intrinsic.getFloat(manager);
        Rect box = rim.getBounds();
        if (!(size > 0)) return;
        for (int i = 0; i < slots.size(); i++) {
            Object item = slots.get(i);
            // The nested miniature grid uses a different subclass and mask.
            if (item == null || item.getClass() != slot || hidden.getBoolean(item)
                    || alpha.getInt(item) != 255 || drawable.get(item) == null) continue;
            float left = x.getFloat(item), top = y.getFloat(item), side = scale.getFloat(item) * size;
            if (!(side >= box.width() * .42f && side <= box.width() * .85f && left >= 0 && top >= 0
                    && left + side <= folder.getWidth() && top + side <= folder.getHeight())) continue;
            int save = canvas.save();
            try {
                // Scale the actual workspace mask with the preview, including its optical thickness.
                canvas.translate(left, top);
                canvas.scale(side / box.width(), side / box.height());
                canvas.translate(-box.left, -box.top);
                rim.draw(canvas);
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }

    private static boolean belongs(View folder, ViewGroup workspace) {
        for (var parent = folder.getParent(); parent != null; parent = parent.getParent())
            if (parent == workspace) return true;
        return false;
    }
}
