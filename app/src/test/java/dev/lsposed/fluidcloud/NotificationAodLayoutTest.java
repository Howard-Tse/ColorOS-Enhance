package dev.lsposed.fluidcloud;

import android.view.View;
import android.widget.FrameLayout;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NotificationAodLayoutTest {
    interface Listener {
        void onProgressChanged(float value);
        void onPanoramicAodStateChanged(boolean active, boolean updateUi);
    }
    private static final class Events {
        Listener listener;
        float progress;
        void addCallback(Listener callback) { listener = callback; }
        float getPanoramicAodProgress() { return progress; }
        void send(float value) {
            progress = value;
            listener.onProgressChanged(value);
        }
    }
    private record Item(String id) {
        String getKey() { return id; }
    }
    private static final class Row extends View {
        final Item item;
        int height;
        Row(String id, int height) {
            super(RuntimeEnvironment.getApplication());
            this.item = new Item(id);
            this.height = height;
        }
        Item getEntry() { return item; }
        int getIntrinsicHeight() {
            if (height < 0) throw new IllegalStateException();
            return height;
        }
    }
    private static final class Panel {
        boolean mDozing = true, locked = true;
        int positions;
        boolean isKeyguardShowing() { return locked; }
        void positionClockAndNotifications(boolean force) { assertTrue(force); positions++; }
    }
    private final class Stack extends FrameLayout {
        final Panel panel = new Panel();
        int updates;
        boolean attached = true;
        Runnable frame;
        Stack() { super(RuntimeEnvironment.getApplication()); }
        Panel getNotificationPanelController() { return panel; }
        void requestChildrenUpdate$1() { updates++; }
        @Override public boolean isAttachedToWindow() { return attached; }
        @Override public void postOnAnimation(Runnable task) { assertNull(frame); frame = task; }
        @Override public boolean removeCallbacks(Runnable task) {
            if (frame != task) return false;
            frame = null;
            return true;
        }
        void draw() {
            Runnable next = frame;
            frame = null;
            if (next != null) next.run();
            assertEquals(updates, panel.positions);
        }
        void layoutPass() {
            for (int i = 0; i < getChildCount(); i++) layout.laidOut(getChildAt(i));
            draw();
        }
    }

    private Stack stack;
    private NotificationAodLayout layout;
    private void update(String key) { layout.publish(Set.of(key), true); }
    private Events subscribe() throws Exception {
        Events events = new Events();
        layout.subscribe(stack, events,
                Reflect.method(Events.class, "addCallback", void.class, Listener.class),
                Reflect.method(Events.class, "getPanoramicAodProgress", float.class),
                Reflect.method(Listener.class, "onProgressChanged", void.class, float.class),
                Reflect.method(Listener.class, "onPanoramicAodStateChanged", void.class, boolean.class, boolean.class));
        return events;
    }
    private void dozing(boolean value) {
        stack.panel.mDozing = value;
        layout.dozingChanged(stack, value);
    }
    @Before public void setup() throws Exception {
        stack = new Stack();
        layout = new NotificationAodLayout(Stack.class, Panel.class, Row.class, Item.class,
                error -> { throw new AssertionError(error); });
    }

    @Test public void arrivalWhileDozingWaitsForActualRowAndItsFirstPositiveHeight() {
        stack.addView(new Row("native", 180));
        update("converted");
        stack.draw();
        Row card = new Row("converted", 0);
        stack.addView(card);
        stack.layoutPass();
        assertEquals(0, stack.updates);
        card.height = 240;
        stack.layoutPass();
        assertEquals(1, stack.updates);
        assertSame(stack, card.getParent());
        assertEquals(View.VISIBLE, card.getVisibility());
        assertEquals(0f, card.getTranslationY(), 0f);
        stack.layoutPass();
        assertEquals(1, stack.updates);
    }

    @Test public void existingLockscreenCardFollowsDozeWithoutAnyRebindOrNewLayout() {
        stack.panel.mDozing = false;
        Row card = new Row("existing", 220);
        stack.addView(card);
        update("existing");
        stack.layoutPass();
        assertEquals(0, stack.updates);
        dozing(true);
        stack.draw();
        dozing(true);
        stack.layoutPass();
        assertEquals(1, stack.updates);
        dozing(false);
        dozing(true);
        stack.draw();
        assertEquals(2, stack.updates);
        assertSame(card, stack.getChildAt(0));
        assertEquals(0f, card.getTranslationY(), 0f);
    }

    @Test public void existingRowCanPrecedeLockProjectionAndLayoutObserver() {
        stack.addView(new Row("existing", 220));
        dozing(true);
        assertNull(stack.frame);
        update("existing");
        stack.draw();
        assertEquals(1, stack.updates);
    }

    @Test public void nativeCompletionAfterEarlyLayoutCoalescesAllIntermediateChanges() throws Exception {
        Events events = subscribe();
        stack.panel.mDozing = false;
        stack.addView(new Row("existing", 220));
        update("existing");
        stack.layoutPass();
        dozing(true);
        events.send(0.15f);
        update("existing");
        events.send(0.9f);
        stack.layoutPass();
        assertEquals(0, stack.updates);
        events.send(1f);
        stack.draw();
        events.send(1f);
        stack.layoutPass();
        assertEquals(1, stack.updates);
    }

    @Test public void completedTransitionRechecksUnchangedRowsAfterAnEarlyDozePass() throws Exception {
        Events events = subscribe();
        stack.addView(new Row("existing", 220));
        update("existing");
        dozing(true);
        stack.draw();
        assertEquals(1, stack.updates);
        events.send(0.5f);
        events.send(1f);
        stack.draw();
        events.send(1f);
        stack.draw();
        assertEquals(2, stack.updates);
    }

    @Test public void nativeStateArrivesBeforeAnimationAndUiResumesAfterProgressIsComplete() throws Exception {
        Events events = subscribe();
        stack.addView(new Row("existing", 220));
        update("existing");
        dozing(true);
        events.listener.onPanoramicAodStateChanged(true, false);
        stack.layoutPass();
        assertEquals(0, stack.updates);
        stack.panel.locked = false;
        events.send(1f);
        stack.draw();
        assertEquals(0, stack.updates);
        stack.panel.locked = true;
        events.listener.onPanoramicAodStateChanged(true, true);
        stack.draw();
        events.listener.onPanoramicAodStateChanged(true, true);
        stack.draw();
        assertEquals(1, stack.updates);
    }

    @Test public void nativePositionForThisPanelAndTheseRowsAvoidsAnExtraPass() throws Exception {
        Events events = subscribe();
        Row row = new Row("existing", 220);
        stack.addView(row);
        update("existing");
        dozing(true);
        events.send(1f);
        layout.positioned(stack.panel);
        stack.draw();
        stack.layoutPass();
        assertEquals(0, stack.updates);
        update("existing");
        layout.positioned(new Panel());
        stack.draw();
        assertEquals(1, stack.updates);
        update("existing");
        layout.positioned(stack.panel);
        row.height++;
        stack.layoutPass();
        assertEquals(2, stack.updates);
    }

    @Test public void nativePositionBeforeDozeDoesNotConsumeThePendingRow() {
        stack.panel.mDozing = false;
        stack.addView(new Row("existing", 220));
        update("existing");
        layout.laidOut(stack.getChildAt(0));
        layout.positioned(stack.panel);
        stack.draw();
        stack.panel.mDozing = true;
        stack.layoutPass(); // Firmware without the optional doze or progress adapter.
        assertEquals(1, stack.updates);
    }

    @Test public void reversingSleepAndLateProgressDoNotMoveTheAwakeOrUnlockedPanel() throws Exception {
        Events events = subscribe();
        stack.addView(new Row("existing", 220));
        update("existing");
        dozing(true);
        events.send(1f);
        events.send(0.9f);
        assertNull(stack.frame);
        dozing(false);
        events.send(1f);
        stack.layoutPass();
        assertEquals(0, stack.updates);
        dozing(true);
        layout.clear();
        events.send(0.5f);
        events.send(1f);
        assertNull(stack.frame);
        stack.layoutPass();
        assertEquals(0, stack.updates);
    }

    @Test public void oldPanoramicListenerCannotInvalidateAReplacementStack() throws Exception {
        Events old = subscribe();
        Stack previous = stack;
        stack = new Stack();
        stack.addView(new Row("existing", 220));
        update("existing");
        stack.layoutPass();
        old.send(1f);
        assertNull(previous.frame);
        assertNull(stack.frame);
        assertEquals(1, stack.updates);
    }

    @Test public void completionWhileDetachedWaitsForTheSameStackToReattach() throws Exception {
        Events events = subscribe();
        stack.addView(new Row("existing", 220));
        update("existing");
        stack.attached = false;
        layout.onViewDetachedFromWindow(stack);
        events.send(1f);
        assertNull(stack.frame);
        stack.attached = true;
        layout.onViewAttachedToWindow(stack);
        stack.draw();
        assertEquals(1, stack.updates);
    }

    @Test public void noPositionForNativeOnlyOrWithdrawnRowsAcrossMultipleSleepCycles() throws Exception {
        Events events = subscribe();
        stack.addView(new Row("native", 220));
        dozing(true);
        events.send(1f);
        stack.layoutPass();
        dozing(false);
        events.send(0f);
        update("withdrawn");
        dozing(true);
        events.send(1f);
        stack.draw();
        layout.publish(Set.of(), false);
        stack.addView(new Row("withdrawn", 220));
        stack.layoutPass();
        assertEquals(0, stack.updates);
    }

    @Test public void aLateVisibleRowAndContentChangesStillFollowNativeCompletion() throws Exception {
        Events events = subscribe();
        Row existing = new Row("existing", 210);
        Row late = new Row("late", 0);
        stack.addView(existing);
        stack.addView(late);
        layout.publish(Set.of("existing", "late"), true);
        dozing(true);
        events.send(1f);
        layout.positioned(stack.panel);
        stack.draw();
        assertEquals(0, stack.updates);
        late.height = 200;
        stack.layoutPass();
        assertEquals(1, stack.updates);
        layout.publish(Set.of("existing", "late"), true);
        stack.draw();
        assertEquals(2, stack.updates);
        stack.layoutPass();
        assertNull(stack.frame);
    }

    @Test public void sameRowContentChangesAndLateHeightChangesWithoutRebuildingTheList() {
        Row card = new Row("converted", 212);
        stack.addView(card);
        update("converted");
        stack.layoutPass();
        update("converted");
        update("converted");
        stack.draw();
        assertEquals(2, stack.updates);
        layout.publish(Set.of("converted"), false);
        stack.layoutPass();
        assertEquals(2, stack.updates);
        card.height = 300;
        stack.layoutPass();
        stack.layoutPass();
        assertEquals(3, stack.updates);
    }

    @Test public void aGroupedMemberRebindsAnExistingRepresentativeWithoutLayout() {
        stack.addView(new Row("first", 220));
        update("first");
        stack.layoutPass();
        layout.publish(Set.of("first"), true);
        stack.draw();
        assertEquals(2, stack.updates);
        layout.publish(Set.of("first"), false);
        stack.draw();
        assertEquals(2, stack.updates);
    }

    @Test public void ignoresUnpublishedHiddenAndUnrelatedCards() {
        Row card = new Row("converted", 200);
        stack.addView(card);
        layout.publish(Set.of(), false);
        stack.layoutPass();
        card.setVisibility(View.GONE);
        update("converted");
        stack.layoutPass();
        stack.removeView(card);
        stack.addView(new Row("native", 200));
        stack.layoutPass();
        assertEquals(0, stack.updates);
    }

    @Test public void wakeUnlockAndRemovalCancelPendingWork() {
        stack.addView(new Row("converted", 210));
        update("converted");
        layout.laidOut(stack.getChildAt(0));
        stack.panel.mDozing = false;
        stack.draw();
        update("converted");
        stack.draw();
        stack.panel.mDozing = true;
        update("converted");
        stack.panel.locked = false;
        stack.draw();
        stack.panel.locked = true;
        update("converted");
        layout.publish(Set.of(), false);
        assertNull(stack.frame);
        stack.layoutPass();
        assertEquals(0, stack.updates);
    }

    @Test public void replacingStackOrDetachingItDoesNotRepositionOldClock() {
        stack.addView(new Row("converted", 240));
        update("converted");
        layout.laidOut(stack.getChildAt(0));
        Stack old = stack;
        stack = new Stack();
        stack.addView(new Row("converted", 240));
        layout.laidOut(stack.getChildAt(0));
        assertNull(old.frame);
        layout.onViewDetachedFromWindow(stack);
        assertNull(stack.frame);
        old.draw();
        stack.draw();
        assertEquals(0, stack.updates + old.updates);
    }

    @Test public void recycledCardWithSameIdentityAndHeightStillGetsItsOwnLayout() {
        stack.addView(new Row("converted", 240));
        update("converted");
        stack.layoutPass();
        stack.removeAllViews();
        stack.addView(new Row("converted", 240));
        stack.layoutPass();
        assertEquals(2, stack.updates);
    }

    @Test public void invalidHostStopsOnlyTheExtraLayoutPass() throws Exception {
        var failures = new java.util.ArrayList<Throwable>();
        layout = new NotificationAodLayout(Stack.class, Panel.class, Row.class, Item.class, failures::add);
        stack.addView(new Row("converted", -1));
        update("converted");
        stack.layoutPass();
        update("converted");
        stack.layoutPass();
        assertEquals(1, failures.size());
        assertEquals(0, stack.updates);
        assertEquals(1, stack.getChildCount());
        assertEquals(View.VISIBLE, stack.getChildAt(0).getVisibility());
    }
}
