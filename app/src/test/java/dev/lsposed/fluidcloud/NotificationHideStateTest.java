package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.notifications.NotificationCloudRules.Kind;
import dev.howard.colorosenhance.notifications.NotificationCloudRules.Original;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import dev.lsposed.fluidcloud.NotificationHideState.Message;
import dev.lsposed.fluidcloud.NotificationHideState.Session;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static dev.lsposed.fluidcloud.NotificationAutoHideOptions.*;
import static org.junit.Assert.*;

public class NotificationHideStateTest {
    private final NotificationAutoHideOptions options = from(Map.of(ENABLED, true));
    private final Session session = new Session(Kind.ORDINARY);
    private final NotificationHideState state = new NotificationHideState();
    private final Message first = new Message("a", "chat", 1, Kind.ORDINARY);
    private final Message second = new Message("b", "chat", 2, Kind.ORDINARY);

    @Test public void defaultsAndUntrustedValuesAreBounded() {
        assertFalse(from(Map.of()).enabled());
        assertEquals(Action.HIDE, options.action());
        assertEquals(Set.of(Kind.ORDINARY, Kind.SILENT), options.kinds());
        assertEquals(1, options.loops());
        assertEquals(options, from(Map.of(ENABLED, true, ACTION, 7, AFTER, 99, SECONDS, -1, LOOPS, 11)));
        assertEquals(Set.of(Kind.CALL, Kind.ONGOING), from(Map.of(CALL, true, ONGOING, true,
                ORDINARY, false, SILENT, false)).kinds());
    }

    @Test public void onlyHiddenOriginalWithoutAnAccessibleCardForcesRestoration() {
        for (Action action : Action.values()) for (Original original : Original.values()) {
            var policy = from(Map.of(ACTION, action.ordinal()));
            assertEquals(action, policy.resolve(original, true));
            assertEquals(action == Action.HIDE && original == Original.HIDE ? Action.RESTORE : action,
                    policy.resolve(original, false));
        }
    }

    @Test public void stationaryOnlyCountsVisibleTimeAndDoesNotExpireWhilePaused() {
        assertEquals(-1, session.remaining(10_000, options));
        session.start(10_000);
        session.pause(12_000);
        assertEquals(-1, session.remaining(50_000, options));
        session.start(50_000);
        assertEquals(3000, session.remaining(50_000, options));
        assertEquals(0, session.remaining(53_000, options));
        assertEquals(-1, session.remaining(53_000, from(Map.of(STATIC, false))));
    }

    @Test public void marqueeWaitsForActualLastFrameAndRepeatedDrawsNeverExtendTheDeadline() {
        session.start(0);
        assertEquals(0, session.scrollTime(400));
        session.frame(400, true, false);
        assertEquals(-1, session.remaining(10000, options));
        session.pause(10500);
        session.start(90500);
        assertEquals(10100, session.scrollTime(90500));
        session.frame(92000, true, true);
        assertEquals(0, session.remaining(92000, from(Map.of(AFTER, 0))));
        session.frame(93000, true, true);
        assertEquals(1000, session.remaining(93000, options));
        assertEquals(-1, session.remaining(93000, from(Map.of(SCROLL, false))));
        session.pause(93200);
        session.start(100000);
        assertEquals(800, session.remaining(100000, options));
        assertEquals(0, session.remaining(100800, options));
    }

    @Test public void loopLimitDoesNotOverrideFiniteRepeatsOrChangeOtherCapsules() {
        var loop = new CapsuleMarqueeOptions(true, 50, 500, 0, false, true, CapsuleMarqueeOptions.Mode.TEXT_AREA);
        assertEquals(-1, loop.frame(100, 180, 2, 1500, 1).delay());
        assertTrue(loop.frame(100, 180, 2, 1500, 0).delay() > 0);
        assertTrue(loop.frame(100, 180, 2, 1500).delay() > 0);
        var finite = new CapsuleMarqueeOptions(true, 50, 500, 2, false, true, CapsuleMarqueeOptions.Mode.TEXT_AREA);
        assertTrue(finite.frame(100, 180, 2, 1500, 1).delay() > 0);
        assertEquals(-1, finite.frame(100, 180, 2, 4300, 1).delay());
    }

    @Test public void sameContentSurvivesRebindingAndReorderingButNewContentRearmsWholeGroup() {
        var old = state.update(List.of(first, second), Kind.ORDINARY);
        old.finished = Action.HIDE;
        assertSame(old, state.update(List.of(second, first), Kind.ORDINARY));
        assertTrue(state.hidden("a"));
        assertTrue(state.hidden("b"));
        state.remove("a");
        assertSame(old, state.update(List.of(second), Kind.ORDINARY));
        assertTrue(state.hidden("b"));
        var newer = new Message("b", "chat", 3, Kind.ORDINARY);
        assertFalse(state.matches(newer));
        assertNotSame(old, state.update(List.of(newer), Kind.ORDINARY));
        assertFalse(state.hidden("b"));
        state.get("b").finished = Action.RESTORE;
        assertTrue(state.hidden("b"));
        state.update(List.of(first, newer), Kind.ORDINARY);
        assertFalse(state.hidden("b"));
        assertSame(state.get("a"), state.get("b"));
    }

    @Test public void temporaryYieldKeepsAnEntryAndRemovalInvalidatesItsTimer() {
        var previous = state.update(List.of(first), Kind.ORDINARY);
        previous.finished = Action.YIELD;
        previous.start(1);
        assertEquals(-1, previous.remaining(10000, options));
        assertFalse(state.hidden(first.key()));
        state.retain(Set.of());
        assertNull(state.get(first.key()));
        assertNotSame(previous, state.update(List.of(first), Kind.ORDINARY));
    }

    @Test public void actionsAffectOnlyTheTargetGroupAndNeverPermanentlySuppressAnAndroidKey() {
        for (Action action : Action.values()) {
            var store = new NotificationCloudStore<String>();
            for (String key : List.of("a", "b", "other")) {
                var row = store.put(key, "app", "channel", key);
                assertTrue(store.ready(key, row.revision()));
            }
            state.update(List.of(first, second), Kind.ORDINARY).finished = action;
            var converted = state.converted(store.entries(), store);
            assertEquals(action == Action.RESTORE ? 1 : 3, converted.size());
            assertEquals(action == Action.YIELD ? 3 : 1, converted.stream().filter(row -> !state.hidden(row.key())).count());
            assertTrue(store.ready("other"));
            for (String key : List.of("a", "b")) {
                assertEquals(action != Action.RESTORE, store.ready(key));
                assertFalse(store.suppressed(key));
            }
            var updated = store.put("b", "app", "channel", "new");
            state.update(List.of(first, new Message("b", "chat", 3, Kind.ORDINARY)), Kind.ORDINARY);
            assertTrue(store.ready("b", updated.revision()));
            assertEquals(3, state.converted(store.entries(), store).size());
            assertFalse(state.hidden("a"));
            assertFalse(state.hidden("b"));
        }
    }
}
