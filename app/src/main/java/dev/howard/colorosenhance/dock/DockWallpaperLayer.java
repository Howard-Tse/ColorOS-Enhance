package dev.howard.colorosenhance.dock;

import android.app.KeyguardManager;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.WindowManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Worker-only. Accept a single system wallpaper window, never a display or Launcher root. */
final class DockWallpaperLayer implements DockSampler.Source {
    private final PowerManager power;
    private final KeyguardManager lock;
    private final WallpaperManager manager;
    private final int wallpaperId;
    private final Rect screen;
    private final int divisor;
    private final Capture api;
    private final SurfaceControl window;
    private SurfaceControl token;
    private long recheckAt;

    static boolean matches(int type, int flags, String owner, int uid, String wallpaper, int wallpaperUid,
                           Rect bounds, Rect frame, Rect screen) {
        return type==WindowManager.LayoutParams.TYPE_WALLPAPER &&
                (flags & WindowManager.LayoutParams.FLAG_SECURE)==0 &&
                wallpaper!=null && !wallpaper.isEmpty() && wallpaper.equals(owner) &&
                uid>=0 && uid==wallpaperUid && !screen.isEmpty() &&
                screen.equals(bounds) && screen.equals(frame);
    }

    static boolean unlocked(PowerManager power, KeyguardManager lock) {
        return power!=null && power.isInteractive() && lock!=null && !lock.isKeyguardLocked() && !lock.isDeviceLocked();
    }

    DockWallpaperLayer(Context context,int id,int width,int height,int divisor,boolean preferContainer)
            throws ReflectiveOperationException {
        power=context.getSystemService(PowerManager.class);
        lock=context.getSystemService(KeyguardManager.class);
        manager=context.getSystemService(WallpaperManager.class);
        wallpaperId=id;
        screen=new Rect(0,0,width,height);
        this.divisor=divisor;
        if (!unlocked(power,lock) || manager==null ||
                context.checkSelfPermission("com.oplus.permission.safe.PROTECT")!=PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission("android.permission.READ_FRAME_BUFFER")!=PackageManager.PERMISSION_GRANTED)
            throw new SecurityException();
        WallpaperInfo paper=manager.getWallpaperInfo();
        if (paper==null || id<0 || manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)!=id)
            throw new IllegalStateException();
        ClassLoader loader=context.getClassLoader();
        api=new Capture(loader);
        Class<?> wm=Class.forName("android.view.OplusWindowManager",false,loader);
        Class<?> info=Class.forName("com.oplus.app.OplusWindowInfo",false,loader);
        Field surface=info.getField("mSurfaceControl");
        if (surface.getType()!=SurfaceControl.class) throw new NoSuchFieldException();
        Object windows=wm.getMethod("getWallpaperWindowInfo").invoke(wm.getConstructor().newInstance());
        if (!(windows instanceof List<?> list)) throw new IllegalStateException();
        SurfaceControl selected=null;
        try {
            if (list.size()!=1) throw new IllegalStateException();
            Object item=list.get(0);
            WindowManager.LayoutParams attrs=(WindowManager.LayoutParams)info.getField("windowAttributes").get(item);
            // This firmware writes WindowState.mOwnerUid into the field named userId.
            if (attrs==null || attrs.type!=WindowManager.LayoutParams.TYPE_WALLPAPER ||
                    !matches(info.getField("type").getInt(item),attrs.flags,
                        (String)info.getField("packageName").get(item),info.getField("userId").getInt(item),
                        paper.getPackageName(),paper.getServiceInfo().applicationInfo.uid,
                        (Rect)info.getField("mBounds").get(item),(Rect)info.getField("mFrame").get(item),screen))
                throw new IllegalStateException();
            SurfaceControl candidate=(SurfaceControl)surface.get(item);
            if (candidate!=null && !candidate.isValid()) throw new IllegalStateException();
            // ColorOS applies the animation matrix to the wallpaper window itself.
            // Its parent token is mirrored off-screen by the wallpaper-only WM API.
            // Keep the verified window handle in reserve. Never attach either surface.
            if (preferContainer || candidate==null) {
                try {
                    token=mirror(context);
                    if (token!=null && !token.isValid()) dropToken();
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    if (candidate==null || !unlocked(power,lock) ||
                            manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)!=wallpaperId) throw unavailable;
                }
            }
            if (token==null && candidate==null) throw new IllegalStateException();
            selected=candidate;
            window=candidate;
        } finally {
            for (Object item:list) {
                if (info.isInstance(item) && surface.get(item) instanceof SurfaceControl sc && sc!=selected)
                    sc.release();
            }
        }
    }

    private SurfaceControl mirror(Context context) throws ReflectiveOperationException {
        if (context.checkSelfPermission("android.permission.READ_WALLPAPER_INTERNAL")!=PackageManager.PERMISSION_GRANTED ||
                !unlocked(power,lock)) throw new SecurityException();
        Class<?> wm=Class.forName("android.view.WindowManagerGlobal",false,context.getClassLoader());
        Method mirror=wm.getMethod("mirrorWallpaperSurface",int.class);
        if (mirror.getReturnType()!=SurfaceControl.class) throw new NoSuchMethodException();
        Object global=wm.getMethod("getInstance").invoke(null);
        SurfaceControl result=(SurfaceControl)mirror.invoke(global,Display.DEFAULT_DISPLAY);
        try {
            if (!unlocked(power,lock) || manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)!=wallpaperId)
                throw new SecurityException();
            return result;
        } catch (RuntimeException | LinkageError error) {
            if (result!=null) result.release();
            throw error;
        }
    }

    @Override public String kind() { return token!=null?"mirror":"window"; }

    private void dropToken() {
        if (token!=null) token.release();
        token=null;
    }

    @Override public boolean useWindow() {
        if (token==null || window==null || !window.isValid()) return false;
        dropToken();
        recheckAt=0;
        return true;
    }

    @Override public Bitmap read(Rect area) throws ReflectiveOperationException {
        if (!unlocked(power,lock)) throw new SecurityException();
        SurfaceControl layer=token!=null?token:window;
        if (!layer.isValid() || !screen.contains(area) || area.width()<8 || area.height()<8 ||
                area.height()>screen.height()/2) throw new IllegalStateException();
        long now=SystemClock.uptimeMillis();
        if (now>=recheckAt) {
            if (manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)!=wallpaperId)
                throw new IllegalStateException();
            recheckAt=now+500;
        }
        Bitmap frame=api.read(layer,area,divisor,token!=null);
        if (!unlocked(power,lock)) {
            if (frame!=null) frame.recycle();
            throw new SecurityException();
        }
        return frame;
    }

    @Override public void close() {
        dropToken();
        if (window!=null) window.release();
    }

    private static final class Capture {
        private final Constructor<?> builder;
        private final Method crop,scale,children,secure,protectedContent,build,capture,containsSecure,buffer,color;
        private final Object reject;
        Capture(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> api;
            try { api=Class.forName("android.window.ScreenCaptureInternal",false,loader); }
            catch (ClassNotFoundException older) { api=Class.forName("android.window.ScreenCapture",false,loader); }
            Class<?> args=Class.forName(api.getName()+"$LayerCaptureArgs",false,loader);
            Class<?> type=Class.forName(args.getName()+"$Builder",false,loader);
            Class<?> result=Class.forName(api.getName()+"$ScreenshotHardwareBuffer",false,loader);
            builder=type.getConstructor(SurfaceControl.class);
            crop=type.getMethod("setSourceCrop",Rect.class);
            scale=type.getMethod("setFrameScale",float.class);
            children=type.getMethod("setChildrenOnly",boolean.class);
            if (api.getName().endsWith("Internal")) {
                secure=type.getMethod("setSecureContentPolicy",int.class);
                protectedContent=type.getMethod("setProtectedContentPolicy",int.class);
                reject=2; // Same THROW policy as NavigationLaunchFooterTone.
            } else {
                secure=type.getMethod("setCaptureSecureLayers",boolean.class);
                protectedContent=type.getMethod("setAllowProtected",boolean.class);
                reject=false;
            }
            build=type.getMethod("build");
            capture=api.getMethod("captureLayers",args);
            containsSecure=result.getMethod("containsSecureLayers");
            buffer=result.getMethod("getHardwareBuffer");
            color=result.getMethod("getColorSpace");
            if (capture.getReturnType()!=result || buffer.getReturnType()!=HardwareBuffer.class ||
                    color.getReturnType()!=ColorSpace.class || containsSecure.getReturnType()!=boolean.class)
                throw new NoSuchMethodException();
        }

        Bitmap read(SurfaceControl layer,Rect area,int divisor,boolean container) throws ReflectiveOperationException {
            Object request=builder.newInstance(layer);
            crop.invoke(request,area);
            scale.invoke(request,1f/divisor);
            // Only skip the new detached mirror root. Its children include the zoomed window.
            children.invoke(request,container);
            secure.invoke(request,reject);
            protectedContent.invoke(request,reject);
            Object image=capture.invoke(null,build.invoke(request));
            if (image==null) return null;
            try (HardwareBuffer data=(HardwareBuffer)buffer.invoke(image)) {
                if (data==null) return null;
                if ((boolean)containsSecure.invoke(image) ||
                        (data.getUsage() & HardwareBuffer.USAGE_PROTECTED_CONTENT)!=0)
                    throw new SecurityException();
                if (Math.abs(data.getWidth()-area.width()/(float)divisor)>1 ||
                        Math.abs(data.getHeight()-area.height()/(float)divisor)>1)
                    throw new IllegalStateException();
                if (!(color.invoke(image) instanceof ColorSpace.Rgb rgb) || rgb.getTransferParameters()==null)
                    return null;
                return Bitmap.wrapHardwareBuffer(data,rgb);
            }
        }
    }
}
