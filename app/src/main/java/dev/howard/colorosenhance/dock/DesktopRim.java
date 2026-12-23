package dev.howard.colorosenhance.dock;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Preserve the native continuous corner through the entire bevel, including its tangent. */
final class DesktopRim extends Drawable {
    private final Paint beam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DesktopBevel bevel;
    private final DiagnosticPoint point;
    private final int radius;
    private boolean badge;

    static final class Icons {
        private final Method bounds, visible, clip, radius, showDot, showNumber;
        private final Field dotInfo, hideDot;
        private final Rect box = new Rect();

        Icons(Class<?> bubble) throws ReflectiveOperationException {
            bounds = bubble.getMethod("getIconBounds", Rect.class);
            visible = bubble.getMethod("getIconVisible");
            clip = bubble.getSuperclass().getDeclaredMethod("clipIconCornerForDraw", Path.class, RectF.class);
            radius = bubble.getMethod("getItemRadius");
            dotInfo = bubble.getField("mDotInfo");
            hideDot = bubble.getField("mForceHideDot");
            showDot = dotInfo.getType().getMethod("canShowDot");
            showNumber = dotInfo.getType().getMethod("canShowBadgeNumber");
            if (bounds.getReturnType() != void.class || visible.getReturnType() != boolean.class
                    || clip.getReturnType() != void.class || radius.getReturnType() != float.class
                    || hideDot.getType() != boolean.class || showDot.getReturnType() != boolean.class
                    || showNumber.getReturnType() != boolean.class)
                throw new NoSuchMethodException("Icon outline");
            clip.setAccessible(true);
        }

        boolean shown(View icon) throws ReflectiveOperationException {
            return Boolean.TRUE.equals(visible.invoke(icon));
        }

        void updateBadge(View icon, DesktopRim rim) throws ReflectiveOperationException {
            // The launcher can keep a DotInfo even when both badge styles are suppressed.
            Object info = dotInfo.get(icon);
            boolean present = info != null && !hideDot.getBoolean(icon)
                    && ((boolean)showDot.invoke(info) || (boolean)showNumber.invoke(info));
            if (present == rim.badge) return;
            rim.bevel.badge(rim.beam, present);
            rim.badge = present;
            rim.invalidateSelf();
        }

        DesktopRim resolve(View icon, DesktopRim old) throws ReflectiveOperationException {
            return resolve(icon, old, DiagnosticPoint.ICON_RIM);
        }

        DesktopRim resolve(View icon, DesktopRim old, DiagnosticPoint point) throws ReflectiveOperationException {
            if (!shown(icon)) return null;
            box.setEmpty();
            bounds.invoke(icon, box);
            int r = Math.round((float) radius.invoke(icon));
            if (!validIcon(icon.getWidth(), icon.getHeight(), box.left, box.top, box.right, box.bottom, r))
                return null;
            if (old != null && old.matches(box,r)) return old;
            Path path = new Path();
            clip.invoke(icon, path, new RectF(box));
            return new DesktopRim(icon, box, r, DesktopContour.fromLauncher(path,box,r), point);
        }
    }

    static boolean validIcon(int w, int h, int l, int t, int right, int bottom, int r) {
        int side = right - l;
        return l >= 0 && t >= 0 && right <= w && bottom <= h && side >= 32
                && side == bottom - t && r > 0 && r <= side / 2;
    }

    boolean matches(Rect box, int r) { return getBounds().equals(box) && r == radius; }

    DesktopRim(View v, Rect box, int radius, Path path, DiagnosticPoint point) {
        this.point = point;
        this.radius = radius;
        setBounds(box);
        boolean icon = point == DiagnosticPoint.ICON_RIM || point == DiagnosticPoint.FOLDER_ICON_RIM;
        RectF original = new RectF();
        path.computeBounds(original, true);
        if (path.isEmpty() || Math.abs(original.width() - box.width()) > 4 ||
                Math.abs(original.height() - box.height()) > 4) throw new IllegalArgumentException("Unknown mask");
        RectF inside = new RectF(box);
        float inset = icon ? .35f : .50f;
        inside.inset(inset, inset);
        Matrix transform = new Matrix();
        transform.setRectToRect(original, inside, Matrix.ScaleToFit.FILL);
        path.transform(transform);
        Path local = new Path(path);
        local.offset(-box.left,-box.top);
        bevel = DesktopBevel.obtain(local, box.width(), box.height(), v.getResources().getDisplayMetrics().density, icon);
        bevel.apply(beam);
    }

    @Override public void draw(Canvas canvas) {
        if (!canvas.isHardwareAccelerated()) return;
        Rect bounds = getBounds();
        bevel.draw(canvas, beam, bounds.left, bounds.top);
        point.observed();
    }

    @Override public void setAlpha(int value) { beam.setAlpha(value); }
    @Override public int getAlpha() { return beam.getAlpha(); }
    @Override public void setColorFilter(ColorFilter value) { beam.setColorFilter(value); }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
