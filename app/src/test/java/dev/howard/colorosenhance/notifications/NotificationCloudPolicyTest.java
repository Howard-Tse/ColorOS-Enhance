package dev.howard.colorosenhance.notifications;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.res.Configuration;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import java.util.Map;
import static dev.howard.colorosenhance.notifications.NotificationCloudRules.Mode.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NotificationCloudPolicyTest {
    @Test public void portraitKeepsTheExistingRuleAndLandscapeNeedsItsOwnOptIn() {
        assertTrue(NotificationCloudPolicy.allowsAutoExpansion(Configuration.ORIENTATION_PORTRAIT, false));
        assertTrue(NotificationCloudPolicy.allowsAutoExpansion(Configuration.ORIENTATION_PORTRAIT, true));
        assertFalse(NotificationCloudPolicy.allowsAutoExpansion(Configuration.ORIENTATION_LANDSCAPE, false));
        assertTrue(NotificationCloudPolicy.allowsAutoExpansion(Configuration.ORIENTATION_LANDSCAPE, true));
    }
    @Test public void privateOrSecretLockscreenOverridesKeepTheOriginalAlert() {
        int stock = -1000;
        assertTrue(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_PUBLIC, stock, stock, false));
        assertTrue(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_PRIVATE, stock, stock, true));
        assertFalse(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_PRIVATE, stock, stock, false));
        assertFalse(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_SECRET, stock, stock, true));
        assertFalse(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_PUBLIC,
                Notification.VISIBILITY_SECRET, stock, true));
        assertFalse(NotificationCloudPolicy.mayMuteWhileLocked(Notification.VISIBILITY_PUBLIC, stock,
                Notification.VISIBILITY_PRIVATE, true));
    }

    private StatusBarNotification notification(String pkg, String category) {
        return notification(pkg, category, "test", android.os.Process.myUserHandle());
    }
    private StatusBarNotification notification(String pkg, String category, String channel, UserHandle user) {
        var n = new Notification.Builder(RuntimeEnvironment.getApplication(), channel).setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle("Test").setCategory(category).build();
        return new StatusBarNotification(pkg, pkg, 1, null, 12345, 0, 0, n, user, 1);
    }
    private NotificationCloudRules.Mode mode(StatusBarNotification sbn, NotificationCloudRules rules, int importance) {
        boolean accepted = NotificationCloudPolicy.acceptsUser(sbn, NotificationCloudRules.MAIN_APP, rules);
        return NotificationCloudPolicy.evaluate(sbn, accepted, importance, importance, false, rules);
    }
    @Test public void systemOptInIsIndependentOfAllowlistAndAppOverrides() {
        for (String pkg : new String[]{"android", "com.android.systemui", "test.app"}) {
            var sbn = notification(pkg, pkg.equals("test.app") ? Notification.CATEGORY_SYSTEM : Notification.CATEGORY_STATUS);
            var listed = NotificationCloudRules.DEFAULT.editApp(pkg, true, true, null, Map.of(pkg, EXPAND));
            assertEquals(NATIVE, mode(sbn, listed, 3));
            assertEquals(NATIVE, mode(sbn, NotificationCloudRules.DEFAULT.with("systemNotifications", true), 3));
            var enabled = listed.with("systemNotifications", true);
            assertEquals(EXPAND, mode(sbn, enabled, 3));
            assertEquals(NATIVE, mode(sbn, enabled.with("denylist", true), 3));
            assertEquals(NATIVE, mode(sbn, enabled.with("systemNotifications", false), 3));
        }
    }
    @Test public void usbForAllUsersUsesMainChannelRulesButNeverMatchesAnotherProfile() throws Exception {
        var all = (UserHandle) UserHandle.class.getField("ALL").get(null);
        var usb = notification("android", null, "USB", all);
        usb.getNotification().flags |= Notification.FLAG_ONGOING_EVENT;
        var listed = NotificationCloudRules.DEFAULT.editApp("android", true, false, null, Map.of());
        assertFalse(NotificationCloudPolicy.acceptsUser(usb, -1, listed));
        var enabled = listed.with("systemNotifications", true);
        assertEquals(CAPSULE, mode(usb, enabled, NotificationManager.IMPORTANCE_MIN));
        assertEquals(NATIVE, mode(usb, enabled, NotificationManager.IMPORTANCE_NONE));
        assertEquals(NATIVE, mode(usb, enabled.editApp("android", true, false, null, Map.of("android/USB", NATIVE)), 1));
        assertEquals(EXPAND, mode(usb, enabled.editApp("android", true, false, null,
                Map.of("android", NATIVE, "android/USB", EXPAND)), 1));
        var work = notification("android", Notification.CATEGORY_SYSTEM, "USB", UserHandle.getUserHandleForUid(1_112_345));
        assertEquals(NATIVE, mode(work, enabled, 3));
        assertFalse(NotificationCloudPolicy.acceptsUser(work, -1, enabled));
    }
    @Test public void systemOptInKeepsUnrelatedSilentNotificationsAndProtectedAlertsNative() {
        var rules = NotificationCloudRules.DEFAULT.with("denylist", true).with("systemNotifications", true);
        assertEquals(NATIVE, mode(notification("test.app", Notification.CATEGORY_SERVICE), rules, 2));
        assertEquals(CAPSULE, mode(notification("com.android.systemui", Notification.CATEGORY_SYSTEM), rules, 2));
        assertEquals(CAPSULE, mode(notification("android", Notification.CATEGORY_PROGRESS), rules, 3));
        var force = rules.with("silent", "EXPAND").with("calls", "EXPAND")
                .editApp("android", true, false, null, Map.of("android", EXPAND));
        for (String category : new String[]{Notification.CATEGORY_ALARM, Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT})
            assertEquals(NATIVE, mode(notification("android", category), force, 4));
        for (String pkg : new String[]{"com.android.phone", "com.android.incallui", "com.android.cellbroadcastreceiver",
                "com.google.android.cellbroadcastreceiver", "com.android.emergency"})
            assertEquals(NATIVE, mode(notification(pkg, Notification.CATEGORY_SYSTEM), force, 4));
        var critical = notification("android", Notification.CATEGORY_SYSTEM, "EMERGENCY_ALERTS", android.os.Process.myUserHandle());
        assertEquals(NATIVE, mode(critical, force, 4));
        var nativeAlert = notification("android", Notification.CATEGORY_SYSTEM);
        nativeAlert.getNotification().extras.putString("oplusLiveAlertOptions", "{}");
        assertEquals(NATIVE, mode(nativeAlert, force, 3));
        var summary = notification("android", Notification.CATEGORY_SYSTEM);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;
        assertEquals(NATIVE, mode(summary, force, 3));
        assertEquals(NATIVE, NotificationCloudPolicy.evaluate(notification("android", null), true, 3, 0, false, force));
    }
    private NotificationCloudRules rules() throws Exception { return NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("test.app")); }
    private NotificationCloudRules.Mode evaluate(StatusBarNotification sbn, int importance, int channel, boolean suspended) throws Exception {
        return NotificationCloudPolicy.evaluate(sbn, true, importance, channel, suspended, rules());
    }
    @Test public void silentOngoingUsesSilentPolicyAndRingerModeIsNotPartOfClassification() throws Exception {
        var sbn = notification("test.app", Notification.CATEGORY_SERVICE); sbn.getNotification().flags |= Notification.FLAG_ONGOING_EVENT;
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(sbn, 2, 2, false));
        assertEquals(NotificationCloudRules.Mode.CAPSULE, evaluate(sbn, 3, 3, false));
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(sbn, 3, 2, false));
    }
    @Test public void nativeMediaCriticalAndSuspendedRemainUntouchedEvenWithAnAppOverride() throws Exception {
        for (String category : new String[]{Notification.CATEGORY_ALARM, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_TRANSPORT})
            assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(notification("test.app", category), 4, 4, false));
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(notification("test.app", Notification.CATEGORY_MESSAGE), 4, 4, true));
        var sbn = notification("test.app", Notification.CATEGORY_MESSAGE); sbn.getNotification().extras.putString("oplus.livealert.card", "native");
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(sbn, 4, 4, false));
        sbn.getNotification().extras.remove("oplus.livealert.card"); sbn.getNotification().extras.putString(Notification.EXTRA_TEMPLATE, "android.app.Notification$MediaStyle");
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(sbn, 4, 4, false));
    }
    @Test public void ordinaryConvertsButBlockedAndUnlistedNeverDo() throws Exception {
        assertEquals(NotificationCloudRules.Mode.CAPSULE, evaluate(notification("test.app", Notification.CATEGORY_MESSAGE), 3, 3, false));
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(notification("test.app", Notification.CATEGORY_MESSAGE), 0, 0, false));
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(notification("other.app", Notification.CATEGORY_MESSAGE), 3, 3, false));
        assertEquals(NotificationCloudRules.Mode.NATIVE, NotificationCloudPolicy.evaluate(
                notification("test.app", Notification.CATEGORY_MESSAGE), false, 3, 3, false, rules()));
    }
    @Test public void existingLegacyLiveAlertsStayInTheOriginalPipeline() throws Exception {
        var sbn = notification("test.app", Notification.CATEGORY_MESSAGE);
        sbn.getNotification().extras.putString("oplusLiveAlertOptions", "{\"remindType\":11}");
        assertEquals(NotificationCloudRules.Mode.NATIVE, evaluate(sbn, 4, 4, false));
    }
}
