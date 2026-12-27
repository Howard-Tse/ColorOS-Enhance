package dev.howard.colorosenhance.glass;

import android.graphics.Canvas;
import android.graphics.RenderNode;
import android.view.SurfaceControl;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/** An empty display-list node, like the one in BackgroundBlurDrawable. Its bounds
 * include the actual RenderThread transforms, even if the UI thread is idle. */
final class GlassPosition {
    interface Target {
        void submit(long frame,boolean visible,float x,float y,float sx,float sy)
                throws ReflectiveOperationException;
    }

    static Target target(Object root,SurfaceControl layer) throws ReflectiveOperationException {
        Method merge=root.getClass().getMethod("mergeWithNextTransaction",
                SurfaceControl.Transaction.class,long.class);
        if (Modifier.isStatic(merge.getModifiers()) || merge.getReturnType()!=void.class)
            throw new NoSuchMethodException("mergeWithNextTransaction");
        merge.setAccessible(true);
        return (frame,visible,x,y,sx,sy)->{
            if (!layer.isValid()) throw new IllegalStateException("detached");
            try (var tx=new SurfaceControl.Transaction()) {
                if (visible) tx.setPosition(layer,x,y).setScale(layer,sx,sy);
                tx.setVisibility(layer,visible);
                merge.invoke(root,tx,frame);
            }
        };
    }

    private final int width,height;
    private final RenderNode node=new RenderNode("GlassPosition");
    private Target target;
    private long lastFrame=-1;
    private boolean precise;
    private volatile boolean failed;
    private int updates,losses;
    private float minY=Float.POSITIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;

    GlassPosition(int width,int height,Target target) throws ReflectiveOperationException {
        this.width=width;
        this.height=height;
        this.target=target;
        Class<?> listener=Class.forName("android.graphics.RenderNode$PositionUpdateListener");
        listener.getMethod("positionChanged",long.class,int.class,int.class,int.class,int.class);
        listener.getMethod("positionLost",long.class);
        Object callback=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(proxy,m,args)->{
            String name=m.getName();
            switch (name) {
                case "positionChanged", "positionChangedF" -> {
                    // ColorOS may also send a clip rect. Only the first rectangle
                    // describes the node. The clip belongs to the host, not the lens.
                    if (args.length>=5) changed((long)args[0],number(args[1]),number(args[2]),
                            number(args[3]),number(args[4]),name.equals("positionChangedF"));
                }
                case "positionLost" -> lost((long)args[0]);
                case "hashCode" -> { return System.identityHashCode(proxy); }
                case "equals" -> { return proxy==args[0]; }
                case "toString" -> { return "GlassPosition"; }
            }
            return null;
        });
        node.setPosition(0,0,width,height);
        RenderNode.class.getMethod("addPositionUpdateListener",listener).invoke(node,callback);
    }

    private static float number(Object obj) { return ((Number)obj).floatValue(); }

    boolean matches(int w,int h) { return width==w && height==h; }
    boolean failed() { return failed; }
    private boolean onScreen;
    private float left,top,right,bottom;
    synchronized boolean positioned() { return onScreen && !failed && target != null; }

    void draw(Canvas canvas,float x,float y) {
        int save=canvas.save();
        try {
            canvas.translate(x,y);
            canvas.drawRenderNode(node);
        } finally { canvas.restoreToCount(save); }
    }

    // Worker callbacks can outlive the display list. Disconnect the target
    // before hiding or reusing the layer, and never query View state here.
    synchronized void changed(long frame,float l,float t,float r,float b,boolean preciseBounds) {
        if (target==null || failed || frame<lastFrame || (frame==lastFrame && precise && !preciseBounds)) return;
        if (r<=l || b<=t || !Float.isFinite(l+t+r+b)) {
            lost(frame);
            return;
        }
        try {
            // Layout and RenderThread can both report the same rectangle.
            // Advance the frame fence even when there is no transaction.
            if (!onScreen || l!=left || t!=top || r!=right || b!=bottom) {
                target.submit(frame,true,l,t,(r-l)/width,(b-t)/height);
                left=l; top=t; right=r; bottom=b;
                if (lastFrame!=frame) updates++;
            }
            onScreen=true;
            lastFrame=frame;
            precise=preciseBounds;
            minY=Math.min(minY,t);
            maxY=Math.max(maxY,t);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed=true;
        }
    }

    synchronized void lost(long frame) {
        if (target==null || failed || frame<lastFrame) return;
        try {
            if (onScreen) target.submit(frame,false,0,0,1,1);
            onScreen=false;
            lastFrame=frame;
            precise=false;
            losses++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed=true;
        }
    }

    synchronized String disconnect() {
        target=null;
        return "frames="+updates+" travelPx="+(updates==0?0:Math.round(maxY-minY))+
                " lost="+losses+" failed="+failed;
    }
}
