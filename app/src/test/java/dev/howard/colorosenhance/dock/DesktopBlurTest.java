package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import dev.howard.colorosenhance.glass.GlassMaterial;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="480dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopBlurTest {
    private final View wallpaper = new View(RuntimeEnvironment.getApplication());
    private final DesktopBlur source = new DesktopBlur(wallpaper);
    private final DesktopBlur.Pass pass = new DesktopBlur.Pass();
    private final GlassMaterial optics = DockCompositor.material(new DockConfig(Map.of()),3,DockTone.LIGHT_MODE);

    private Bitmap render(int w, int h, float radius, float localAlpha, boolean text) throws Exception {
        return renderAt(w,h,radius,localAlpha,text,0);
    }

    private Bitmap renderAt(int w, int h, float radius, float localAlpha, boolean text, int left) throws Exception {
        pass.update(source,wallpaper,left,0,localAlpha);
        return draw(w,h,radius,text,left);
    }

    private Bitmap draw(int w,int h,float radius,boolean text,int left) throws Exception {
        var node = new RenderNode("blur");
        node.setPosition(0,0,w,h);
        var canvas = node.beginRecording(w,h);
        canvas.translate(-left,0);
        pass.draw(canvas,left,0,optics,new GlassMaterial.Shape(w,h,radius,w==285 ? 2 : 2.6f),null);
        canvas.translate(left,0);
        if (text) {
            var paint = new Paint();
            paint.setColor(Color.RED);
            canvas.drawRect(w/2f-8,h/2f-8,w/2f+8,h/2f+8,paint);
        }
        node.endRecording();
        var render = android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void aNewMarkerHasAnInWindowBevelUntilItIsConfirmed() throws Exception {
        source.clear();
        assertTrue(pass.updatePreview(source,wallpaper,1,false));
        var first=draw(196,196,60,false,0);
        assertTrue(pass.drawn());
        assertTrue(Color.alpha(first.getPixel(98,1))>Color.alpha(first.getPixel(98,98)));
        assertEquals(0,Color.alpha(first.getPixel(0,0)));
        Object shader=org.robolectric.util.ReflectionHelpers.getField(pass,"shader");
        assertTrue(pass.updatePreview(source,wallpaper,1,true));
        assertFalse(pass.drawn());
        assertEquals(0,draw(196,196,60,false,0).getPixel(98,1));
        assertFalse(pass.updatePreview(source,wallpaper,1,true));
        pass.updatePreview(source,wallpaper,.5f,false);
        var next=draw(196,196,60,false,0);
        assertSame(shader,org.robolectric.util.ReflectionHelpers.getField(pass,"shader"));
        assertEquals(.5f*Color.alpha(first.getPixel(98,1)),Color.alpha(next.getPixel(98,1)),2);
        installPaper();
        pass.updatePreview(source,wallpaper,1,false);
        draw(196,196,60,false,0);
        assertNotSame(shader,org.robolectric.util.ReflectionHelpers.getField(pass,"shader"));
    }

    private Bitmap installPaper() {
        wallpaper.layout(0,0,1080,2376);
        var bitmap = Bitmap.createBitmap(270,594,Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(12,43,156));
        wallpaper.setBackground(new BitmapDrawable(wallpaper.getResources(),bitmap));
        source.read(wallpaper);
        return bitmap;
    }

    @Test public void sameWallpaperPassFollowsNativeAlphaAndLeavesForegroundAndCornersAlone() throws Exception {
        installPaper();
        for (int[] size : new int[][]{{196,196,60},{514,196,62},{196,514,62},{285,105,52},{960,1386,90}}) {
            int w=size[0], h=size[1];
            var output=render(w,h,size[2],1,true);
            assertEquals(0,Color.alpha(output.getPixel(1,1)));
            assertEquals(0,Color.alpha(output.getPixel(w-2,h-2)));
            assertEquals(Color.RED,output.getPixel(w/2,h/2));
            int body=output.getPixel(w/2,h/3);
            assertTrue("missing glass "+w,Color.alpha(body)>230);
            assertTrue(Color.blue(body)>Color.red(body)+60);
            assertNotEquals(body,output.getPixel(w/2,1));
        }
        for (float amount : new float[]{.75f,.50f,.12f,0f,.4f,1f}) {
            wallpaper.setAlpha(amount);
            source.read(wallpaper);
            var frame=render(196,196,60,.5f,false);
            assertEquals(255*amount*.5f,Color.alpha(frame.getPixel(98,98)),2);
        }
    }

    @Test public void aMovingPlateSamplesTheWallpaperAtItsCurrentPosition() throws Exception {
        Bitmap bitmap=installPaper();
        Paint paint=new Paint();
        paint.setColor(Color.RED);
        new android.graphics.Canvas(bitmap).drawRect(135,0,270,594,paint);
        for (int left : new int[]{0,700,0}) {
            int pixel=renderAt(285,105,52,1,false,left).getPixel(142,52);
            if (left==0) assertTrue(Color.blue(pixel)>Color.red(pixel)+60);
            else assertTrue(Color.red(pixel)>Color.blue(pixel)+60);
            assertFalse(pass.update(source,wallpaper,left,0,1));
        }
    }

    @Test public void removalOrRecyclingNeverPaintsAPreviousWallpaper() throws Exception {
        Bitmap paper=installPaper();
        assertTrue(Color.alpha(render(196,196,60,1,false).getPixel(98,98))>200);
        assertFalse(pass.update(source,wallpaper,0,0,1));
        paper.recycle();
        source.read(wallpaper);
        assertTrue(pass.update(source,wallpaper,0,0,1));
        var rim=render(196,196,60,1,false);
        assertTrue(Color.alpha(rim.getPixel(98,98))<20);
        assertTrue(Color.alpha(rim.getPixel(98,1))>Color.alpha(rim.getPixel(98,98)));
        source.clear();
        assertTrue(pass.update(source,wallpaper,0,0,1));
        assertFalse(pass.update(source,wallpaper,0,0,1));
        assertEquals(0,render(196,196,60,1,false).getPixel(98,1));
    }

    @Test public void unavailableTextureUsesAContinuousRimWithoutCoveringContent() throws Exception {
        wallpaper.setBackground(new ColorDrawable(Color.BLACK));
        wallpaper.layout(0,0,1080,2376);
        source.read(wallpaper);
        var output=render(285,105,52,1,true);
        assertEquals(0,Color.alpha(output.getPixel(0,0)));
        assertTrue(Color.alpha(output.getPixel(142,1))>20);
        assertEquals(Color.RED,output.getPixel(142,52));
        assertEquals(0,DesktopBlur.systemAlpha(0));
        assertEquals(0,DesktopBlur.systemAlpha(Float.NaN));
        assertEquals(0,DesktopBlur.systemAlpha(-1));
        assertTrue(DesktopBlur.systemAlpha(2/180f)<20);
        assertTrue(DesktopBlur.systemAlpha(.125f)>128);
        for (int i=1;i<=180;i++) {
            int delta=DesktopBlur.systemAlpha(i/180f)-DesktopBlur.systemAlpha((i-1)/180f);
            assertTrue(delta>=0 && delta<=9);
        }
        assertEquals(255,DesktopBlur.systemAlpha(1));
    }

    private static Bitmap cached;
    public static Bitmap getStaticWallpaperBlurBitmap() { return cached; }

    @Test public void windowBlurKeepsTheBevelWhileReleasingTheCachedBody() throws Exception {
        org.robolectric.util.ReflectionHelpers.setField(source,"wallpaper",
                DesktopBlurTest.class.getMethod("getStaticWallpaperBlurBitmap"));
        try {
            cached=installPaper();
            for (float depth : new float[]{1,.5f,.08f,.03f,0}) {
                source.readSystem(depth);
                var frame=render(196,196,60,1,false);
                assertEquals(255*depth,Color.alpha(frame.getPixel(98,98)),2);
                int rim=Color.alpha(frame.getPixel(98,1));
                if (depth>0) assertTrue(rim>0);
                else assertEquals(0,rim);
            }
            cached=Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888);
            source.readSystem(1);
            var fallback=render(196,196,60,1,false);
            assertTrue(Color.alpha(fallback.getPixel(98,98))<20);
        } finally { cached=null; }
    }
}
