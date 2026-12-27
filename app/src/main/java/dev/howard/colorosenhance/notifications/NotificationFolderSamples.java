package dev.howard.colorosenhance.notifications;

import dev.howard.colorosenhance.LocalizedText;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.BuildConfig;
import dev.howard.colorosenhance.MainActivity;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsLayout;
import java.util.ArrayList;
import java.util.List;
import static dev.howard.colorosenhance.notifications.NotificationFolders.*;

/** The notification tag and lifetime are the entire preview session. No preference writes. */
public final class NotificationFolderSamples {
    private NotificationFolderSamples() {}
    public enum Mode { RULES, LIST, RAIL }
    public enum Action { START, UPDATE, MOVE, WITHDRAW, REPOST, GROUP, PIN, MORE, CLEAR }
    static final String CHANNEL = "notification_folder_preview";
    static final String TAG = "colorosenhance.folder.preview.";
    static final int FIRST = 86100;
    static final long TIMEOUT = 600000L;
    private static final int LAST = 29;
    public static final String WORK = "preview.work", DELIVERY = "preview.delivery";
    private static final int[] NAMES = {R.string.sample_travel, R.string.sample_meeting, R.string.sample_download, R.string.sample_arrival, R.string.sample_group, R.string.sample_approval, R.string.sample_delivery, R.string.sample_sync};

    public static Mode identify(StatusBarNotification item) {
        if (item == null || !BuildConfig.APPLICATION_ID.equals(item.getPackageName())
                || !android.os.Process.myUserHandle().equals(item.getUser())
                || item.getId()<FIRST || item.getId()>FIRST+LAST || item.getTag()==null
                || !item.getTag().startsWith(TAG) || !CHANNEL.equals(item.getNotification().getChannelId())) return null;
        return switch (item.getTag().substring(TAG.length())) {
            case "RULES" -> Mode.RULES;
            case "LIST" -> Mode.LIST;
            case "RAIL" -> Mode.RAIL;
            default -> null;
        };
    }

    public static Mode current(Iterable<StatusBarNotification> live) {
        long newest=Long.MIN_VALUE;
        Mode mode=null;
        for (var n : live) {
            Mode found=identify(n);
            if (found!=null && n.getPostTime()>=newest) {
                mode=found;
                newest=n.getPostTime();
            }
        }
        return mode;
    }

    // Dots are forbidden in saved IDs, so examples cannot shadow a user folder.
    public static NotificationFolders overlay(NotificationFolders saved,Mode mode) {
        if (mode==null || mode==Mode.RULES) return saved;
        var rows=new ArrayList<Folder>();
        rows.add(new Folder(WORK,"工作 · 示例","工",true,Summary.COUNT,starts("工作","Work"),true));
        rows.add(new Folder(DELIVERY,"快递 · 示例","递",true,Summary.APP_COUNT,starts("快递","Delivery")));
        for (int i=1;i<=22;i++) {
            rows.add(new Folder("preview."+i,"示例夹 "+i,Integer.toString(i),true,Summary.ICONS,starts("示例 "+i+" ·","Sample "+i+" ·")));
        }
        rows.addAll(saved.folders());
        return new NotificationFolders(mode==Mode.RAIL,rows,saved.keep(),saved.sidebar());
    }
    static String displayName(Context context, Folder folder) {
        return switch (folder.id()) {
            case WORK -> LocalizedText.fromModule(context, R.string.sample_work_folder, folder.name());
            case DELIVERY -> LocalizedText.fromModule(context, R.string.sample_delivery_folder, folder.name());
            default -> LocalizedText.fromModule(context, R.string.sample_folder, "示例夹 %1$d", Integer.parseInt(folder.glyph()));
        };
    }

    // Keep active preview notifications routable when the user switches languages.
    private static Rule starts(String... prefix) {
        return new Rule(Field.TITLE,Op.STARTS,false,List.of(prefix),List.of());
    }

    /** Only example notifications use example rules. All other items use the original config. */
    public static String exampleDestination(NotificationFolders visible,StatusBarNotification item) {
        var mode=identify(item);
        if ((mode!=Mode.LIST && mode!=Mode.RAIL) || item.getNotification().extras==null) return null;
        var title=item.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE);
        if (title==null) return null;
        String value=title.toString();
        for (Folder f:visible.folders()) {
            if (!f.id().startsWith("preview.")) break;
            if (f.rule().evaluate(field -> value)==Match.YES) return f.id();
        }
        return null;
    }

    public static Mode current(Context context) {
        return current(java.util.Arrays.asList(context.getSystemService(NotificationManager.class).getActiveNotifications()));
    }
    private static void clear(NotificationManager manager) {
        for (var item:manager.getActiveNotifications())
            if (identify(item)!=null) manager.cancel(item.getTag(),item.getId());
    }

    public enum Result {
        CLEARED(R.string.sample_cleared),
        NOT_RUNNING(R.string.sample_not_running),
        WITHDRAWN(R.string.sample_withdrawn),
        PERMISSION(R.string.sample_permission),
        BLOCKED(R.string.sample_blocked),
        LOUD(R.string.sample_loud),
        STARTED(R.string.sample_started),
        GROUPED(R.string.sample_grouped),
        BATCH_ERROR(R.string.sample_batch_error),
        INVALID(R.string.sample_invalid),
        UPDATED(R.string.sample_updated),
        ERROR(R.string.sample_error);
        public final @androidx.annotation.StringRes int message;
        Result(@androidx.annotation.StringRes int message) { this.message=message; }
        public boolean requiresSettings() { return this==PERMISSION || this==BLOCKED || this==LOUD; }
    }

    public static synchronized Result run(Context context, Mode mode, Action action, int batch) {
        try {
            var manager=context.getSystemService(NotificationManager.class);
            if (action==Action.CLEAR) {
                clear(manager);
                return Result.CLEARED;
            }
            if (action!=Action.START && current(context)!=mode) return Result.NOT_RUNNING;
            if (action==Action.WITHDRAW) {
                manager.cancel(TAG+mode.name(),FIRST+3);
                return Result.WITHDRAWN;
            }
            if (!manager.areNotificationsEnabled()) return Result.PERMISSION;
            var channel=manager.getNotificationChannel(CHANNEL);
            if (channel==null) {
                channel=new NotificationChannel(CHANNEL,context.getString(R.string.sample_channel),NotificationManager.IMPORTANCE_LOW);
                channel.setSound(null,null);
                channel.enableVibration(false);
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
                channel=manager.getNotificationChannel(CHANNEL);
            }
            if (channel==null || channel.getImportance()==NotificationManager.IMPORTANCE_NONE)
                return Result.BLOCKED;
            if (channel.shouldVibrate() || channel.getSound()!=null || channel.getImportance()>NotificationManager.IMPORTANCE_LOW)
                return Result.LOUD;
            switch (action) {
                case START -> {
                    clear(manager);
                    for(int i=0;i<4;i++) post(context,manager,mode,i,false);
                    return Result.STARTED;
                }
                case GROUP -> {
                    for(int i:new int[]{5,6,4}) post(context,manager,mode,i,false);
                    return Result.GROUPED;
                }
                case MOVE, REPOST -> post(context,manager,mode,3,action==Action.MOVE);
                case UPDATE -> post(context,manager,mode,2,true);
                case PIN -> post(context,manager,mode,7,false);
                case MORE -> {
                    if (batch<0 || batch>5) return Result.BATCH_ERROR;
                    for (int i=8+batch*4;i<Math.min(12+batch*4,LAST+1);i++) post(context,manager,mode,i,false);
                }
                default -> { return Result.INVALID; }
            }
            return Result.UPDATED;
        } catch (RuntimeException unavailable) { return Result.ERROR; }
    }

    private static void post(Context context, NotificationManager manager, Mode mode, int slot, boolean update) {
        String title=slot<NAMES.length ? context.getString(NAMES[slot]) : context.getString(R.string.sample_number,slot-7);
        if (slot==3 && update) title=context.getString(R.string.sample_signed);
        Intent open=new Intent(context,MainActivity.class).putExtra("group", SettingsLayout.FOLDERS);
        PendingIntent content=PendingIntent.getActivity(context,FIRST+slot,open,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        var builder=new Notification.Builder(context,CHANNEL)
                .setContentTitle(title).setContentText(context.getString(R.string.sample_body))
                .setSmallIcon(R.drawable.ic_notification_cloud).setContentIntent(content)
                .setOnlyAlertOnce(true).setTimeoutAfter(TIMEOUT).setVisibility(Notification.VISIBILITY_SECRET);
        if (slot==2) builder.setProgress(100,update?85:20,false);
        if (slot>=4 && slot<=6) builder.setGroup(TAG+mode.name()+".group").setGroupSummary(slot==4);
        if (slot==7) builder.setOngoing(true);
        Notification notification=builder.build();
        if (slot==7) notification.flags|=Notification.FLAG_NO_CLEAR;
        manager.notify(TAG+mode.name(),FIRST+slot,notification);
    }
}
