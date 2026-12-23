package dev.howard.colorosenhance.dock;

import android.graphics.Rect;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Launcher owns the blur transaction. Only its target changes, and only for
 * the root hosting the active Dock. The child survives temporary Dock hides
 * so a return gesture starts with the same background as the preceding frame. */
final class DockDepthLayer {
    record Methods(Method depth, Method blur) {
        static Methods resolve(Class<?> controller, Class<?> manager, Class<?> param)
                throws NoSuchMethodException {
            Method depth=controller.getDeclaredMethod("setBlur",float.class,boolean.class);
            Method blur=manager.getDeclaredMethod("setBackgroundBlurRadius",
                    SurfaceControl.Transaction.class,SurfaceControl.class,int.class,param);
            if (Modifier.isStatic(depth.getModifiers()) || depth.getReturnType()!=boolean.class ||
                    !Modifier.isStatic(blur.getModifiers()) || blur.getReturnType()!=void.class)
                throw new NoSuchMethodException("Launcher blur");
            return new Methods(depth,blur);
        }
    }

    // Launcher 17.6.3 selects between two native blur animations while
    // constructing predictive back. No other UniRender query should change.
    record BackMethods(Method start, Method unified) {
        static boolean supported(String pkg,long version) {
            return "com.android.launcher".equals(pkg) && version==170060003L;
        }

        static BackMethods resolve(Class<?> controller,Class<?> targets,Class<?> callback,Class<?> effects)
                throws NoSuchMethodException {
            Method start=controller.getDeclaredMethod("o",targets,callback,long.class);
            Method unified=effects.getDeclaredMethod("isUniRenderOpen");
            if (!targets.isArray() || Modifier.isStatic(start.getModifiers()) || start.getReturnType()!=void.class ||
                    !Modifier.isStatic(unified.getModifiers()) || unified.getReturnType()!=boolean.class)
                throw new NoSuchMethodException("Launcher back animation");
            return new BackMethods(start,unified);
        }

        boolean direct(StackTraceElement[] frames) {
            for (StackTraceElement frame:frames) {
                String name=frame.getClassName();
                if (name.equals(unified.getDeclaringClass().getName())) continue;
                if (name.equals(start.getDeclaringClass().getName())) return frame.getMethodName().equals(start.getName());
                if (name.startsWith("com.android.") || name.startsWith("com.oplus.")) return false;
            }
            return false;
        }
    }

    final DockDevice device;
    private Method same;
    private boolean installed, failed;
    private volatile View owner;
    private SurfaceControl parent, background;
    private int width,height;
    private volatile boolean routed;

    DockDepthLayer() { this(DockDevice.CURRENT); }

    DockDepthLayer(DockDevice device) { this.device=device; }

    void installed() {
        try { same=SurfaceControl.class.getMethod("isSameSurface",SurfaceControl.class); }
        catch (ReflectiveOperationException | RuntimeException ignored) { /* reference identity only */ }
        installed=true;
    }

    boolean available() { return installed && !failed; }
    boolean active() { return owner!=null; }
    boolean owns(View seat) { return owner==seat; }
    String status(View seat) {
        if (owns(seat)) return routed?"split":"armed";
        return failed?"failed":installed?"available":"unsupported";
    }

    private boolean matches(SurfaceControl other) {
        if (parent==null || !parent.isValid() || other==null || !other.isValid()) return false;
        if (parent==other) return true;
        try { return same!=null && Boolean.TRUE.equals(same.invoke(parent,other)); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return false; }
    }

    // Never switch away from a nonzero blur already applied to the root.
    synchronized boolean prepare(View seat,SurfaceControl root,boolean clear) {
        if (!installed || failed || owner!=null && owner!=seat) return false;
        View window=seat.getRootView();
        int w=window.getWidth(),h=window.getHeight();
        boolean supported=device.profile(seat).supportsWindow(w,h);
        if (owner!=null) {
            if (supported && matches(root) && background.isValid() && width==w && height==h) return true;
            close();
        }
        if (!clear || !supported || root==null || !root.isValid()) return false;
        try (var tx=new SurfaceControl.Transaction()) {
            background=new SurfaceControl.Builder().setName("ColorOSEnhance-DockBackground")
                    .setParent(root).setHidden(true).build();
            tx.setLayer(background,-2).setCrop(background,new Rect(0,0,w,h))
                    .setPosition(background,0,0).setVisibility(background,false).apply();
            parent=root;
            width=w;
            height=h;
            owner=seat;
            return true;
        } catch (RuntimeException | LinkageError error) {
            fail();
            return false;
        }
    }

    // The interceptor holds this monitor through the original call, so detach
    // cannot release the target while the render thread appends to its transaction.
    SurfaceControl target(SurfaceControl.Transaction tx,SurfaceControl source,int radius) {
        if (owner==null || tx==null || radius<0 || !matches(source)) return null;
        try {
            if (!background.isValid()) { fail(); return null; }
            tx.setVisibility(background,radius>0);
            return background;
        } catch (RuntimeException | LinkageError error) {
            fail();
            return null;
        }
    }

    void routed() { routed=true; }

    void fail() {
        View seat=owner;
        failed=true;
        close();
        if (seat!=null) seat.postInvalidateOnAnimation();
    }

    synchronized void release(View seat) {
        if (owns(seat)) close();
    }

    private void close() {
        SurfaceControl child=background;
        boolean used=routed;
        owner=null;
        parent=null;
        background=null;
        routed=false;
        if (child==null || !child.isValid()) return;
        // Only detach our own surface. Transactions queued by Launcher may
        // keep a hidden layer alive after the local handle has been released.
        boolean submitted=false;
        try (var tx=new SurfaceControl.Transaction()) {
            tx.setVisibility(child,false).reparent(child,null).apply();
            submitted=true;
        } catch (RuntimeException | LinkageError error) {
            Log.w("ColorOSEnhanceDock","background detach "+error.getClass().getSimpleName());
        } finally {
            child.release();
        }
        Log.i("ColorOSEnhanceDock","background close routed="+used+
                " submitted="+submitted+" released="+!child.isValid());
    }
}
