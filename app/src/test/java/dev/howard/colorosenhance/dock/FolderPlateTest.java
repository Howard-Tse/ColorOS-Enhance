package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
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
public class FolderPlateTest {
    private final FrameLayout root = new FrameLayout(RuntimeEnvironment.getApplication()) {
        @Override protected void dispatchDraw(Canvas canvas) {
            // Model a cached pager. No folder dispatchDraw callback is needed.
            Paint icon=new Paint();
            icon.setColor(Color.RED);
            canvas.drawRect(110,140,300,330,icon);
            canvas.drawCircle(480,1340,9,icon);
        }
    };
    private final DesktopBlur blur = new DesktopBlur(root);
    private final GlassMaterial material = DesktopLens.folderMaterial(3);
    private final FolderPlate plate = new FolderPlate(root,material,new GlassMaterial.Shape(960,1386,90,2.6f));

    private Bitmap frame(float titleAlpha) throws Exception {
        plate.update(blur,titleAlpha);
        return render();
    }

    private Bitmap render() throws Exception {
        RenderNode node=new RenderNode("folder");
        node.setPosition(0,0,960,1716);
        Canvas canvas=node.beginRecording(960,1716);
        root.draw(canvas);
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,960,1716)).copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void noTextureRequestsTheCompositorEvenEarlyInOpening() {
        root.layout(0,0,960,1716);
        try (var window=FolderPlate.open(root,90,1386)) {
            // This test process lacks the wallpaper permission. Reaching the
            // capability check at 10% verifies there is no late opacity gate.
            assertThrows(NoSuchMethodException.class,()->window.sync(blur,.1f,.1f));
        }
        assertNull(root.getBackground());
    }

    @Test public void movingAndIdleWallpaperStayInOneWindowWithoutACompositor() throws Exception {
        // The test process has neither a SurfaceControl nor the launcher's
        // capture permission. A second layer would fail at construction.
        root.layout(0,0,960,1716);
        View wallpaper=new View(root.getContext());
        wallpaper.layout(0,0,1080,2376);
        try (var window=FolderPlate.open(root,90,1386)) {
            assertTrue(window.matches(root,90,1386));
            assertFalse(window.matches(root,90,1479));
            window.update(blur,.1f);
            for (int color : new int[]{Color.BLUE,Color.GREEN}) {
                Bitmap image=Bitmap.createBitmap(270,594,Bitmap.Config.ARGB_8888);
                image.eraseColor(color);
                wallpaper.setBackground(new BitmapDrawable(root.getResources(),image));
                blur.read(wallpaper);
                for (int i=1;i<=120;i++) window.sync(blur,Math.min(1,i/60f),Math.min(1,i/60f));
                int body=render().getPixel(480,700);
                assertEquals(Color.green(color),Color.green(body),2);
                assertEquals(Color.blue(color),Color.blue(body),2);
                assertTrue(window.ready());
            }
            blur.clear();
            window.update(blur,.6f);
            assertTrue(Color.alpha(render().getPixel(480,1))>8);
        }
        assertNull(root.getBackground());
    }

    @Test public void foldersRetainRefractionAndLightingWithoutTheScatterKernel() {
        var dock=DockCompositor.material(new DockConfig(Map.of()),3,DockTone.LIGHT_MODE);
        assertTrue(dock.lens().softness()*dock.lens().bodyScatter()>0);
        assertEquals(0,material.lens().softness(),0);
        assertEquals(dock.lens().path(),material.lens().path(),0);
        assertEquals(dock.lens().index(),material.lens().index(),0);
        assertEquals(dock.lens().magnification(),material.lens().magnification(),0);
        assertEquals(dock.light(),material.light());
        assertTrue(material.lens().path()>0);
    }

    @Test public void fadeLimitsOpticsTransactionsWithoutChangingEndpoints() {
        int changes=0;
        float previous=0;
        for (int i=0;i<=120;i++) {
            float alpha=i/120f;
            float value=DesktopLens.folderStrength(alpha);
            if (previous!=value) changes++;
            assertTrue(value>=previous);
            assertEquals(alpha,value,1f/64f);
            previous=value;
        }
        assertEquals(1,previous,0);
        assertEquals(32,changes);
    }

    @Test public void idleFolderKeepsItsOwnBackgroundWithoutAWindowBlurSignal() throws Exception {
        root.layout(0,0,960,1716);
        assertTrue(plate.attach());
        assertFalse(blur.active());
        var idle=frame(1);
        assertEquals(1716,plate.getBounds().height());
        int rim=Color.alpha(idle.getPixel(480,1));
        assertTrue(rim>20);
        assertTrue(Color.alpha(idle.getPixel(480,1384))>12);
        assertTrue(Color.alpha(idle.getPixel(480,700))>0);
        assertEquals(0,idle.getPixel(1,1));
        assertEquals(0,idle.getPixel(480,1386));
        assertEquals(0,idle.getPixel(480,1715));
        assertEquals(Color.RED,idle.getPixel(210,260));
        assertEquals(Color.RED,idle.getPixel(480,1340));
        assertEquals(rim*.5,Color.alpha(frame(.5f).getPixel(480,1)),2);
        assertEquals(0,frame(0).getPixel(480,1));
        assertEquals(rim,Color.alpha(frame(1).getPixel(480,1)));
        plate.close();
        assertNull(root.getBackground());
        assertEquals(0,frame(1).getPixel(480,1));
    }

    @Test public void theWallpaperCanDisappearBeforeTheTitleWithoutTakingThePlateWithIt() throws Exception {
        root.layout(0,0,960,1716);
        View wallpaper=new View(root.getContext());
        wallpaper.layout(0,0,1080,2376);
        Bitmap paper=Bitmap.createBitmap(270,594,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.BLUE);
        wallpaper.setBackground(new BitmapDrawable(root.getResources(),paper));
        assertTrue(plate.attach());
        for (float amount : new float[]{1,.5f,.1f,0}) {
            wallpaper.setAlpha(amount);
            blur.read(wallpaper);
            var frame=frame(1);
            assertTrue(Color.alpha(frame.getPixel(480,1))>20);
            assertEquals(Color.RED,frame.getPixel(210,260));
            int body=frame.getPixel(480,700);
            if (amount>0) {
                assertEquals(amount*255,Color.alpha(body),2);
                assertTrue(Color.blue(body)>Color.red(body)+80);
            } else assertTrue(Color.alpha(body)>0 && Color.alpha(body)<20);
        }
        plate.close();
    }

    @Test public void leavesExistingAndSubsequentlyReplacedBackgroundsAlone() {
        var theme=new ColorDrawable(Color.LTGRAY);
        root.setBackground(theme);
        assertFalse(plate.attach());
        plate.close();
        assertSame(theme,root.getBackground());
        root.setBackground(null);
        root.setPadding(3,6,9,12);
        assertTrue(plate.attach());
        assertEquals(3,root.getPaddingLeft());
        assertEquals(12,root.getPaddingBottom());
        root.setBackground(theme);
        plate.update(blur,1);
        plate.close();
        assertSame(theme,root.getBackground());
    }
}
