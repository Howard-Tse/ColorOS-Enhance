package dev.howard.colorosenhance.notifications;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import dev.howard.colorosenhance.R;

/** A safe, module-owned notification for acceptance; never sends messages or touches other apps. */
public final class NotificationTestReceiver extends BroadcastReceiver {
    public static final String CHANNEL = "cloud_test";
    static final String QUIET = "cloud_test_quiet";
    static final String ALERT = "cloud_test_alerting";
    static final int ID = 7290;
    @Override public void onReceive(Context context, Intent intent) {
        int id = intent.getIntExtra("id", ID);
        if (id < ID || id > ID + 33) return;
        if (intent.getBooleanExtra("cancel", false)) context.getSystemService(NotificationManager.class).cancel(id);
        else post(context, id, intent.getIntExtra("progress", 65), intent.getBooleanExtra("quiet", false), intent.getBooleanExtra("ongoing", true));
    }
    public static void post(Context context, int id, int progress, boolean quiet, boolean ongoing) {
        post(context, id, progress, quiet, ongoing, false);
    }
    public static void post(Context context, int id, int progress, boolean quiet, boolean ongoing, boolean headsUp) {
        post(context, id, progress, quiet, ongoing, headsUp, context.getString(R.string.notification_test_content));
    }
    private static final Handler samples = new Handler(Looper.getMainLooper());

    static void testWidths(Context context) {
        // Let the test activity finish first. Foreground apps can have their capsule hidden.
        samples.removeCallbacksAndMessages(null);
        sample(context, 1, context.getString(R.string.notification_test_length), 1200);
        sample(context, 2, context.getString(R.string.notification_test_long_content), 2700);
        // Emulate a messenger replacing its second member in two transactions.
        samples.postDelayed(() -> context.getSystemService(NotificationManager.class).cancel(ID + 2), 4600);
        sample(context, 2, context.getString(R.string.notification_test_delivered), 5100);
    }

    private static void sample(Context context, int member, String caption, long delay) {
        samples.postDelayed(() -> post(context, ID + member, 0, false, false, false, caption), delay);
    }

    static void testPages(Context context) {
        samples.removeCallbacksAndMessages(null);
        post(context, ID + 4, 0, false, false, false,
                context.getString(R.string.notification_test_page_two));
        post(context, ID + 5, 0, false, false, false, context.getString(R.string.notification_test_page_one), false);
    }

    private static void post(Context context, int id, int progress, boolean quiet, boolean ongoing, boolean headsUp,
                             String caption) {
        post(context, id, progress, quiet, ongoing, headsUp, caption, true);
    }
    private static void post(Context context, int id, int progress, boolean quiet, boolean ongoing, boolean headsUp,
                             String caption, boolean actions) {
        var manager = context.getSystemService(NotificationManager.class);
        var channel = headsUp ? new NotificationChannel(ALERT, context.getString(R.string.notification_test_banner_channel), NotificationManager.IMPORTANCE_HIGH)
                : new NotificationChannel(quiet ? QUIET : CHANNEL, quiet ? context.getString(R.string.notification_test_silent_channel) : context.getString(R.string.notification_test_regular_channel),
                        quiet ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_DEFAULT);
        if (headsUp) channel.enableVibration(true);
        else { channel.setSound(null, null); channel.enableVibration(false); }
        manager.createNotificationChannel(channel);
        Intent target = new Intent(context, NotificationTestActivity.class).putExtra("notification_id", id);
        PendingIntent open = PendingIntent.getActivity(context, id, target, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent advance = PendingIntent.getBroadcast(context, id, new Intent(context, NotificationTestReceiver.class)
                .setAction("advance." + id).putExtra("id", id).putExtra("progress", 85), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent finish = PendingIntent.getBroadcast(context, id, new Intent(context, NotificationTestReceiver.class)
                .setAction("finish." + id).putExtra("id", id).putExtra("cancel", true), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, channel.getId()).setSmallIcon(R.drawable.ic_notification_cloud)
                .setContentTitle(context.getString(R.string.notification_test_number, id - ID + 1)).setContentText(caption)
                .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(ongoing);
        if (actions) builder.addAction(new Notification.Action.Builder(null, context.getString(R.string.notification_test_advance), advance).build())
                .addAction(new Notification.Action.Builder(null, context.getString(R.string.notification_test_finish), finish).build());
        if (ongoing) builder.setProgress(100, progress, false);
        manager.notify(id, builder.build());
    }
    public static void clear(Context context) {
        samples.removeCallbacksAndMessages(null);
        var manager = context.getSystemService(NotificationManager.class);
        for (int id = ID; id <= ID + 33; id++) manager.cancel(id);
    }
}
