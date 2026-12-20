package dev.howard.colorosenhance.dock;

import dev.howard.colorosenhance.glass.GlassShaders;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import static dev.howard.colorosenhance.dock.DockOption.*;

/** Renderer shared with settings. The launcher owns the bitmap and can recycle it at any time. */
final class DockGlass {
    enum Source { WALLPAPER, LIVE, WINDOW, NATIVE, LIGHT, TRANSITION, COMPOSITOR }
    private final DockBackdrop backdrop;
    private final RectF box=new RectF();
    private final RectF textureBounds=new RectF();
    private final Paint filtered=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient gleam;
    private DockConfig config;
    private float lastRadius=-1;
    private RuntimeShader shader, rim, ambient;
    private boolean ambientFailed,lit;
    private Bitmap paper;
    private boolean incompatible, rimFailed;
    private boolean pausedRegion;
    private float unit;
    private int tint;
    private DockTone tone;

    DockTone tone() { return tone; }

    DockGlass() { this(null); }
    DockGlass(DockBackdrop backdrop) { this.backdrop=backdrop; }
    boolean canStream(boolean independent) { return !incompatible && (independent || backdrop!=null && backdrop.available()); }
    void newFrame() { paper=null; }
    void dropTexture() { paper=null; shader=null; ambient=null; lit=false; }
    void hide() { if (backdrop!=null) backdrop.hide(); }
    void pauseRegion(boolean pause) {
        pausedRegion=pause;
        if (pause) hide();
    }
    void release() {
        pausedRegion=false;
        if (backdrop!=null) backdrop.close();
        dropTexture();
        rim=null;
        incompatible=false; rimFailed=false; ambientFailed=false;
    }
    String details(Source source) {
        return "mode="+config.get(RENDER)+" tone="+tone+" source="+source.name()+" window="+
                (backdrop==null?"none":pausedRegion?"paused":backdrop.status())+" textureFailed="+incompatible+" rimFailed="+rimFailed+
                (config.get(RENDER)==0 ? " lens="+config.get(LENS)+" fill="+config.get(config.curved()?LENS_FILL:LIVE_CENTER)+
                        " magnify="+(config.curved()?config.get(MAGNIFY):0)+
                        " adaptive="+config.adaptive()+" lit="+lit+" lightFailed="+ambientFailed : "");
    }
    boolean degraded(Source source) {
        if (config.get(RENDER)==2) return false;
        if (config.get(RENDER)==0 && (rimFailed || incompatible || config.adaptive() && ambientFailed)) return true;
        return config.on(BLUR) && (source==Source.LIGHT || source==Source.NATIVE);
    }

    void configure(DockConfig c, float density, boolean night, int wallpaperColor) {
        if (config!=null && c.adaptive()!=config.adaptive()) { ambient=null; paper=null; }
        config=c;
        unit=density;
        tone=DockTone.resolve(c,night,wallpaperColor);
        tint=tone.tint(c);
        if (wallpaperColor!=0) {
            float t=c.ratio(WALL_TINT);
            tint=Color.rgb((int)(Color.red(tint)*(1-t)+Color.red(wallpaperColor)*t),
                    (int)(Color.green(tint)*(1-t)+Color.green(wallpaperColor)*t),
                    (int)(Color.blue(tint)*(1-t)+Color.blue(wallpaperColor)*t));
        }
        if (backdrop!=null && c.get(RENDER)!=2 && (c.on(BLUR) || c.get(RENDER)==0 && c.on(LIVE)))
            backdrop.start();
        lastRadius=-1;
    }

    private void shape(DockGeometry g,float width) {
        float radius=Math.min(g.radius(),width/2);
        float x=g.x()+(g.width()-width)/2;
        if (radius==lastRadius && x==box.left && g.y()==box.top &&
                x+width==box.right && g.y()+g.height()==box.bottom) return;
        lastRadius=radius;
        box.set(x,g.y(),x+width,g.y()+g.height());
        path.rewind();
        if (config.get(SHAPE)==0 && radius>0) {
            float k=radius*.71f, l=box.left,t=box.top,r=box.right,b=box.bottom;
            path.moveTo(l+radius,t);
            path.lineTo(r-radius,t);
            path.cubicTo(r-radius+k,t,r,t+radius-k,r,t+radius);
            path.lineTo(r,b-radius);
            path.cubicTo(r,b-radius+k,r-radius+k,b,r-radius,b);
            path.lineTo(l+radius,b);
            path.cubicTo(l+radius-k,b,l,b-radius+k,l,b-radius);
            path.lineTo(l,t+radius);
            path.cubicTo(l,t+radius-k,l+radius-k,t,l+radius,t);
            path.close();
        } else path.addRoundRect(box,radius,radius,Path.Direction.CW);
        int hi=config.glint,lo=hi&0xffffff;
        gleam=new LinearGradient(box.left,box.top,box.right,box.bottom,
                new int[]{hi,lo|0x55000000,lo|0x28000000,hi,lo|0x44000000,hi},
                new float[]{0,.23f,.44f,.73f,.87f,1},Shader.TileMode.CLAMP);
    }

    private void layer(Canvas canvas, int color, float alpha, float stroke) {
        if (alpha<=0) return;
        paint.setStyle(stroke>0 ? Paint.Style.STROKE : Paint.Style.FILL);
        paint.setStrokeWidth(stroke);
        paint.setColor(color);
        paint.setAlpha(Math.clamp(Math.round(255*alpha),0,255));
        canvas.drawPath(path,paint);
    }

    Source draw(Canvas canvas,DockGeometry g,float width,float opacity,DockMotion.Frame frame,
                Drawable original,Bitmap wallpaper,int x,int y,int screenWidth,int screenHeight) {
        return draw(canvas,g,width,opacity,frame,original,wallpaper,x,y,screenWidth,screenHeight,-1);
    }

    Source draw(Canvas canvas,DockGeometry g,float width,float opacity,DockMotion.Frame frame,
                Drawable original,Bitmap wallpaper,float x,float y,float screenWidth,float screenHeight,float liveMix) {
        return draw(canvas,g,width,opacity,frame,original,wallpaper,x,y,screenWidth,screenHeight,liveMix,false);
    }

    Source draw(Canvas canvas,DockGeometry g,float width,float opacity,DockMotion.Frame frame,
                Drawable original,Bitmap wallpaper,float x,float y,float screenWidth,float screenHeight,float liveMix,
                boolean composed) {
        DockConfig c=config;
        shape(g,width);
        float alpha=opacity*frame.alpha()*(original==null?1:original.getAlpha()/255f);
        if (wallpaper==null || (paper!=null && paper.isRecycled())) dropTexture();
        lit=composed && c.adaptive();
        boolean liquid=c.get(RENDER)==0;
        boolean light=c.get(RENDER)==2;
        if (alpha<=0) { hide(); return pausedRegion ? Source.TRANSITION : Source.LIGHT; }
        float line=c.dp(LINE)*unit;
        if (c.on(SHADOW) && c.on(SPREAD)) {
            int save=canvas.save();
            try {
                canvas.clipOutPath(path);
                // A solid caster leaks through the antialiased inverse clip at
                // fractional positions. Keep only the shadow. An opaque shadow
                // inherits the transparent caster's alpha, so cap it at 254.
                int shade=Math.clamp(Math.round(tone.outer(c)*alpha*255),0,254);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.TRANSPARENT);
                paint.setShadowLayer(c.dp(SPREAD)*unit,0,c.dp(SHADOW_Y)*unit,
                        (c.shadow&0xffffff)|(shade<<24));
                canvas.drawPath(path,paint);
            } finally { paint.clearShadowLayer(); canvas.restoreToCount(save); }
        }
        // During a native background transition the launcher's window owns the entire
        // blur. Neither a small radius nor the stock plate should punch through it.
        Source source=composed ? Source.COMPOSITOR : pausedRegion ? Source.TRANSITION : Source.LIGHT;
        int save=canvas.save();
        try {
            canvas.clipPath(path);
            float blur=c.blur()*frame.blur();
            boolean sample=!pausedRegion && wallpaper!=null && !wallpaper.isRecycled() && screenWidth>0 && screenHeight>0;
            // Zero is the first frame of a live fade. Static textures use the overload above.
            boolean live=liveMix>=0;
            // The blur drawable clears its own area, so draw it before the refracted texture.
            boolean underlay=live && liquid && sample && blur>0 && backdrop!=null && canvas.isHardwareAccelerated();
            if (underlay && window(canvas,blur,alpha,true)) source=Source.WINDOW;
            if (backdrop==null && live && liquid && sample && blur>0) {
                // The settings preview has no compositor region. Use its local softened sample.
                textureBounds.set(-x,-y,screenWidth-x,screenHeight-y);
                filtered.setAlpha(Math.round(255*alpha*frame.blur()));
                canvas.drawBitmap(wallpaper,null,textureBounds,filtered);
            }
            if (sample && (liquid || !light && backdrop==null && blur>0) && !incompatible && canvas.isHardwareAccelerated()) {
                try {
                    float weight=live ? liveMix : 1;
                    texture(canvas,wallpaper,x,y,screenWidth,screenHeight,blur,alpha*weight,frame,g,live);
                    source=live ? Source.LIVE : Source.WALLPAPER;
                } catch (RuntimeException | LinkageError unsupported) {
                    incompatible=true;
                    dropTexture();
                }
            }
            if (!underlay && canvas.isHardwareAccelerated()) {
                if (source==Source.LIGHT && !light && blur>0 && backdrop!=null) {
                    if (window(canvas,blur,alpha,liquid)) source=Source.WINDOW;
                } else hide();
            }
            if (source==Source.LIGHT && !light && !live && sample && blur>0 &&
                    (canvas.isHardwareAccelerated() || wallpaper.getConfig()!=Bitmap.Config.HARDWARE)) {
                // A software recording of the view must never disable subsequent GPU rendering.
                textureBounds.set(-x,-y,screenWidth-x,screenHeight-y);
                filtered.setAlpha(Math.round(255*alpha*textureMix(blur)));
                canvas.drawBitmap(wallpaper,null,textureBounds,filtered);
                source=Source.WALLPAPER;
            }
            if (source==Source.LIGHT && !light && original!=null && blur>0
                    && !original.getBounds().isEmpty()) {
                Rect bounds=original.getBounds();
                int restore=canvas.save();
                try {
                    canvas.translate(box.left,box.top);
                    canvas.scale(box.width()/bounds.width(),box.height()/bounds.height());
                    canvas.translate(-bounds.left,-bounds.top);
                    int a=Math.round(255*blur*frame.alpha()*opacity);
                    if (a<255) canvas.saveLayerAlpha(bounds.left,bounds.top,bounds.right,bounds.bottom,a);
                    original.draw(canvas);
                    source=Source.NATIVE;
                } finally {canvas.restoreToCount(restore);}
            }
            // The path clip already supplies edge coverage.
            int tintAlpha=Math.clamp(Math.round(255*alpha*tone.opacity(c)),0,255);
            if (tintAlpha>0) canvas.drawColor((tint&0xffffff)|(tintAlpha<<24));
            if (line>0) layer(canvas,c.line,alpha*c.ratio(STROKE),line*2);
            if (liquid && !composed) edge(canvas,alpha,frame.rim(),line,
                    source==Source.LIVE ? liveMix : source==Source.WALLPAPER ? 1 : 0);
        } finally { canvas.restoreToCount(save); }
        return source;
    }

    private boolean window(Canvas canvas,float blur,float alpha,boolean liquid) {
        float corner=config.get(SHAPE)==0 ? lastRadius*.80f : lastRadius;
        int radius=liquid && config.on(LIVE) ? DockConfig.liveRadius(unit,blur)
                : Math.clamp(Math.round(unit*blur*(liquid?14:44)),1,160);
        return backdrop.draw(canvas,box,corner,radius,alpha);
    }

    private float bevelWidth() {
        return Math.min(unit*config.dp(BAND),.5f*Math.min(box.width(),box.height()));
    }

    private float displacement() {
        // Limit the grazing ray, not the user's thickness. Smoothstep's steepest slope
        // is 1.5 / band. Even the blue ray must sample successive rows in order.
        float limit=.40f*bevelWidth();
        if (limit<=0) return 0;
        float eta=1/config.ratio(IOR);
        float ray=unit*config.dp(THICKNESS)*config.ratio(REFRACT)*(float)Math.sqrt(1-eta*eta);
        return ray*limit/(float)Math.hypot(ray,limit);
    }

    private void surface(RuntimeShader target) {
        target.setFloatUniform("center",box.centerX(),box.centerY());
        target.setFloatUniform("extent",box.width()/2,box.height()/2);
        target.setFloatUniform("corner",lastRadius);
        target.setFloatUniform("power",config.get(SHAPE)==0?2.6f:2f);
        target.setFloatUniform("band",bevelWidth());
        target.setFloatUniform("steepness",config.curved()?config.ratio(CURVE_DEPTH):-1);
    }

    private void drawRim(Canvas canvas,RuntimeShader target,float alpha,float strength,float line) {
        DockConfig c=config;
        surface(target);
        target.setColorUniform("glint",c.glint);
        target.setColorUniform("ink",c.shadow);
        target.setFloatUniform("beam",line);
        target.setFloatUniform("strength",strength);
        target.setFloatUniform("shade",tone.inner(c));
        float ior=c.ratio(IOR);
        float reflect=(ior-1)/(ior+1);
        target.setFloatUniform("reflectance",reflect*reflect);
        target.setFloatUniform("fresnel",ior>1 && c.on(BAND)?c.ratio(FRESNEL):0);
        paint.setShader(target);
        try { layer(canvas,Color.WHITE,alpha,0); }
        finally { paint.setShader(null); }
    }

    private void edge(Canvas canvas,float alpha,float visibility,float line,float mix) {
        DockConfig c=config;
        float strength=line>0?tone.highlight(c)*visibility:0;
        if (mix>0 && c.adaptive() && ambient!=null && canvas.isHardwareAccelerated()) {
            try {
                double angle=Math.toRadians(c.get(LIGHT_ANGLE));
                ambient.setFloatUniform("direction",(float)Math.cos(angle),(float)Math.sin(angle));
                ambient.setFloatUniform("radius",unit*c.dp(ENV_RADIUS));
                ambient.setFloatUniform("response",c.ratio(RESPONSE));
                ambient.setFloatUniform("spill",tone.reflection(c));
                ambient.setFloatUniform("focusLight",c.on(BAND) && c.get(IOR)>100?c.ratio(CAUSTIC):0);
                ambient.setFloatUniform("amount",mix);
                ambient.setFloatUniform("crest",c.ratio(CREST));
                ambient.setFloatUniform("sideShade",c.ratio(SIDE_SHADE));
                ambient.setFloatUniform("softReflection",c.ratio(SOFT_REFLECTION));
                drawRim(canvas,ambient,alpha,strength,line);
                lit=true;
                return;
            } catch (RuntimeException | LinkageError unsupported) {
                ambientFailed=true;
                ambient=null;
            }
        }
        if (!rimFailed && canvas.isHardwareAccelerated()) {
            try {
                if (rim==null) rim=new RuntimeShader(GlassShaders.RIM);
                drawRim(canvas,rim,alpha,strength,line);
                return;
            } catch (RuntimeException | LinkageError unsupported) {
                rimFailed=true;
                rim=null;
            }
        }
        // Software canvas or an incompatible shader compiler.
        layer(canvas,c.shadow,alpha*tone.inner(c)*.55f,unit*3);
        if (line>0) {
            paint.setShader(gleam);
            try { layer(canvas,c.glint,alpha*strength,line*2); }
            finally { paint.setShader(null); }
        }
    }

    private static float textureMix(float blur) {
        return 1-(1-blur)*(1-blur);
    }

    private void texture(Canvas canvas,Bitmap bitmap,float x,float y,float width,float height,float blur,float alpha,
                         DockMotion.Frame frame,DockGeometry g,boolean live) {
        DockConfig c=config;
        if (shader==null) shader=new RuntimeShader(GlassShaders.TRANSMISSION);
        if (paper!=bitmap) {
            BitmapShader input=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("paper",input);
            if (c.adaptive() && !ambientFailed) {
                try {
                    if (ambient==null) ambient=new RuntimeShader(GlassShaders.AMBIENT);
                    ambient.setInputShader("paper",input);
                } catch (RuntimeException | LinkageError unsupported) {
                    ambientFailed=true;
                    ambient=null;
                }
            }
            paper=bitmap;
        }
        if (ambient!=null) {
            try {
                float z=Math.max(.001f,frame.scale());
                ambient.setFloatUniform("uvOrigin",(x+(g.x()+g.width()/2)*(1-z))/z,
                        (y+frame.dy()+g.centerY()*(1-z))/z);
                ambient.setFloatUniform("uvScale",bitmap.getWidth()*z/width,bitmap.getHeight()*z/height);
            } catch (RuntimeException | LinkageError unsupported) {
                ambientFailed=true;
                ambient=null;
            }
        }
        shader.setFloatUniform("origin",x,y+frame.dy());
        shader.setFloatUniform("pivot",g.x()+g.width()/2,g.centerY());
        shader.setFloatUniform("zoom",frame.scale());
        shader.setFloatUniform("texelScale",(float)bitmap.getWidth()/width,(float)bitmap.getHeight()/height);
        surface(shader);
        boolean liquid=c.get(RENDER)==0;
        boolean curved=c.curved();
        shader.setFloatUniform("bend",curved ? unit*c.opticalPath() : liquid ? displacement() : 0);
        shader.setFloatUniform("eta",1/c.ratio(IOR));
        shader.setFloatUniform("magnification",c.magnification());
        shader.setFloatUniform("body",live ? c.ratio(curved?LENS_FILL:LIVE_CENTER) : 1);
        shader.setFloatUniform("detail",c.adaptive()?c.ratio(DETAIL_GUARD):0);
        shader.setFloatUniform("outerBend",curved?c.ratio(OUTER_BEND):0);
        shader.setFloatUniform("bendOverflow",c.bendOverflow());
        shader.setFloatUniform("dispersion",unit*1.35f*c.ratio(DISPERSION));
        shader.setFloatUniform("scatter",curved?c.ratio(BODY_SCATTER):1,curved?c.ratio(EDGE_SCATTER):.14f);
        shader.setFloatUniform("softness",curved ? unit*blur*20 : live ? 0 : unit*blur*(liquid?4:18));
        shader.setFloatUniform("brightness",liquid?c.ratio(BRIGHT):1);
        shader.setFloatUniform("saturation",liquid?c.ratio(SATURATION):1);
        paint.setShader(shader);
        float mix=liquid ? frame.blur() : textureMix(blur);
        try {layer(canvas,Color.WHITE,alpha*mix,0);}
        finally {paint.setShader(null);}
    }
}
