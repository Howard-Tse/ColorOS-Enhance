package dev.howard.colorosenhance.controlcenter;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

/** The side cover, idle plate and cast shadow share the card's inset contour. */
final class MediaCoverFrame extends ViewOutlineProvider {
    private final Path edge = new Path();
    private int side, height;
    private boolean smooth, savedClip;
    private View owner;
    private ViewOutlineProvider saved;
    private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shadow shadow = new Shadow();
    final Drawable plate = new Drawable() {
        @Override public void draw(Canvas canvas) {
            int save=canvas.save();
            canvas.translate(getBounds().left,getBounds().top);
            canvas.drawPath(edge,wash);
            canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    };

    void size(int side, int height, boolean smooth) {
        if (this.side==side && this.height==height && this.smooth==smooth) return;
        this.side=side;
        this.height=height;
        this.smooth=smooth;
        contour(edge,side,height,smooth);
        wash.setShader(new LinearGradient(0,0,side*.45f,side,
                new int[]{0x52868c99,0x4f585c69,0x56393b47},
                new float[]{0,.53f,1},Shader.TileMode.CLAMP));
        shadow.shape();
        plate.invalidateSelf();
        if (owner!=null) owner.invalidateOutline();
    }

    static void contour(Path path, int side, int height, boolean smooth) {
        path.rewind();
        float inset=(height-side)*.5f;
        // The native G2 material uses the cubic profile in GlassOptics.CARD.
        // Subtracting the inset from its radius alone pinches the diagonal.
        float radius=height*.2828427f;
        if (!smooth || inset>=radius*.55f) {
            float r=Math.max(side*.08f,MediaBackdrop.CORNER*height-inset);
            path.addRoundRect(0,0,side,side,r,r,Path.Direction.CW);
            return;
        }
        // For x³+y³=1 the outward normal is proportional to (x²,y²).
        // Offset each boundary point along that normal, then mirror to all four corners.
        float start=radius-inset;
        path.moveTo(side-start,0);
        for (int corner=0;corner<4;corner++) {
            for (int i=0;i<=24;i++) {
                double angle=i*(Math.PI/48);
                double x=Math.sin(angle), y=Math.cos(angle);
                double scale=Math.cbrt(x*x*x+y*y*y);
                double normal=inset/Math.hypot(x*x,y*y);
                float a=(float)(start-radius*x/scale+normal*x*x);
                float b=(float)(start-radius*y/scale+normal*y*y);
                switch (corner) {
                    case 0 -> path.lineTo(side-a,b);
                    case 1 -> path.lineTo(side-b,side-a);
                    case 2 -> path.lineTo(a,side-b);
                    case 3 -> path.lineTo(b,a);
                }
            }
        }
        path.close();
    }

    void bind(View cover) {
        if (owner!=cover) clear();
        if (cover==null) return;
        owner=cover;
        if (cover.getOutlineProvider()!=this) {
            saved=cover.getOutlineProvider();
            savedClip=cover.getClipToOutline();
            cover.setOutlineProvider(this);
        }
        if (!cover.getClipToOutline()) cover.setClipToOutline(true);
    }

    void light(View anchor,boolean idle) {
        // A theme-supplied placeholder keeps its own lighting.
        shadow.follow(idle ? (plate.getCallback()!=null ? anchor : null) : owner,idle);
    }

    void hideShadow() { shadow.follow(null,false); }

    void clear() {
        hideShadow();
        if (owner==null) return;
        if (owner.getOutlineProvider()==this) {
            owner.setOutlineProvider(saved);
            owner.setClipToOutline(savedClip);
        }
        saved=null;
        owner=null;
    }

    @Override public void getOutline(View view, Outline outline) {
        if (view.getWidth()==side && view.getHeight()==side) outline.setPath(edge);
        else if (saved!=null) saved.getOutline(view,outline);
        else outline.setEmpty();
    }

    /** The image clips to its outline. Draw just the outside in the content
     * overlay so the shadow cannot tint the pixels or change native z-order. */
    private final class Shadow extends Drawable {
        private static final int SIZE=144, PAD=15;
        private final Paint ink=new Paint(Paint.FILTER_BITMAP_FLAG);
        private Bitmap mask;
        private ViewGroup host;
        private View source;
        private int padding;

        void shape() {
            // Cache a small alpha mask per geometry. No album sampling, image
            // copies or blur passes during playback and crossfades.
            mask=Bitmap.createBitmap(SIZE+2*PAD,SIZE+2*PAD,Bitmap.Config.ALPHA_8);
            padding=Math.round(side*(float)PAD/SIZE);
            Canvas c=new Canvas(mask);
            c.translate(PAD,PAD);
            float scale=SIZE/(float)side;
            c.scale(scale,scale);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            // Wide diffuse shadow and a tighter contact shadow below the cover.
            c.translate(0,side*.023f);
            p.setAlpha(62);
            p.setMaskFilter(new BlurMaskFilter(side*.047f,BlurMaskFilter.Blur.NORMAL));
            c.drawPath(edge,p);
            c.translate(0,-side*.017f);
            p.setAlpha(36);
            p.setMaskFilter(new BlurMaskFilter(side*.012f,BlurMaskFilter.Blur.NORMAL));
            c.drawPath(edge,p);
            invalidateSelf();
        }

        void follow(View anchor,boolean idle) {
            ViewGroup next=anchor!=null && anchor.getParent() instanceof ViewGroup parent ? parent : null;
            source=anchor;
            if (host!=next) {
                if (host!=null) host.getOverlay().remove(this);
                host=next;
                if (host!=null) host.getOverlay().add(this);
            }
            if (host==null) return;
            setAlpha(idle ? 175 : 255);
            setBounds(anchor.getLeft()-padding,anchor.getTop()-padding,
                    anchor.getRight()+padding,anchor.getBottom()+padding);
        }

        @Override public void draw(Canvas canvas) {
            if (source==null || source.getWidth()!=side || source.getHeight()!=side) return;
            int saved=canvas.save();
            int x=source.getLeft(),y=source.getTop();
            canvas.translate(x,y);
            canvas.concat(source.getMatrix());
            // Cut out the full-resolution contour after scaling the soft mask.
            // Filtering a low-resolution cutout would leave a hairline on the art.
            canvas.clipOutPath(edge);
            canvas.translate(-x,-y);
            canvas.drawBitmap(mask,null,getBounds(),ink);
            canvas.restoreToCount(saved);
        }
        @Override public void setAlpha(int alpha) {
            if (ink.getAlpha()!=alpha) { ink.setAlpha(alpha); invalidateSelf(); }
        }
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
