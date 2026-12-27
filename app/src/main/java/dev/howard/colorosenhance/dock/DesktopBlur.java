package dev.howard.colorosenhance.dock;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.glass.GlassMaterial;
import dev.howard.colorosenhance.glass.GlassShaders;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** The window's blur can cover every z=-1 lens at once. Read the launcher's
 * own wallpaper plane once per traversal. No window capture or bitmap copy. */
final class DesktopBlur {
    private final View host;
    private Object controller;
    private Method progress, wallpaper;
    private Activity launcher;
    private Field staticBlur;
    private final int[] origin = new int[2];
    private Bitmap paper;
    private int width, height, veil, alpha;
    private float paperMix;

    DesktopBlur(View host) {
        this.host = host;
        Context context = host.getContext();
        for (int i=0; i<10 && context instanceof ContextWrapper wrapper && !(context instanceof Activity); i++)
            context = wrapper.getBaseContext();
        if (!(context instanceof Activity activity)) return;
        Class<?> base = activity.getClass();
        while (base!=null && !base.getName().equals(DesktopGlassHooks.BASE+"Launcher")) base=base.getSuperclass();
        if (base==null) return;
        launcher = activity;
        try {
            controller = base.getMethod("getDepthController").invoke(activity);
            if (controller != null) {
                Method getter = controller.getClass().getMethod("getCurrentBlur");
                if (getter.getReturnType()==float.class) progress = getter;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        try {
            Field field = base.getField("mStaticBlurView");
            if (View.class.isAssignableFrom(field.getType())) staticBlur = field;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        if (progress==null) return;
        try {
            Class<?> material = Class.forName(base.getPackageName()+
                    ".uioverrides.states.blurdrawable.MaterialBlurAnimHelper",false,activity.getClassLoader());
            Method cache = material.getMethod("getStaticWallpaperBlurBitmap");
            if (cache.getReturnType()==Bitmap.class && Modifier.isStatic(cache.getModifiers())) wallpaper=cache;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    void update() {
        clear();
        try {
            View blur = staticBlur == null ? null : (View) staticBlur.get(launcher);
            if (blur != null && blur.getRootView()==host.getRootView() && blur.isShown() && blur.getAlpha()>0) {
                read(blur);
            } else if (progress != null) {
                readSystem((float)progress.invoke(controller));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { clear(); }
    }

    // Hand the light back to the underlying lens over the last third of the
    // blur, instead of dropping the entire bevel in the last 4 px.
    static int systemAlpha(float depth) {
        float t=Math.min(1f,3f*DockMotion.progressValue(depth));
        return Math.round(255*t*(2-t));
    }

    void readSystem(float depth) {
        clear();
        alpha = systemAlpha(depth);
        if (alpha==0 || wallpaper==null) return;
        // Use only the same Launcher-owned static wallpaper cache as Dock.
        // The cached texture represents full blur; release the body before
        // the rim so a sharp returning wallpaper is never replaced wholesale.
        View root=host.getRootView();
        width=root.getWidth();
        height=root.getHeight();
        try {
            if (wallpaper.invoke(null) instanceof Bitmap image && !image.isRecycled()
                    && DockLiveWallpaper.fits(image,width,height)) {
                paper=image;
                root.getLocationInWindow(origin);
                veil=0;
                // Alpha already attenuates the whole pass, including the body.
                paperMix=Math.min(1f,depth*255f/alpha);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    void read(View blur) {
        clear();
        alpha = Math.round(255*DockMotion.progressValue(blur.getAlpha()));
        width = blur.getWidth();
        height = blur.getHeight();
        if (alpha==0 || width<=0 || height<=0 || blur.getScaleX()!=1 || blur.getScaleY()!=1
                || blur.getRotation()!=0 || !(blur.getBackground() instanceof BitmapDrawable image)
                || image.getGravity()!=Gravity.FILL || image.getTileModeX()!=null || image.getTileModeY()!=null
                || image.getAlpha()!=255 || image.getColorFilter()!=null) return;
        Bitmap bitmap = image.getBitmap();
        if (bitmap==null || bitmap.isRecycled()) return;
        blur.getLocationInWindow(origin);
        veil = blur.getForeground() instanceof ColorDrawable shade ? shade.getColor() : 0;
        paperMix=1;
        paper = bitmap;
    }

    void clear() {
        paper = null;
        alpha = 0;
    }

    boolean active() { return alpha>0; }

    /** One local pass, recorded before thumbnails or text. The canvas already
     * applies ancestor opacity, translation and scale to this display list. */
    static final class Pass {
        private final Paint paint = new Paint();
        private final Matrix mapping = new Matrix();
        private final int[] position = new int[2];
        private GlassMaterial material;
        private GlassMaterial.Shape shape;
        private RuntimeShader shader;
        private BitmapShader sampler;
        private Bitmap bitmap;
        private float sx, sy, x, y, paperMix;
        private int alpha, veil;
        private boolean broken, inputsDirty;

        boolean hasPaper() { return bitmap!=null && !bitmap.isRecycled(); }
        float paperCoverage() { return hasPaper() ? paperMix : 0; }
        boolean drawn() { return alpha>0 && shader!=null && !broken; }

        boolean update(DesktopBlur source, View view, float left, float top, float opacity) {
            return update(source,view,left,top,opacity,false);
        }

        // Until a new marker is positioned, keep the same in-window bevel
        // as the open plate. A confirmed marker needs only the native blur pass.
        boolean updatePreview(DesktopBlur source,View view,float opacity,boolean confirmed) {
            return update(source,view,0,0,opacity,!confirmed);
        }

        boolean updatePanel(DesktopBlur source, View root, float titleAlpha) {
            return update(source,root,0,0,titleAlpha,true);
        }

        private boolean update(DesktopBlur source, View view, float left, float top, float opacity, boolean panel) {
            if (broken) return false;
            // The open folder outlives the blur animation. Its own title controls
            // the plate. The blur signal only modulates the wallpaper contribution.
            int next = Math.round((panel ? 255 : source.alpha)*DockMotion.progressValue(opacity));
            if (next==0) return clear();
            boolean changed = alpha!=next;
            alpha = next;
            Bitmap image = source.active() ? source.paper : null;
            if (image!=null && image.isRecycled()) image = null;
            if (image!=bitmap) {
                if (image==null || bitmap==null) {
                    paint.setShader(null);
                    shader = null;
                }
                sampler = null;
                bitmap = image;
                inputsDirty = true;
                changed = true;
            }
            if (image==null) return changed;
            float ax=1, ay=1;
            for (View a=view; a!=null; a=a.getParent() instanceof View parent ? parent : null) {
                ax *= a.getScaleX();
                ay *= a.getScaleY();
            }
            if (!(ax>0 && ay>0 && Float.isFinite(ax+ay))) return clear();
            view.getLocationInWindow(position);
            float tx = (source.origin[0]-position[0])/ax-left;
            float ty = (source.origin[1]-position[1])/ay-top;
            float scaleX = source.width/(image.getWidth()*ax);
            float scaleY = source.height/(image.getHeight()*ay);
            float mix = panel ? source.paperMix*(source.alpha/255f) : source.paperMix;
            if (sx!=scaleX || sy!=scaleY || x!=tx || y!=ty || veil!=source.veil
                    || paperMix!=mix) {
                sx=scaleX; sy=scaleY; x=tx; y=ty;
                veil = source.veil;
                paperMix = mix;
                mapping.setScale(sx,sy);
                mapping.postTranslate(x,y);
                inputsDirty = true;
                changed = true;
            }
            return changed;
        }

        boolean clear() {
            boolean changed = alpha!=0;
            if (!changed) return false;
            alpha = 0;
            bitmap = null;
            sampler = null;
            shader = null;
            paint.setShader(null);
            return changed;
        }

        void draw(Canvas canvas, float left, float top, GlassMaterial optics, GlassMaterial.Shape bounds,
                  DiagnosticPoint point) {
            if (alpha==0 || !canvas.isHardwareAccelerated() || (bitmap!=null && bitmap.isRecycled())) return;
            int save = canvas.save();
            try {
                boolean init = shader==null || material!=optics || !bounds.equals(shape);
                if (init) {
                    material=optics;
                    shape=bounds;
                    shader = program(optics,bounds,bitmap!=null);
                }
                if (bitmap!=null && (init || inputsDirty)) {
                    if (sampler==null) {
                        sampler = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        sampler.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                    }
                    sampler.setLocalMatrix(mapping);
                    shader.setInputShader("paper",sampler);
                    shader.setColorUniform("veil",veil);
                    shader.setFloatUniform("paperMix",paperMix);
                    inputsDirty = false;
                }
                paint.setShader(shader);
                paint.setAlpha(alpha);
                canvas.translate(left,top);
                canvas.drawRect(0,0,bounds.width(),bounds.height(),paint);
                if (init && point!=null) {
                    String source = bitmap==null ? "window-rim" : "wallpaper";
                    String detail = point==DiagnosticPoint.OPEN_FOLDER_GLASS
                            ? "panel=drawn source="+source+" size="+bounds.width()+"x"+bounds.height()
                            : "transition="+source;
                    DiagnosticReporter.detail(point,DiagnosticPoint.State.ACTIVE,detail);
                    if (point==DiagnosticPoint.OPEN_FOLDER_GLASS && bitmap!=null) point.observed();
                }
            } catch (RuntimeException | LinkageError error) {
                broken = true;
                clear();
                if (point!=null) DiagnosticReporter.detail(point,DiagnosticPoint.State.PARTIAL,"transition=unavailable");
            } finally { canvas.restoreToCount(save); }
        }
    }

    // The texture-free shader never receives per-view inputs. Siblings can
    // share it on the UI thread without retaining a View or a wallpaper.
    private record Bevel(GlassMaterial material, GlassMaterial.Shape shape, RuntimeShader shader) {}
    private static Bevel lastBevel;

    private static RuntimeShader program(GlassMaterial m, GlassMaterial.Shape shape, boolean paper) {
        if (!paper && lastBevel!=null && lastBevel.shape.equals(shape) && lastBevel.material.equals(m))
            return lastBevel.shader;
        var s = new RuntimeShader(paper ? GlassShaders.OVER_BLUR : GlassShaders.OVER_SYSTEM_BLUR);
        var l = m.light();
        var lens = m.lens();
        float x=shape.width()/2f, y=shape.height()/2f;
        float band=Math.min(m.bandWidth(),Math.min(x,y));
        float eta=1/lens.index(), f=(1-eta)/(1+eta);
        s.setFloatUniform("extent",x,y);
        s.setFloatUniform("center",x,y);
        s.setFloatUniform("corner",Math.min(shape.radius(),Math.min(x,y)));
        s.setFloatUniform("power",shape.power());
        s.setFloatUniform("band",band);
        s.setFloatUniform("steepness",m.depth());
        s.setColorUniform("glint",l.glint());
        s.setColorUniform("ink",l.shadow());
        s.setFloatUniform("beam",l.line());
        s.setFloatUniform("strength",l.line()>0 ? l.strength() : 0);
        s.setFloatUniform("shade",l.shade());
        s.setFloatUniform("fresnel",eta<1 && band>0 ? l.fresnel() : 0);
        s.setFloatUniform("reflectance",f*f);
        if (!paper) {
            lastBevel=new Bevel(m,shape,s);
            return s;
        }
        s.setFloatUniform("origin",0,0);
        s.setFloatUniform("texelScale",1,1);
        s.setFloatUniform("pivot",x,y);
        s.setFloatUniform("zoom",1);
        s.setFloatUniform("bend",lens.path());
        s.setFloatUniform("eta",eta);
        s.setFloatUniform("magnification",lens.magnification());
        s.setFloatUniform("scatter",lens.bodyScatter(),lens.edgeScatter());
        s.setFloatUniform("detail",lens.detail());
        s.setFloatUniform("body",lens.fill());
        s.setFloatUniform("dispersion",lens.dispersion());
        s.setFloatUniform("softness",lens.softness());
        s.setFloatUniform("brightness",lens.brightness());
        s.setFloatUniform("saturation",lens.saturation());
        s.setFloatUniform("outerBend",lens.outerBend());
        s.setFloatUniform("bendOverflow",lens.bendOverflow());
        s.setFloatUniform("uvOrigin",0,0);
        s.setFloatUniform("uvScale",1,1);
        double angle=Math.toRadians(l.angle());
        s.setFloatUniform("direction",(float)Math.cos(angle),(float)Math.sin(angle));
        s.setFloatUniform("radius",l.radius());
        s.setFloatUniform("response",l.response());
        s.setFloatUniform("spill",l.reflection());
        s.setFloatUniform("focusLight",eta<1 && band>0 ? l.caustic() : 0);
        s.setFloatUniform("amount",l.adaptive()?1:0);
        s.setFloatUniform("crest",l.crest());
        s.setFloatUniform("sideShade",l.sideShade());
        s.setFloatUniform("softReflection",l.softReflection());
        return s;
    }
}
