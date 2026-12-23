package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.util.LruCache;
import java.util.Arrays;

/** Shading for native launcher contours. Only the geometry enters the cache, never icon or widget pixels. */
final class DesktopBevel {
    private static final int CACHE_BYTES = 6 * 1024 * 1024;
    private static final LruCache<Outline,DesktopBevel> CACHE = new LruCache<>(CACHE_BYTES) {
        @Override protected int sizeOf(Outline key, DesktopBevel value) {
            return value.field.getAllocationByteCount() + key.points.length * Float.BYTES;
        }
    };

    private record Outline(int width, int height, float dp, boolean icon, float[] points) {
        @Override public boolean equals(Object obj) {
            return obj instanceof Outline o && width == o.width && height == o.height && dp == o.dp
                    && icon == o.icon && Arrays.equals(points,o.points);
        }
        @Override public int hashCode() {
            return 31 * (31 * width + height) + Arrays.hashCode(points);
        }
    }

    static DesktopBevel obtain(Path local, int w, int h, float density, boolean icon) {
        if (w < 8 || h < 8 || (long) w * h > 4_194_304L || !(density > 0 && density <= 8))
            throw new IllegalArgumentException("Invalid rim dimensions");
        float dp = Math.min(density, Math.min(w,h) / 12f);
        Outline key = new Outline(w,h,dp,icon,local.approximate(.1f));
        DesktopBevel result = CACHE.get(key);
        if (result == null) {
            result = new DesktopBevel(key,local);
            CACHE.put(key,result);
        }
        return result;
    }

    // A single channel stores inward distance in physical pixels. Each antialiased
    // half-pixel transition interpolates between consecutive integer distances.
    private final Bitmap field;
    private final RuntimeShader light, badgeLight;
    private final Path path;
    private final int reach;

    private DesktopBevel(Outline key, Path local) {
        path = new Path(local);
        float dp = key.dp;
        reach = (int) Math.ceil(dp * (key.icon ? 2.65f : 3.75f)) + 2;
        float scale = (long)key.width * key.height > 1_048_576L ? .5f : 1f;
        int pad = 2;
        field = Bitmap.createBitmap((int)Math.ceil(key.width * scale)+2*pad,
                (int)Math.ceil(key.height * scale)+2*pad, Bitmap.Config.ARGB_8888);
        Canvas raster = new Canvas(field);
        raster.translate(pad,pad);
        raster.scale(scale,scale);
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        raster.drawColor(0xffffffff);
        pen.setBlendMode(BlendMode.SRC);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeJoin(Paint.Join.ROUND);
        for (int i=reach-1; i>=0; --i) {
            pen.setStrokeWidth(2*i+1);
            pen.setAlpha(Math.round(255f*i/reach));
            raster.drawPath(path,pen);
        }
        // Clip once. Reapplying an antialiased clip for every stroke corrupts
        // fractional corner pixels and makes their normals alternate.
        Path outside = new Path(path);
        outside.toggleInverseFillType();
        pen.setStyle(Paint.Style.FILL);
        pen.setAlpha(255);
        pen.setBlendMode(BlendMode.CLEAR);
        raster.drawPath(outside,pen);
        var samples = new BitmapShader(field, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        samples.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        light = shader(key, samples, scale, pad, 0);
        // A badge can change on one icon while its neighbours reuse this mask.
        badgeLight = key.icon ? shader(key, samples, scale, pad, key.width) : light;
    }

    private RuntimeShader shader(Outline key, BitmapShader samples, float scale, int pad, int badgeSize) {
        RuntimeShader light = new RuntimeShader(LIGHT);
        light.setInputShader("distances",samples);
        light.setFloatUniform("scale",scale);
        light.setFloatUniform("pad",(float)pad);
        light.setFloatUniform("reach",(float)reach);
        light.setFloatUniform("dp",key.dp);
        light.setFloatUniform("badgeSize", (float)badgeSize);
        light.setFloatUniform("keyStrength", key.icon ? .265f : .21f);
        light.setFloatUniform("fillStrength", key.icon ? .17f : .175f);
        light.setFloatUniform("spread", key.icon ? 1.85f : 2.85f);
        return light;
    }

    void apply(Paint paint) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f*reach);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setShader(light);
    }

    void badge(Paint paint, boolean present) {
        paint.setShader(present ? badgeLight : light);
    }

    void draw(Canvas canvas, Paint paint, int x, int y) {
        int save = canvas.save();
        try {
            canvas.translate(x,y);
            canvas.drawPath(path,paint);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    // The gradient of the distance field points inward. At the top edge it
    // points down, so y is the projection of the outward normal onto the key.
    // Premultiplied white and dark contributions give a white edge less lift
    // on light content and a recess less contrast on already-dark content.
    private static final String LIGHT = """
            uniform shader distances;
            uniform float scale, pad, reach, dp, badgeSize;
            uniform float keyStrength, fillStrength, spread;
            float field(float2 p) { return float(distances.eval(p).a)*reach; }
            float lobe(float d, float center, float width) {
                float x = (d-center)/max(.001,width);
                return exp2(-4.*x*x);
            }
            half4 main(float2 p) {
                float2 uv=p*scale+pad;
                float px=field(uv);
                if (px<=0. || px>=reach-.5) return half4(0.);
                float delta=max(1.,.50*dp*scale);
                float2 dx=float2(delta,0.), dy=float2(0.,delta);
                float2 grad=float2(field(uv+dx)-field(uv-dx),field(uv+dy)-field(uv-dy));
                float y=clamp(grad.y/max(.001,length(grad)),-1.,1.);
                float top=max(0.,y), bottom=max(0.,-y);
                float side=1.-y*y;
                float d=px/dp;
                float aa=.65/dp;
                // Concentrate the specular peak at the lip. The long, faint
                // reflection falls off before the sides turn into a white frame.
                float key=top*top*(keyStrength*lobe(d,.27,.36+aa*.42)
                        +.095*lobe(d,.22,spread));
                float fill=bottom*bottom*(fillStrength*lobe(d,.26,.32+aa*.42)
                        +.065*lobe(d,.20,spread*.86));
                float rim=.025*lobe(d,.22,.25+aa*.5);
                float trough=.025*lobe(d,spread*.9,spread*.58);
                float roll=(.012+.060*side)*lobe(d,.33,.64);
                float coverage=smoothstep(0.,.85,px)*(1.-smoothstep(reach-2.,reach-.5,px));
                // Fade to zero before the stock upper-right badge. The launcher
                // may retain the badge flag while the badge itself fades out.
                if (badgeSize>0.) {
                    float distanceToBadge=length(p/badgeSize-float2(.95,.055));
                    coverage*=smoothstep(.194,.34,distanceToBadge);
                }
                float gleam=(key+fill+rim)*coverage;
                float shade=(trough+roll)*(1.-gleam)*coverage;
                return half4(half3(.96,.985,1.)*half(gleam)+half3(.015,.025,.05)*half(shade),
                        half(gleam+shade));
            }
            """;
}
