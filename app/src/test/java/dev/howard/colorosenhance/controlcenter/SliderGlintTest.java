package dev.howard.colorosenhance.controlcenter;

import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;
import static dev.howard.colorosenhance.controlcenter.GlassOptics.Shape;
import static org.junit.Assert.*;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SliderGlintTest {
    @Test public void differentProgramForCompactSlidersOnly() {
        for (var g : new Grid[]{Grid.from(483,266),Grid.from(360,198)}) {
            for (int height : new int[]{g.small(),g.small()-1}) {
                for (var kind : GlassSurface.values()) {
                    assertEquals(kind==SLIDER,kind.shape(g,height,false)==Shape.SLIDER_PILL);
                }
            }
            assertEquals(Shape.TRACK,SLIDER.shape(g,g.side(),false));
            assertEquals(Shape.TRACK,DETAIL_SLIDER.shape(g,g.small(),false));
        }
        assertEquals(GlassOptics.program(Shape.PILL,false),GlassOptics.program(Shape.SLIDER_PILL,false));
        assertNotEquals(GlassOptics.program(Shape.PILL,true),GlassOptics.program(Shape.SLIDER_PILL,true));
    }

    private static Bitmap draw(Shape shape,float value,int w,int h) throws Exception {
        var effect=new RuntimeShader(GlassOptics.program(shape,true));
        var base=new RuntimeShader("uniform float v; half4 main(float2 p){return half4(v,v,v,1.0);}");
        base.setFloatUniform("v",value);
        effect.setInputShader("nativeBase",base);
        effect.setFloatUniform("halfSize",w*.5f,h*.5f);
        var node=new RenderNode("slider-rim");
        node.setPosition(0,0,w,h);
        Paint paint=new Paint();
        paint.setShader(effect);
        var canvas=node.beginRecording(w,h);
        canvas.drawRect(0,0,w,h,paint);
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }
    private static void compare(int w,int h,float value) throws Exception {
        int[] a=new int[w*h],b=new int[w*h];
        draw(Shape.PILL,value,w,h).getPixels(a,0,w,0,0,w,h);
        draw(Shape.SLIDER_PILL,value,w,h).getPixels(b,0,w,0,0,w,h);
        int boosted=0,outside=0,darker=0,peak=0;
        for(int i=0;i<a.length;i++){
            int x=i%w,y=i/w;
            double dx=x+.5-(w-h*.5),dy=h*.5-y-.5;
            int step=Color.red(b[i])-Color.red(a[i]);
            double depth=h*.5-Math.hypot(dx,dy);
            if(dx<=0 || dy<=0 || depth>3.5 || depth<-.8)outside=Math.max(outside,Math.abs(step));
            if(step>2)boosted++;
            peak=Math.max(peak,step);
            darker=Math.min(darker,step);
        }
        assertEquals("outside upper right",0,outside);
        assertEquals("no darkening",0,darker);
        assertTrue("little or no highlight",boosted>35 && peak>=5);
        assertTrue("peak "+peak,peak<27);
    }
    @Test public void upperRightOnlyOnDark() throws Exception {compare(483,216,.125f);}
    @Test public void upperRightOnlyOnLight() throws Exception {compare(483,216,.46f);}
    @Test public void scalesWithCurvedEnd() throws Exception {compare(360,162,.22f);}
}
