package dev.howard.colorosenhance.dock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.SurfaceControl;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/** A private subscription on Launcher's own surface. Never change the shared manager's target or rate. */
final class DockPostEffect implements AutoCloseable {
    interface Sink { void frame(Bitmap bitmap, Rect crop, int rotation); }

    private final Object factory;
    private final Method remove, release;
    private final Content content;
    private Object listener;
    final boolean local;

    // Both known factories replace their ContentImage before delivering the new bitmap.
    // An unknown layout may still stream, but cannot lend us an idle frame.
    private record Content(Field current,Field image,Field recycled) {
        static Content resolve(Class<?> type) {
            try {
                Field current=type.getField("c");
                Field image=current.getType().getField("a"), recycled=current.getType().getField("b");
                if (image.getType()==Bitmap.class && recycled.getType()==boolean.class &&
                        !Modifier.isStatic(current.getModifiers()) && !Modifier.isStatic(image.getModifiers()) &&
                        !Modifier.isStatic(recycled.getModifiers())) return new Content(current,image,recycled);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            return null;
        }
    }

    boolean owns(Bitmap bitmap) {
        if (listener==null || content==null || bitmap==null || bitmap.isRecycled()) return false;
        try {
            Object item=content.current.get(factory);
            return item!=null && !content.recycled.getBoolean(item) && content.image.get(item)==bitmap;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {return false;}
    }

    static SurfaceControl surface(View seat) throws ReflectiveOperationException {
        Object root=DockBackdrop.viewRoot(seat);
        if (root==null) return null;
        Method surface=root.getClass().getMethod("getSurfaceControl");
        surface.setAccessible(true);
        return surface.invoke(root) instanceof SurfaceControl sc && sc.isValid() ? sc : null;
    }

    private static Method command(Class<?> type,String name,Class<?>... args) throws NoSuchMethodException {
        Method method=type.getMethod(name,args);
        if (method.getReturnType()!=void.class || Modifier.isStatic(method.getModifiers()))
            throw new NoSuchMethodException(name);
        return method;
    }

    // 17.5.4 and 17.6.3 rename the classes, but keep the typed MaterialBlurAnimHelper fields.
    // Resolve and validate the entire contract, including teardown, before allocating a factory.
    DockPostEffect(Class<?> helper, Context context, SurfaceControl surface, int radius, Sink sink)
            throws ReflectiveOperationException {
        this(helper,context,surface,radius,null,sink);
    }

    DockPostEffect(Class<?> helper, Context context, SurfaceControl surface, int radius, Rect region, Sink sink)
            throws ReflectiveOperationException {
        Class<?> type=helper.getDeclaredField("mStaticWallpaperBlurFactory").getType();
        content=Content.resolve(type);
        Class<?> callback=helper.getDeclaredField("mStaticWallpaperBlurBitmapListener").getType();
        Class<?> params=helper.getDeclaredField("mBlurParam").getType();
        Method[] methods=callback.getDeclaredMethods();
        if (!callback.isInterface() || methods.length!=1 || callback.getInterfaces().length!=0)
            throw new NoSuchMethodException("PostEffect callback");
        Method complete=methods[0].getParameterCount()==3
                ? command(callback,"onBlurComplete",Bitmap.class,Rect.class,int.class)
                : command(callback,"onBlurComplete",Bitmap.class,int.class);
        var constructor=type.getConstructor(Context.class,SurfaceControl.class);
        Method add=command(type,"a",callback);
        remove=command(type,"c",callback);
        release=command(type,"b",boolean.class);
        Method configure=command(type,"d",params);
        Object options=params.getConstructor().newInstance();
        Field blur=params.getField("c");
        if (blur.getType()!=int.class || Modifier.isStatic(blur.getModifiers()) || Modifier.isFinal(blur.getModifiers()))
            throw new NoSuchFieldException("PostEffect radius");
        blur.setInt(options,radius);
        Object packed=params.getMethod("b",boolean.class).invoke(options,false);
        if (!(packed instanceof float[] data) || data.length!=30 || data[2]!=radius ||
                data[3]!=0 || data[4]!=0 || data[5]!=0 || data[6]!=0)
            throw new NoSuchFieldException("PostEffect parameters");

        // Only the newer listener supplies the coordinate system of a partial image.
        // Probe a fresh instance so a rejected layout leaves the original request untouched.
        Object partial=region!=null && !region.isEmpty() && complete.getParameterCount()==3
                ? localParams(params,blur,radius,region,data) : null;
        local=partial!=null;
        if (local) options=partial;

        listener=Proxy.newProxyInstance(callback.getClassLoader(),new Class<?>[]{callback},(proxy,method,args)->{
            if (method.getDeclaringClass()==Object.class) return switch(method.getName()) {
                case "equals" -> proxy==args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> "DockPostEffect";
            };
            if (complete.equals(method) && proxy==listener) {
                Rect crop=args.length==3 ? (Rect)args[1] : null;
                sink.frame((Bitmap)args[0],crop,(int)args[args.length-1]);
            }
            return null;
        });
        factory=constructor.newInstance(context,surface);
        boolean attached=false;
        try {
            configure.invoke(factory,options);
            add.invoke(factory,listener);
            attached=true;
        } finally {
            if (!attached) close();
        }
    }

    private static Object localParams(Class<?> type,Field blur,int radius,Rect region,float[] full) {
        try {
            Field field=type.getField("d");
            if (field.getType()!=Rect.class || Modifier.isStatic(field.getModifiers())) return null;
            Object options=type.getConstructor().newInstance();
            blur.setInt(options,radius);
            Rect area=(Rect)field.get(options);
            if (area==null || !area.isEmpty()) return null;
            area.set(region);
            Object packed=type.getMethod("b",boolean.class).invoke(options,false);
            if (!(packed instanceof float[] data) || data.length!=full.length ||
                    data[3]!=region.left || data[4]!=region.top || data[5]!=region.right ||
                    data[6]!=region.bottom) return null;
            for (int i=0;i<data.length;i++) if ((i<3 || i>6) && full[i]!=data[i]) return null;
            return options;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {return null;}
    }

    @Override public void close() {
        Object previous=listener;
        listener=null;
        if (previous==null) return;
        try { remove.invoke(factory,previous); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        try { release.invoke(factory,true); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }
}
