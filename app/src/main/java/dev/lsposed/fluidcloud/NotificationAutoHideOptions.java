package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record NotificationAutoHideOptions(boolean enabled, Action action, int afterScroll, int stationary,
                                          int loops, Set<NotificationCloudRules.Kind> kinds) {
    public enum Action { YIELD, HIDE, RESTORE }
    public static final List<String> ACTIONS = List.of("暂时让位，可滑动找回", "隐藏胶囊，保留卡片", "结束转换，恢复原通知");
    public static final String PREFIX = "notification_auto_hide_";
    public static final String ENABLED = PREFIX + "enabled", ACTION = PREFIX + "action";
    public static final String SCROLL = PREFIX + "scroll", AFTER = PREFIX + "after_seconds";
    public static final String STATIC = PREFIX + "static", SECONDS = PREFIX + "seconds", LOOPS = PREFIX + "loops";
    public static final String ORDINARY = PREFIX + "ordinary", ONGOING = PREFIX + "ongoing";
    public static final String SILENT = PREFIX + "silent", CALL = PREFIX + "call";

    Action resolve(NotificationCloudRules.Original original, boolean cardReady) {
        return action == Action.HIDE && original == NotificationCloudRules.Original.HIDE && !cardReady
                ? Action.RESTORE : action;
    }

    public static boolean visible(String key, Map<String, ?> values) {
        if (!Boolean.TRUE.equals(values.get(NotificationCloudRules.ENABLED))) return false;
        if (ENABLED.equals(key)) return true;
        if (!Boolean.TRUE.equals(values.get(ENABLED))) return false;
        return !LOOPS.equals(key) || flag(values, SCROLL, true)
                && flag(values, CapsuleMarqueeOptions.ENABLED, false)
                && Integer.valueOf(0).equals(values.get(CapsuleMarqueeOptions.REPEATS));
    }

    public static NotificationAutoHideOptions from(Map<String, ?> values) {
        var kinds = java.util.EnumSet.noneOf(NotificationCloudRules.Kind.class);
        if (flag(values, ORDINARY, true)) kinds.add(NotificationCloudRules.Kind.ORDINARY);
        if (flag(values, ONGOING, false)) kinds.add(NotificationCloudRules.Kind.ONGOING);
        if (flag(values, SILENT, true)) kinds.add(NotificationCloudRules.Kind.SILENT);
        if (flag(values, CALL, false)) kinds.add(NotificationCloudRules.Kind.CALL);
        int action = number(values, ACTION, Action.HIDE.ordinal(), 0, ACTIONS.size() - 1);
        return new NotificationAutoHideOptions(flag(values, ENABLED, false), Action.values()[action],
                flag(values, SCROLL, true) ? number(values, AFTER, 2, 0, 30) : -1,
                flag(values, STATIC, true) ? number(values, SECONDS, 5, 1, 60) : -1,
                number(values, LOOPS, 1, 0, 10), Set.copyOf(kinds));
    }

    private static boolean flag(Map<String, ?> values, String key, boolean fallback) {
        return values.get(key) instanceof Boolean value ? value : fallback;
    }

    private static int number(Map<String, ?> values, String key, int fallback, int min, int max) {
        return values.get(key) instanceof Integer value && value >= min && value <= max ? value : fallback;
    }
}
