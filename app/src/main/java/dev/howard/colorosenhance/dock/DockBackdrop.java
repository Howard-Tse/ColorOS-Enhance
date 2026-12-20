package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

/** A single rounded blur region in the launcher's existing window. No capture or overlay window. */
final class DockBackdrop {
    private final View seat;
    private final Consumer<Boolean> listener=this::onBlurChanged;
    private WindowManager windows;
    private Region region;
    private boolean available, unsupported;

    DockBackdrop(View seat) { this.seat=seat; }

    void start() {
        if (windows!=null) return;
        try {
            windows=seat.getContext().getSystemService(WindowManager.class);
            if (windows==null) return;
            available=windows.isCrossWindowBlurEnabled();
            windows.addCrossWindowBlurEnabledListener(seat.getContext().getMainExecutor(),listener);
        } catch (RuntimeException | LinkageError ignored) {
            // If subscription is unavailable the initial capability check still applies.
        }
    }

    private void onBlurChanged(boolean enabled) {
        if (windows==null || available==enabled) return;
        available=enabled;
        if (!enabled) hide();
        seat.invalidate();
    }

    static Object viewRoot(View seat) throws ReflectiveOperationException {
        Method getter=View.class.getDeclaredMethod("getViewRootImpl");
        getter.setAccessible(true);
        return getter.invoke(seat);
    }

    boolean draw(Canvas canvas,RectF box,float corner,int radius,float opacity) {
        if (!available || unsupported || !canvas.isHardwareAccelerated() || radius<=0 || opacity<=0) {
            hide();
            return false;
        }
        try {
            if (region==null) {
                Object root=viewRoot(seat);
                if (root==null) return false;
                region=Region.create(root);
            }
            region.draw(canvas,box,corner,radius,opacity);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unsupported=true;
            hide();
            return false;
        }
    }

    boolean available() { return available; }
    String status() { return unsupported ? "unsupported" : available ? "available" : "disabled"; }

    void hide() {
        if (region!=null) try {
            region.hide();
        } catch (RuntimeException | LinkageError ignored) { unsupported=true; }
    }

    void close() {
        hide();
        region=null;
        WindowManager old=windows;
        windows=null;
        available=false;
        unsupported=false;
        if (old!=null) try {
            old.removeCrossWindowBlurEnabledListener(listener);
        } catch (RuntimeException | LinkageError ignored) {}
    }

    /** Resolve every required method before allocating a compositor region. */
    static final class Region {
        private final Drawable drawable;
        private final Method blur, corner;
        private float lastCorner=-1;
        private int lastRadius=-1;

        private Region(Drawable drawable,Method blur,Method corner) {
            this.drawable=drawable;
            this.blur=blur;
            this.corner=corner;
        }
        static Region create(Object root) throws ReflectiveOperationException {
            Method factory=root.getClass().getMethod("createBackgroundBlurDrawable");
            if (Modifier.isStatic(factory.getModifiers())) throw new NoSuchMethodException("blur factory");
            Class<? extends Drawable> type=factory.getReturnType().asSubclass(Drawable.class);
            Method blur=setter(type,"setBlurRadius",int.class);
            Method corner=setter(type,"setCornerRadius",float.class);
            factory.setAccessible(true);
            Drawable d=type.cast(factory.invoke(root));
            if (d==null) throw new IllegalStateException("No window blur drawable");
            return new Region(d,blur,corner);
        }
        private static Method setter(Class<?> type,String name,Class<?> argument) throws NoSuchMethodException {
            Method method=type.getMethod(name,argument);
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType()!=void.class)
                throw new NoSuchMethodException(name);
            method.setAccessible(true);
            return method;
        }
        void draw(Canvas canvas,RectF rect,float radius,int pixels,float opacity) throws ReflectiveOperationException {
            drawable.setBounds(Math.round(rect.left),Math.round(rect.top),Math.round(rect.right),Math.round(rect.bottom));
            if (radius!=lastCorner) {
                corner.invoke(drawable,radius);
                lastCorner=radius;
            }
            if (pixels!=lastRadius) {
                blur.invoke(drawable,pixels);
                lastRadius=pixels;
            }
            drawable.setAlpha(Math.clamp(Math.round(255*opacity),0,255));
            drawable.setVisible(true,false);
            drawable.draw(canvas);
        }
        void hide() {
            // The compositor can keep a region after an ancestor stops drawing the hotseat.
            // Withdraw it before the next traversal even if there is no more onDraw.
            if (drawable.isVisible()) {
                drawable.setAlpha(0);
                drawable.setVisible(false,false);
            }
        }
    }
}
