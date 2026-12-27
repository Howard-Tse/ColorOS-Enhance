package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.app.NotificationManager;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import dev.howard.colorosenhance.notifications.NotificationFolderSamples;
import dev.howard.colorosenhance.notifications.NotificationFolders.Folder;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A single snapshot shared by filtering, navigation, counters and dismissal. */
record NotificationFolderIndex(List<Section> sections, Map<String, String> destinations, Set<String> mixedGroups) {
    static final NotificationFolderIndex EMPTY = new NotificationFolderIndex(List.of(),Map.of(),Set.of());
    record Section(Folder folder, List<StatusBarNotification> members, Set<String> keys, Set<String> groups) {
        static Section empty(Folder folder) { return new Section(folder,List.of(),Set.of(),Set.of()); }
        String id() { return folder.id(); }
        List<StatusBarNotification> sources() {
            if (folder.summary() == NotificationFolders.Summary.ICONS) return members;
            var seen = new HashSet<String>();
            return members.stream().filter(n -> seen.add(n.getUserId()+":"+n.getPackageName())).toList();
        }
        String label(android.content.Context context) {
            return switch (folder.summary()) {
                case APP_COUNT -> NotificationFolderText.count(context, true, sources().size());
                case COUNT -> NotificationFolderText.count(context, false, members.size());
                case ICONS, APPS -> null;
            };
        }
    }
    Section section(String id) {
        for (Section section : sections) if (section.id().equals(id)) return section;
        return null;
    }

    /** Entry identity survives progress updates, but changes when the same key is posted again. */
    static final class Session {
        private record Arrival(Object entry, long time) { }
        private record Decision(StatusBarNotification item, int serial, int importance, int channel, boolean converted,
                                String target) { }
        private final Map<String,Arrival> arrivals = new HashMap<>();
        private final Map<String,Decision> decisions = new HashMap<>();

        long time(String key, Object entry, long posted) {
            var arrival = arrivals.get(key);
            if (arrival == null || arrival.entry != entry) {
                arrivals.put(key,new Arrival(entry,posted));
                decisions.remove(key);
                return posted;
            }
            return arrival.time;
        }
        void remove(String key) { arrivals.remove(key); decisions.remove(key); }
        void reset() { arrivals.clear(); decisions.clear(); }
        void invalidate() { decisions.clear(); }
        void retain(List<StatusBarNotification> live) {
            if (arrivals.isEmpty()) return;
            var keys = new HashSet<String>();
            for (var item : live) if (item != null) keys.add(item.getKey());
            arrivals.keySet().retainAll(keys);
            decisions.keySet().retainAll(keys);
        }

        String destination(NotificationCloudFeature feature, Object entry, StatusBarNotification item, boolean converted) {
            var folders = feature.savedFolders();
            var mode = NotificationFolderSamples.identify(item);
            if (mode == NotificationFolderSamples.Mode.RAIL || mode == NotificationFolderSamples.Mode.LIST)
                return NotificationFolderSamples.exampleDestination(feature.folders(),item);
            if (!converted && !folders.custom()) return null;
            if (converted && folders.equals(NotificationFolders.DEFAULT))
                return feature.rules().original() == NotificationCloudRules.Original.COLLECT ? NotificationFolders.CLOUD : null;
            int serial = feature.cloneSerial(item);
            if (!converted && serial < 0 && !android.os.Process.myUserHandle().equals(item.getUser())) return null;
            Ranking rank = feature.ranking(entry);
            int importance = rank.getImportance();
            int channel = rank.getChannel() == null ? NotificationManager.IMPORTANCE_UNSPECIFIED : rank.getChannel().getImportance();
            if (rank.isSuspended() || channel == NotificationManager.IMPORTANCE_NONE
                    || importance == NotificationManager.IMPORTANCE_NONE) return null;
            String key = item.getKey();
            long arrival = time(key,entry,item.getPostTime());
            var cached = decisions.get(key);
            if (cached != null && cached.item == item && cached.serial == serial && cached.importance == importance
                    && cached.channel == channel && cached.converted == converted) return cached.target;
            String target = resolve(folders,item,serial,importance,channel,converted,feature.rules().original(),arrival);
            decisions.put(key,new Decision(item,serial,importance,channel,converted,target));
            return target;
        }
    }

    static NotificationFolderIndex build(NotificationCloudFeature feature, List<StatusBarNotification> live,
                                         NotificationFolderIndex previous) {
        var folders = feature.folders();
        boolean custom = folders.custom();
        feature.folderSession.retain(live);
        var routes = new LinkedHashMap<String,String>();
        var members = new HashMap<String,List<StatusBarNotification>>();
        for (StatusBarNotification item : live) {
            if (item == null || feature.listenerRemoved(item) || summary(item)) continue;
            String key = item.getKey();
            boolean converted = feature.enabled() && feature.store.ready(key);
            if (!custom && !converted) continue;
            try {
                Object entry = feature.liveEntry(key);
                if (entry == null || feature.notification(entry) != item) continue;
                if (!converted && feature.conversionOwns(entry, item)) continue;
                String target = feature.folderSession.destination(feature, entry, item, converted);
                if (!converted && feature.interacting(entry)) {
                    String old = previous.destinations.get(key);
                    var existing = folders.get(old);
                    target = existing != null && existing.enabled() ? old : null;
                }
                if (target == null) continue;
                routes.put(key,target);
                members.computeIfAbsent(target, unused -> new ArrayList<>()).add(item);
            } catch (RuntimeException | LinkageError invalid) {
                // An unreadable notification stays in the stock list.
            }
        }
        return partition(folders,live,members,routes);
    }

    static NotificationFolderIndex partition(NotificationFolders folders, List<StatusBarNotification> live,
                                              Map<String,List<StatusBarNotification>> members, Map<String,String> routes) {
        if (routes.isEmpty() && !folders.keepsEmptyFolders()) return EMPTY;
        var groupOwners = new HashMap<String,String>();
        var mixed = new HashSet<String>();
        for (var n : live) {
            if (n == null || summary(n) || !n.isGroup()) continue;
            String owner = routes.getOrDefault(n.getKey(),"");
            String prior = groupOwners.putIfAbsent(n.getGroupKey(),owner);
            if (prior != null && !prior.equals(owner)) mixed.add(n.getGroupKey());
        }
        var result = new ArrayList<Section>();
        for (Folder folder : folders.folders()) {
            if (!folder.enabled()) continue;
            var values = members.get(folder.id());
            if (values == null || values.isEmpty()) {
                if (folders.rail() && folder.showWhenEmpty()) result.add(Section.empty(folder));
                continue;
            }
            var sorted = new ArrayList<>(values);
            sorted.sort((a,b) -> Long.compare(b.getPostTime(),a.getPostTime()));
            var keys = new HashSet<String>();
            var groups = new HashSet<String>();
            for (var n : sorted) {
                keys.add(n.getKey());
                if (n.isGroup() && !mixed.contains(n.getGroupKey())) groups.add(n.getGroupKey());
            }
            result.add(new Section(folder,List.copyOf(sorted),Set.copyOf(keys),Set.copyOf(groups)));
        }
        return new NotificationFolderIndex(List.copyOf(result),Map.copyOf(routes),Set.copyOf(mixed));
    }

    static boolean summary(StatusBarNotification n) {
        return (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }
    static String resolve(NotificationFolders folders, StatusBarNotification item, int serial, int importance, int channel,
                          boolean converted, NotificationCloudRules.Original original, long arrival) {
        Notification n = item.getNotification();
        String pkg = item.getPackageName();
        if (!converted && protectedNotification(n,pkg)) return null;
        return folders.route(field -> switch (field) {
            case APP -> pkg;
            case INSTANCE -> serial + ":" + pkg;
            case CHANNEL -> n.getChannelId() == null ? null : serial+":"+pkg+"/"+n.getChannelId();
            case TITLE -> text(n,Notification.EXTRA_TITLE);
            case TEXT -> {
                String big = text(n,Notification.EXTRA_BIG_TEXT);
                yield big == null || big.isBlank() ? text(n,Notification.EXTRA_TEXT) : big;
            }
            case SUBTEXT -> text(n,Notification.EXTRA_SUB_TEXT);
            case CATEGORY -> n.category;
            case SILENT -> Boolean.toString(importance <= NotificationManager.IMPORTANCE_LOW
                    || channel != NotificationManager.IMPORTANCE_UNSPECIFIED && channel <= NotificationManager.IMPORTANCE_LOW);
            case ONGOING -> Boolean.toString(item.isOngoing());
            case PROGRESS -> Boolean.toString(n.extras != null && (n.extras.getInt(Notification.EXTRA_PROGRESS_MAX)>0
                    || n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)));
            case ACTIONS -> Boolean.toString(n.actions != null && n.actions.length > 0);
            case CONVERTED -> Boolean.toString(converted);
            case CLONE -> Boolean.toString(serial >= 0);
            case DAY -> String.valueOf(Instant.ofEpochMilli(arrival).atZone(ZoneId.systemDefault()).getDayOfWeek().getValue());
            case TIME -> Instant.ofEpochMilli(arrival).atZone(ZoneId.systemDefault()).toLocalTime().toString().substring(0,5);
            default -> null;
        },converted,original,item.isClearable());
    }
    private static String text(Notification n,String field) {
        CharSequence v = n.extras == null ? null : n.extras.getCharSequence(field);
        return v == null ? null : v.subSequence(0,Math.min(v.length(),4096)).toString();
    }
    private static boolean protectedNotification(Notification n, String pkg) {
        if (n.fullScreenIntent != null || (n.flags & (Notification.FLAG_BUBBLE | Notification.FLAG_GROUP_SUMMARY)) != 0
                || pkg.equals("android") || pkg.equals("com.android.systemui") || pkg.equals("com.android.phone")
                || pkg.equals("com.android.incallui") || pkg.endsWith(".cellbroadcastreceiver") || pkg.equals("com.android.emergency")
                || Notification.CATEGORY_SYSTEM.equals(n.category) || Notification.CATEGORY_CALL.equals(n.category)
                || Notification.CATEGORY_ALARM.equals(n.category) || Notification.CATEGORY_TRANSPORT.equals(n.category)
                || n.getChannelId() != null && n.getChannelId().toLowerCase(java.util.Locale.ROOT).contains("emergency")) return true;
        if (n.extras != null) {
            if (n.extras.containsKey("oplusLiveAlertOptions") || n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                    || n.extras.getString(Notification.EXTRA_TEMPLATE,"").contains("MediaStyle")) return true;
            for (String k : n.extras.keySet()) if (k.startsWith("oplus.livealert") || k.startsWith("oplus.aod")) return true;
        }
        return false;
    }
}
