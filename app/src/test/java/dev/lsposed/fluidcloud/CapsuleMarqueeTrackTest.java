package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.View;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE, qualifiers = "port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CapsuleMarqueeTrackTest {
    @Test public void usesSystemBoundsOrReplacesOnlyTheirWidth() {
        Rect system = new Rect(475, 4, 525, 72);
        assertEquals(new RectF(system), CapsuleMarqueeCutout.screen(system, 0, 3, 1080, 84, true));
        assertEquals(new RectF(464, 4, 536, 72), CapsuleMarqueeCutout.screen(system, 24, 3, 1080, 84, true));
        assertEquals(new Rect(475, 4, 525, 72), system);
        assertNull(CapsuleMarqueeCutout.screen(null, 0, 3, 1080, 84, true));
        assertNull(CapsuleMarqueeCutout.screen(new Rect(), 24, 3, 1080, 84, false));
        assertEquals(new RectF(504, 0, 576, 84), CapsuleMarqueeCutout.screen(null, 24, 3, 1080, 84, true));
    }

    @Test public void mappedCameraFollowsTheProjectedCapsuleAndDisappearsBelowIt() {
        class Surface extends View implements CapsuleMarqueeCutout.Projection {
            final Matrix placement = new Matrix();
            Surface() { super(RuntimeEnvironment.getApplication()); }
            @Override public void capsuleToWindow(View capsule, Matrix matrix) { matrix.set(placement); }
        }
        Surface window = new Surface();
        var view = new View(window.getContext());
        var mapper = new CapsuleMarqueeCutout();
        RectF body = new RectF(0, 0, 150, 28);
        int center = view.getResources().getDisplayMetrics().widthPixels / 2;
        window.placement.setTranslate(center - 75, 0);
        RectF hole = mapper.local(view, window, body, 20);
        assertNotNull(hole);
        assertEquals(65, hole.left, .01f);
        assertEquals(85, hole.right, .01f);
        window.placement.setScale(.5f, .5f);
        window.placement.postTranslate(center - 30, 0);
        hole = mapper.local(view, window, body, 20);
        assertEquals(40, hole.left, .01f);
        assertEquals(80, hole.right, .01f);
        window.placement.setTranslate(center - 75, 200);
        assertNull(mapper.local(view, window, body, 20));
    }

    @Test public void contentKeepsFiveDpBesideTheIconAndNineBesideTheCaption() {
        assertEquals(87, CapsuleMarqueeTrack.fittedWidth(28, 1, 20, 48.3f, 0, 0));
        assertEquals(32, CapsuleMarqueeTrack.fittedWidth(32, 1, 0, 5, 0, 0));
        assertEquals(238, CapsuleMarqueeTrack.fittedWidth(28, 1, 20, 200, 0, 0));
        assertEquals(125, CapsuleMarqueeTrack.fittedWidth(28, 1, 20, 48.3f, 22, 16));
    }

    @Test public void reboundKeepsTheMeasuredGraphemeSplitWhileTheOuterShellOvershoots() {
        class Surface extends View implements CapsuleMarqueeCutout.Projection {
            float extra;
            Surface() { super(RuntimeEnvironment.getApplication()); }
            @Override public void capsuleToWindow(View capsule, Matrix matrix) {
                matrix.setScale(.9993f, .9993f);
                matrix.postTranslate(getResources().getDisplayMetrics().widthPixels / 2f - 243 + extra, 0);
            }
        }
        var surface = new Surface();
        var capsule = new View(surface.getContext());
        capsule.layout(0, 0, 485, 105);
        var body = new RectF(17.5f, 0, 412.5f, 105);
        var mapper = new CapsuleMarqueeCutout();
        RectF hole = mapper.local(capsule, surface, body, 78, true);
        assertNotNull(hole);
        assertEquals(176f, hole.left, .01f);
        assertEquals(254f, hole.right, .01f);
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 42, 84, 126, 168, 180, 200}, 42, 0, null);
        assertEquals(200f, CapsuleMarqueeTrack.create(101.5f, body.right, hole, units, 3.5f).width(), .01f);
        surface.extra = 24;
        RectF displaced = mapper.local(capsule, surface, body, 78, true);
        assertNotNull(displaced);
        assertEquals(191f, displaced.centerX(), 1f);
    }

    @Test public void aShortLineFitsAroundTheCameraWithoutAnExtraCharacterOfPaddingOrMotion() {
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 10, 20, 30, 40, 50}, 10, 0, null);
        int width = units.stationaryWidth(28, 1, 20, new RectF(140, 0, 160, 28), 300, false);
        assertEquals(118, width);
        var track = CapsuleMarqueeTrack.create(29, width - 9, new RectF(49, 0, 69, 28), units, 1);
        assertEquals(50, track.width(), 0);
        assertEquals(-1, CapsuleMarqueeOptions.DEFAULTS.frame(50 - track.width(), 66, 1, 0).delay());
    }

    @Test public void pixelAlignedCameraSplitDoesNotTurnAShortCaptionIntoAMarquee() {
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 42, 84, 126, 168, 180, 200}, 42, 0, null);
        RectF hole = new RectF(597, 0, 675, 105);
        int width = units.stationaryWidth(105, 3.5f, 70, hole, 1272, false);
        assertEquals(450, width);
        hole.offset(-((1272 - width) / 2), 0);
        var track = CapsuleMarqueeTrack.create(101.5f, width - 31.5f, hole, units, 3.5f);
        assertTrue(track.width() >= units.width());
    }

    @Test public void movingIconKeepsTheExtraGapOnTheCaptionSideOfAnOffsetCutout() {
        for (boolean rtl : new boolean[]{false, true}) {
            var units = new CapsuleMarqueeTrack.Units(new float[]{0, 20, 24, 43, 62, 81}, 20, 20, null);
            var hole = new RectF(143, 0, 163, 28);
            int width = units.stationaryWidth(28, 1, 0, hole, 300, rtl);
            hole.offset(-(300 - width) / 2f, 0);
            var track = CapsuleMarqueeTrack.create(rtl ? 9 : 5, width - (rtl ? 5 : 9), hole, units, 1);
            assertEquals(units.width(), track.width(), .01f);
        }
    }

    @Test public void keepsTheIconCombiningMarksAndEmojiSequencesIntactInVisualOrder() {
        TextPaint paint = new TextPaint();
        paint.setTextSize(18);
        String text = "A\u0301中👩‍💻ב";
        for (boolean rtl : new boolean[]{false, true}) {
            var layout = NativeCapsuleMarquee.completeSingleLine(text, paint, rtl, false);
            assertNotNull(layout);
            var units = CapsuleMarqueeTrack.Units.measure(layout, rtl, 18, 1);
            float[] edges = units.edges();
            assertEquals(Arrays.toString(edges), 7, edges.length);
            assertEquals(0, edges[0], 0);
            assertEquals(NativeCapsuleMarquee.visibleLineWidth(layout) + 22, edges[edges.length - 1], .01f);
            assertEquals(18, rtl ? edges[edges.length - 1] - edges[edges.length - 2] : edges[1], .01f);
            for (int i = 1; i < edges.length; i++) assertTrue(edges[i] > edges[i - 1]);
        }
    }

    @Test public void overlappingLanesCrossfadeTheWholeIconWithNoPixelsUnderTheCamera() {
        RectF viewport = new RectF(0, 0, 100, 12);
        RectF hole = new RectF(40, 0, 60, 12);
        var bitmap = Bitmap.createBitmap(100, 12, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        var paint = new Paint();
        paint.setAntiAlias(false);
        paint.setColor(Color.RED);
        CapsuleMarqueeTrack.Strip icon = (first, limit) -> {
            if (first == 0) canvas.drawRect(0, 0, 12, 12, paint);
        };
        for (boolean moving : new boolean[]{false, true}) {
            float[] edges = moving ? new float[]{0, 12, 16, 26, 36, 46, 56, 66, 76, 86} : new float[]{0, 12, 16, 26};
            var units = new CapsuleMarqueeTrack.Units(edges, 12, 12, null);
            var track = CapsuleMarqueeTrack.create(0, 100, hole, units, 1);
            assertEquals(65, track.width(), 0);
            for (int step = -18; step <= 18; step++) {
                bitmap.eraseColor(Color.TRANSPARENT);
                float start = track.seam() - 6 + step / 2f;
                track.draw(canvas, viewport, start, 0, units, icon);
                int total = 0;
                for (int x = 0; x < 100; x++) {
                    int alpha = Color.alpha(bitmap.getPixel(x, 6));
                    if (x >= 40 && x < 60) assertEquals(0, alpha);
                    if (!moving) assertTrue("step " + step + " x=" + x + " alpha=" + alpha, alpha == 0 || alpha == 255);
                    total += alpha;
                }
                assertEquals("step " + step, 12 * 255, total, 12);
                if (moving && step == 0) {
                    assertEquals(128, Color.alpha(bitmap.getPixel(32, 6)), 1);
                    assertEquals(128, Color.alpha(bitmap.getPixel(67, 6)), 1);
                }
            }
        }
        bitmap.recycle();
    }

    @Test public void forwardAndReverseLoopsKeepBothSidesInSyncThroughTheWrap() {
        RectF viewport = new RectF(0, 0, 100, 8);
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 10, 20, 30, 40, 50, 60, 70, 80, 90}, 10, 0, null);
        var track = CapsuleMarqueeTrack.create(0, 100, new RectF(40, 0, 60, 8), units, 1);
        var bitmap = Bitmap.createBitmap(100, 8, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        var paint = new Paint();
        paint.setColor(Color.WHITE);
        CapsuleMarqueeTrack.Strip text = (first, limit) -> canvas.drawRect(10 * first, 0, 10 * limit, 8, paint);
        for (boolean reverse : new boolean[]{false, true}) {
            var options = new CapsuleMarqueeOptions(true, 100, 0, 0, reverse, false,
                    CapsuleMarqueeOptions.Mode.FIXED_ICON);
            for (long time = 0; time <= 2120; time += 10) {
                bitmap.eraseColor(Color.TRANSPARENT);
                float offset = options.frame(90 - track.width(), 106, 1, time).offset();
                track.draw(canvas, viewport, -offset, 0, units, text);
                if (offset + track.width() > 106) track.draw(canvas, viewport, 106 - offset, 0, units, text);
                int total = 0;
                for (int x = 0; x < 100; x++) {
                    int alpha = Color.alpha(bitmap.getPixel(x, 4));
                    if (x >= 40 && x < 60) assertEquals(0, alpha);
                    total += alpha;
                }
                assertTrue("blank frame at " + time, total >= (track.width() - 16) * 255 - 10);
            }
        }
        bitmap.recycle();
    }

    @Test public void fixedIconLeavesTheTextOnTheUsableSideOfANarrowCapsule() {
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 10}, 10, 0, null);
        var track = CapsuleMarqueeTrack.create(28, 90, new RectF(32, 0, 52, 24), units, 1);
        assertEquals(52, track.left(), 0);
        assertEquals(38, track.width(), 0);
        assertEquals(0, track.shift(), 0);
    }

    @Test public void noGhostOnEitherSideWhenPausingWithinTheFadeAtTheHeadOrTail() {
        var units = new CapsuleMarqueeTrack.Units(new float[]{0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100}, 10, 0, null);
        for (float bias : new float[]{-.7f, 0, .7f}) {
            var track = CapsuleMarqueeTrack.create(0, 103, new RectF(41.5f + bias, 0, 61.5f + bias, 24), units, 1);
            assertEquals(70, track.width(), .001f);
            for (float from : new float[]{30, 60}) {
                float stop = track.seam() + from - 30;
                int atRest = track.leftAlpha(stop, from, from + 10, units);
                assertEquals(bias < 0 ? 0 : 255, atRest);
                int previous = 0;
                for (int frame = -40; frame <= 40; frame++) {
                    int alpha = track.leftAlpha(stop + frame * .1f, from, from + 10, units);
                    assertTrue("alpha reversed at frame " + frame, alpha >= previous);
                    assertTrue("abrupt transition at frame " + frame, alpha - previous < 20);
                    previous = alpha;
                }
                assertEquals(255, previous);
            }
        }
    }

    @Test public void glyphRunsKeepTheOriginalLinePositionsIncludingFallbackFontsAndRtl() {
        var paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(26);
        var expected = Bitmap.createBitmap(720, 60, Bitmap.Config.ARGB_8888);
        var actual = Bitmap.createBitmap(720, 60, Bitmap.Config.ARGB_8888);
        for (boolean rtl : new boolean[]{false, true}) {
            String text = "[2条] 中文-036: A\u0301 office 👩‍💻 אב12";
            var layout = NativeCapsuleMarquee.completeSingleLine(text, paint, rtl, false);
            var units = CapsuleMarqueeTrack.Units.measure(layout, rtl, 24, 1);
            assertNotNull(units.glyphs());
            expected.eraseColor(Color.TRANSPARENT);
            actual.eraseColor(Color.TRANSPARENT);
            var stock = new Canvas(expected);
            stock.translate((rtl ? 0 : 28) - layout.getLineLeft(0), 0);
            paint.setColor(rtl ? Color.BLUE : Color.WHITE);
            layout.draw(stock);
            var projected = new Canvas(actual);
            for (int i = 0; i < units.edges().length - 1; i++) units.glyphs().draw(projected, i, i + 1);
            int difference = 0, total = 0;
            for (int y = 0; y < expected.getHeight(); y++) {
                for (int x = 0; x < expected.getWidth(); x++) {
                    int alpha = Color.alpha(expected.getPixel(x, y));
                    total += alpha;
                    difference += Math.abs(alpha - Color.alpha(actual.getPixel(x, y)));
                }
            }
            assertTrue("rtl=" + rtl + ", different coverage " + difference + "/" + total,
                    total > 0 && difference < total * .02f);
        }
        expected.recycle();
        actual.recycle();
    }

    @Test public void mixedNumbersPunctuationAndOverhangingInkCrossAsWholeGlyphs() {
        var paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(28);
        paint.setTextSkewX(-.32f);
        paint.setColor(Color.WHITE);
        String text = "[2条]中文-通知036: [小程序] · ABC结束";
        var layout = NativeCapsuleMarquee.completeSingleLine(text, paint, false, false);
        var units = CapsuleMarqueeTrack.Units.measure(layout, false, 0, 1);
        assertNotNull(units.glyphs());
        assertEquals(text.length() + 1, units.edges().length);
        var hole = new RectF(120, 0, 152, 60);
        var viewport = new RectF(0, 0, 272, 60);
        var track = CapsuleMarqueeTrack.create(0, 272, hole, units, 1);
        assertTrue(track.shift() > 0);
        var bitmap = Bitmap.createBitmap(272, 60, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        int[] pixels = new int[272 * 60];
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ' ') continue;
            int unit = i;
            float center = (units.edges()[i] + units.edges()[i + 1]) / 2;
            int reference = 0;
            for (float dx : new float[]{-12, -3, 3, 12}) {
                bitmap.eraseColor(Color.TRANSPARENT);
                track.draw(canvas, viewport, track.seam() - center + dx, 0, units, (first, limit) -> {
                    if (first <= unit && unit < limit) units.glyphs().draw(canvas, unit, unit + 1);
                });
                bitmap.getPixels(pixels, 0, 272, 0, 0, 272, 60);
                int coverage = 0, stray = 0;
                for (int j = 0; j < pixels.length; j++) {
                    int alpha = Color.alpha(pixels[j]);
                    coverage += alpha;
                    if (dx < 0 ? j % 272 >= 120 : j % 272 < 152) stray += alpha;
                }
                String message = "glyph " + text.charAt(i) + " dx=" + dx;
                assertTrue(message, coverage > 0);
                assertEquals(message, 0, stray);
                if (reference == 0) reference = coverage;
                assertEquals(message, reference, coverage, reference * .03);
            }
        }
        bitmap.recycle();
    }
}
