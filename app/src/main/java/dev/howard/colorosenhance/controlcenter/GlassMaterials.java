package dev.howard.colorosenhance.controlcenter;

import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import static dev.howard.colorosenhance.controlcenter.GlassOptics.Shape;

/** ColorOS 17 blur adapter. Never retain a replacement in the shared native paint. */
final class GlassMaterials {
    final Method draw,content;
    private final Class<?> mix;
    private final Method shader,paint,matrix,dirty,proxy,platform,blur;
    private final Field input,auto;
    private Field common;
    private Method cornerParams,cornerType;
    private final ThreadLocal<GlassOptics[]> shaders=ThreadLocal.withInitial(
            ()->new GlassOptics[Shape.values().length+1]);

    GlassMaterials(ClassLoader l) throws ReflectiveOperationException {
        Class<?> base=l.loadClass("com.oplus.posteffect.drawable.BaseDrawable");
        Class<?> blend=l.loadClass("com.oplus.posteffect.drawable.BlendDrawable");
        mix=l.loadClass("com.oplus.systemui.qs.base.res.drawable.MixColorTileDrawable");

        auto=mix.getDeclaredField("autoBlurDrawable");auto.setAccessible(true);
        proxy=auto.getType().getMethod("getViewBlurProxy");
        platform=proxy.getReturnType().getMethod("getCachePlatformStaticBlurDrawable");
        blur=platform.getReturnType().getMethod("getBlurDrawable");
        shader=base.getMethod("getDrawableShader");
        try{
            cornerParams=shader.getReturnType().getMethod("getCornerParams");
            cornerType=cornerParams.getReturnType().getMethod("getType");
            Field f=cornerParams.getDeclaringClass().getDeclaredField("commonArray");
            f.setAccessible(true);
            if (f.getType()==float[].class) common=f;
        }catch(ReflectiveOperationException unavailable){common=null;}
        input=shader.getReturnType().getDeclaredField("inputBitmapShader");input.setAccessible(true);
        paint=base.getMethod("getDrawableShaderPaint");
        matrix=base.getMethod("getBitmapMatrix");
        dirty=base.getMethod("setContentDirty",boolean.class);
        draw=base.getDeclaredMethod("drawBlurShader",Canvas.class);
        if (!Drawable.class.isAssignableFrom(base) || !Drawable.class.isAssignableFrom(auto.getType())
                || input.getType()!=BitmapShader.class || paint.getReturnType()!=Paint.class || matrix.getReturnType()!=Matrix.class
                || draw.getReturnType()!=void.class || !base.isAssignableFrom(blur.getReturnType()))throw new NoSuchMethodException();
        content=blend.getDeclaredMethod("onDrawContent",Canvas.class);
    }

    Drawable inner(Drawable d,int depth){
        if(d==null || depth>6)return null;
        if(mix.isInstance(d) || auto.getType().isInstance(d))return d;
        if(d instanceof DrawableWrapper w)return inner(w.getDrawable(),depth+1);
        if(d instanceof LayerDrawable l && l.getNumberOfLayers()>0)return inner(l.getDrawable(0),depth+1);
        if(d.getCurrent()!=d)return inner(d.getCurrent(),depth+1);
        return null;
    }
    Drawable source(Drawable layer)throws ReflectiveOperationException{
        if(layer==null)return null;
        Object target=mix.isInstance(layer)?auto.get(layer):layer;
        if (target==null || !auto.getType().isInstance(target)) return null;
        Object owner=proxy.invoke(target);
        if (owner==null) return null;
        Object p=platform.invoke(owner);
        return p==null?null:(Drawable)blur.invoke(p);
    }

    void flush(Drawable d) {
        if (d==null) return;
        try { dirty.invoke(d,true);d.invalidateSelf(); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) { ControlCenterGlass.partial(); }
    }

    private boolean follow(GlassOptics o,Object state,Rect bounds) throws ReflectiveOperationException {
        if (common==null) return false;
        Object cp=cornerParams.invoke(state);
        if (cp==null || !"G2".equals(String.valueOf(cornerType.invoke(cp)))) return false;
        float[] params=(float[])common.get(state);
        if (!GlassSurface.validCurve(params,bounds.width(),bounds.height())) return false;
        o.corner(params[6],params[7]);
        return true;
    }

    private GlassOptics optics(Shape shape,boolean special) {
        var cache=shaders.get();
        int index=special?cache.length-1:shape.ordinal();
        if(cache[index]==null)cache[index]=new GlassOptics(shape,special);
        return cache[index];
    }

    Object draw(XposedInterface.Chain chain,Drawable obj,GlassSurface surface,
                GlassSurface.Grid grid,GlassOptics.Circle output,PanelState table) throws Throwable {
        Rect b=obj.getBounds();
        if (b.height()<64 || b.width()<64 || !((Canvas)chain.getArg(0)).isHardwareAccelerated())
            return chain.proceed();
        RuntimeShader nativeShader=null;
        BitmapShader original=null;
        Paint brush=null;
        boolean installed=false,lit=false;
        PanelState.Entry entry=table.lookup(obj,surface);
        PanelState.Frame frame=entry==null?null:entry.frame;
        if(surface!=GlassSurface.ROUND || b.width()!=b.height() || b.width()!=grid.small())frame=null;
        PanelState.Disks disks=entry==null?PanelState.Disks.EMPTY:entry.disks;
        GlassOptics bound=null;
        try {
            brush=(Paint)paint.invoke(obj);
            if (brush!=null && brush.getShader() instanceof RuntimeShader filter) {
                nativeShader=filter;
                Object state=shader.invoke(obj);
                original=(BitmapShader)input.get(state);
                Shape kind=surface.shape(grid,b.height(),output.r()>0);
                GlassOptics o=optics(kind,frame!=null);
                float[] values=o.values;
                ((Matrix)matrix.invoke(obj)).getValues(values);
                if (original!=null && GlassSurface.validMatrix(values)
                        && (kind!=Shape.MORPH || follow(o,state,b))) {
                    o.size(b,grid.small()*.5f,output);
                    if (frame!=null) {
                        o.small(frame,b.width(),values);
                        bound=o;
                        o.rim.setInputShader("source",original);
                    } else {
                        bound=o;
                        if (kind==Shape.CARD) o.members(disks);
                        if (kind==Shape.MORPH) {
                            PanelState.Disks children=PanelState.Disks.forHost(surface,disks,output,b.width(),b.height(),grid);
                            float amount=GlassOptics.childWeight(grid.side(),b.height());
                            o.transition(children,amount);
                        }
                        o.lens.setInputShader("source",original);
                        o.lens.setFloatUniform("toLocal",values[0],values[4],values[2],values[5]);
                        nativeShader.setInputShader("uniBDFBitmap",o.lens);
                        installed=true;
                        o.rim.setInputShader("nativeBase",nativeShader);
                    }
                    brush.setShader(o.rim);
                    lit=true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ControlCenterGlass.partial();
        }

        // Keep proceed outside the adapter catch. The native draw must run exactly once.
        try {
            Object result=chain.proceed();
            if (lit) ControlCenterGlass.POINT.observed();
            return result;
        } finally {
            if (lit) try { brush.setShader(nativeShader); }
            catch (RuntimeException | LinkageError e) { ControlCenterGlass.partial(); }
            if (bound!=null) try { bound.detachSource(); }
            catch (RuntimeException | LinkageError e) {
                shaders.remove();
                ControlCenterGlass.partial();
            }
            if (installed) try { nativeShader.setInputShader("uniBDFBitmap",original); }
            catch (RuntimeException | LinkageError e) { ControlCenterGlass.partial(); }
        }
    }
}
