package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.widget.TextView;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NotificationRenderStyleTest {
    @Test public void clearBothKeepsTheCardIfTheOriginalCannotBeCleared() {
        var operations = new java.util.ArrayList<String>();
        NotificationOpenCleanup.applyAfterOpen(NotificationCloudRules.AfterOpen.BOTH,
                () -> operations.add("attempted original dismissal"), () -> operations.add("returned original"));
        assertEquals(java.util.List.of("attempted original dismissal"), operations);
        operations.clear();
        NotificationOpenCleanup.applyAfterOpen(NotificationCloudRules.AfterOpen.CARD,
                () -> operations.add("attempted original dismissal"), () -> operations.add("returned original"));
        assertEquals(java.util.List.of("returned original"), operations);
    }

    @Test public void cappedCapsuleCannotAnimateThroughAnOversizedWidth() throws Exception {
        var stationary = NativeNotificationCapsule.boundedAnimation(
                "[{\"startValue\":226,\"endValue\":240,\"duration\":200}]", 140);
        assertTrue(stationary.stationary());
        var animator = NativeNotificationCapsule.boundedAnimation(
                "[{\"startValue\":110,\"endValue\":228,\"duration\":200}]", 140);
        assertFalse(animator.stationary());
        var segment = new org.json.JSONArray(animator.segments()).getJSONObject(0);
        assertEquals(110, segment.getInt("startValue"));
        assertEquals(140, segment.getInt("endValue"));
        assertEquals(200, segment.getInt("duration"));
        assertNull(NativeNotificationCapsule.boundedAnimation("[{\"startValue\":110,\"endValue\":130}]", 140));
    }

    @Test public void lateWidthChangeStartsFromTheCurrentCapsuleInsteadOfTheOldTemplate() throws Exception {
        String steps = "[{\"startValue\":630,\"endValue\":534,\"duration\":300}]";
        var arrived = NativeNotificationCapsule.boundedAnimation(steps, 420, 630, 534);
        assertTrue(arrived.stationary());
        var inFlight = NativeNotificationCapsule.boundedAnimation(steps, 420, 630, 450);
        assertFalse(inFlight.stationary());
        var segment = new org.json.JSONArray(inFlight.segments()).getJSONObject(0);
        assertEquals(450, segment.getInt("startValue"));
        assertEquals(534, segment.getInt("endValue"));
        assertEquals(300, segment.getInt("duration"));
        assertNull(NativeNotificationCapsule.boundedAnimation(steps, 420, 630, 0));
        assertNull(NativeNotificationCapsule.boundedAnimation("[{\"startValue\":0,\"endValue\":534}]", 420, 630, 450));
    }

    @Test public void sameCappedWidthStillCommitsEachNewCaptionWithoutAWidthTransition() {
        var caption = new TextView(RuntimeEnvironment.getApplication());
        caption.setText("↓ 1 KB/s");
        int tag = dev.howard.colorosenhance.R.drawable.ic_notification_cloud;
        var params = new Bundle();
        params.putInt("type", 0);
        params.putInt("animObjTag", tag);
        params.putString("animValue", "[{\"startValue\":226,\"endValue\":240,\"duration\":200}]");
        for (String next : java.util.List.of("↓ 18 KB/s", "↓ 43 KB/s")) {
            var content = ValueAnimator.ofFloat(0f, 1f);
            content.setDuration(200L);
            var update = new AnimatorSet();
            update.playTogether(content);
            update.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) { caption.setText(next); }
            });
            caption.setTag(tag, update);
            assertNull(NativeNotificationCapsule.constrainWidthAnimation(params, 140, caption));
            assertEquals(0L, update.getDuration());
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(32));
            assertEquals(next, caption.getText().toString());
        }
    }

    @Test public void sameCappedWidthWithoutATaggedAnimatorStillReachesTheNativeCallback() throws Exception {
        var params = new Bundle();
        params.putInt("type", 0);
        params.putString("animValue", "[{\"startValue\":226,\"endValue\":240,\"duration\":200}]");
        Bundle capped = NativeNotificationCapsule.constrainWidthAnimation(params, 140, null);
        assertNotSame(params, capped);
        var segment = new org.json.JSONArray(capped.getString("animValue")).getJSONObject(0);
        assertEquals(140, segment.getInt("startValue"));
        assertEquals(140, segment.getInt("endValue"));
        assertSame(params, NativeNotificationCapsule.constrainWidthAnimation(params, Integer.MAX_VALUE, null));
    }

    @Test public void capsuleCaptionOverrideUsesTheRenderCopyAndRestoresItsOriginalExtras() throws Throwable {
        var context = RuntimeEnvironment.getApplication();
        var original = new Notification.Builder(context, "test")
                .setContentText("Full notification body").setShortCriticalText("Original").build();
        var render = original.clone();
        var extras = render.extras;
        String parsed = NativeNotificationCapsule.readWithCaption(context, render, "12 KB/s", input -> {
            assertSame(render, input);
            assertEquals("Full notification body", input.extras.getCharSequence(Notification.EXTRA_TEXT));
            assertEquals("Original", original.getShortCriticalText());
            return input.getShortCriticalText();
        });
        assertEquals("12 KB/s", parsed);
        assertSame(extras, render.extras);
        assertEquals("Original", render.getShortCriticalText());
        assertThrows(IllegalStateException.class, () -> NativeNotificationCapsule.readWithCaption(context, render, "50%",
                input -> { throw new IllegalStateException("Parser rejected template"); }));
        assertSame(extras, render.extras);
        assertEquals("Original", render.getShortCriticalText());
    }

    @Test public void longCaptionStillUsesThePlatformSanitizer() throws Throwable {
        var context = RuntimeEnvironment.getApplication();
        var notification = new Notification.Builder(context, "test").setShortCriticalText("Original").build();
        String longCaption = "X".repeat(4096);
        String expected = new Notification.Builder(context, "test").setShortCriticalText(longCaption).build().getShortCriticalText();
        String actual = NativeNotificationCapsule.readWithCaption(context, notification, longCaption, input -> {
            assertNotSame(notification, input);
            return input.getShortCriticalText();
        });
        assertEquals(expected, actual);
        assertEquals("Original", notification.getShortCriticalText());
    }

    @Test public void capsuleIconCopyKeepsTheOriginalAndCardIconFields() {
        var context = RuntimeEnvironment.getApplication();
        var small = Icon.createWithResource(context, dev.howard.colorosenhance.R.drawable.ic_notification_cloud);
        var large = Icon.createWithBitmap(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
        var original = new Notification.Builder(context, "test").setSmallIcon(small).setLargeIcon(large)
                .setContentTitle("Card title").setContentText("Card body").build();
        original.extras.putParcelable(NotificationCloneBadge.CAPSULE_ICON, small);
        original.extras.putString("lottieRes", "original animation");
        var sbn = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 1,
                null, android.os.Process.myUid(), 0, 0, original, android.os.Process.myUserHandle(), 0);

        var copy = NativeNotificationCapsule.copyWithIcon(sbn, large);
        assertEquals(sbn.getKey(), copy.getKey());
        assertSame(small, original.extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class));
        assertSame(large, copy.getNotification().extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class));
        assertEquals("original animation", original.extras.getString("lottieRes"));
        assertFalse(copy.getNotification().extras.containsKey("lottieRes"));
        assertEquals(small.getResId(), copy.getNotification().getSmallIcon().getResId());
        assertEquals(Icon.TYPE_BITMAP, copy.getNotification().getLargeIcon().getType());
        assertEquals("Card title", copy.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals("Card body", copy.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    static class BridgedCapsuleParser {
        String b(StatusBarNotification data, java.util.LinkedHashMap<?, ?> store) { return g(data, store); }
        String g(StatusBarNotification data, java.util.Map<?, ?> store) { return ""; }
    }

    static class DirectCapsuleParser {
        String b(StatusBarNotification data, java.util.Map<?, ?> store) { return ""; }
    }

    @Test public void capsuleIconHookResolvesTheImplementationBehindTheFirmwareBridge() throws Exception {
        var bridged = NativeNotificationCapsule.capsuleIconParser(BridgedCapsuleParser.class, String.class);
        assertEquals("g", bridged.getName());
        assertEquals(java.util.Map.class, bridged.getParameterTypes()[1]);
        var direct = NativeNotificationCapsule.capsuleIconParser(DirectCapsuleParser.class, String.class);
        assertEquals("b", direct.getName());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void choosesAnActualLargeIconOrFallsBackAndMarksCloneSelectionOnce() {
        var context = RuntimeEnvironment.getApplication();
        var badge = new NotificationCloneBadge(context);
        var bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        var icon = Icon.createWithBitmap(bitmap);
        var notification = new Notification.Builder(context, "test").setSmallIcon(icon).build();
        notification.extras.putParcelable(NotificationCloneBadge.CAPSULE_ICON,
                Icon.createWithResource(context, context.getApplicationInfo().icon));
        var sbn = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 1,
                null, android.os.Process.myUid(), 0, 0, notification, android.os.Process.myUserHandle(), 0);
        assertNull(badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.AUTO, -1));
        assertNull(badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.LARGE, -1));
        assertNotNull(badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.APP, -1));
        var smallIcon = badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.SMALL, -1);
        var small = ((BitmapDrawable) smallIcon.loadDrawable(context)).getBitmap();
        assertEquals(Color.RED, small.getPixel(small.getWidth() / 2, small.getHeight() / 2));
        assertEquals(Color.TRANSPARENT, small.getPixel(0, 0));
        assertEquals(Color.RED, bitmap.getPixel(0, 0));

        var large = new Notification.Builder(context, "test").setLargeIcon(icon).build();
        var picture = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 2,
                null, android.os.Process.myUid(), 0, 0, large, android.os.Process.myUserHandle(), 0);
        var plainIcon = badge.selectCapsuleIcon(picture, NotificationCloudRules.CapsuleIcon.LARGE, -1);
        var plain = ((BitmapDrawable) plainIcon.loadDrawable(context)).getBitmap();
        assertEquals(Color.RED, plain.getPixel(plain.getWidth() / 2, plain.getHeight() / 2));
        assertEquals(Color.TRANSPARENT, plain.getPixel(0, 0));
        var markedIcon = badge.selectCapsuleIcon(picture, NotificationCloudRules.CapsuleIcon.LARGE, 12);
        var marked = ((BitmapDrawable) markedIcon.loadDrawable(context)).getBitmap();
        assertEquals(Color.RED, marked.getPixel(marked.getWidth() / 4, marked.getHeight() / 4));
        assertNotEquals(Color.RED, marked.getPixel(marked.getWidth() * 7 / 10, marked.getHeight() * 7 / 10));
        assertNull(large.extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void cloneBadgeRemainsOutsideTheCircleInStockAndMarqueeRendering() {
        var context = RuntimeEnvironment.getApplication();
        var badge = new NotificationCloneBadge(context);
        var source = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.RED);
        var notification = new Notification.Builder(context, "test").setLargeIcon(Icon.createWithBitmap(source)).build();
        var sbn = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 7,
                null, android.os.Process.myUid(), 0, 0, notification, android.os.Process.myUserHandle(), 0);
        var markedIcon = badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.LARGE, 12);
        var marked = ((BitmapDrawable) markedIcon.loadDrawable(context)).getBitmap();
        int size = marked.getWidth();
        assertEquals(Color.TRANSPARENT, marked.getPixel(0, 0));
        assertEquals(Color.RED, marked.getPixel(size / 2, 2));
        assertEquals(Color.RED, source.getPixel(0, 0));
        var crop = new NotificationCapsuleIcon();
        var capsule = new android.widget.FrameLayout(context);
        var image = new android.widget.ImageView(context);
        image.setImageBitmap(marked);
        image.layout(0, 0, size, size);
        crop.bind(capsule, image, false);
        assertTrue(image.getClipToOutline());
        crop.bind(capsule, image, true);
        assertFalse(image.getClipToOutline());
        var rendered = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        NativeCapsuleMarquee.drawIcon(new android.graphics.Canvas(rendered), image, 0, 0, new android.graphics.Path());
        int outside = 0;
        for (int y = size / 2; y < size; y++) for (int x = size / 2; x < size; x++) {
            if (Math.hypot(x + .5 - size / 2., y + .5 - size / 2.) <= size / 2. + 1) continue;
            if (Color.alpha(marked.getPixel(x, y)) == 0) continue;
            assertEquals(marked.getPixel(x, y), rendered.getPixel(x, y));
            outside++;
        }
        assertTrue("badge should extend past the circle", outside > 0);
        crop.bind(capsule, image, false);
        assertTrue(image.getClipToOutline());
        crop.clear();
        assertFalse(image.getClipToOutline());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void prefersTheColorOsNotificationGlyphAndKeepsTheLauncherIconSeparate() {
        var context = RuntimeEnvironment.getApplication();
        var badge = new NotificationCloneBadge(context);
        int appIconId = context.getApplicationInfo().icon;
        assertNotEquals(0, appIconId);
        var launcher = Icon.createWithResource(context, appIconId);
        Bitmap glyph = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        glyph.eraseColor(Color.MAGENTA);
        var vendor = Icon.createWithBitmap(glyph);
        var notification = new Notification.Builder(context, "test").setSmallIcon(launcher).build();
        notification.extras.putParcelable(NotificationCloneBadge.CAPSULE_ICON, vendor);
        var sbn = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 3,
                null, android.os.Process.myUid(), 0, 0, notification, android.os.Process.myUserHandle(), 0);

        var small = badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.SMALL, -1);
        var app = badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.APP, -1);
        var smallImage = ((BitmapDrawable) small.loadDrawable(context)).getBitmap();
        var appImage = ((BitmapDrawable) app.loadDrawable(context)).getBitmap();
        assertEquals(Color.MAGENTA, smallImage.getPixel(smallImage.getWidth() / 2, smallImage.getHeight() / 2));
        assertFalse(smallImage.sameAs(appImage));
        assertEquals(appIconId, notification.getSmallIcon().getResId());
        assertSame(vendor, notification.extras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class));

        var distinctStandard = new Notification.Builder(context, "test")
                .setSmallIcon(dev.howard.colorosenhance.R.drawable.ic_notification_cloud).build();
        distinctStandard.extras.putParcelable(NotificationCloneBadge.CAPSULE_ICON, vendor);
        var withTwoGlyphs = new StatusBarNotification(context.getPackageName(), context.getPackageName(), 4,
                null, android.os.Process.myUid(), 0, 0, distinctStandard, android.os.Process.myUserHandle(), 0);
        var preferred = badge.selectCapsuleIcon(withTwoGlyphs, NotificationCloudRules.CapsuleIcon.SMALL, -1);
        assertTrue(smallImage.sameAs(((BitmapDrawable) preferred.loadDrawable(context)).getBitmap()));

        notification.extras.remove(NotificationCloneBadge.CAPSULE_ICON);
        var withoutVendor = badge.selectCapsuleIcon(sbn, NotificationCloudRules.CapsuleIcon.SMALL, -1);
        assertTrue(appImage.sameAs(((BitmapDrawable) withoutVendor.loadDrawable(context)).getBitmap()));
    }
    @Test public void moreBroadcastMatchesItsDataAndRejectsOtherSchemes() {
        var filter = NotificationCloudActions.menuFilter("test.more");
        assertTrue(filter.matchData(null, "coloros-enhance", android.net.Uri.parse("coloros-enhance://notification/test")) >= 0);
        assertTrue(filter.matchData(null, "https", android.net.Uri.parse("https://notification/test")) < 0);
    }
    @Test public void stylingProgressKeepsActionIntentsAndDoesNotMutateOriginal() {
        var context = RuntimeEnvironment.getApplication();
        var action = PendingIntent.getBroadcast(context, 1, new Intent("test.action"), PendingIntent.FLAG_IMMUTABLE);
        var original = new Notification.Builder(context, "test").setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle("Progress").setProgress(100, 35, false)
                .addAction(new Notification.Action.Builder(null, "Update", action).build()).build();
        for (var style : NotificationCloudRules.Style.values()) {
            var copy = original.clone();
            NotificationCloudActions.applyStyle(context, copy, style);
            assertNotNull(copy.actions); assertEquals(1, copy.actions.length);
            assertNotNull(copy.actions[0]); assertEquals(action, copy.actions[0].actionIntent);
            assertEquals(35, copy.extras.getInt(Notification.EXTRA_PROGRESS));
            assertEquals("Update", original.actions[0].title);
            assertNull(original.extras.getString(Notification.EXTRA_TEMPLATE));
        }
    }
}
