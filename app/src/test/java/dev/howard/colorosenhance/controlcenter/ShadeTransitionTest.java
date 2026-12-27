package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShadeTransitionTest {
    @Test public void sameTransferInBothDirectionsAndOnBothSides() {
        for (boolean qs : new boolean[]{true, false}) {
            var motion = new ShadeTransition();
            motion.panel(qs, .92f, true);
            int[] opening = new int[1001];
            for (int j = 0; j <= 2000; j++) {
                int i = 1000 - Math.abs(1000 - j);
                motion.blur(i / 1000f);
                int alpha = motion.alpha(255, true);
                if (j <= 1000) {
                    opening[i] = alpha;
                    if (i > 0) assertTrue(alpha >= opening[i - 1] && alpha <= opening[i - 1] + 1);
                } else assertEquals(opening[i], alpha);
                assertFalse(motion.pending());
                assertEquals(i / 1000f, motion.progress(), 0);
            }
            assertEquals(0, opening[0]);
            assertEquals(3, opening[50]);
            assertEquals(12, opening[100]);
            assertEquals(128, opening[375]);
            assertEquals(255, opening[750]);
        }
    }

    @Test public void firstValidImageAndCatchUpAreBoundedOnLateDelivery() {
        var motion = new ShadeTransition();
        motion.panel(false, .3f, true);
        motion.blur(.16f);
        assertEquals(20, motion.alpha(255, true));
        assertTrue(motion.pending());
        motion.blur(.26f);
        assertEquals(54, motion.alpha(255, true));
        assertEquals(71, motion.alpha(255, true));
        assertFalse(motion.pending());
        motion.blur(0);
        motion.blur(.26f);
        assertEquals(34, motion.alpha(255, true));
        motion.blur(.05f);
        assertEquals(3, motion.alpha(255, true));
        assertFalse(motion.pending());
    }

    @Test public void reversalStopsLateCatchUpEvenWhenTheSameFrameIsRedrawn() {
        var motion = new ShadeTransition();
        motion.panel(false, .7f, true);
        motion.blur(.6f);
        assertEquals(145, motion.alpha(255, true));
        motion.blur(.46f);
        assertEquals(145, motion.alpha(255, true));
        assertFalse(motion.pending());
        assertEquals(145, motion.alpha(255, true));
        motion.blur(.48f);
        assertEquals(165, motion.alpha(255, true));
        assertTrue(motion.pending());
        assertEquals(0, motion.alpha(0, true));
        assertFalse(motion.pending());
    }

    @Test public void bothDirectionsKeepLightPaperBrightEarlyAndDimItSmoothlyToFullExpansion() {
        var motion = new ShadeTransition();
        motion.panel(false, 1, true);
        float[] matrix = new float[20];
        float[] opening = new float[1001];
        for (int i = 0; i <= 2000; i++) {
            int sample = 1000 - Math.abs(1000 - i);
            float p = sample / 1000f;
            motion.blur(p);
            int alpha = motion.alpha(255, true);
            int original = Math.round(255f * Math.min(1, p / .05f));
            float base = motion.baseWeight(255, alpha, true);
            float rgb = motion.rgbWeight(base, true);
            ShadeMaterial.interpolate(rgb, motion.biasWeight(base, true), matrix);
            float black = alpha / 255f * matrix[9];
            float white = 255 + alpha * (matrix[5] + matrix[6] + matrix[7] - 1) + black;
            float reference = 255 - 153f * p * original / 255;
            assertTrue(black >= 0 && black <= 10.2f * p * p * original / 255 + .0001f);
            if (p >= .75f) assertEquals(10.2f * p * p, black, .0001f);
            if (p == 0 || p == 1) assertEquals(reference, white, .0001f);
            if (p <= .1f) assertTrue(white > 247);
            if (p <= .2f) assertTrue(white > 227);
            if (p >= .4f && p <= .8f) assertTrue(white < reference - 5);
            assertTrue(white >= reference - 27);
            if (i <= 1000) {
                opening[sample] = white;
                if (i > 0) {
                    assertTrue(white <= opening[i - 1]);
                    assertTrue(opening[i - 1] - white < .65f);
                }
            } else assertEquals(opening[sample], white, .0001f);
        }
    }

    @Test public void glassHandoverIsGradualAndHoldsOnReversal() {
        for (boolean qs : new boolean[]{false,true}) {
            var motion = new ShadeTransition();
            motion.panel(qs, .6f, true);
            int previous = 0;
            for (int n = 1; n <= 50; n++) {
                float p = n * .02f;
                motion.blur(p);
                int alpha = motion.alpha(255, true);
                assertTrue(alpha >= previous && alpha <= previous + 11);
                previous = alpha;
                if (n >= 38) {
                    assertEquals(255, alpha);
                    assertEquals(p, motion.baseWeight(255, alpha, true), 0);
                }
            }
            motion.blur(.4f);
            assertEquals(140, motion.alpha(255, true));
            motion.blur(.2f);
            assertEquals(45, motion.alpha(255, true));
            assertFalse(motion.pending());
        }
    }

    @Test public void lateImageKeepsColorWeightEvenWithPartialSourceOpacity() {
        for (int source : new int[]{1, 30, 128, 200, 255}) {
            var motion = new ShadeTransition();
            motion.panel(true, 1, true);
            for (float p : new float[]{.17231916f, .22f, .41f, .6f, .35f, .1f, .031f, .04f, 1f}) {
                motion.blur(p);
                int alpha = motion.alpha(source, true);
                int recipe = Math.min(source, Math.round(255f * Math.min(1, p / .05f)));
                assertTrue(alpha <= recipe);
                float base = motion.baseWeight(source, alpha, true);
                double u = Math.min(1, p / .75);
                double tint = p * (1.5 * u - .5 * u * u * u);
                assertEquals(recipe * tint, alpha * base, .0001);
                float rgb = motion.rgbWeight(base, true);
                assertTrue(rgb >= base && rgb <= 1);
                assertEquals(recipe * tint * tint, alpha * motion.biasWeight(base, true), .0001);
                if (p == 1) assertEquals(source, alpha);
            }
        }
    }

    @Test public void lockedControlsKeepTheOriginalFirstFrameAndNeverScheduleCatchUp() {
        var motion = new ShadeTransition();
        motion.panel(true, .3f, true);
        for (float p : new float[]{.025f, .05f, 1, .42f, .017f}) {
            motion.blur(p);
            int alpha = motion.alpha(255, false);
            assertEquals(Math.min(255, Math.round(5100 * p)), alpha);
            float base = motion.baseWeight(255, alpha, false);
            assertEquals(p, base, 0);
            assertEquals(p, motion.rgbWeight(base, false), 0);
            assertEquals(p, motion.biasWeight(base, false), 0);
            assertFalse(motion.pending());
        }
    }

    @Test public void releasingAtFullExpansionAndRegrabbingKeepsTheSystemCurve() {
        for (boolean qs : new boolean[]{true, false}) {
            var motion = new ShadeTransition();
            motion.panel(qs, 1, true);
            motion.blur(1);
            assertEquals(255, motion.alpha(255, true));
            assertFalse(motion.pending());
            motion.panel(qs, 1, false);
            motion.panel(qs, .65f, false);
            motion.blur(.5f);
            assertEquals(.5f, motion.progress(), 0);
            assertEquals(189, motion.alpha(255, true));
            motion.panel(qs, .65f, true);
            assertEquals(.5f, motion.progress(), 0);
            motion.blur(.025f);
            assertEquals(1, motion.alpha(255, true));
            motion.blur(.05f);
            assertEquals(3, motion.alpha(255, true));
        }
    }

    @Test public void minimumUnlockedRadiusPreservesTheGentleTint() {
        var motion = new ShadeTransition();
        motion.panel(true, .96f, true);
        motion.blur(.025f);
        assertEquals(1, motion.alpha(255, true));
        motion.blur(.05f);
        int alpha = motion.alpha(255, true);
        assertEquals(3, alpha);
        assertEquals(15, (int) (ShadeMaterial.request(motion.progress(), true) * 250));
        assertEquals(.004993f, alpha * motion.baseWeight(255, alpha, true) / 255, .00001f);
    }

    @Test public void outgoingPanelCannotStealOwnerOrCarryWeightIntoANewPull() {
        for (boolean qs : new boolean[]{true, false}) {
            var motion = new ShadeTransition();
            motion.panel(qs, .9f, true);
            motion.blur(.4f);
            motion.panel(!qs, .15f, true);
            motion.panel(qs, .6f, false);
            motion.panel(qs, 0, false);
            assertEquals(!qs, motion.controls());
            assertEquals(.4f, motion.progress(), 0);
            motion.panel(!qs, 0, false);
            assertFalse(motion.active());
            motion.blur(.9f);
            assertEquals(0, motion.alpha(255, true));
            motion.panel(qs, .1f, true);
            assertEquals(0, motion.alpha(255, true));
        }
    }

    @Test public void sourceAlphaAndInvalidInputsCannotRaiseOpacity() {
        var motion = new ShadeTransition();
        motion.panel(true, .9f, true);
        for (float p : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, -1, 0, Float.POSITIVE_INFINITY}) {
            motion.blur(p);
            assertEquals(0, motion.alpha(255, true));
        }
        for (int a = 0; a <= 255; a++) {
            motion.blur(1.1f);
            assertTrue(motion.alpha(a, true) <= a);
            motion.blur(.025f);
            assertEquals(Math.min(a, 1), motion.alpha(a, true));
        }
    }

    @Test public void whiteGrayBlackAndSaturatedInputsMatchRecipe() {
        float[] m = new float[20];
        for (float p : new float[]{.05f, .1f, .25f, .5f, .75f, 1}) {
            ShadeMaterial.interpolate(p, p, m);
            for (int x : new int[]{0, 8, 16, 32, 128, 230, 255}) {
                assertEquals(x + p * (10.2f - .641f * x), x * (m[0] + m[1] + m[2]) + m[4], .0001f);
                assertEquals(x + p * (10.2f - .64f * x), x * (m[5] + m[6] + m[7]) + m[9], .0001f);
                assertEquals(x + p * (10.2f - .641f * x), x * (m[10] + m[11] + m[12]) + m[14], .0001f);
            }
            assertEquals(30 + p * (.391 * 30 - .029 * 160 - .003 * 255 + 10.2 - 30),
                    30 * m[0] + 160 * m[1] + 255 * m[2] + m[4], .0001);
        }
    }

    @Test public void bothOrientationsStayCoveredAtEveryMirrorScale() {
        for (int w : new int[]{1080, 1272, 1440}) for (int h : new int[]{2400, 2772, 3200}) {
            for (int i = 0; i <= 1000; i++) {
                float ratio = 1 - .06f * i / 1000;
                float factor = ShadeMaterial.scale(w * ratio, h * ratio, w, h);
                assertEquals(1, factor * ratio, .00001f);
                assertEquals(factor, ShadeMaterial.scale(h * ratio, w * ratio, h, w), 0);
            }
        }
        assertEquals(0, ShadeMaterial.scale(Float.NaN, 1200, 1000, 1200), 0);
        assertEquals(0, ShadeMaterial.scale(700, 1400, 1272, 2772), 0);
        assertEquals(0, ShadeMaterial.scale(1272, 2500, 1272, 2772), 0);
        assertEquals(0, ShadeMaterial.scale(1272, 2772, 2772, 1272), 0);
        assertEquals(1, ShadeMaterial.scale(2605.6797f, 1195.6802f, 2772, 1272) * .94f, .00001f);
    }

    @Test public void colorAndLockedRadiusKeepTheOriginalRecipe() {
        float[] matrix = new float[20];
        ShadeMaterial.interpolate(0, 0, matrix);
        for (int i = 0; i < 20; i++) assertEquals(i % 6 == 0 ? 1 : 0, matrix[i], 0);
        ShadeMaterial.interpolate(1, 1, matrix);
        assertEquals(.391f, matrix[0], .00001f);
        assertEquals(10.2f, matrix[4], .00001f);
        assertEquals(1, matrix[18], 0);
        assertEquals(0, ShadeMaterial.request(0, false), 0);
        for (int i = 1; i <= 1000; i++) {
            float p = i / 1000f;
            assertEquals(Math.round(205 * (.1f + .9f * p)), (int) (250 * ShadeMaterial.request(p, false)));
        }
    }

    @Test public void unlockedRadiusStartsLowWithoutChangingPlatformOpacityAndRejoinsSmoothly() {
        assertEquals(0, ShadeMaterial.request(0, true), 0);
        int previous = 15;
        for (int i = 1; i <= 1000; i++) {
            float p = i / 1000f;
            float amount = ShadeMaterial.request(p, true);
            int radius = (int) (250 * amount);
            assertTrue(amount >= .05f);
            assertTrue(radius >= previous && radius <= previous + 1);
            assertTrue(amount <= ShadeMaterial.request(p, false));
            if (i <= 100) assertEquals(15, radius);
            if (i == 200) assertEquals(19, radius);
            if (i == 300) assertEquals(36, radius);
            if (i >= 600) assertEquals(ShadeMaterial.request(p, false), amount, 0);
            previous = radius;
        }
        assertEquals(205, previous);
    }
}
