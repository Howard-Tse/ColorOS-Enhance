package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NotificationCloudGroupingTest {
    @Test public void allUsersUsbKeepsItsOriginalIdentityContentAndIconWithoutACloneBadge() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var n = new Notification.Builder(context, "USB").setSmallIcon(android.R.drawable.stat_notify_more)
                .setOngoing(true).setContentTitle("USB 已连接").setContentText("正在充电").build();
        var all = (UserHandle) UserHandle.class.getField("ALL").get(null);
        var usb = new StatusBarNotification("android", "android", 7, null, android.os.Process.SYSTEM_UID, 0, 0, n, all, 12);
        var row = new NotificationCloudStore.Entry<>(usb.getKey(), "android", "USB", usb, 1, false);
        var rendered = NotificationCloudActions.copyMember(List.of(row), null);
        assertNotSame(usb, rendered);
        assertEquals(usb.getKey(), rendered.getKey());
        assertEquals(all, rendered.getUser());
        var icons = new NotificationCloneBadge(context);
        icons.decorate(rendered, -1);
        assertEquals("USB 已连接", rendered.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals("正在充电", NativeNotificationCapsule.captionText(rendered, context,
                dev.howard.colorosenhance.notifications.NotificationCloudRules.CapsuleText.CONTENT));
        assertNotNull(icons.selectCapsuleIcon(rendered,
                dev.howard.colorosenhance.notifications.NotificationCloudRules.CapsuleIcon.SMALL, -1));
        assertNull(n.extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON));
    }
    private NotificationCloudStore.Entry<StatusBarNotification> item(String pkg, int id, String conversation) {
        return item(pkg, id, conversation, 12345);
    }

    private NotificationCloudStore.Entry<StatusBarNotification> item(String pkg, int id, String conversation, int uid) {
        var n = new Notification.Builder(RuntimeEnvironment.getApplication(), "test")
                .setSmallIcon(id == 1 ? android.R.drawable.stat_notify_chat : android.R.drawable.stat_notify_more)
                .setContentTitle("Test").setShortcutId(conversation).build();
        var sbn = new StatusBarNotification(pkg, pkg, id, null, uid, 0, 0, n, UserHandle.getUserHandleForUid(uid), id);
        return new NotificationCloudStore.Entry<>(sbn.getKey(), pkg, "test", sbn, id + 1, false);
    }
    @Test public void groupsAreSeparateForAppsAndConversationsAndPreserveRepresentative() {
        var a = item("first.app", 1, "one"); var b = item("first.app", 2, "one");
        var c = item("first.app", 3, "two"); var d = item("second.app", 4, "one");
        var groups = NotificationCloudGrouping.groups(List.of(a, b, c, d), true);
        assertEquals(3, groups.size()); assertEquals(List.of(a, b), groups.get(0)); assertSame(a, groups.get(0).get(0));
    }
    @Test public void ongoingIconFollowsTheVisibleMemberEvenIfTheGroupKeyStaysTheSame() {
        var first = item("test.app", 1, "one");
        var latest = item("test.app", 2, "one");
        latest.value().getNotification().flags |= Notification.FLAG_ONGOING_EVENT;
        assertNull(NotificationCloudGrouping.ongoingSourceKey(null));
        assertEquals(latest.key(), NotificationCloudGrouping.ongoingSourceKey(List.of(first, latest)));
        assertEquals(latest.key(), NotificationCloudGrouping.ongoingSourceKey(List.of(latest, first)));
        assertNull(NotificationCloudGrouping.ongoingSourceKey(List.of(latest, repost(first, 3))));
        first.value().getNotification().flags |= Notification.FLAG_ONGOING_EVENT;
        assertEquals(latest.key(), NotificationCloudGrouping.ongoingSourceKey(List.of(first, latest)));
        assertEquals(first.key(), NotificationCloudGrouping.ongoingSourceKey(List.of(first)));
    }
    @Test public void mainAppAndEachCloneKeepSeparateGroupsAndRenderIdentity() {
        var main = item("test.app", 1, "one");
        var firstClone = item("test.app", 1, "one", 1_112_345);
        var secondClone = item("test.app", 1, "one", 2_112_345);
        var secondCloneUpdate = item("test.app", 2, "one", 2_112_345);
        var groups = NotificationCloudGrouping.groups(List.of(main, firstClone, secondClone, secondCloneUpdate), true);
        assertEquals(List.of(List.of(main), List.of(firstClone), List.of(secondClone, secondCloneUpdate)), groups);
        var render = NotificationCloudActions.copyMember(groups.getLast(), null);
        assertEquals(secondClone.key(), render.getKey());
        assertEquals(secondClone.value().getUser(), render.getUser());
        assertEquals(secondClone.value().getUid(), render.getUid());
    }
    @Test public void cloneBadgeAppearsOnlyOnTheRenderedCloneTitle() {
        var owner = item("test.app", 1, null).value();
        var clone = item("test.app", 1, null, 1_112_345).value();
        var rendered = clone.clone();
        var badge = new NotificationCloneBadge(RuntimeEnvironment.getApplication());
        badge.decorate(owner, -1);
        badge.decorate(rendered, 11);
        assertEquals("Test", owner.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals("Test", clone.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals("Test\u00a0" + RuntimeEnvironment.getApplication().getString(dev.howard.colorosenhance.R.string.cloud_clone_badge),
                rendered.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertNull(owner.getNotification().extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON));
        assertNull(clone.getNotification().extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON));
        var first = rendered.getNotification().extras.getParcelable(
                NotificationCloneBadge.CAPSULE_ICON, android.graphics.drawable.Icon.class);
        assertNotNull(first);
        var next = clone.clone();
        badge.decorate(next, 11);
        assertSame(first, next.getNotification().extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON,
                android.graphics.drawable.Icon.class));
    }
    @Test public void individualModeDoesNotDropNotificationsPastTheNativeFourCandidateLimit() {
        var items = new ArrayList<NotificationCloudStore.Entry<StatusBarNotification>>();
        for (int i = 0; i < 200; i++) items.add(item("test.app", i, null));
        assertEquals(200, NotificationCloudGrouping.groups(items, false).size());
        var grouped = NotificationCloudGrouping.groups(items, true);
        assertEquals(1, grouped.size()); assertEquals(200, grouped.get(0).size());
    }

    private static NotificationCloudStore.Entry<StatusBarNotification> repost(
            NotificationCloudStore.Entry<StatusBarNotification> prior, long time) {
        var value = prior.value();
        var next = new StatusBarNotification(prior.app(), prior.app(), value.getId(), null, value.getUid(),
                0, 0, value.getNotification().clone(), value.getUser(), time);
        return new NotificationCloudStore.Entry<>(prior.key(), prior.app(), prior.channel(), next,
                prior.revision() + 10, prior.ready());
    }

    @Test public void updatingTheFirstConversationKeepsTheRowButReplacesIconTextAndOpenTargetTogether() {
        var first = item("app", 1, "thread");
        var second = item("app", 2, "thread");
        var update = repost(first, 3);
        var group = List.of(update, second);
        for (var entry : group) {
            var notification = entry.value().getNotification();
            notification.extras.putString(Notification.EXTRA_TEXT, entry.key());
            notification.contentIntent = android.app.PendingIntent.getActivity(RuntimeEnvironment.getApplication(),
                    entry.value().getId(), new android.content.Intent("open"), android.app.PendingIntent.FLAG_IMMUTABLE);
        }
        assertSame(update, NotificationCloudGrouping.latest(group));
        assertEquals(update.revision(), NotificationCloudGrouping.renderVersion(group).latest());
        var page = new NotificationShadePages().resolve(group, false);
        assertEquals(first.key(), page.rowKey());
        assertSame(update, page.member());
        assertSame(second, page.step(1).member());
        for (var current : List.of(page, page.step(1))) {
            var copy = NotificationCloudActions.copyMember(current.members(), current);
            assertEquals(first.key(), copy.getKey());
            assertEquals(current.member().key(), copy.getNotification().extras.getString(Notification.EXTRA_TEXT));
            assertEquals(current.member().value().getNotification().contentIntent, copy.getNotification().contentIntent);
            assertEquals(current.member().value().getNotification().getSmallIcon().getResId(),
                    copy.getNotification().getSmallIcon().getResId());
        }
        assertEquals(first.key(), NotificationCloudActions.copyMember(group, null).getNotification()
                .extras.getString(Notification.EXTRA_TEXT));
    }

    @Test public void onlyTheRenderedMembersAndTotalCountInvalidateTheGroupedTemplate() {
        var first = item("test.app", 1, "group");
        var middle = item("test.app", 2, "group");
        var latest = item("test.app", 3, "group");
        var initial = NotificationCloudGrouping.renderVersion(List.of(first, middle, latest));
        assertEquals(initial, NotificationCloudGrouping.renderVersion(List.of(first, updated(middle), latest)));
        assertNotEquals(initial, NotificationCloudGrouping.renderVersion(List.of(first, repost(middle, 4), latest)));
        assertNotEquals(initial, NotificationCloudGrouping.renderVersion(List.of(updated(first), middle, latest)));
        assertNotEquals(initial, NotificationCloudGrouping.renderVersion(List.of(first, middle, updated(latest))));
        assertNotEquals(initial, NotificationCloudGrouping.renderVersion(List.of(first, latest)));
        assertNotEquals(NotificationCloudGrouping.renderVersion(List.of(latest)),
                NotificationCloudGrouping.renderVersion(List.of(updated(latest))));
    }

    private static StatusBarNotification grouped(int id, String group, boolean summary) {
        var context = RuntimeEnvironment.getApplication();
        var notification = new Notification.Builder(context, "test").setSmallIcon(android.R.drawable.stat_notify_more)
                .setGroup(group).setGroupSummary(summary).build();
        return new StatusBarNotification("source", "source", id, null, 12345, 0, 0, notification,
                android.os.Process.myUserHandle(), id);
    }

    @Test public void shadeStartsAtNewestAndFollowsTheSelectedNotificationThroughUpdates() {
        var pages = new NotificationShadePages();
        var a = item("app", 1, "thread");
        var b = item("app", 2, "thread");
        var c = item("app", 3, "thread");
        var first = pages.resolve(List.of(a, b, c), false);
        assertEquals(1, first.number());
        assertSame(c, first.member());
        assertNull(first.step(-1));
        var next = first.step(1);
        pages.turned(next);
        assertEquals(2, next.number());
        assertSame(b, next.member());
        assertNull(next.step(1).step(1));
        var newer = item("app", 4, "thread");
        var changed = pages.resolve(List.of(b, c, newer), false);
        assertSame(b, changed.member());
        assertEquals(3, changed.number());
        assertFalse(changed.sameContent(next));
        assertFalse(pages.resolve(List.of(updated(b), c, newer), false).sameContent(changed));
        assertTrue(pages.resolve(List.of(b, updated(c), newer), false).sameContent(changed));
    }

    @Test public void lockscreenOnlyPagesThroughTheAllowedProjection() {
        var pages = new NotificationShadePages();
        var a = item("app", 1, "thread");
        var b = item("app", 2, "thread");
        var c = item("app", 3, "thread");
        pages.turned(pages.resolve(List.of(a, b, c), false).step(1));
        var locked = pages.resolve(List.of(a, c), true);
        assertEquals(1, locked.number());
        assertSame(a, locked.step(1).member());
        assertNull(locked.step(1).step(1));
        assertNull(pages.resolve(List.of(c), true));
        pages.bind(a.key(), locked);
        pages.retain(java.util.Set.of(a.key()));
        assertSame(c, pages.resolve(List.of(a, b, c), false).member());
        pages.retain(java.util.Set.of());
        assertTrue(pages.isEmpty());
    }

    @Test public void reopeningExpandedCardsStartsAtTheNewestMemberWithoutChangingTheShadeSelection() {
        var expanded = new NotificationShadePages();
        var shade = new NotificationShadePages();
        var first = item("app", 1, "thread");
        var second = item("app", 2, "thread");
        var third = item("app", 3, "thread");
        var group = List.of(first, second, third);
        expanded.turned(expanded.resolve(group, false).step(1));
        shade.turned(shade.resolve(group, false).step(1));
        assertSame(second, expanded.resolve(group, false).member());

        expanded.resetSelection();
        assertSame(third, expanded.current(first.key()).member());
        assertSame(third, expanded.resolve(group, false).member());
        assertSame(second, shade.current(first.key()).member());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void openingTemplateHasTheSameTitleHeightAsTheFirstPageEvenAfterTurning() {
        var older = item("app", 1, "thread");
        var latest = item("app", 2, "thread");
        String title = "测试通知服务-编号036";
        older.value().getNotification().extras.putString(Notification.EXTRA_TITLE, title + " 另一条长标题");
        latest.value().getNotification().extras.putString(Notification.EXTRA_TITLE, title);
        var group = List.of(older, latest);
        var pages = new NotificationShadePages();
        var first = pages.resolve(group, false);
        pages.turned(first.step(1));
        var selected = pages.resolve(group, false);
        var opening = selected.firstPage();
        assertSame(older, selected.member());
        assertSame(latest, opening.member());
        assertSame(older, pages.current(older.key()).member());
        var nativeRow = NotificationCloudActions.copyMember(group, opening);
        assertEquals(older.key(), nativeRow.getKey());
        var initial = nativeRow.getNotification().extras.getString(Notification.EXTRA_TITLE);
        var visible = NotificationCloudActions.copyMember(group, first).getNotification().extras.getString(Notification.EXTRA_TITLE);
        var summary = NotificationCloudActions.copyMember(group, null).getNotification().extras.getString(Notification.EXTRA_TITLE);
        assertEquals(title, initial);
        assertEquals(title + " · 2 条", summary);
        var paint = new android.text.TextPaint();
        paint.setTextSize(32);
        int width = (int) Math.ceil(android.text.Layout.getDesiredWidth(visible, paint)) + 1;
        java.util.function.ToIntFunction<String> height = text ->
                android.text.StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).build().getHeight();
        assertTrue(height.applyAsInt(summary) > height.applyAsInt(visible));
        assertEquals(height.applyAsInt(visible), height.applyAsInt(initial));
    }

    @Test public void pageKeepsRowIdentityButBindsTheDisplayedMembersContentAndActions() {
        var first = item("app", 1, "thread");
        var middle = item("app", 2, "thread");
        var last = item("app", 3, "thread");
        var group = List.of(first, middle, last);
        for (var entry : group) {
            var n = entry.value().getNotification();
            n.extras.putCharSequence(Notification.EXTRA_TEXT, entry.key());
            n.contentIntent = android.app.PendingIntent.getActivity(RuntimeEnvironment.getApplication(),
                    entry.value().getId(), new android.content.Intent("open"), android.app.PendingIntent.FLAG_IMMUTABLE);
            n.actions = new Notification.Action[]{new Notification.Action.Builder(null, "按钮", n.contentIntent).build()};
        }
        var page = new NotificationShadePages().resolve(group, true).step(1);
        var rendered = NotificationCloudActions.copyMember(group, page);
        assertEquals(first.key(), rendered.getKey());
        var n = rendered.getNotification();
        NotificationLockscreenCards.preparePreview(n);
        assertEquals(middle.key(), n.extras.getCharSequence(Notification.EXTRA_TEXT));
        assertEquals("Test", n.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals(middle.value().getNotification().contentIntent, n.contentIntent);
        assertEquals(n.contentIntent, n.actions[0].actionIntent);
        assertEquals("Test", middle.value().getNotification().extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals(last.key(), NotificationCloudActions.copyMember(group, null).getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    @Test public void onlyFreshGroupContentCanRequestSelectionOfAnExistingCapsule() {
        var before = new NotificationCloudGrouping.RenderVersion(1, 3, 2);
        assertFalse(NotificationCloudGrouping.newerContent(null, before));
        assertFalse(NotificationCloudGrouping.newerContent(before, before));
        assertFalse(NotificationCloudGrouping.newerContent(before, new NotificationCloudGrouping.RenderVersion(1, 1, 1)));
        assertFalse(NotificationCloudGrouping.newerContent(before, new NotificationCloudGrouping.RenderVersion(2, 3, 1)));
        assertTrue(NotificationCloudGrouping.newerContent(before, new NotificationCloudGrouping.RenderVersion(1, 4, 2)));
    }

    @Test public void repeatedSleepOnlyKeepsPagesFromTheLockscreenProjection() {
        var pages = new NotificationShadePages();
        var a = item("app", 1, "thread");
        var b = item("app", 2, "thread");
        var group = List.of(a, b);
        pages.turned(pages.resolve(group, false).at(1));
        pages.clearUnlocked();
        assertTrue(pages.isEmpty());
        assertSame(b, pages.resolve(group, true).member());
        var locked = pages.resolve(group, true).at(1);
        pages.turned(locked);
        pages.clearUnlocked();
        assertSame(locked, pages.current(a.key()));
        assertSame(a, pages.resolve(group, true).member());
        pages.retain(java.util.Set.of());
        assertTrue(pages.isEmpty());
    }

    @Test public void actionlessMemberNeverInheritsTheRowAnchorsButtons() {
        var first = item("app", 1, "thread");
        var latest = item("app", 2, "thread");
        var group = List.of(first, latest);
        var action = new Notification.Action.Builder(null, "更新", null).build();
        first.value().getNotification().actions = new Notification.Action[]{action};
        for (boolean locked : new boolean[]{false, true}) {
            var page = new NotificationShadePages().resolve(group, locked);
            assertSame(latest, page.member());
            assertNull(NotificationCloudActions.copyMember(group, page).getNotification().actions);
            assertEquals(1, NotificationCloudActions.copyMember(group, page.at(1)).getNotification().actions.length);
        }
        assertNull(NotificationCloudActions.copyMember(group, null).getNotification().actions);
        assertSame(action, first.value().getNotification().actions[0]);
    }

    @Test public void mapsNativeZeroBasedPagesToTheirNotificationWithoutChangingTheTitle() {
        var a = item("app", 1, null);
        var b = item("app", 2, null);
        var c = item("app", 3, null);
        var group = new NotificationShadePages().resolve(List.of(a, b, c), false);
        assertSame(c, group.at(0).member());
        assertSame(b, group.at(1).member());
        assertSame(a, group.at(2).member());
        assertEquals(3, group.at(2).number());
        assertEquals(group.rowKey(), group.at(1).rowKey());
    }

    @Test public void mediaPageScaleIsSymmetricWhenReversingAndReturnsToFullSize() {
        assertEquals(1f, NativeNotificationShadePaging.mediaScale(0f), .0001f);
        assertEquals(.8f, NativeNotificationShadePaging.mediaScale(.5f), .0001f);
        assertEquals(.9f, NativeNotificationShadePaging.mediaScale(.075f), .0001f);
        assertEquals(.9f, NativeNotificationShadePaging.mediaScale(.925f), .0001f);
        assertEquals(1f, NativeNotificationShadePaging.mediaScale(1f), .0001f);
    }

    @Test public void navigateToMatchingNativeSummaryEvenWithOtherGroupsPresent() {
        var summary = grouped(1, "group", true);
        var a = grouped(2, "group", false);
        var b = grouped(3, "group", false);
        var unrelated = grouped(4, "other", false);
        var selected = java.util.Set.of(a.getKey(), b.getKey());
        assertTrue(NotificationCloudGrouping.hasMatchingSummary(List.of(summary, a, unrelated, b), selected,
                java.util.Set.of(a.getKey(), b.getKey(), unrelated.getKey())));
    }

    @Test public void focusCloudMembersWhenNativeGroupIncludesAnotherConversationOrHasNoSummary() {
        var summary = grouped(1, "group", true);
        var a = grouped(2, "group", false);
        var b = grouped(3, "group", false);
        var other = grouped(4, "group", false);
        var selected = java.util.Set.of(a.getKey(), b.getKey());
        assertFalse(NotificationCloudGrouping.hasMatchingSummary(List.of(summary, a, b, other), selected,
                java.util.Set.of(a.getKey(), b.getKey(), other.getKey())));
        assertFalse(NotificationCloudGrouping.hasMatchingSummary(List.of(a, b), selected, selected));
        assertFalse(NotificationCloudGrouping.hasMatchingSummary(List.of(summary, a, b), selected, java.util.Set.of()));
        assertFalse(NotificationCloudGrouping.hasMatchingSummary(List.of(summary, b), selected, selected));
    }

    private static NotificationCloudStore.Entry<StatusBarNotification> updated(NotificationCloudStore.Entry<StatusBarNotification> prior) {
        return new NotificationCloudStore.Entry<>(prior.key(), prior.app(), prior.channel(), prior.value(), prior.revision() + 10, prior.ready());
    }
}
