package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36, application=android.app.Application.class)
public class NativeFlashlightBeamTest {
    @Test public void recognizesOnlyTheNativeFlashlightCompositions() {
        assertTrue(NativeFlashlightBeam.supportedRange(0f, 14.99f));
        assertTrue(NativeFlashlightBeam.supportedRange(22f, 36.99f));
        assertFalse(NativeFlashlightBeam.supportedRange(0f, 0f));
        assertFalse(NativeFlashlightBeam.supportedRange(0f, 38f));
        assertFalse(NativeFlashlightBeam.supportedRange(22f, Float.NaN));
    }

    @Test public void beamTracksTheCardTopWhileTheTorchApertureStaysFixed() {
        var art = new RectF(40f, 52f, 184f, 220f);
        assertNull(NativeFlashlightBeam.beamBounds(art, 52f));
        assertEquals(new RectF(40f, 12f, 184f, 124f), NativeFlashlightBeam.beamBounds(art, 12f));
        assertEquals(new RectF(40f, 0f, 184f, 124f), NativeFlashlightBeam.beamBounds(art, 0f));
        assertNull(NativeFlashlightBeam.beamBounds(art, 56f));
        assertNull(NativeFlashlightBeam.beamBounds(art, 51.9f));
    }

    @Test public void beamFillsTheActualGapOnceEvenWhenSeveralOptionsGrowTheCard() {
        var art = new RectF(0, 71, 252, 365);
        assertEquals(new RectF(0, 0, 252, 197), NativeFlashlightBeam.beamBounds(art, 0));
        assertEquals(new RectF(0, 35, 252, 197), NativeFlashlightBeam.beamBounds(art, 35));
        art.offset(0, -71);
        assertNull(NativeFlashlightBeam.beamBounds(art, 0));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void lightReachesJustInsideTheCurvedEdgeWithoutBleedingOutside() {
        var clip = new Path();
        clip.addRoundRect(0, 0, 100, 100, 25, 25, Path.Direction.CW);
        var image = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(image);
        assertTrue(NativeFlashlightBeam.clipToViewport(canvas, clip, new RectF(0, 0, 70, 55)));
        canvas.drawColor(Color.WHITE);

        assertEquals(0, Color.alpha(image.getPixel(0, 5)));
        assertEquals(255, Color.alpha(image.getPixel(3, 19)));
        assertEquals(255, Color.alpha(image.getPixel(9, 9)));
        assertEquals(255, Color.alpha(image.getPixel(50, 2)));
        assertEquals(255, Color.alpha(image.getPixel(50, 43)));
        assertEquals(0, Color.alpha(image.getPixel(72, 30)));
        assertEquals(0, Color.alpha(image.getPixel(50, 56)));
    }
}
