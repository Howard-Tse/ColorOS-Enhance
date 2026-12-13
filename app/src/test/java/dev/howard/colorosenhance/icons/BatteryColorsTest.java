package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.howard.batterypercentweight.TypographySettings;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Collection;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BatteryColorsTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private final IconStyles ios = IconStyles.STOCK.preset(true);
    private final TypographySettings settings = TypographySettings.defaults();
    private final RectF box = new RectF(0, 0, 320, 150);

    private Bitmap render(int background, int tint, int level, boolean charging, boolean saver, BatteryColors colors) {
        var image = Bitmap.createBitmap(320, 150, Bitmap.Config.ARGB_8888);
        image.eraseColor(background);
        var canvas = new Canvas(image);
        assertTrue(art.battery(app, canvas, ios, box, tint, level, charging, saver, settings, colors));
        assertEquals(1, canvas.getSaveCount());
        return image;
    }

    private static int count(Bitmap image, int left, int right, int color) {
        int hits = 0;
        for (int y = 24; y < 126; y++) for (int x = left; x < right; x++)
            if (image.getPixel(x,y) == color) hits++;
        return hits;
    }

    @Test public void cutoutShowsActualBackgroundAcrossFillBoundaryAndOnlyInsideGlyphs() {
        for (int tint : new int[]{Color.BLACK, Color.WHITE, 0x80ffffff}) {
            for (int background : new int[]{Color.TRANSPARENT, 0xff2393af, 0xff9e4537}) {
                var image = render(background, tint, 50, false, false, null);
                assertTrue(count(image, 45, 144, background) > 700);
                assertTrue(count(image, 146, 242, background) > 700);
                assertNotEquals(background, image.getPixel(28, 75));
                assertNotEquals(background, image.getPixel(266, 75));
                assertEquals(background, image.getPixel(295, 75));
                assertEquals(background, image.getPixel(0, 0));
                image.recycle();
            }
        }
    }

    @Test public void coloredStatesUseSolidInkAcrossBothHalvesOnBothThemes() {
        for (int tint : new int[]{Color.BLACK, Color.WHITE}) {
            for (boolean saver : new boolean[]{false,true}) {
                var charging = render(Color.TRANSPARENT,tint, 36, true, saver, null);
                assertTrue(count(charging, 25, 102, Color.WHITE) > 300);
                assertTrue(count(charging, 110, 195, Color.WHITE) > 300);
                assertTrue(count(charging, 206, 264, Color.WHITE) > 300);
                assertEquals(0xff30d158, charging.getPixel(15,75));
                assertEquals(77, Color.alpha(charging.getPixel(280,75)));
                charging.recycle();
            }
            var low = render(Color.TRANSPARENT,tint,20,false,false,null);
            assertTrue(count(low, 50, 244, Color.WHITE) > 1000);
            assertEquals(0xffff453a,low.getPixel(15,75));
            assertEquals(77,Color.alpha(low.getPixel(280,75)));
            var saver = render(Color.TRANSPARENT,tint,50,false,true,null);
            assertTrue(count(saver, 48, 143, Color.BLACK) > 750);
            assertTrue(count(saver, 150, 240, Color.BLACK) > 750);
            assertEquals(0xffffcc00,saver.getPixel(15,75));
            assertEquals(tint == Color.BLACK ? 51 : 128,Color.alpha(saver.getPixel(280,75)));
            low.recycle();
            saver.recycle();
        }
    }

    @Test public void dissolveReplacesInkInsteadOfShowingFillUnderTheDigits() {
        var motion = new BatteryColors.Motion();
        motion.update("normal",Color.WHITE,0,0,1);
        assertFalse(motion.moving());
        motion.update("charging",Color.WHITE,0,1000,1);
        motion.update("charging",Color.WHITE,0,1100,1);
        var halfway = motion.colors();
        assertEquals(0x80ffffff,halfway.digits());
        assertEquals(.5f,halfway.bolt(),.001);
        var image = render(Color.TRANSPARENT,Color.WHITE,50,true,false,halfway);
        assertTrue(count(image,55,140,0x80ffffff) > 300);
        assertTrue(count(image,151,214,0x80ffffff) > 300);
        image.recycle();
        motion.update("lowpower",Color.WHITE,0,1100,1);
        assertEquals(halfway,motion.colors());
        motion.update("lowpower",Color.WHITE,0,1300,1);
        assertFalse(motion.moving());
        assertEquals(Color.BLACK,motion.colors().digits());
    }

    @Test public void nativeProgressAndReversalAreImmediateAndDoNotStartAnotherAnimation() {
        var motion = new BatteryColors.Motion();
        for (float value : new float[]{0,.25f,.8f,.6f,.1f,0,.3f,1}) {
            motion.update("normal",Color.GRAY,value,1010,1);
            assertEquals(BatteryColors.resolve("normal",Color.GRAY,value),motion.colors());
            assertFalse(motion.moving());
        }
        var end = motion.colors();
        motion.update("normal",0x80888888,1,1200,1);
        assertSame(end,motion.colors());
        motion.update("normal",Color.WHITE,0,1300,1);
        assertTrue(motion.moving());
        motion.update("normal",Color.WHITE,0,1400,1);
        assertNotEquals(end,motion.colors());
        motion.update("normal",Color.BLACK,1,1410,0);
        assertFalse(motion.moving());
        assertEquals(Color.BLACK,motion.colors().fill());
    }

    public static boolean inAreas(Collection<?> areas, View host) { return areas.contains(host); }

    @Test public void shadeInkOverridesStaleAppIntensityButKeepsNativeProgress() {
        assertEquals(0, BatteryColors.appliedDark(0xccffffff, 1), 0);
        assertEquals(1, BatteryColors.appliedDark(0xe6000000, 0), 0);
        assertEquals(.4f, BatteryColors.appliedDark(0xe6959595, .4f), 0);
        assertEquals(.5f, BatteryColors.appliedDark(0xcf808080, 1), .005f);
        assertEquals(.5f, BatteryColors.appliedDark(0xcf808080, Float.NaN), .005f);
    }

    @Test public void endpointFallbackCompletesAndReversesFromTheDisplayedFrame() {
        var motion = new BatteryColors.Motion();
        motion.update("normal",Color.BLACK,1,0,1);
        motion.update("normal",Color.WHITE,0,10,1);
        motion.update("normal",Color.WHITE,0,110,1);
        var half = motion.colors();
        assertEquals(128, Color.red(half.fill()));
        assertEquals(0, Color.alpha(half.digits()));
        motion.update("normal",Color.BLACK,1,110,1);
        assertEquals(half, motion.colors());
        motion.update("normal",Color.BLACK,1,310,1);
        assertFalse(motion.moving());
        assertEquals(Color.BLACK, motion.colors().fill());
        motion.update("normal",Color.WHITE,0,400,1);
        motion.update("normal",0xffaaaaaa,.35f,410,1);
        assertFalse(motion.moving());
        assertEquals(0xffaaaaaa, motion.colors().fill());
    }

    @Test public void batteryIntensityUsesItsOwnTintRegion() throws Exception {
        var view = new View(app);
        var method = getClass().getMethod("inAreas",Collection.class,View.class);
        assertEquals(.65f,StatusStyleHooks.batteryDark(method,List.of(view),view,.65f),0);
        assertEquals(0f,StatusStyleHooks.batteryDark(method,List.of(new View(app)),view,.65f),0);
        assertEquals(.3f,StatusStyleHooks.batteryDark(null,List.of(),view,.3f),0);
        assertTrue(Float.isNaN(StatusStyleHooks.batteryDark(null,List.of(view),view,.3f)));
    }

    @Test public void previewAndLiveRendererMatchOnTintedBackgrounds() throws Exception {
        var preview = new IconPreviewRenderer(app, settings);
        var grid = Bitmap.createBitmap(1080, 720, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(grid);
        int row = 0;
        for (String state : List.of("normal","low","charging","lowpower")) {
            int col = 0;
            for (int bg : new int[]{0xfffafafa, 0xff191919, 0xff21485b}) {
                int tint = col == 0 ? Color.BLACK : Color.WHITE;
                int level = switch(state) {case "low" -> 15; case "charging" -> 86; case "lowpower" -> 42; default -> 68;};
                var direct = render(bg,tint,level,state.equals("charging"),state.equals("lowpower"),null);
                var sample = Bitmap.createBitmap(320,150,Bitmap.Config.ARGB_8888);
                sample.eraseColor(bg);
                preview.mark(ios,"battery",state,level,false).draw(new Canvas(sample),box,tint);
                assertTrue(state,sample.sameAs(direct));
                canvas.save();
                canvas.clipRect(col*360,row*180,col*360+360,row*180+180);
                canvas.drawColor(bg);
                canvas.drawBitmap(sample,col*360+20,row*180+15,null);
                canvas.restore();
                direct.recycle();
                sample.recycle();
                col++;
            }
            row++;
        }
        File dir = new File("build/status-battery-blend");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try(var stream = new FileOutputStream(new File(dir, "battery-grid.png"))) {
            assertTrue(grid.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
        grid.recycle();
    }
}
