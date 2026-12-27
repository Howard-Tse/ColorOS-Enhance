package dev.howard.colorosenhance.controlcenter;

import static org.junit.Assert.*;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.RenderNode;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LargeTileRimTest {
    @Test public void nativeShaderCompilerAcceptsAllVariants() {
        for (var shape: GlassOptics.Shape.values()) {
            assertNotNull(new RuntimeShader(GlassOptics.program(shape,true)));
            assertNotNull(new RuntimeShader(GlassOptics.program(shape,false)));
        }
        assertNotNull(new RuntimeShader(GlassOptics.artProgram()));
        assertNotNull(new RuntimeShader(PanelOptics.PROGRAM));
    }

    private static Bitmap edge(GlassOptics.Shape shape,int x,int y) throws Exception {
        RuntimeShader effect=new RuntimeShader(GlassOptics.program(shape,true));
        effect.setInputShader("nativeBase",new RuntimeShader(
                "half4 main(float2 pt){ return half4(.14,.14,.14,1); }"));
        effect.setFloatUniform("halfSize",507.5f,241.5f);
        if (shape==GlassOptics.Shape.MEDIA) {
            effect.setFloatUniform("disk",0,0,0);
        } else {
            effect.setFloatUniform("unit",108.5f);
            effect.setFloatUniform("corner",137.5f,3.0f);
            effect.setFloatUniform("childWeight",0);
            for(String name:new String[]{"ca","cb","cc"})effect.setFloatUniform(name,0,0,0);
        }
        var node=new RenderNode("large-tile-edge");
        node.setPosition(0,0,128,48);
        var canvas=node.beginRecording(128,48);
        canvas.translate(-x,-y);
        Paint paint=new Paint();
        paint.setShader(effect);
        canvas.drawRect(0,0,1015,483,paint);
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,128,48)).copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void longEdgesFadeInOppositeDirectionsAndFaceIsUnchanged() throws Exception {
        Bitmap left=edge(GlassOptics.Shape.MEDIA,185,0);
        Bitmap right=edge(GlassOptics.Shape.MEDIA,702,0);
        assertTrue(Color.red(left.getPixel(64,1))>Color.red(right.getPixel(64,1))+6);
        left=edge(GlassOptics.Shape.MEDIA,185,435);
        right=edge(GlassOptics.Shape.MEDIA,702,435);
        assertTrue(Color.red(right.getPixel(64,46))>Color.red(left.getPixel(64,46))+6);
        assertEquals(36,Color.red(right.getPixel(64,2)),1);
    }

    @Test public void animationAndStaticCardAgreeAtCubicEndpoint() throws Exception {
        Bitmap card=edge(GlassOptics.Shape.MEDIA,0,0);
        Bitmap moving=edge(GlassOptics.Shape.MORPH,0,0);
        int peak=0,worst=0;
        for(int j=0;j<48;j++) for(int i=0;i<128;i++){
            int a=Color.red(card.getPixel(i,j));
            int b=Color.red(moving.getPixel(i,j));
            peak=Math.max(peak,a);
            worst=Math.max(worst,Math.abs(a-b));
        }
        assertTrue("arc is missing",peak>80);
        assertTrue("edge difference "+worst, worst<=2);
    }
}
