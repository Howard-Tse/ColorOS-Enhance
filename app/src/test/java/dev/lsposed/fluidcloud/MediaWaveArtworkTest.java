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

    @Test public void aBlackCoverStaysReadableAtNativeOpacityAndCanStillFade() {
        var cover = Bitmap.createBitmap(new int[]{Color.BLACK}, 1, 1, Bitmap.Config.ARGB_8888);
        Bitmap artwork = MediaWaveArtwork.prepare(cover);
        Bitmap texture = MediaWaveArtwork.brightenForBlack(artwork, 204);
        var surface = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(surface);
        var paint = new Paint();
        paint.setShader(new BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(204);
        canvas.drawRect(0, 0, 1, 1, paint);
        float steady = Color.luminance(surface.getPixel(0, 0));
        assertTrue(steady >= .10f);

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(102);
        canvas.drawRect(0, 0, 1, 1, paint);
        float fading = Color.luminance(surface.getPixel(0, 0));
        assertTrue(fading > 0 && fading < steady);

        surface.eraseColor(Color.BLACK);
        paint.setAlpha(0);
        canvas.drawRect(0, 0, 1, 1, paint);
        assertEquals(Color.BLACK, surface.getPixel(0, 0));
    }

    @Test public void liftsShadowsWithoutFlatteningThemOrChangingBrightColors() {
        int dark = Color.rgb(46, 46, 46);
        int shadow = Color.rgb(64, 64, 64);
        int blueShadow = Color.rgb(56, 66, 113);
        int bright = Color.rgb(230, 210, 160);
        var artwork = Bitmap.createBitmap(new int[]{dark, shadow, blueShadow, bright}, 4, 1, Bitmap.Config.ARGB_8888);
        Bitmap texture = MediaWaveArtwork.brightenForBlack(artwork, 204);
        assertTrue(Color.red(texture.getPixel(0, 0)) > Color.red(dark));
        assertTrue(Color.red(texture.getPixel(1, 0)) > Color.red(texture.getPixel(0, 0)));
        int blue = texture.getPixel(2, 0);
        assertTrue(Color.blue(blue) > Color.green(blue) && Color.green(blue) > Color.red(blue));
        assertEquals(bright, texture.getPixel(3, 0));
        assertEquals(dark, artwork.getPixel(0, 0));
    }

    @Test public void artworkRetainsDifferentColorsAndSoftensTheSeamBetweenThem() {
        var cover = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < cover.getHeight(); y++) for (int x = 0; x < cover.getWidth(); x++) {
            cover.setPixel(x, y, x < 24 ? Color.RED : Color.BLUE);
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
}
