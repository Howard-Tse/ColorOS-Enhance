package dev.howard.colorosenhance.notifications;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.res.Configuration;
import android.service.notification.StatusBarNotification;

public final class NotificationCloudPolicy {
    private static final int VISIBILITY_NO_OVERRIDE = -1000;
    private static final int USER_ALL = -1;
    public static final String LANDSCAPE_AUTO_EXPAND = "notification_popup_landscape";

    public static boolean allowsAutoExpansion(int orientation, boolean landscapeEnabled) {
        return orientation != Configuration.ORIENTATION_LANDSCAPE || landscapeEnabled;
    }

    public static boolean mayMuteWhileLocked(int original, int appOverride, int channelOverride, boolean allowPrivate) {
        // A private/secret channel or app override may be redacted regardless of the original notification.
        return (original == Notification.VISIBILITY_PUBLIC || original == Notification.VISIBILITY_PRIVATE && allowPrivate)
                && publicOrUnspecified(appOverride) && publicOrUnspecified(channelOverride);
    }

    private static boolean publicOrUnspecified(int visibility) {
        return visibility == Notification.VISIBILITY_PUBLIC || visibility == VISIBILITY_NO_OVERRIDE;
    }

    // UserHandle.ALL is a broadcast to every user, not a notification from another profile.
    @SuppressWarnings("deprecation")
    public static boolean forAllUsers(StatusBarNotification sbn) {
        return sbn.getUserId() == USER_ALL;
    }

    public static boolean acceptsUser(StatusBarNotification sbn, int serial, NotificationCloudRules rules) {
        if (forAllUsers(sbn)) return rules.systemNotifications();
        return serial >= 0 || android.os.Process.myUserHandle().equals(sbn.getUser());
    }

    private static boolean emergency(String pkg, String channel) {
        return pkg.endsWith(".cellbroadcastreceiver") || pkg.equals("com.android.emergency")
                || channel != null && (channel.startsWith("broadcastMessages")
                || channel.toLowerCase(java.util.Locale.ROOT).contains("emergency"));
    }

    public static NotificationCloudRules.Mode evaluate(StatusBarNotification sbn, boolean acceptedUser, int importance,
            int channelImportance, boolean suspended, NotificationCloudRules rules) {
        return evaluate(sbn, acceptedUser, NotificationCloudRules.MAIN_APP, importance, channelImportance, suspended, rules);
    }
    public static NotificationCloudRules.Mode evaluate(StatusBarNotification sbn, boolean acceptedUser, int serial, int importance,
            int channelImportance, boolean suspended, NotificationCloudRules rules) {
        if (!acceptedUser || !rules.accepts(sbn.getPackageName(), serial)) return NotificationCloudRules.Mode.NATIVE;
        Notification n = sbn.getNotification();
        if (suspended || importance == NotificationManager.IMPORTANCE_NONE || channelImportance == NotificationManager.IMPORTANCE_NONE
                || n == null || n.getSmallIcon() == null || n.fullScreenIntent != null
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return NotificationCloudRules.Mode.NATIVE;
        String pkg = sbn.getPackageName();
        boolean system = pkg.equals("android") || pkg.equals("com.android.systemui")
                || Notification.CATEGORY_SYSTEM.equals(n.category) || forAllUsers(sbn);
        if (system && (!rules.systemNotifications() || Notification.CATEGORY_CALL.equals(n.category)
                || emergency(pkg, n.getChannelId()))) return NotificationCloudRules.Mode.NATIVE;
        if (pkg.equals("com.android.phone") || pkg.equals("com.android.incallui")
                || Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_TRANSPORT.equals(n.category)) return NotificationCloudRules.Mode.NATIVE;
        if (n.extras != null) {
            if (n.extras.getString("oplusLiveAlertOptions") != null) return NotificationCloudRules.Mode.NATIVE;
            for (String key : n.extras.keySet()) if (key.startsWith("oplus.livealert") || key.startsWith("oplus.aod")) return NotificationCloudRules.Mode.NATIVE;
            if (n.extras.getString(Notification.EXTRA_TEMPLATE, "").contains("MediaStyle")) return NotificationCloudRules.Mode.NATIVE;
        }
        return rules.mode(pkg, serial, n.getChannelId(), kind(sbn, importance, channelImportance), system);
    }
    public static NotificationCloudRules.Kind kind(StatusBarNotification sbn, int importance, int channelImportance) {
        Notification n = sbn.getNotification();
        boolean progress = n.extras != null && (n.extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        return kind(Notification.CATEGORY_CALL.equals(n.category), importance, channelImportance, sbn.isOngoing(), progress);
    }
    public static NotificationCloudRules.Kind kind(boolean call, int importance, int channelImportance, boolean ongoing, boolean progress) {
        if (importance <= NotificationManager.IMPORTANCE_LOW || channelImportance != NotificationManager.IMPORTANCE_UNSPECIFIED
                && channelImportance <= NotificationManager.IMPORTANCE_LOW) return NotificationCloudRules.Kind.SILENT;
        if (call) return NotificationCloudRules.Kind.CALL;
        return ongoing || progress ? NotificationCloudRules.Kind.ONGOING : NotificationCloudRules.Kind.ORDINARY;
    }
    private NotificationCloudPolicy() { }
}
