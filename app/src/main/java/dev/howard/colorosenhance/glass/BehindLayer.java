package dev.howard.colorosenhance.glass;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.IBinder;
import android.view.SurfaceControl;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** One SAMPLE_BEHIND child owned by one window. The owner decides when it is safe
 * to show, supplies the current parent and closes the session on detach. */
public final class BehindLayer implements AutoCloseable {
    private static final int BEHIND=1;
    private final String name;
    private final String program;
    private SurfaceControl layer, parent;
    private Method unregister, post, roundCrop;
    private IBinder shader;
    private boolean visible;
    private int bufferWidth,bufferHeight;
    private GlassPosition anchor;

    public record Bounds(float x,float y,int width,int height,float sx,float sy,int reserveWidth,
                         float clipRadius) {}

    public BehindLayer(String name) { this(name,GlassShaders.BEHIND); }
    private BehindLayer(String name,String program) { this.name=name; this.program=program; }
    public static BehindLayer folders(String name) { return new BehindLayer(name,GlassShaders.FOLDERS); }
    public boolean visible() { return visible && parent.isValid() && layer.isValid(); }
    public boolean registered() { return shader!=null; }
    public boolean tracking() { return anchor!=null; }
    public boolean positioned() { return anchor!=null && anchor.positioned(); }
    public boolean trackingFailed() { return anchor!=null && anchor.failed(); }

    public String stopTracking() {
        if (anchor==null) return null;
        String result=anchor.disconnect();
        anchor=null;
        return result;
    }

    public void drawPosition(Canvas canvas,float x,float y) {
        if (anchor!=null) anchor.draw(canvas,x,y);
    }

    private void open(SurfaceControl root) throws ReflectiveOperationException {
        Class<SurfaceControl> sc=SurfaceControl.class;
        Method register=sc.getMethod("registerShader",String.class,String.class);
        unregister=sc.getMethod("unregisterShader",IBinder.class);
        Class<SurfaceControl.Transaction> tx=SurfaceControl.Transaction.class;
        post=tx.getMethod("setPostProcess",sc,IBinder.class,byte[].class,int.class);
        try {
            Method corner=tx.getMethod("setCornerRadius",sc,float.class);
            roundCrop=corner.getReturnType()==tx && !Modifier.isStatic(corner.getModifiers()) ? corner : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            roundCrop=null;
        }
        if (!Modifier.isStatic(register.getModifiers()) || register.getReturnType()!=IBinder.class ||
                !Modifier.isStatic(unregister.getModifiers()) || unregister.getReturnType()!=void.class ||
                Modifier.isStatic(post.getModifiers()) || post.getReturnType()!=tx ||
                tx.getField("SAMPLE_BEHIND").getInt(null)!=BEHIND) throw new NoSuchMethodException();
        shader=(IBinder)register.invoke(null,"ColorOSEnhance."+name,program);
        if (shader==null) throw new IllegalStateException("registration failed");
        layer=new SurfaceControl.Builder().setName("ColorOSEnhance-"+name).setParent(root)
                .setFormat(PixelFormat.RGBA_8888).setOpaque(false).setHidden(true).build();
        parent=root;
    }

    // RenderEngine treats a bufferless, alpha-one layer as an opaque fill unless
    // skipContentDraw is set. Keep a transparent buffer so Behind samples the scene
    // and the subsequent content pass leaves its output intact. Resize by crop.
    static Bitmap transparent(int w,int h) {
        Bitmap empty=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            Bitmap gpu=empty.copy(Bitmap.Config.HARDWARE,false);
            if (gpu==null) throw new IllegalStateException("no transparent buffer");
            return gpu;
        } finally { empty.recycle(); }
    }

    private void ensureBuffer(SurfaceControl.Transaction tx,Bounds p) {
        if (p.width<=bufferWidth && p.height<=bufferHeight) return;
        int w=Math.max(p.width,p.reserveWidth);
        Bitmap gpu=transparent(w,p.height);
        try (HardwareBuffer buffer=gpu.getHardwareBuffer()) {
            if (buffer==null) throw new IllegalStateException("missing buffer");
            tx.setBuffer(layer,buffer);
            bufferWidth=w;
            bufferHeight=p.height;
        } finally { gpu.recycle(); }
    }

    public void show(SurfaceControl root,Bounds p,int z,byte[] uniforms) throws ReflectiveOperationException {
        show(root,p,z,uniforms,null);
    }

    /** With a frame owner the UI thread prepares the buffer and optics only.
     * Visibility and placement are committed with the frame containing the marker. */
    public void show(SurfaceControl root,Bounds p,int z,byte[] uniforms,Object frameOwner)
            throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT<37) throw new NoSuchMethodException("SAMPLE_BEHIND");
        if (parent!=root || layer==null || !layer.isValid()) close();
        if (layer==null) open(root);
        if (anchor!=null && (frameOwner==null || !anchor.matches(p.width,p.height))) stopTracking();
        boolean starting=frameOwner!=null && anchor==null;
        if (starting) anchor=new GlassPosition(p.width,p.height,GlassPosition.target(frameOwner,layer));
        try (var tx=new SurfaceControl.Transaction()) {
            ensureBuffer(tx,p);
            tx.setLayer(layer,z).setCrop(layer,new Rect(0,0,p.width,p.height));
            if (roundCrop!=null) {
                try { roundCrop.invoke(tx,layer,p.clipRadius); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    roundCrop=null;
                }
            }
            if (anchor==null) tx.setPosition(layer,p.x,p.y).setScale(layer,p.sx,p.sy).setVisibility(layer,true);
            else if (starting) tx.setVisibility(layer,false);
            post.invoke(tx,layer,shader,uniforms,BEHIND);
            tx.apply();
        }
        visible=true;
    }

    /** Append geometry only. The caller owns and submits the animation transaction. */
    public void moveWith(SurfaceControl.Transaction tx,Bounds p) {
        if (!visible() || anchor!=null) return;
        tx.setPosition(layer,p.x,p.y).setScale(layer,p.sx,p.sy);
    }

    public void hide() {
        stopTracking();
        if (!visible) return;
        visible=false;
        try (var tx=new SurfaceControl.Transaction()) {
            if (layer.isValid()) tx.setVisibility(layer,false).apply();
        } catch (RuntimeException | LinkageError error) { close(); }
    }

    @Override public void close() {
        stopTracking();
        visible=false;
        bufferWidth=bufferHeight=0;
        if (layer!=null) {
            try (var tx=new SurfaceControl.Transaction()) {
                if (layer.isValid()) tx.reparent(layer,null).apply();
            } catch (RuntimeException | LinkageError ignored) {}
            layer.release();
            parent=layer=null;
        }
        if (shader!=null) {
            try { unregister.invoke(null,shader); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            shader=null;
        }
    }

}
