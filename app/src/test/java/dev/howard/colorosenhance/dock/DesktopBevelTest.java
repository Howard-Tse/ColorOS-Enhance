package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="560dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopBevelTest {
    private static final int PAD = 17;

    private static Path mask(int width,int height,float radius) {
        Path shape = new Path();
        shape.addRoundRect(new RectF(0,0,width,height),radius,radius,Path.Direction.CW);
        return shape;
    }

    static Bitmap pixels(RenderNode node,int w,int h) throws Exception {
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }

    private static Bitmap render(int w, int h, int radius, boolean icon, int grey) throws Exception {
        var view = new FrameLayout(RuntimeEnvironment.getApplication());
        Path shape = mask(w,h,radius);
        shape.offset(PAD,PAD);
        var box = new Rect(PAD,PAD,PAD+w,PAD+h);
        DesktopRim rim = new DesktopRim(view,box,radius,shape,
                icon ? DiagnosticPoint.ICON_RIM : DiagnosticPoint.WIDGET_RIM);
        var node=new RenderNode("bevel");
        node.setPosition(0,0,w+2*PAD,h+2*PAD);
        Canvas canvas=node.beginRecording(w+2*PAD,h+2*PAD);
        canvas.drawColor(Color.rgb(grey,grey,grey));
        int count = canvas.getSaveCount();
        rim.draw(canvas);
        assertEquals(count,canvas.getSaveCount());
        node.endRecording();
        return pixels(node,w+2*PAD,h+2*PAD);
    }

    static int[] profile(Bitmap bitmap,int edge) {
        int w=bitmap.getWidth(), h=bitmap.getHeight();
        int[] result=new int[20];
        for(int i=0;i<result.length;i++) {
            int x=switch(edge){case 1 -> PAD+i;case 3 -> w-1-PAD-i;default -> w/2;};
            int y=switch(edge){case 0 -> PAD+i;case 2 -> h-1-PAD-i;default -> h/2;};
            result[i]=Color.green(bitmap.getPixel(x,y));
        }
        return result;
    }

    @Test public void topLightBottomReflectionAndSideShadeHaveDistinctDepth() throws Exception {
        for(int w:new int[]{196,514,1094}) {
            int h=Math.min(w,514);
            Bitmap result=render(w,h,w==196?70:98,w==196,128);
            int[] top=profile(result,0),left=profile(result,1),bottom=profile(result,2),right=profile(result,3);
            String trace=w+" "+Arrays.toString(top)+" "+Arrays.toString(left)+" "+Arrays.toString(bottom);
            // Keep a short bright lip and diffuse reflection without a white side rail.
            assertTrue(trace,top[1]>bottom[1]+2 && bottom[1]>left[1]+12);
            assertTrue(trace,top[1]>=153 && top[1]<=178 && top[2]<top[1]-8);
            assertTrue(trace,top[3]>128 && top[3]<=142);
            for (int i=0;i<20;i++) {
                assertTrue(trace,left[i]>=118 && left[i]<=130);
                assertTrue(trace,top[i]>=123 && bottom[i]>=123);
            }
            for(int i=0;i<20;i++)assertEquals(trace,left[i],right[i],2);
            assertEquals(128,top[19]);
            assertEquals(128,bottom[19]);
            assertEquals(128,left[19]);
        }
    }

    @Test public void brightEdgesDoNotBlowOutAndDarkRecessesRetainContrast() throws Exception {
        int[] dark=profile(render(196,196,70,true,24),0);
        int[] light=profile(render(196,196,70,true,235),0);
        assertTrue(dark[1]-24>light[1]-235);
        assertTrue(light[1]<255 && dark[1]<235);
        assertTrue(Arrays.toString(dark),dark[1]>=75 && dark[1]<=118);
        assertTrue(Arrays.toString(light),light[1]>=235 && light[1]<246);
        assertTrue(Arrays.stream(dark).min().orElseThrow()>=22);
        assertTrue(Arrays.stream(light).min().orElseThrow()>=228);
    }

    @Test public void doesNotPaintOutsideCurvesOrAcrossTheContent() throws Exception {
        Bitmap result=render(196,196,70,true,128);
        int background=Color.rgb(128,128,128);
        for(int y=-PAD;y<196+PAD;y++) for(int x=-PAD;x<196+PAD;x++){
            int dx=Math.max(0,Math.abs(2*x+1-196)-56);
            int dy=Math.max(0,Math.abs(2*y+1-196)-56);
            int d2=dx*dx+dy*dy;
            if(d2>142*142 || d2<110*110) assertEquals(background,result.getPixel(PAD+x,PAD+y));
        }
    }

    @Test public void geometryCacheRespectsMaskDensityAndLightingPreset() {
        var bevel=DesktopBevel.obtain(mask(196,196,70),196,196,3.5f,true);
        assertSame(bevel,DesktopBevel.obtain(mask(196,196,70),196,196,3.5f,true));
        assertNotSame(bevel,DesktopBevel.obtain(mask(196,196,98),196,196,3.5f,true));
        assertNotSame(bevel,DesktopBevel.obtain(mask(196,196,70),196,196,3f,true));
        assertNotSame(bevel,DesktopBevel.obtain(mask(196,196,70),196,196,3.5f,false));
        assertThrows(IllegalArgumentException.class,()->DesktopBevel.obtain(new Path(),0,1,4f,true));
    }

    @Test public void fractionalCornerCoverageDoesNotCreateStraySharpHighlights() throws Exception {
        Bitmap image=render(196,196,70,true,24);
        int samples=0;
        for(int y=0;y<70;y++) for(int x=0;x<70;x++) {
            double distance=70-Math.hypot(69.5-x,69.5-y);
            if (distance < -.5 || distance > .35) continue;
            int green=Color.green(image.getPixel(PAD+x,PAD+y));
            assertTrue("outside the inset at "+x+","+y+" = "+green,green<58);
            samples++;
        }
        assertTrue(samples>60);
    }

    @Test public void anUnadornedFrameDoesNotRetainTheRecordedRim() throws Exception {
        Paint paint=new Paint();
        var bevel=DesktopBevel.obtain(mask(196,196,62),196,196,3.5f,true);
        bevel.apply(paint);
        RenderNode node=new RenderNode("toggle");
        node.setPosition(0,0,256,256);
        Canvas c=node.beginRecording(256,256);
        c.drawColor(Color.BLUE);
        bevel.draw(c,paint,24,24);
        assertEquals(1,c.getSaveCount());
        node.endRecording();
        assertNotEquals(Color.BLUE,pixels(node,256,256).getPixel(122,25));
        node.beginRecording(256,256).drawColor(Color.BLUE);
        node.endRecording();
        assertEquals(Color.BLUE,pixels(node,256,256).getPixel(122,25));
    }
}
