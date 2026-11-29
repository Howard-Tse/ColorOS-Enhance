package dev.lsposed.fluidcloud;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.view.View;
import android.view.animation.LinearInterpolator;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class NativeCapsuleCardHandoffTest {
    @Test public void thinAndHiddenFramesUseTheNativeCameraHeightWithoutChangingWidth() {
        // The display safe area may start at y=0. The native optical opening does not.
        for (Rect bounds : new Rect[]{new Rect(500, 82, 500, 82), new Rect(422, 75, 578, 89)}) {
            Rect corrected = NativeCapsuleCardHandoff.handoffBounds(bounds, 44, 120, 1f, 0f);
            assertEquals(bounds.left, corrected.left);
            assertEquals(bounds.right, corrected.right);
            assertEquals(44, corrected.top);
            assertEquals(120, corrected.bottom);
        }
    }

    @Test public void minimumHeightAccountsForScaleAndTranslation() {
        Rect corrected = NativeCapsuleCardHandoff.handoffBounds(
                new Rect(494, 80, 506, 84), 44, 120, .5f, -4f);
        assertEquals(82f, corrected.exactCenterY() - 4f, 0f);
        assertEquals(76, Math.round(corrected.height() * .5f));
        assertEquals(12, corrected.width());
    }

    @Test public void validAndInvisibleFramesKeepTheirNativeBounds() {
        var current = new Rect(448, 31, 552, 133);
        assertSame(current, NativeCapsuleCardHandoff.handoffBounds(current, 44, 120, 1f, 0f));
        assertSame(current, NativeCapsuleCardHandoff.handoffBounds(current, 44, 120, 0f, 0f));
    }

    @Test public void reversalFrameCoversBothCameraEdgesWithTheCurrentScaleAndPivot() {
        for (float pivot : new float[]{Float.NaN, 19f}) {
            Rect corrected = NativeCapsuleCardHandoff.renderedVerticalBounds(63, 65, 44, 120, .83f, 1.5f, pivot);
            assertNotNull(corrected);
            float actualPivot = Float.isNaN(pivot) ? corrected.height() / 2f : pivot;
            float top = corrected.top + actualPivot * (1f - .83f) + 1.5f;
            assertTrue(top <= 44f);
            assertTrue(top + .83f * corrected.height() >= 120f);
        }
    }

    @Test public void renderedBoundsOnlyChangeFramesThatMissAnOpticalEdge() {
        assertNull(NativeCapsuleCardHandoff.renderedVerticalBounds(31, 102, 44, 120, 1f, 0f, Float.NaN));
        Rect shifted = NativeCapsuleCardHandoff.renderedVerticalBounds(47, 102, 44, 120, 1f, 0f, Float.NaN);
        assertNotNull(shifted);
        assertEquals(44, shifted.top);
        assertEquals(102, shifted.height());
    }

    @Test public void reversingAWideCapsuleKeepsItsRestingHeightUntilItNarrows() {
        assertEquals(1f, NativeCapsuleCardHandoff.reversalHeightFraction(700f, 76, 675), 0f);
        assertEquals(.75f, NativeCapsuleCardHandoff.reversalHeightFraction(216f, 76, 356), 0f);
        assertEquals(0f, NativeCapsuleCardHandoff.reversalHeightFraction(76f, 76, 356), 0f);
        assertEquals(0f, NativeCapsuleCardHandoff.reversalHeightFraction(0f, 76, 356), 0f);
    }

    @Test public void longCapsuleCloseRevealsBothEdgesAndKeepsTheMeasuredHeight() {
        var target = NativeLongCapsuleClose.shape(675, 105, 1150, 3.5f, 1f, 1150, 420);
        assertNotNull(target);
        assertEquals(169f, target.width() * target.scale(), .01f);
        assertEquals(105f, target.height() * target.scale(), .01f);
    }

    @Test public void edgeRevealIsBoundedByDensityAndTheLongCapsuleThreshold() {
        var capped = NativeLongCapsuleClose.shape(950, 105, 1150, 3.5f, 1f, 1150, 420);
        assertNotNull(capped);
        assertEquals(260.67f, capped.width() * capped.scale(), .01f);

        var nearThreshold = NativeLongCapsuleClose.shape(465, 105, 1150, 3.5f, 1f, 1150, 420);
        assertNotNull(nearThreshold);
        assertEquals(153.33f, nearThreshold.width() * nearThreshold.scale(), .01f);
    }

    @Test public void shortCapsulesAndInterruptedCardsThatAlreadyNarrowedUseNativeGeometry() {
        assertNull(NativeLongCapsuleClose.shape(356, 105, 1150, 3.5f, 1f, 1150, 420));
        assertNull(NativeLongCapsuleClose.shape(675, 105, 1150, 3.5f, .7f, 235, 310));
        assertNull(NativeLongCapsuleClose.shape(675, 105, 1150, 3.5f, .7f, 1010, 120));

        var target = NativeLongCapsuleClose.shape(675, 105, 1150, 3.5f, .7f, 710, 310);
        assertNotNull(target);
        assertEquals(.7f, target.scale(), 0);
        assertEquals(169f, target.width() * target.scale(), .01f);
    }

    @Test public void closingFadeStartsInTheTailAndReopeningReachesFullOpacityEarly() {
        assertEquals(0f, CapsuleCardFade.blend(.85f, true), 0f);
        assertEquals(0f, CapsuleCardFade.blend(.88f, true), 0f);
        assertEquals(.5f, CapsuleCardFade.blend(.94f, true), .001f);
        assertEquals(1f, CapsuleCardFade.blend(1f, true), 0f);
        assertEquals(0f, CapsuleCardFade.blend(0f, false), 0f);
        assertEquals(.5f, CapsuleCardFade.blend(.2f, false), .001f);
        assertEquals(1f, CapsuleCardFade.blend(.4f, false), 0f);
    }

    @Test public void reopeningContinuesFromTheVisibleAlphaAfterCancellingTheClose() {
        View card = new View(RuntimeEnvironment.getApplication());
        card.setAlpha(.5f);
        card.setTransitionAlpha(.8f);
        var materialAlpha = new java.util.ArrayList<Float>();
        var materialBlack = new java.util.ArrayList<Double>();
        CapsuleCardFade fade = new CapsuleCardFade((view, black) -> {
            materialAlpha.add(view.getTransitionAlpha());
            materialBlack.add(black);
        });
        var motion = new CapsuleCardFade.Transition(card);
        ValueAnimator closing = ValueAnimator.ofFloat(0f, 1f);
        closing.setDuration(400);
        closing.setInterpolator(new LinearInterpolator());
        fade.close(motion, closing);
        fade.finishWith(motion, closing);
        closing.start();
        closing.setCurrentPlayTime(180);
        assertEquals(.8f, card.getTransitionAlpha(), .001f);
        assertTrue(materialAlpha.isEmpty());
        closing.setCurrentPlayTime(250);
        assertEquals(.8f, card.getTransitionAlpha(), .001f);
        assertEquals(.5d, materialBlack.getLast(), .001d);
        closing.setCurrentPlayTime(320);
        assertEquals(.8f, card.getTransitionAlpha(), .001f);
        assertEquals(1d, materialBlack.getLast(), .001d);
        closing.setCurrentPlayTime(376);
        assertEquals(.4f, card.getTransitionAlpha(), .001f);
        assertEquals(.4f, materialAlpha.getLast(), .001f);
        assertEquals(1d, materialBlack.getLast(), .001d);
        closing.cancel();

        ValueAnimator opening = ValueAnimator.ofFloat(0f, 1f);
        opening.setDuration(400);
        opening.setInterpolator(new LinearInterpolator());
        fade.open(card, opening);
        opening.start();
        assertEquals(.4f, card.getTransitionAlpha(), .001f);
        assertEquals(1d, materialBlack.getLast(), .001d);
        opening.setCurrentPlayTime(80);
        assertEquals(.6f, card.getTransitionAlpha(), .001f);
        assertEquals(.5d, materialBlack.getLast(), .001d);
        opening.end();
        assertEquals(.8f, card.getTransitionAlpha(), .001f);
        assertEquals(.8f, materialAlpha.getLast(), .001f);
        assertEquals(0d, materialBlack.getLast(), .001d);
        assertEquals(.5f, card.getAlpha(), .001f);
    }
}
