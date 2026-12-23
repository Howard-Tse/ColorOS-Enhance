package dev.howard.colorosenhance.navigation;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BackGestureMaskTest {
    @Test public void bothEdgesHaveFractionalCoverageAndNoRectangularSpill() {
        var coverage = new BackGestureMask();
        for (boolean right : new boolean[]{false, true}) {
            float edge = right ? 100f : 0f;
            float inner = right ? 41.5f : 58.5f;
            var mask = new Path();
            mask.moveTo(edge, 10.25f);
            mask.cubicTo(edge, 52.5f, inner, 53, inner, 100.5f);
            mask.cubicTo(inner, 148, edge, 149, edge, 190.75f);
            mask.close();
            var bounds = new RectF();
            mask.computeBounds(bounds, true);
            int generation = mask.getGenerationId();
            for (boolean stable : new boolean[]{true, false}) {
                var texture = new ColorDrawable(Color.WHITE);
                if (stable) texture.setBounds(0, 0, 100, 200);
                else texture.setBounds(right ? 41 : 0, 10, right ? 100 : 59, 191);
                var bitmap = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.BLACK);
                var canvas = new Canvas(bitmap);
                int saved = canvas.getSaveCount();
                coverage.draw(canvas, texture, mask, bounds);
                assertEquals(saved, canvas.getSaveCount());
                assertEquals(generation, mask.getGenerationId());
                assertEquals(Color.WHITE, bitmap.getPixel(right ? 86 : 13, 100));
                assertEquals(Color.BLACK, bitmap.getPixel(right ? 50 : 49, 23));
                assertEquals(Color.BLACK, bitmap.getPixel(right ? 97 : 2, 195));
                int softenedRows = 0;
                for (int y = 11; y < 190; y++) {
                    boolean softened = false;
                    for (int x = 0; x < 100; x++) {
                        int pixel = bitmap.getPixel(x, y);
                        assertEquals(255, Color.alpha(pixel));
                        if (Color.red(pixel) > 0 && Color.red(pixel) < 255) softened = true;
                    }
                    if (softened) softenedRows++;
                }
                assertTrue("soft edge rows=" + softenedRows, softenedRows > 140);
            }
        }
    }
}
