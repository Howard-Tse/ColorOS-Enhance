package dev.howard.colorosenhance.controlcenter;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.WeakHashMap;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;

/** Resolve the owner on the UI thread. The recording thread only uses the identified native layer. */
final class CloudCardTintRenderer {
    private static final DiagnosticPoint TINT=DiagnosticPoint.NOTIFICATION_CLOUD_TINT;
    private final ControlCenterModule module;
    private final ClassLoader loader;
    private final WeakHashMap<Drawable,Binding> targets=new WeakHashMap<>();
    private XposedInterface.HookHandle lookup;
    private Api api;
    private volatile CloudCardTint config;
    private volatile boolean observed;
    private Context context;
    private KeyguardManager keyguard;
    private long lastCheck=-1;
    private boolean locked=true;
    private final BroadcastReceiver off=new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            lastCheck=-1;
            reset();
        }
    };

    CloudCardTintRenderer(ControlCenterModule module,ClassLoader loader) {
        this.module=module;
        this.loader=loader;
    }

    void configure(CloudCardTint next) {
        if(next.equals(config))return;
        config=next;
        observed=false;
        reset();
        if(!next.active()){
            stop();
            report(State.NATIVE);
            return;
        }
        if(Build.VERSION.SDK_INT!=37 || !"PLG110".equals(Build.MODEL) || android.os.Process.myUid()/100000!=0){
            report(State.UNSUPPORTED);
            return;
        }
        try {
            if(api==null)api=new Api(loader);
            report(State.READY);
            if(lookup==null){
                module.deoptimize(api.content);
                module.ensureBlurDraw(api.draw,false);
                lookup=module.hook(api.lookup).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain->{
                            Object result=chain.proceed();
                            if(Looper.myLooper()==Looper.getMainLooper() && config.active()){
                                try{bind(chain.getThisObject(),result);}
                                catch(ReflectiveOperationException|RuntimeException|LinkageError e){partial();}
                            }
                            return result;
                        });
            }
            report(State.INSTALLED);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            stop();
            report(State.UNSUPPORTED);
        }
    }

    private void stop(){
        if(lookup!=null)try{lookup.unhook();lookup=null;}
        catch(RuntimeException|LinkageError ignored){ /* Inert while disabled. */ }
        if(context!=null)try{context.unregisterReceiver(off);context=null;}
        catch(RuntimeException ignored){ }
        try{module.endTintDraw();}catch(RuntimeException|LinkageError ignored){ }
    }

    // The background is a cached RenderNode. A settings change must also replace its display list.
    private void reset(){
        HashMap<Drawable,Binding> copy;
        synchronized(targets){
            if(targets.isEmpty())return;
            copy=new HashMap<>(targets);
            targets.clear();
        }
        for(var e:copy.entrySet()){
            try{
                api.dirty.invoke(e.getKey(),true);
                e.getKey().invalidateSelf();
                View host=e.getValue().view.get();
                if(host!=null)host.invalidate();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){partial();}
        }
    }

    private boolean unlocked(View host) {
        if(context==null) {
            Context app=host.getContext().getApplicationContext();
            if(app==null)return false;
            keyguard=app.getSystemService(KeyguardManager.class);
            if(keyguard==null)return false;
            app.registerReceiver(off,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
            context=app;
            lastCheck=-1;
        }
        // Views in the same traversal share a drawing timestamp and one keyguard check.
        long now=host.getDrawingTime();
        if(now==0 || now!=lastCheck){
            locked=keyguard.isKeyguardLocked();
            lastCheck=now;
        }
        return !locked;
    }

    private static View ancestor(View v,String name){
        for(var p=v.getParent();p instanceof View parent;p=parent.getParent())
            if(parent.getClass().getSimpleName().equals(name))return parent;
        return null;
    }


    private boolean cloudBackground(View v) throws ReflectiveOperationException {
        if(!v.getClass().getSimpleName().equals("NotificationBackgroundView")
                || !(v.getParent() instanceof View row) || !api.cloudBackground.getDeclaringClass().isInstance(row))return false;
        View stack=ancestor(row,"NotificationStackScrollLayout");
        return stack!=null && api.status.getInt(stack)==0 && api.cloudBackground.invoke(row)==v;
    }

    private void bind(Object proxy,Object result)throws ReflectiveOperationException {
        if(!api.platform.isInstance(result) || !(api.view.invoke(proxy) instanceof View v))return;
        if(!(api.inner.invoke(result) instanceof Drawable d))return;
        Binding previous;
        synchronized(targets){previous=targets.get(d);}
        Binding next=null;
        try{
            if(!cloudBackground(v) || !v.isAttachedToWindow() || !v.isShown() || !unlocked(v))return;
            next=previous!=null && previous.view.get()==v && previous.settings==config
                    ? previous : new Binding(config,new WeakReference<>(v));
        }finally{
            if(next!=previous){
                synchronized(targets){
                    if(next==null)targets.remove(d);
                    else targets.put(d,next);
                }
                api.dirty.invoke(d,true);
            }
        }
    }

    record Binding(CloudCardTint settings,WeakReference<View> view) {}

    Binding target(XposedInterface.Chain chain){
        var settings=config;
        if(settings==null || !settings.active())return null;
        synchronized(targets){return targets.get(chain.getThisObject());}
    }

    private void report(State state){DiagnosticReporter.report(TINT,state);}
    private void partial(){report(State.PARTIAL);}

    private static final class Api {
        final Class<?> platform;
        final Method lookup,view,draw,content,inner,shader,paint,dirty,cloudBackground;
        final Field status;
        final Palette palette;

        Api(ClassLoader l)throws ReflectiveOperationException {
            Class<?> proxy=l.loadClass("com.oplusos.systemui.common.blurability.ViewBlurProxy");
            lookup=proxy.getDeclaredMethod("getBlurDrawable",Drawable.class);
            view=proxy.getMethod("getView");
            platform=proxy.getMethod("getCachePlatformStaticBlurDrawable").getReturnType();
            inner=platform.getMethod("getBlurDrawable");
            Class<?> base=l.loadClass("com.oplus.posteffect.drawable.BaseDrawable");
            content=l.loadClass("com.oplus.posteffect.drawable.BlendDrawable").getDeclaredMethod("onDrawContent",Canvas.class);
            draw=base.getDeclaredMethod("drawBlurShader",Canvas.class);
            shader=base.getMethod("getDrawableShader");
            Class<?> type=shader.getReturnType();
            paint=base.getMethod("getDrawableShaderPaint");
            dirty=base.getMethod("setContentDirty",boolean.class);
            status=l.loadClass("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout")
                    .getField("mStatusBarState");
            if(lookup.getReturnType()!=Drawable.class || !View.class.isAssignableFrom(view.getReturnType())
                    || draw.getReturnType()!=void.class || !base.isAssignableFrom(inner.getReturnType())
                    || status.getType()!=int.class || paint.getReturnType()!=Paint.class)throw new NoSuchMethodException();
            cloudBackground=l.loadClass("com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow")
                    .getMethod("getMBackgroundNormal");
            palette=new Palette(l,type);
        }
    }

    // Both versions of the ColorOS card handler feed the same four-stop shader uniform.
    // Use the current frame's colors so fades and recycled rows never share a modified palette.
    private static final class Palette {
        static final class Stops {
            final float[] original=new float[20],adjusted=new float[20];
        }
        final ThreadLocal<Stops> buffers=ThreadLocal.withInitial(Stops::new);
        final Class<?> meta;
        final Method params,gradient,count,orientation;
        final Method[] colors=new Method[4];

        Palette(ClassLoader l,Class<?> type)throws ReflectiveOperationException {
            meta=l.loadClass("com.oplus.posteffect.drawable.MetaBallBlurDrawable");
            params=type.getMethod("getMetaBallParams");
            gradient=params.getReturnType().getMethod("getGradientColor");
            Class<?> stops=gradient.getReturnType();
            count=stops.getMethod("getNumColor");
            orientation=stops.getMethod("getType");
            for(int i=0;i<4;i++)colors[i]=stops.getMethod("getColor"+(i+1));
        }

        boolean read(Object state,Stops o,int percent)throws ReflectiveOperationException {
            Object data=gradient.invoke(params.invoke(state));
            if(data==null)return false;
            int n=(int)count.invoke(data);
            if(n<1 || n>4)return false;
            o.original[0]=(int)orientation.invoke(data);
            o.original[1]=n;
            for(int i=0;i<4;i++)CloudCardTint.stop(o.original,i,(int)colors[i].invoke(data));
            return CloudCardTint.attenuate(o.original,o.adjusted,percent);
        }
    }

    Object draw(XposedInterface.Chain chain,Binding binding)throws Throwable {
        if(binding.settings!=config || binding.view.get()==null || !((Canvas)chain.getArg(0)).isHardwareAccelerated())
            return chain.proceed();
        Drawable drawable=(Drawable)chain.getThisObject();
        RuntimeShader shader=null;
        Palette.Stops stops=null;
        try {
            if(api.palette.meta.isInstance(drawable) && api.paint.invoke(drawable) instanceof Paint brush
                    && brush.getShader() instanceof RuntimeShader filter) {
                var current=api.palette.buffers.get();
                if(api.palette.read(api.shader.invoke(drawable),current,binding.settings.tint())){
                    filter.setFloatUniform("u_colorArray",current.adjusted);
                    shader=filter;
                    stops=current;
                }
            }
        } catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){partial();}

        // Keep the native draw and restore the palette even when drawing fails.
        Object result;
        try {
            result=chain.proceed();
        } finally {
            if(shader!=null)try{shader.setFloatUniform("u_colorArray",stops.original);}
            catch(RuntimeException|LinkageError ignored){partial();}
        }
        if(shader!=null && binding.settings==config && !observed){
            observed=true;
            TINT.observed("draw CLOUD gradient");
        }
        return result;
    }
}
