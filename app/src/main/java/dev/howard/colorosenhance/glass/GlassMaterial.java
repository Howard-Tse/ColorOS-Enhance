package dev.howard.colorosenhance.glass;

import android.graphics.Color;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Host-independent material. Lengths are local pixels, light angles are in degrees.
 * The host provides its defaults and can reuse a material across animation frames. */
public record GlassMaterial(float bandWidth,float depth,Lens lens,Light light) {
    public record Lens(float path,float index,float magnification,float bodyScatter,float edgeScatter,
                       float detail,float fill,float dispersion,float softness,float brightness,float saturation,
                       float outerBend,float bendOverflow) {}
    public record Light(int glint,int shadow,float line,float strength,float shade,float fresnel,
                        float angle,float radius,float response,float reflection,float caustic,
                        float crest,float sideShade,float softReflection,boolean adaptive) {}
    public record Shape(int width,int height,float radius,float power) {}
    public record ForegroundRow(float x,float y,float spacing,float halfSize,int count,float sidePadding,
                                int firstDivider,int secondDivider) {
        public static final ForegroundRow NONE=new ForegroundRow(0,0,0,0,0,0,0,0);
    }

    public record Occlusion(float left,float top,float right,float bottom,float feather) {
        public Occlusion(float left,float top,float right,float bottom) {
            this(left,top,right,bottom,0);
        }
        public static final Occlusion NONE=new Occlusion(0,0,0,0);
    }

    // Native-order prefix shared by BEHIND and FOLDERS. Both sample one scene.
    private ByteBuffer optics(Shape shape,float alpha,int extra) {
        ByteBuffer b=ByteBuffer.allocate((55+extra)*Float.BYTES).order(ByteOrder.nativeOrder());
        float x=shape.width*.5f,y=shape.height*.5f;
        float band=Math.min(bandWidth,Math.min(x,y));
        float eta=1/lens.index, f=(1-eta)/(1+eta);
        double angle=Math.toRadians(light.angle);
        b.putFloat(x).putFloat(y).putFloat(x).putFloat(y);
        b.putFloat(Math.min(shape.radius,Math.min(x,y))).putFloat(shape.power);
        b.putFloat(band).putFloat(depth);
        // Animate the ray itself, never crossfade two displaced images.
        b.putFloat(0).putFloat(0).putFloat(1).putFloat(1).putFloat(x).putFloat(y).putFloat(1);
        b.putFloat(lens.path*alpha).putFloat(eta).putFloat(1+(lens.magnification-1)*alpha);
        b.putFloat(lens.bodyScatter).putFloat(lens.edgeScatter);
        b.putFloat(lens.detail).putFloat(lens.fill);
        b.putFloat(lens.dispersion).putFloat(lens.softness*alpha);
        b.putFloat(1+(lens.brightness-1)*alpha).putFloat(1+(lens.saturation-1)*alpha);
        b.putFloat(lens.outerBend).putFloat(lens.bendOverflow);
        color(b,light.glint);
        color(b,light.shadow);
        b.putFloat(light.line).putFloat(light.line>0?light.strength*alpha:0).putFloat(light.shade*alpha);
        b.putFloat(eta<1 && band>0?light.fresnel:0).putFloat(f*f);
        b.putFloat(0).putFloat(0).putFloat(1).putFloat(1);
        b.putFloat((float)Math.cos(angle)).putFloat((float)Math.sin(angle));
        b.putFloat(light.radius).putFloat(light.response).putFloat(light.reflection);
        b.putFloat(eta<1 && band>0?light.caustic:0).putFloat(light.adaptive?1:0);
        b.putFloat(light.crest).putFloat(light.sideShade).putFloat(light.softReflection);
        return b;
    }

    public static final int FOLDER_CAPACITY=8;
    public byte[] folders(Shape shape,float[] cells) {
        if (cells.length!=4*FOLDER_CAPACITY) throw new IllegalArgumentException("folder slots");
        var b=optics(shape,1,cells.length);
        for (float value:cells) b.putFloat(value);
        return b.array();
    }

    public byte[] behind(Shape shape,float alpha,ForegroundRow row,Occlusion front,float coverage) {
        var b=optics(shape,alpha,14);
        // Negative span denotes no foreground. A single icon has zero span.
        float span=row.spacing*(row.count-1);
        b.putFloat(row.x+Math.min(0,span)).putFloat(row.y).putFloat(row.count>0?Math.abs(span):-1);
        b.putFloat(row.count>1?Math.abs(row.spacing):0);
        b.putFloat(row.halfSize).putFloat(row.sidePadding);
        b.putFloat(row.firstDivider).putFloat(row.secondDivider);
        b.putFloat(front.left).putFloat(front.top).putFloat(front.right).putFloat(front.bottom);
        b.putFloat(coverage).putFloat(front.feather);
        return b.array();
    }

    private static void color(ByteBuffer b,int color) {
        b.putFloat(Color.red(color)/255f).putFloat(Color.green(color)/255f)
                .putFloat(Color.blue(color)/255f).putFloat(1);
    }

}
