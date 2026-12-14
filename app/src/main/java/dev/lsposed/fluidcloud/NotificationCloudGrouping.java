package dev.lsposed.fluidcloud;

import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

final class NotificationCloudGrouping {
    record RenderVersion(long representative, long latest, int count) { }

    static boolean newerContent(RenderVersion previous, RenderVersion current) {
        return previous != null && current.latest() > previous.latest();
    }

    // Keep the row key in insertion order. An update to an existing Android
    // notification does not move its key in the store's LinkedHashMap.
    private static final Comparator<NotificationCloudStore.Entry<StatusBarNotification>> POSTED =
            Comparator.<NotificationCloudStore.Entry<StatusBarNotification>>comparingLong(e -> e.value().getPostTime())
                    .thenComparingLong(NotificationCloudStore.Entry::revision);

    static NotificationCloudStore.Entry<StatusBarNotification> latest(
            List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        return group.size() == 1 ? group.getFirst() : java.util.Collections.max(group, POSTED);
    }

    static List<NotificationCloudStore.Entry<StatusBarNotification>> chronological(
            List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        for (int i = 1; i < group.size(); i++) {
            if (POSTED.compare(group.get(i - 1), group.get(i)) > 0) {
                var ordered = new ArrayList<>(group);
                ordered.sort(POSTED);
                return ordered;
            }
        }
        return group;
    }

    static String ongoingSourceKey(List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        // A group can keep its model key while a different member supplies the visible icon.
        if (group == null || group.isEmpty()) return null;
        var source = latest(group);
        return source.value().isOngoing() ? source.key() : null;
    }

    static RenderVersion renderVersion(List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        // The collapsed template uses the representative's identity, the latest
        // notification's content/actions and the number of members. The full group
        // remains live for the menu, dismissal and original-notification handling.
        return new RenderVersion(group.getFirst().revision(), latest(group).revision(), group.size());
    }

    record Identity(android.os.UserHandle user, String app, String conversation) { }

    static Identity identity(StatusBarNotification sbn) {
        String conversation = sbn.getNotification().getShortcutId();
        if (conversation == null || conversation.isEmpty()) conversation = sbn.getNotification().getGroup();
        return new Identity(sbn.getUser(), sbn.getPackageName(), conversation == null ? "" : conversation);
    }
    /** A cloud conversation may be only part of an Android group, or have no summary at all. */
    static boolean hasMatchingSummary(List<StatusBarNotification> live, java.util.Set<String> members,
                                      java.util.Set<String> collected) {
        if (members.isEmpty() || !collected.containsAll(members)) return false;
        String groupKey = null;
        int matched = 0;
        for (var item : live) {
            if (!members.contains(item.getKey())) continue;
            if (!item.isGroup() || groupKey != null && !groupKey.equals(item.getGroupKey())) return false;
            groupKey = item.getGroupKey();
            matched++;
        }
        if (matched != members.size()) return false;
        boolean summary = false;
        for (var item : live) {
            if (!groupKey.equals(item.getGroupKey())) continue;
            if ((item.getNotification().flags & android.app.Notification.FLAG_GROUP_SUMMARY) != 0) summary = true;
            else if (collected.contains(item.getKey()) && !members.contains(item.getKey())) return false;
        }
        return summary;
    }

    static List<List<NotificationCloudStore.Entry<StatusBarNotification>>> groups(
            List<NotificationCloudStore.Entry<StatusBarNotification>> entries, boolean enabled) {
        if (!enabled) return entries.stream().map(List::of).toList();
        var result = new LinkedHashMap<Identity, List<NotificationCloudStore.Entry<StatusBarNotification>>>();
        for (var entry : entries) result.computeIfAbsent(identity(entry.value()), ignored -> new ArrayList<>()).add(entry);
        return List.copyOf(result.values());
    }
    private NotificationCloudGrouping() { }
}
