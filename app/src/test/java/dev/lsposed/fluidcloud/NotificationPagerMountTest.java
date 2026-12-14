package dev.lsposed.fluidcloud;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NotificationPagerMountTest {
    @Test public void rebuildingOriginalTemplateKeepsPagesAttachedAndRestoresNativeRowOnExit() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        var translated = new ArrayList<View>();
        row.addView(original, new FrameLayout.LayoutParams(-1, -2));
        original.addView(new View(ctx));
        original.layout(0, 0, 500, 120);
        translated.add(original);
        var mount = new NotificationPagerMount(row, original, pages, translated);
        mount.present(0);
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(View.INVISIBLE, pages.getVisibility());
        mount.present(120);
        original.removeAllViews();
        original.addView(new View(ctx), -1, 280);
        assertSame(row, pages.getParent());
        assertEquals(View.INVISIBLE, original.getVisibility());
        assertEquals(View.VISIBLE, pages.getVisibility());
        for (int height : new int[]{160, 200, 240, 200, 160, 120}) {
            mount.present(height);
            assertEquals(height, pages.getLayoutParams().height);
            assertEquals(height, original.getLayoutParams().height);
        }
        assertTrue(translated.contains(pages));
        mount.remove();
        assertNull(pages.getParent());
        assertFalse(translated.contains(pages));
        assertTrue(translated.contains(original));
        assertEquals(-2, original.getLayoutParams().height);
        assertEquals(View.VISIBLE, original.getVisibility());
    }

    @Test public void lockscreenCommitsOnlyTheSettledSelectedPage() {
        assertTrue(NotificationPagerMount.settled(0, 0, 0));
        assertFalse(NotificationPagerMount.settled(.65f, 0, 1));
        assertFalse(NotificationPagerMount.settled(1, 1, 2));
        assertFalse(NotificationPagerMount.settled(.96f, 1, 0));
        assertFalse(NotificationPagerMount.settled(1, 0, 0));
        assertTrue(NotificationPagerMount.settled(1, 1, 0));
    }

    @Test public void expandedPageDragDrivesEachHeightOnceIncludingReversalAndSnapBack() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var body = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        row.addView(body, -1, 120);
        var mount = new NotificationPagerMount(row, body, pages, new ArrayList<>(), true);
        var expanded = new NotificationPagerMount.Expanded(row, body);
        expanded.mount(pages);
        mount.showWithinNativeBody();
        int width = View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY);
        for (float fraction : new float[]{.25f, .5f, .125f, 0, .75f, 1}) {
            int height = NotificationPagerMount.between(120, 280, fraction);
            expanded.pageResize(height, true);
            mount.present(height, true);
            row.measure(width, 0);
            assertTrue(expanded.followsPage());
            row.layout(0, 0, 500, row.getMeasuredHeight());
            assertEquals(height, row.getHeight());
            assertEquals(height, pages.getHeight());
            assertTrue(expanded.consumePageResize());
            assertFalse(expanded.consumePageResize());
        }
        expanded.pageResize(310, false);
        mount.present(310, true);
        row.measure(width, 0);
        assertFalse(expanded.followsPage());
        expanded.close();
        mount.remove();
    }

    public static class LockRow extends FrameLayout {
        int visibleHeight = 120, notified;
        LockRow() { super(RuntimeEnvironment.getApplication()); }
        public int getActualHeight() { return visibleHeight; }
        public void setActualHeight(int height, boolean notify) {
            visibleHeight = height;
            if (notify) notified++;
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void lockDragDoesNotRequestStackLayoutOrOverwriteNativeOffsets() throws Exception {
        var ctx = RuntimeEnvironment.getApplication();
        var stack = new FrameLayout(ctx);
        var row = new LockRow();
        var follower = new LockRow();
        var clock = new View(ctx);
        var body = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        stack.addView(clock, 500, 80);
        stack.addView(row, 500, 120);
        stack.addView(follower, 500, 120);
        row.setTranslationY(80);
        follower.setTranslationY(215);
        row.addView(body, -1, 120);
        var mount = new NotificationPagerMount(row, body, pages, new ArrayList<>());
        mount.present(120);
        stack.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY), 0);
        stack.layout(0, 0, 500, 500);
        var bounds = new NotificationPagerPreview.Bounds(LockRow.class, LockRow.class.getMethod("getActualHeight"),
                LockRow.class.getMethod("setActualHeight", int.class, boolean.class));
        var preview = new NotificationPagerPreview(bounds, row, pages, null);
        for (int height : new int[]{132, 176, 240, 180, 120, 90}) {
            preview.move(height, height > 120 ? 240 : 90);
            assertEquals(height, row.getActualHeight());
            assertEquals(height, pages.getHeight());
            assertEquals(120, pages.getLayoutParams().height);
            assertEquals(120, body.getHeight());
            assertEquals(120, row.getHeight());
            assertEquals(0, row.notified);
            assertFalse(stack.isLayoutRequested());
            assertNull(clock.getAnimationMatrix());
            assertEquals(215, follower.getTranslationY(), 0f);
            float[] point = {0, 0};
            if (follower.getAnimationMatrix() != null) follower.getAnimationMatrix().mapPoints(point);
            assertEquals(height - 120, point[1], 0f);
        }
        preview.finish();
        assertEquals(120, row.getActualHeight());
        assertEquals(120, pages.getHeight());
        assertNull(follower.getAnimationMatrix());
        assertFalse(stack.isLayoutRequested());
        preview.move(145, 160);
        row.setActualHeight(120, false);
        pages.layout(0, 0, 500, 120);
        row.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(145, row.getActualHeight());
        assertEquals(145, pages.getHeight());
        assertFalse(stack.isLayoutRequested());
        // The stack can run its own pre-draw callback after the pager's.
        row.setActualHeight(120, false);
        row.getViewTreeObserver().dispatchOnDraw();
        assertEquals(145, row.getActualHeight());
        assertFalse(stack.isLayoutRequested());
        preview.finish(160);
        assertEquals(160, row.getActualHeight());
        assertEquals(160, pages.getHeight());
        assertNull(follower.getAnimationMatrix());
        assertEquals(0, row.notified);
        assertFalse(stack.isLayoutRequested());
        preview.move(175, 180);
        var foreign = new android.graphics.Matrix();
        foreign.setTranslate(8, 16);
        follower.setAnimationMatrix(foreign);
        row.setActualHeight(180, false);
        row.getViewTreeObserver().dispatchOnDraw();
        assertEquals(180, row.getActualHeight());
        preview.finish();
        assertEquals(180, row.getActualHeight());
        assertEquals(foreign, follower.getAnimationMatrix());
        mount.remove();
    }

    @Test public void lastMovableCardDoesNotInheritEndDampingFromTheNativeList() {
        var card = new LockRow();
        var notification = new android.widget.TextView(RuntimeEnvironment.getApplication());
        var tail = NotificationStackProjection.notificationTail(List.of(card, notification), notification.getClass());
        var layout = new NotificationStackProjection.Layout(600, 8, 160, null, tail);
        assertTrue(layout.restart(card, 120));
        assertFalse(layout.restart(notification, 120));
        assertTrue(layout.restart(notification, 161));
        assertNull(NotificationStackProjection.notificationTail(List.of(card), notification.getClass()));
        assertNull(NotificationStackProjection.notificationTail(List.of(), View.class));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void enteringAndLeavingStackInterpolatesVisibleBoundsWithoutChangingSystemProperties() {
        var view = new LockRow();
        view.layout(0, 0, 500, 120);
        view.setTranslationY(200);
        var follower = new NotificationPagerPreview.Follower(view, 120);
        follower.target = new NotificationStackProjection.Placement(224, .9f);
        assertTrue(follower.move(60, 120));
        float[] center = {250, 260, 500, 260};
        view.getAnimationMatrix().mapPoints(center);
        assertArrayEquals(new float[]{250, 272, 487.5f, 272}, center, .001f);
        assertEquals(1f, view.getScaleX(), 0f);
        assertEquals(200f, view.getTranslationY(), 0f);
        assertTrue(follower.move(0, 120));
        assertNull(view.getAnimationMatrix());
        view.setTranslationY(224);
        view.setScaleX(.9f);
        view.setScaleY(.9f);
        var returning = new NotificationPagerPreview.Follower(view, 120);
        returning.target = new NotificationStackProjection.Placement(200, 1f);
        assertTrue(returning.move(-120, -120));
        float[] point = {250, 284};
        view.getAnimationMatrix().mapPoints(point);
        assertEquals(260f, point[1], .001f);
        returning.restore();
        assertNull(view.getAnimationMatrix());
        assertEquals(.9f, view.getScaleX(), 0f);
    }

    @Test public void expandedPagerReplacesTheNativeCardOnlyAfterBothHeightsHaveLanded() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        row.addView(original, new FrameLayout.LayoutParams(-1, 120));
        original.layout(0, 0, 500, 120);
        var mount = new NotificationPagerMount(row, original, pages, new ArrayList<>());
        mount.present(180, true);
        original.layout(0, 0, 500, 180);
        mount.showLaidOut();
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(View.INVISIBLE, pages.getVisibility());

        pages.layout(0, 0, 500, 180);
        mount.showLaidOut();
        assertEquals(View.INVISIBLE, original.getVisibility());
        assertEquals(View.VISIBLE, pages.getVisibility());
        mount.remove();
        assertEquals(120, original.getLayoutParams().height);
    }

    @Test public void dismissingBeforePagerPresentationRestoresTheOriginalHeight() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        row.addView(original, new FrameLayout.LayoutParams(-1, 120));
        var mount = new NotificationPagerMount(row, original, new FrameLayout(ctx), new ArrayList<>());
        mount.present(180, true);
        mount.present(164, true);
        mount.remove();
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(120, original.getLayoutParams().height);
    }

    @Test public void expandedPagerShowsDuringTheAnimationWithoutOverridingNativeHeight() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        row.addView(original, new FrameLayout.LayoutParams(-1, -2));
        var mount = new NotificationPagerMount(row, original, pages, new ArrayList<>(), true);
        assertFalse(mount.layoutWithinNativeBody());
        assertEquals(View.VISIBLE, original.getVisibility());

        original.layout(4, 12, 504, 132);
        assertTrue(mount.layoutWithinNativeBody());
        assertEquals(View.INVISIBLE, pages.getVisibility());
        mount.showWithinNativeBody();
        assertEquals(View.VISIBLE, pages.getVisibility());
        assertEquals(View.INVISIBLE, original.getVisibility());
        assertEquals(-2, original.getLayoutParams().height);
        assertEquals(120, pages.getHeight());
        assertEquals(12, pages.getTop());
        assertEquals(0, pages.getLayoutParams().height);

        mount.present(180, true);
        assertEquals(180, original.getLayoutParams().height);
        assertFalse(mount.layoutWithinNativeBody());
        mount.remove();
        assertEquals(-2, original.getLayoutParams().height);
        assertEquals(View.VISIBLE, original.getVisibility());
    }

    @Test public void expandedPagerDoesNotCarryTheCameraInsetToTheSecondRowAfterSettling() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        var pages = new FrameLayout(ctx);
        var params = new FrameLayout.LayoutParams(-1, 412);
        params.topMargin = 138;
        row.addView(original, params);
        var mount = new NotificationPagerMount(row, original, pages, new ArrayList<>(), true);
        var expanded = new NotificationPagerMount.Expanded(row, original);
        expanded.mount(pages);
        int width = View.MeasureSpec.makeMeasureSpec(1158, View.MeasureSpec.EXACTLY);
        row.measure(width, 0);
        row.layout(0, 0, 1158, row.getMeasuredHeight());
        assertEquals(550, row.getHeight());
        assertTrue(mount.layoutWithinNativeBody());
        mount.showWithinNativeBody();
        params.topMargin = 0;
        original.setLayoutParams(params);
        mount.present(412, true);
        row.measure(width, 0);
        row.layout(0, 0, 1158, row.getMeasuredHeight());
        expanded.matchBody();
        assertEquals(412, row.getHeight());
        assertEquals(original.getY(), pages.getY(), 0f);
        params.topMargin = 138;
        original.setLayoutParams(params);
        mount.present(280, true);
        row.measure(width, 0);
        row.layout(0, 0, 1158, row.getMeasuredHeight());
        expanded.matchBody();
        assertEquals(418, row.getHeight());
        assertEquals(original.getY(), pages.getY(), 0f);
        expanded.close();
        mount.remove();
    }

    @Test public void detachingAPagerRetainsTheHeightChosenByTheNativeLayoutAfterRotation() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        row.addView(original, new FrameLayout.LayoutParams(-1, 120));
        original.layout(0, 0, 500, 120);
        var mount = new NotificationPagerMount(row, original, new FrameLayout(ctx), new ArrayList<>());
        mount.present(280);
        original.setLayoutParams(new FrameLayout.LayoutParams(-1, 184));
        mount.present(220);
        mount.remove();
        assertEquals(184, original.getLayoutParams().height);
        assertEquals(View.VISIBLE, original.getVisibility());
    }

    @Test public void recyclingAnExpandedCardMakesItsNativeContentVisibleBeforeTheNextBind() {
        var activity = Robolectric.buildActivity(Activity.class).setup().get();
        var list = new FrameLayout(activity);
        var oldRow = new FrameLayout(activity);
        var nextRow = new FrameLayout(activity);
        list.addView(oldRow);
        list.addView(nextRow);
        activity.setContentView(list);
        var original = new FrameLayout(activity);
        var pages = new FrameLayout(activity);
        oldRow.addView(original, new FrameLayout.LayoutParams(-1, 120));
        var mount = new NotificationPagerMount(oldRow, original, pages, new ArrayList<>());
        mount.present(240);
        assertTrue(original.isAttachedToWindow());
        assertEquals(View.INVISIBLE, original.getVisibility());

        // Native CardView can clear its own children while the list holder stays attached.
        oldRow.removeView(original);
        assertFalse(mount.bound());
        assertEquals(View.INVISIBLE, pages.getVisibility());
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(120, original.getLayoutParams().height);

        nextRow.addView(original, new FrameLayout.LayoutParams(-1, 160));
        var next = new NotificationPagerMount(nextRow, original, new FrameLayout(activity), new ArrayList<>());
        next.present(280);
        mount.remove();
        assertEquals(View.INVISIBLE, original.getVisibility());
        assertEquals(280, original.getLayoutParams().height);
        next.remove();
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(160, original.getLayoutParams().height);
    }

    @Test public void losingThePagerShellRevealsTheNativeCardEvenWhenItsHolderStaysAttached() {
        var activity = Robolectric.buildActivity(Activity.class).setup().get();
        var row = new FrameLayout(activity);
        activity.setContentView(row);
        var original = new FrameLayout(activity);
        var shell = new FrameLayout(activity);
        row.addView(original, new FrameLayout.LayoutParams(-1, 120));
        var mount = new NotificationPagerMount(row, original, shell, new ArrayList<>());
        mount.present(240);
        row.removeView(shell);

        assertFalse(mount.bound());
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(120, original.getLayoutParams().height);
        mount.present(260);
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(120, original.getLayoutParams().height);
        mount.remove();
    }

    @Test public void lateUnmountRestoresDetachedContentWithItsOriginalLayoutParams() {
        var ctx = RuntimeEnvironment.getApplication();
        var row = new FrameLayout(ctx);
        var original = new FrameLayout(ctx);
        row.addView(original, new FrameLayout.LayoutParams(-1, 120));
        var mount = new NotificationPagerMount(row, original, new FrameLayout(ctx), new ArrayList<>());
        mount.present(240);
        row.removeView(original);
        mount.remove();
        assertEquals(View.VISIBLE, original.getVisibility());
        assertEquals(120, original.getLayoutParams().height);
    }

    @Test public void heightFollowsActualPageFractionInBothDirectionsWithoutGuessingMissingSizes() {
        assertEquals(120, NotificationPagerMount.between(120, 0, 0));
        assertEquals(160, NotificationPagerMount.between(120, 280, .25f));
        assertEquals(200, NotificationPagerMount.between(120, 280, .5f));
        assertEquals(240, NotificationPagerMount.between(120, 280, .75f));
        assertEquals(160, NotificationPagerMount.between(280, 120, .75f));
        assertEquals(280, NotificationPagerMount.between(120, 280, 1));
        assertEquals(120, NotificationPagerMount.between(120, 120, .9f));
        assertEquals(0, NotificationPagerMount.between(120, 0, .5f));
        assertEquals(0, NotificationPagerMount.between(0, 280, .5f));
    }

    @Test public void reversingPastTheStartCannotClearInTheOppositeDirection() {
        assertEquals(160f, NativeNotificationCardTouch.outwardDistance(160f, 1), 0f);
        assertEquals(-160f, NativeNotificationCardTouch.outwardDistance(-160f, -1), 0f);
        float reversed = NativeNotificationCardTouch.outwardDistance(-250f, 1);
        assertFalse(NativeNotificationCardTouch.shouldDismiss(reversed, -2500f, 400, 10, 50));
    }

    @Test public void aShortSwipeNeedsAnOutwardFlingAndLongDragsCanClearWithoutOne() {
        assertFalse(NativeNotificationCardTouch.shouldDismiss(24f, 2500f, 400, 10, 50));
        assertFalse(NativeNotificationCardTouch.shouldDismiss(-64f, 500f, 400, 10, 50));
        assertTrue(NativeNotificationCardTouch.shouldDismiss(-64f, -500f, 400, 10, 50));
        assertTrue(NativeNotificationCardTouch.shouldDismiss(140f, 0f, 400, 10, 50));
    }
}
