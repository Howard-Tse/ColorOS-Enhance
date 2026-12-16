package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.notifications.NotificationCloudRules.Kind;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import dev.lsposed.fluidcloud.NotificationAutoHideOptions.Action;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A group can change its representative without receiving a new message. */
final class NotificationHideState {
    record Message(String key, Object group, int content, Kind kind) { }
    private record Member(Message message, Session session) { }
    private final Map<String, Member> members = new HashMap<>();

    static final class Session {
        final Kind kind;
        Action finished;
        boolean manual;
        private long started = -1, accumulated;
        private long scrollingSince = -1, completed = -1;

        Session(Kind kind) { this.kind = kind; }

        void start(long now) {
            if (started < 0) started = now;
        }

        void pause(long now) {
            accumulated = elapsed(now);
            started = -1;
        }

        private long elapsed(long now) {
            return accumulated + (started < 0 ? 0 : Math.max(0, now - started));
        }

        long scrollTime(long now) {
            if (scrollingSince < 0) scrollingSince = elapsed(now);
            return elapsed(now) - scrollingSince;
        }

        boolean scrolling() { return scrollingSince >= 0; }

        void frame(long now, boolean moving, boolean last) {
            if (!moving) {
                scrollingSince = completed = -1;
            } else if (!last) completed = -1;
            else if (completed < 0) completed = elapsed(now);
        }

        long remaining(long now, NotificationAutoHideOptions options) {
            if (started < 0 || finished != null || scrolling() && completed < 0) return -1;
            int seconds = scrolling() ? options.afterScroll() : options.stationary();
            if (seconds < 0) return -1;
            return Math.max(0, seconds * 1000L + (scrolling() ? completed : 0) - elapsed(now));
        }
    }

    Session update(List<Message> group, Kind latest) {
        Session previous = null;
        for (Message message : group) {
            Member member = members.get(message.key());
            if (member == null || !message.equals(member.message())
                    || previous != null && member.session() != previous) {
                previous = null;
                break;
            }
            previous = member.session();
        }
        if (previous != null && (previous.kind == latest || previous.finished != null)) return previous;
        var next = new Session(latest);
        for (Message message : group) members.put(message.key(), new Member(message, next));
        return next;
    }

    Session get(String key) {
        var member = members.get(key);
        return member == null ? null : member.session();
    }

    boolean matches(Message message) {
        Member member = members.get(message.key());
        return member != null && member.message().equals(message);
    }

    Action action(String key) {
        var session = get(key);
        return session == null ? null : session.finished;
    }

    boolean hidden(String key) {
        Action action = action(key);
        return action == Action.HIDE || action == Action.RESTORE;
    }

    // Restore is scoped to this batch. returnOriginal() would suppress future posts with the same key.
    <T> List<NotificationCloudStore.Entry<T>> converted(List<NotificationCloudStore.Entry<T>> items,
                                                       NotificationCloudStore<T> store) {
        if (items.stream().noneMatch(item -> action(item.key()) == Action.RESTORE)) return items;
        var converted = new java.util.ArrayList<NotificationCloudStore.Entry<T>>(items.size());
        for (var item : items) {
            if (action(item.key()) == Action.RESTORE) {
                if (item.ready()) store.failed(item.key());
            } else converted.add(item);
        }
        return List.copyOf(converted);
    }

    void remove(String key) { members.remove(key); }
    void retain(Set<String> keys) { members.keySet().retainAll(keys); }
    void clear() { members.clear(); }
}
