package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.View;

import dev.howard.colorosenhance.glass.BehindLayer;
import dev.howard.colorosenhance.glass.GlassMaterial;

/** Launcher-specific visibility, placement and foreground protection. */
final class DockCompositor {
    private final int[] location=new int[2],check=new int[2];
    private final BehindLayer session=new BehindLayer("Dock");
    private final DockDepthLayer depth;
    private final View seat;
    private SurfaceControl lastRoot;
    private String failure;
    private Placement last;
    private DockGeometry lastGeometry;
    private int lastCount;
    private DockIcons.Dividers lastDividers;
    private boolean lastProtect;
    private float lastCoverage, lastRowBlur;
    private GlassMaterial.Occlusion lastFront;
    private final RectF previous=new RectF(), swept=new RectF();
    private boolean trackingUnavailable;
    private GlassMaterial optics;
    private DockConfig config;
    private DockTone tone;
    private float density;

    DockCompositor(View seat,DockDepthLayer depth) {
        this.seat=seat;
        this.depth=depth;
    }

    boolean split() { return depth.owns(seat); }
    String depthStatus() { return depth.status(seat); }

    // During unlock the render node already owns placement before focus
    // returns. Keep the same background and lens when tracking ends.
    boolean prepareDepth(SurfaceControl root,boolean clear,boolean trackingUnlock) {
        return depth.prepare(seat,root,clear && (trackingUnlock || seat.hasWindowFocus()));
    }

    record Placement(float x,float y,int width,int height,float sx,float sy,float opacity) {}

    static Placement placement(DockGeometry g,float width,DockMotion.Frame frame,int x,int y,
                               float sx,float sy,float opacity) {
        float w=width*frame.scale(), h=g.height()*frame.scale();
        if (!(sx>0 && sy>0 && opacity>0 && w>=1 && h>=1) ||
                !Float.isFinite(w+h+sx+sy+opacity+frame.dy())) return null;
        return new Placement(x+sx*(g.x()+(g.width()-w)*.5f),y+sy*(g.centerY()+frame.dy()-.5f*h),
                Math.round(width),Math.round(g.height()),sx*frame.scale(),sy*frame.scale(),Math.min(1,opacity));
    }

    static GlassMaterial material(DockConfig c,float dp,DockTone tone) {
        var lens=new GlassMaterial.Lens(dp*c.opticalPath(),c.ratio(IOR),c.magnification(),
                c.ratio(BODY_SCATTER),c.ratio(EDGE_SCATTER),c.adaptive()?c.ratio(DETAIL_GUARD):0,
                c.ratio(LENS_FILL),dp*1.35f*c.ratio(DISPERSION),dp*c.blur()*20,c.ratio(BRIGHT),c.ratio(SATURATION),
                c.curved()?c.ratio(OUTER_BEND):0,c.bendOverflow());
        var light=new GlassMaterial.Light(c.glint,c.shadow,dp*c.dp(LINE),tone.highlight(c),tone.inner(c),
                c.ratio(FRESNEL),c.get(LIGHT_ANGLE),dp*c.dp(ENV_RADIUS),c.ratio(RESPONSE),
                tone.reflection(c),c.ratio(CAUSTIC),c.ratio(CREST),c.ratio(SIDE_SHADE),
                c.ratio(SOFT_REFLECTION),c.adaptive());
        return new GlassMaterial(dp*c.dp(BAND),c.ratio(CURVE_DEPTH),lens,light);
    }

    static byte[] uniforms(GlassMaterial material,DockConfig c,float dp,DockGeometry g,
                           int width,int height,float alpha,int count,float coverage,
                           GlassMaterial.Occlusion front,float rowBlur,DockIcons.Dividers dividers) {
        var shape=new GlassMaterial.Shape(width,height,g.radius(),c.get(SHAPE)==0?2.6f:2);
        // WorkSpaceScrimView spreads an icon up to 260 px at full blur.
        // Limit the extra clearance to one icon radius on each side.
        float spread=Math.min(g.icon()*.5f,260f*DockMotion.progressValue(rowBlur));
        var row=new GlassMaterial.ForegroundRow(g.first()-g.x()-(g.width()-width)*.5f,g.centerY()-g.y(),
                g.spacing(),g.icon()*.5f+dp,count,spread,dividers.first(),dividers.second());
        return material.behind(shape,alpha,row,front,coverage);
    }

    static GlassMaterial.Occlusion localFront(RectF rect,Placement p,float pad) {
        return localFront(rect,p,pad,pad);
    }

    private static GlassMaterial.Occlusion localFront(RectF rect,Placement p,float padX,float padY) {
        if (rect.isEmpty()) return GlassMaterial.Occlusion.NONE;
        float l=(rect.left-padX-p.x)/p.sx, r=(rect.right+padX-p.x)/p.sx;
        float t=(rect.top-padY-p.y)/p.sy, b=(rect.bottom+padY-p.y)/p.sy;
        if (r<=0 || b<=0 || l>=p.width || t>=p.height) return GlassMaterial.Occlusion.NONE;
        return new GlassMaterial.Occlusion(l,t,r,b);
    }

    static GlassMaterial.Occlusion protectSlot(GlassMaterial.Occlusion front,DockGeometry g,
                                                int width,int slot,int count) {
        if (slot<0 || slot>=count) return front;
        float center=g.first()+slot*g.spacing()-g.x()-(g.width()-width)*.5f;
        // The opening surface grows to nearly twice the icon width while
        // crossing the upper rim. Allow for taps outside the original cell.
        float lean=(width*.5f-center)*.64f;
        float reach=.86f*g.icon();
        float left=center-reach+Math.min(0,lean),right=center+reach+Math.max(0,lean);
        // The expanding application can reach the outer arc even with small
        // icons or a tightly spaced row. Ordered slots are physical left to right.
        if (slot==0 && center<width*.5f) left=Math.min(0,left);
        if (slot==count-1 && center>width*.5f) right=Math.max(width,right);
        float bottom=g.centerY()-g.y()+g.icon()*.5f;
        if (front==GlassMaterial.Occlusion.NONE)
            return new GlassMaterial.Occlusion(left,0,right,bottom);
        return new GlassMaterial.Occlusion(Math.min(front.left(),left),Math.min(front.top(),0),
                Math.max(front.right(),right),Math.max(front.bottom(),bottom));
    }

    // The rectangle already includes the previous position and the sampling
    // margin. Clear the edge as the icon moves away, including on reversals.
    static GlassMaterial.Occlusion protectReturn(GlassMaterial.Occlusion front,DockGeometry g,float pad) {
        if (front==GlassMaterial.Occlusion.NONE) return front;
        float cy=g.centerY()-g.y();
        float gap=Math.min(cy,g.height()-cy)-g.icon()*.5f-pad;
        return new GlassMaterial.Occlusion(front.left(),front.top(),front.right(),front.bottom(),
                Math.max(0,gap-pad));
    }

    boolean show(boolean clear,DockConfig c,DockTone nextTone,DockGeometry g,float width,DockMotion.Frame frame,
                 float sx,float sy,float dp,float opacity,int count,DockIcons.Dividers dividers,boolean protect,float coverage,
                 RectF foreground,int departing,boolean precise,float rowBlur,Canvas trackingCanvas) {
        boolean track=trackingCanvas!=null;
        if (failure!=null || Build.VERSION.SDK_INT<37 || track && trackingUnavailable) return false;
        try {
            if (!seat.isShown() || seat.getWindowVisibility()!=View.VISIBLE) return false;
            // Both the lens and its parent use current window coordinates, even after rotation.
            Display display=seat.getDisplay();
            if (display==null || display.getDisplayId()!=Display.DEFAULT_DISPLAY ||
                    !depth.device.profile(seat).supportsRotation(display.getRotation())) {
                release();
                return false;
            }
            if (track && session.trackingFailed()) throw new IllegalStateException("merge");
            if (!track) seat.getLocationInWindow(location);
            // The recording canvas already carries the host and motion transforms.
            Placement next=track ? placement(g,width,DockMotion.Frame.IDLE,0,0,1,1,opacity)
                    : placement(g,width,frame,location[0],location[1],sx,sy,opacity);
            if (next==null) return false;
            SurfaceControl root=DockPostEffect.surface(seat);
            if (root==null) { release(); return false; }
            if (!session.visible()) {
                Context context=seat.getContext();
                if (!DockWallpaperLayer.unlocked(context.getSystemService(PowerManager.class),
                        context.getSystemService(KeyguardManager.class))) return false;
                if (context.checkSelfPermission("android.permission.READ_FRAME_BUFFER")!=PackageManager.PERMISSION_GRANTED)
                    throw new SecurityException();
            }
            Object owner=track?DockBackdrop.viewRoot(seat):null;
            if (track && owner==null) return false;
            // With Launcher background at -2, the lens at -1 never sees the
            // icon row or flying views. Only the +1 fallback needs exclusions.
            if (prepareDepth(root,clear,track)) protect=false;
            var front=GlassMaterial.Occlusion.NONE;
            if (!protect) {
                dividers=DockIcons.Dividers.NONE;
                previous.setEmpty();
                rowBlur=0;
            } else if (!track) {
                swept.set(foreground);
                if (!swept.isEmpty()) swept.union(previous);
                previous.set(foreground);
                front=precise ? protectReturn(localFront(swept,next,dp*next.sx,dp*next.sy),g,dp)
                        : protectSlot(localFront(swept,next,2*dp),g,next.width,departing,count);
            }
            boolean sameMaterial=config==c && density==dp && tone==nextTone;
            if (session.visible() && root==lastRoot && track==session.tracking() && next.equals(last) && count==lastCount &&
                    protect==lastProtect && front.equals(lastFront) && coverage==lastCoverage && rowBlur==lastRowBlur &&
                    dividers.equals(lastDividers) && g.equals(lastGeometry) && sameMaterial) {
                if (track) session.drawPosition(trackingCanvas,next.x,next.y);
                return true;
            }
            if (!sameMaterial) {
                optics=material(c,dp,nextTone);
                config=c;
                tone=nextTone;
                density=dp;
            }
            // Behind replaces its whole crop before the launcher fades. Keep the
            // circular system clip outside the shader's flatter continuous rim.
            float clip=.56f*Math.min(g.radius(),.5f*Math.min(next.width,next.height));
            var bounds=new BehindLayer.Bounds(next.x,next.y,next.width,next.height,next.sx,next.sy,
                    Math.round(g.width()),clip);
            if (!track) stopTracking();
            session.show(root,bounds,protect?1:-1,uniforms(optics,c,dp,g,next.width,next.height,next.opacity,
                    protect?count:0,coverage,front,rowBlur,dividers),owner);
            if (track) session.drawPosition(trackingCanvas,next.x,next.y);
            lastRoot=root;
            last=next;
            lastGeometry=g;
            lastCount=count;
            lastDividers=dividers;
            lastProtect=protect;
            lastFront=front;
            lastCoverage=coverage;
            lastRowBlur=rowBlur;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            if (track) {
                trackingUnavailable=true;
                Log.w("ColorOSEnhanceDock","unlock sync unavailable "+ex.getClass().getSimpleName());
            } else failure=(session.registered()?"submit":"register")+"-"+ex.getClass().getSimpleName();
            release();
            return false;
        }
    }

    String status() { return session.visible()?"behind":failure==null?"off":failure; }
    boolean moved(View seat) {
        if (!session.visible() || session.tracking() || last==null) return false;
        seat.getLocationInWindow(check);
        return location[0]!=check[0] || location[1]!=check[1];
    }
    private void stopTracking() {
        String summary=session.stopTracking();
        if (summary!=null) Log.i("ColorOSEnhanceDock","unlock sync "+summary);
    }
    void hide() { previous.setEmpty(); stopTracking(); session.hide(); }
    void release() {
        depth.release(seat);
        stopTracking();
        session.close();
        lastRoot=null;
        previous.setEmpty();
        last=null;
        lastGeometry=null;
        config=null;
        optics=null;
    }
    void reset() { release(); failure=null; trackingUnavailable=false; }
}
