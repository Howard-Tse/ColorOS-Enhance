package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class NotificationConversionHoldTest {
    private final List<String> expired = new ArrayList<>();
    private final NotificationConversionHold hold = new NotificationConversionHold(
            new Handler(Looper.getMainLooper()), expired::add);
    private static void advance(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void repostBeforeCoalescedRefreshRebuildsTheMissingCollectionRowOnce() {
        var rows = new NotificationCloudPresentation.ReadyRows();
        var mode = NotificationCloudRules.Original.COLLECT;
        var single = Set.of("chat");
        assertTrue(rows.publish(single, mode));
        rows.removed("chat");
        advance(9);
        hold.start("chat");
        advance(51);
        assertTrue(rows.publish(single, mode));
        assertTrue(hold.finish("chat"));
        assertFalse(rows.publish(single, mode));
        advance(NotificationConversionHold.TIMEOUT_MS);
        assertTrue(expired.isEmpty());
    }

    @Test public void onlyRemovedReadyRowsInvalidateTheSameProjection() {
        var rows = new NotificationCloudPresentation.ReadyRows();
        var mode = NotificationCloudRules.Original.COLLECT;
        var pair = Set.of("a", "b");
        assertTrue(rows.publish(pair, mode));
        rows.removed("outside");
        assertFalse(rows.publish(pair, mode));
        rows.removed("b");
        rows.removed("outside");
        assertTrue(rows.publish(pair, mode));
        rows.removed("a");
        assertTrue(rows.publish(Set.of("b"), mode));
        assertFalse(rows.publish(Set.of("b"), mode));
        assertTrue(rows.publish(Set.of("b"), NotificationCloudRules.Original.KEEP));
    }

    @Test public void replacingOneMemberDoesNotExposeTheOlderSiblingOrLeaveAStaleTimeout() {
        var fallback = new NotificationCapsuleFallback(new Handler(Looper.getMainLooper()), expired::add);
        var pair = new NotificationCloudGrouping.RenderVersion(1, 2, 2);
        var older = new NotificationCloudGrouping.RenderVersion(1, 1, 1);
        var updated = new NotificationCloudGrouping.RenderVersion(1, 3, 2);
        assertFalse(fallback.hold("row", null, pair, true));
        assertTrue(fallback.hold("row", pair, older, true));
        advance(NotificationCapsuleFallback.REPOST_MS - 1);
        assertFalse(fallback.hold("row", older, updated, true));
        advance(NotificationCapsuleFallback.REPOST_MS);
        assertTrue(expired.isEmpty());
    }

    @Test public void trueRemovalFallsBackOnceAndHiddenOrRemovedRowsCancelTheWait() {
        var fallback = new NotificationCapsuleFallback(new Handler(Looper.getMainLooper()), expired::add);
        var pair = new NotificationCloudGrouping.RenderVersion(1, 2, 2);
        var older = new NotificationCloudGrouping.RenderVersion(1, 1, 1);
        for (String row : List.of("live", "removed", "locked"))
            assertTrue(fallback.hold(row, pair, older, true));
        fallback.retain(Set.of("live", "locked"));
        assertFalse(fallback.hold("locked", pair, older, false));
        advance(NotificationCapsuleFallback.REPOST_MS);
        assertEquals(List.of("live"), expired);
        assertFalse(fallback.hold("live", null, older, true));
        advance(NotificationCapsuleFallback.REPOST_MS);
        assertEquals(List.of("live"), expired);
    }

    record LegacyModel(String getKey) { }
    record IconModel(String getNotifKey) { }
    @Test public void bothIconFlowsHideOnlyTheReservedKeyFromTheFirstPass() throws Exception {
        var oldKey = NotificationIconDeferral.iconKey(name -> {
            if (name.endsWith(".shared.ActiveNotificationModel")) return LegacyModel.class;
            throw new ClassNotFoundException(name);
        });
        var newKey = NotificationIconDeferral.iconKey(name -> IconModel.class);
        var oldIcons = Set.of(new LegacyModel("a"), new LegacyModel("b"));
        var newIcons = Set.of(new IconModel("a"), new IconModel("b"));
        assertEquals(Set.of(new LegacyModel("b")), NotificationIconDeferral.filterIcons(oldIcons, Set.of("a"), oldKey));
        assertEquals(Set.of(new IconModel("b")), NotificationIconDeferral.filterIcons(newIcons, Set.of("a"), newKey));
        assertSame(oldIcons, NotificationIconDeferral.filterIcons(oldIcons, Set.of(), oldKey));
        assertSame(newIcons, NotificationIconDeferral.filterIcons(newIcons, Set.of("unknown"), oldKey));
    }

    @Test public void preparationCoversFirstPassAndLateCardWithoutExposingTheOriginal() {
        assertTrue(hold.start("one"));
        assertTrue(hold.pending("one"));
        advance(1000);
        assertTrue(hold.pending("one"));
        assertTrue(hold.finish("one"));
        advance(1500);
        assertTrue(expired.isEmpty());
    }
    @Test public void progressAndRepeatedShadePassesCannotIndefinitelyPostponeFallback() {
        hold.start("one");
        advance(NotificationConversionHold.TIMEOUT_MS - 1);
        assertFalse(hold.start("one"));
        assertTrue(hold.pending("one"));
        advance(1);
        assertFalse(hold.pending("one"));
        assertEquals(List.of("one"), expired);
    }
    @Test public void removalAndKeyReuseCannotApplyTheFirstDeadlineToTheSecondNotification() {
        hold.start("one");
        advance(700);
        assertTrue(hold.finish("one"));
        assertTrue(hold.start("one"));
        advance(700);
        assertTrue(expired.isEmpty());
        assertTrue(hold.pending("one"));
        assertTrue(hold.finishIf(key -> true));
        advance(1500);
        assertTrue(expired.isEmpty());
    }
}
