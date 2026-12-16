package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import com.howard.batterypercentweight.TypographySettings;
import java.io.File;
import java.io.FileOutputStream;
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
public class StatusTypeRenderingTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private final IconStyles ios = IconStyles.STOCK.preset(true);

    private static IconStyles.Lettering style(int weight) {
        return new IconStyles.Lettering(100, weight, 0, 0, 100, 0);
    }

    @Test public void widthAdjustmentAddsPointsToEachLabelWithoutChangingHeightOrBaseline() {
        var preview = new IconPreviewRenderer(app, TypographySettings.defaults());
        var plusTen = new IconStyles.Lettering(100,590,0,0,100,0,10);
        var labels = java.util.Map.of("5G",110, "4G",110, "5GA",92, "5G+",96, "5GUC",96,
                "5GUW",96, "LTE+",86, "5G++",86, "1x",100);
        labels.forEach((label, width) -> {
            var original = art.text.line(app, label, ios.lettering());
            var adjusted = art.text.line(app, label, plusTen);
            var manual = art.text.line(app, label, new IconStyles.Lettering(100,590,width,0,100,0,-20));
            assertTrue(label, adjusted.width() > original.width());
            assertEquals(label, manual.width(), adjusted.width(), .001);
            assertEquals(label, original.height(), adjusted.height(), 0);
            assertEquals(label, original.secondY(), adjusted.secondY(), 0);
            assertEquals(label, original.secondHeight(), adjusted.secondHeight(), 0);
            var sample = preview.mark(ios.withLettering(plusTen), "network", label, 0, false);
            assertEquals(label, adjusted.width(), sample.aspect() * sample.height(), .001);
        });
        var narrow = new IconStyles.Lettering(100,590,0,0,100,0,-20);
        var wide = new IconStyles.Lettering(100,590,0,0,100,0,30);
        var widest = new IconStyles.Lettering(100,590,150,0,100,0);
        for (String label : IconStyles.TYPES) {
            var normal = art.text.line(app, label, ios.lettering());
            assertTrue(label, art.text.line(app, label, narrow).width() < normal.width());
            var expanded = art.text.line(app, label, wide);
            assertTrue(label, expanded.width() > normal.width());
            assertTrue(label, art.text.line(app, label, widest).width() > expanded.width());
        }
    }

    @Test public void heavyFiveHasFlatTerminalsAndNoSyntheticRoundCaps() {
        for (int weight : new int[]{700, 800, 900, 1000}) {
            var line = art.text.line(app, "5GA", style(weight));
            int h = 160;
            float w = line.width() * h / line.height();
            var bitmap = Bitmap.createBitmap((int) Math.ceil(w), h, Bitmap.Config.ARGB_8888);
            line.draw(new Canvas(bitmap), new RectF(0,0,w,h), Color.WHITE);
            // Examine only the end of the top bar of 5. A round cap recedes
            // by several pixels on its first and last rows at this scale.
            int top = h, bottom = 0, right = 0;
            for (int y = 0; y < h/3; y++) for (int x = 56; x < 102; x++) {
                if (Color.alpha(bitmap.getPixel(x,y)) < 128) continue;
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                right = Math.max(right, x);
            }
            assertTrue("No top bar at " + weight, bottom - top > 12);
            assertTrue("Upper corner at " + weight, Color.alpha(bitmap.getPixel(right-1, top+1)) > 200);
            assertTrue("Lower corner at " + weight, Color.alpha(bitmap.getPixel(right-1, bottom-1)) > 200);
            bitmap.recycle();
        }
    }

    @Test public void terminalFollowsTrackUntilFullAndCompositesExactlyOnce() {
        var settings = TypographySettings.defaults();
        var bitmap = Bitmap.createBitmap(320,150,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        var box = new RectF(0,0,320,150);
        for (boolean digits : new boolean[]{true,false}) for (int tint : new int[]{Color.WHITE,Color.BLACK,0x80ffffff,0x80000000}) {
            var config = ios.flag(IconStyles.Flag.NUMBER, digits);
            for (int state = 0; state < 5; state++) {
                bitmap.eraseColor(Color.TRANSPARENT);
                int level = state == 0 ? 15 : state == 1 ? 100 : 62;
                assertTrue(art.battery(app,canvas,config,box,tint,level,state==2,state==3,settings));
                int terminal = bitmap.getPixel(306,75);
                float opacity = switch (state) {
                    case 1 -> 1f;
                    case 3 -> Color.red(tint) == 0 ? .2f : .5f;
                    case 4 -> Color.red(tint) == 0 ? .3f : .5f;
                    default -> .3f;
                };
                assertEquals(Math.round(opacity * Color.alpha(tint)), Color.alpha(terminal), 1f);
                assertEquals(bitmap.getPixel(282,75), terminal);
                // The flat edge of the 1.75 pt circular segment starts at x=30.25.
                assertEquals(0, Color.alpha(bitmap.getPixel(301,56)));
                assertEquals(terminal, bitmap.getPixel(304,56));
                assertEquals(0, Color.alpha(bitmap.getPixel(318,56)));
                assertEquals(0, Color.alpha(bitmap.getPixel(295,75)));
            }
        }
        bitmap.recycle();
    }

    @Test public void lightAndDarkSamplesAcrossWeights() throws Exception {
        var image = Bitmap.createBitmap(840, 660, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(image);
        var p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(20);
        var settings = TypographySettings.defaults();
        int y = 54;
        for (int weight : new int[]{400, 590, 700, 800, 900, 1000}) {
            int color = weight == 400 || weight == 590 || weight == 700 ? Color.BLACK : Color.WHITE;
            p.setColor(color == Color.BLACK ? Color.WHITE : 0xff111114);
            canvas.drawRect(0,y-54,840,y+56,p);
            p.setColor(color);
            canvas.drawText(Integer.toString(weight),16,y+6,p);
            int x = 76;
            for (var text : new String[]{"5GA", "4G", "LTE", "5G+", "5GUW"}) {
                var line = art.text.line(app, text, style(weight));
                float w = line.width() * 38 / line.height();
                assertTrue(text, w > 34 && w < 146);
                line.draw(canvas, new RectF(x,y-19,x+w,y+19),color);
                x += 127;
            }
            assertTrue(art.battery(app,canvas,ios,new RectF(694,y-30,822,y+30),color,
                    weight == 1000 ? 100 : 62,weight == 700 || weight == 900,false,settings));
            y += 110;
        }
        File dir = new File("build/status-battery-type");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (var stream = new FileOutputStream(new File(dir, "weights.png"))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
        image.recycle();
    }
}
