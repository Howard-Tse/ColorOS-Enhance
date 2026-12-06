package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Shader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaWaveArtworkTest {
    @Test public void theLatestArtworkIsDelayedWithoutRestartingTheClockForEquivalentUpdates() {
        var looper = android.os.Looper.getMainLooper();
        var timer = org.robolectric.Shadows.shadowOf(looper);
        var transition = new MediaWaveArtworkTransition(new android.os.Handler(looper), () -> {});
        var red = Bitmap.createBitmap(new int[]{Color.RED}, 1, 1, Bitmap.Config.ARGB_8888);
        var blue = Bitmap.createBitmap(new int[]{Color.BLUE}, 1, 1, Bitmap.Config.ARGB_8888);
        transition.update(red, false);
        transition.update(blue, true);
        timer.idleFor(java.time.Duration.ofMillis(100));
        transition.update(blue.copy(Bitmap.Config.ARGB_8888, false), true);
        assertSame(red, transition.displayed());
        timer.idleFor(java.time.Duration.ofMillis(80));
        assertSame(blue, transition.displayed());

        transition.update(red, true);
        transition.update(null, false);
        timer.idleFor(java.time.Duration.ofMillis(200));
        assertNull(transition.displayed());
    }

    @Test public void blackArtworkIsReadableAndStillFollowsDrawableFade() {
        var cover = Bitmap.createBitmap(new int[]{Color.BLACK}, 1, 1, Bitmap.Config.ARGB_8888);
        Bitmap texture = MediaWaveArtwork.prepare(cover);
        var surface = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(surface);
        var paint = new Paint();
        paint.setShader(new BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(255);
        canvas.drawRect(0, 0, 1, 1, paint);
        float steady = Color.luminance(surface.getPixel(0, 0));
        assertTrue(steady >= .10f);

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(128);
        canvas.drawRect(0, 0, 1, 1, paint);
        float fading = Color.luminance(surface.getPixel(0, 0));
        assertTrue(fading > 0 && fading < steady);

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(0);
        canvas.drawRect(0, 0, 1, 1, paint);
        assertEquals(Color.BLACK, surface.getPixel(0, 0));
    }

    @Test public void darkBlueArtworkStaysBlueAndBrightArtworkRetainsItsColor() {
        var cover = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        cover.eraseColor(Color.rgb(20, 22, 36));
        int blue = MediaWaveArtwork.prepare(cover).getPixel(48, 48);
        assertTrue(Color.luminance(blue) >= .10f);
        assertTrue(Color.blue(blue) > Color.green(blue) && Color.green(blue) > Color.red(blue));
        cover.eraseColor(Color.rgb(7, 170, 230));
        assertEquals(Color.rgb(20, 170, 230), MediaWaveArtwork.prepare(cover).getPixel(48, 48));
    }

    @Test public void shadowLiftPreservesArtworkOpacityAndSkipsEmptyArtwork() {
        var cover = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        cover.eraseColor(Color.argb(160, 25, 28, 50));
        int corrected = MediaWaveArtwork.prepare(cover).getPixel(48, 48);
        assertEquals(160, Color.alpha(corrected));
        assertTrue(Color.blue(corrected) > Color.red(corrected));
        cover.eraseColor(Color.TRANSPARENT);
        assertNull(MediaWaveArtwork.prepare(cover));
    }

    @Test public void artworkRetainsDifferentColorsAndSoftensTheSeamBetweenThem() {
        var cover = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < cover.getHeight(); y++) for (int x = 0; x < cover.getWidth(); x++) {
            cover.setPixel(x, y, x < 48 ? Color.RED : Color.BLUE);
        }
        Bitmap artwork = MediaWaveArtwork.prepare(cover);
        int middleY = artwork.getHeight() / 2;
        int left = artwork.getPixel(0, middleY);
        int right = artwork.getPixel(artwork.getWidth() - 1, middleY);
        int seam = artwork.getPixel(artwork.getWidth() / 2, middleY);
        assertTrue(Color.red(left) > Color.red(seam));
        assertTrue(Color.blue(right) > Color.blue(seam));
        assertTrue(Color.red(seam) > Color.red(right));
        assertTrue(Color.blue(seam) > Color.blue(left));
        assertFalse(cover.isRecycled());
    }

    @Test public void wideArtworkUsesItsCenterAndTheBarsShareAnUndistortedTexture() {
        var cover = Bitmap.createBitmap(96, 24, Bitmap.Config.ARGB_8888);
        cover.eraseColor(Color.RED);
        var paint = new Paint();
        paint.setColor(Color.rgb(32, 170, 200));
        new Canvas(cover).drawRect(36, 0, 60, 24, paint);
        Bitmap square = MediaWaveArtwork.prepare(cover);
        assertEquals(96, square.getWidth());
        assertEquals(paint.getColor(), square.getPixel(32, 32));
        assertEquals(paint.getColor(), square.getPixel(63, 63));
        assertEquals(44, MediaWaveArtwork.textureSide(40, 20), .001f);
        assertEquals(33, MediaWaveArtwork.textureSide(12, 30), .001f);
    }
}
