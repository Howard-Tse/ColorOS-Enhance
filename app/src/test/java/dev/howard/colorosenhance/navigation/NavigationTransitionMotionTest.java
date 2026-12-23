package dev.howard.colorosenhance.navigation;

import java.util.Map;
import org.junit.Test;

import static dev.howard.colorosenhance.navigation.NavigationTransitionMotion.*;
import static dev.howard.colorosenhance.navigation.NavigationTransitionMotion.Kind.*;
import static org.junit.Assert.*;

public class NavigationTransitionMotionTest {
    @Test public void desktopSetupCannotPublishAFullScreenHandleBeforeTheFirstCard() {
        var shell = new NavigationCardCrop.CardSize(OPEN_HOME, false, DEFAULT, 1080, 2400,
                NavigationTransitionEdge.BOTTOM);
        var launcher = new NavigationCardCrop.CardSize(OPEN_HOME, false, DEFAULT, 1080, 2400,
                NavigationTransitionEdge.BOTTOM);
        shell.desktopOpening = launcher.desktopOpening = true;
        var curve = DEFAULT.curve(OPEN_HOME, 0);
        assertFalse(shell.advance(1f, curve));
        assertFalse(launcher.advance(1f, curve));
        assertNull(launcher.frame);
        assertTrue(launcher.advance(.10f, curve));
        assertEquals(0f, launcher.frame.alpha(), 0f);
        assertTrue(launcher.advance(.68f, curve));
        assertEquals(curve.alpha(.68f), launcher.frame.alpha(), 0f);
        assertFalse(shell.advance(1f, curve));
        assertNull(shell.frame);
        assertTrue(launcher.advance(1f, curve));
        assertEquals(1f, launcher.frame.alpha(), 0f);
    }

    @Test public void normalFullWidthOpeningsAndReversalsStillDrawImmediately() {
        var app = new NavigationCardCrop.CardSize(OPEN_HOME, false, DEFAULT, 1080, 2400,
                NavigationTransitionEdge.BOTTOM);
        assertTrue(app.advance(1f, DEFAULT.curve(OPEN_HOME, 0)));
        assertEquals(1f, app.frame.alpha(), 0f);
        var reversal = new NavigationCardCrop.CardSize(OPEN_HOME, false, DEFAULT, 1080, 2400,
                NavigationTransitionEdge.BOTTOM);
        reversal.desktopOpening = true;
        reversal.changeKind(CLOSE_HOME);
        assertTrue(reversal.advance(1f, DEFAULT.curve(CLOSE_HOME, 0)));
        assertEquals(1f, reversal.frame.alpha(), 0f);
    }

    @Test public void missingOrInvalidCurveSettingsKeepAllOriginalWidthsAndAlphas() {
        var motion = from(Map.of(OPEN_CURVE, 99, CLOSE_CURVE, "invalid", OPEN_STRENGTH, -1, CLOSE_STRENGTH, 101));
        assertEquals(DEFAULT, from(Map.of()));
        assertEquals(DEFAULT, motion);
        float card = .72f;
        assertOriginalCurve(motion.curve(OPEN_HOME, 0), .45f, .90f);
        assertOriginalCurve(motion.curve(CLOSE_HOME, 0), .35f, .90f);
        assertOriginalCurve(motion.curve(OPEN_RECENTS, card), card + (1f - card) * .10f, card + (1f - card) * .65f);
        assertOriginalCurve(motion.curve(ENTER_RECENTS, card), card, card + (1f - card) * .45f);
        assertOriginalCurve(motion.curve(OPEN_RECENTS, 0), .45f, .90f);
        assertOriginalCurve(motion.curve(ENTER_RECENTS, 0), .35f, .90f);
        assertEquals(1f, motion.curve(QUICK_SWITCH, 0).alpha(.45f), 0f);
    }

    @Test public void directionAndStrengthUseElapsedWidthProgressForBothFades() {
        var settings = new java.util.HashMap<String, Object>(Map.of(
                OPEN_START, 0, OPEN_END, 100, CLOSE_END, 0, CLOSE_START, 100,
                OPEN_CURVE, Preset.FAST_START.ordinal(), CLOSE_CURVE, Preset.FAST_START.ordinal()));
        var fast = from(settings);
        assertEquals(.4375f, fast.curve(OPEN_HOME, 0).alpha(.25f), 0f);
        assertEquals(.5625f, fast.curve(CLOSE_HOME, 0).alpha(.75f), 0f);

        settings.put(CLOSE_CURVE, Preset.FAST_END.ordinal());
        assertEquals(.9375f, from(settings).curve(CLOSE_HOME, 0).alpha(.75f), 0f);
        settings.put(CLOSE_STRENGTH, 50);
        settings.put(OPEN_STRENGTH, 0);
        var mixed = from(settings);
        assertEquals(.25f, mixed.curve(OPEN_HOME, 0).alpha(.25f), 0f);
        assertEquals(.84375f, mixed.curve(CLOSE_HOME, 0).alpha(.75f), 0f);

        settings.put(OPEN_CURVE, Preset.LINEAR.ordinal());
        settings.put(OPEN_STRENGTH, 100);
        settings.put(CLOSE_STRENGTH, 0);
        var linear = from(settings);
        assertEquals(.25f, linear.curve(OPEN_HOME, 0).alpha(.25f), 0f);
        assertEquals(.75f, linear.curve(CLOSE_HOME, 0).alpha(.75f), 0f);
    }

    @Test public void openingFromRecentsUsesItsOwnWidthIntervalWithTheOpenPreset() {
        var motion = from(Map.of(OPEN_CURVE, Preset.FAST_END.ordinal(), CLOSE_CURVE, Preset.FAST_START.ordinal()));
        var fromCard = motion.curve(OPEN_RECENTS, .72f);
        assertEquals(0f, fromCard.alpha(.72f), 0f);
        assertEquals(.25f, fromCard.alpha((fromCard.low() + fromCard.high()) / 2f), .000001f);
        assertEquals(1f, fromCard.alpha(fromCard.high()), 0f);
        var enter = motion.curve(ENTER_RECENTS, .72f);
        assertOriginalCurve(enter, .72f, .72f + (1f - .72f) * .45f);
        assertOriginalCurve(motion.curve(ENTER_RECENTS, 0), .35f, .90f);
        assertEquals(1f, motion.curve(QUICK_SWITCH, 0).alpha(.45f), 0f);
    }

    @Test public void reversalPauseAndSecondInterruptionKeepTheLastVisibleAlpha() {
        var motion = from(Map.of(OPEN_CURVE, Preset.FAST_END.ordinal(), CLOSE_CURVE, Preset.FAST_START.ordinal()));
        var opening = motion.curve(OPEN_HOME, 0);
        var closing = motion.curve(CLOSE_HOME, 0);
        var first = new Frame(.62f, opening.alpha(.62f));
        assertEquals(first.alpha(), first.continueWith(closing, .62f), 0f);
        float afterShrink = first.continueWith(closing, .56f);
        assertTrue(afterShrink < first.alpha());
        assertEquals(first.alpha(), first.continueWith(closing, .62f), 0f);
        var second = new Frame(.56f, afterShrink);
        assertEquals(afterShrink, second.continueWith(opening, .56f), 0f);
        assertTrue(second.continueWith(opening, .64f) > afterShrink);
        assertEquals(0f, second.continueWith(opening, opening.low()), 0f);
        assertEquals(1f, second.continueWith(opening, opening.high()), 0f);
    }

    @Test public void interruptionOutsideTheNewCurveStillContinuesTowardBothEdges() {
        var motion = from(Map.of(OPEN_CURVE, Preset.FAST_START.ordinal(), CLOSE_CURVE, Preset.FAST_END.ordinal()));
        var below = new Frame(.3f, .4f);
        var opening = motion.curve(OPEN_HOME, 0);
        assertEquals(.4f, below.continueWith(opening, .3f), 0f);
        assertEquals(.4f, below.continueWith(opening, Math.nextDown(.3f)), .000001f);
        assertEquals(.4f, below.continueWith(opening, Math.nextUp(.3f)), .000001f);
        assertTrue(below.continueWith(opening, .15f) < .4f);
        assertEquals(0f, below.continueWith(opening, 0f), 0f);

        var above = new Frame(.95f, .6f);
        var closing = motion.curve(CLOSE_HOME, 0);
        assertEquals(.6f, above.continueWith(closing, .95f), 0f);
        assertEquals(.6f, above.continueWith(closing, Math.nextUp(.95f)), .000001f);
        assertEquals(.6f, above.continueWith(closing, Math.nextDown(.95f)), .000001f);
        assertTrue(above.continueWith(closing, .7f) < .6f);
        assertEquals(1f, above.continueWith(closing, 1f), 0f);
        assertEquals(0f, above.continueWith(closing, 0f), 0f);
    }

    private static void assertOriginalCurve(Curve curve, float low, float high) {
        assertEquals(low, curve.low(), 0f);
        assertEquals(high, curve.high(), 0f);
        for (int percent = 0; percent <= 100; percent++) {
            float width = percent / 100f;
            assertEquals(NavigationHandleVisibility.ease(width, low, high), curve.alpha(width), 0f);
        }
    }
}
