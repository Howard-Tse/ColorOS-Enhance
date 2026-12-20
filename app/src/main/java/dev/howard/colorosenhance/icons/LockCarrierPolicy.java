package dev.howard.colorosenhance.icons;

import java.util.List;
import java.util.Map;

/** Left-side budget is measured in actual drawing pixels, including the icon gaps. */
public record LockCarrierPolicy(int mode, boolean iconsFirst) {
    public static final String MODE = "lock_carrier_mode", PRIORITY = "lock_carrier_priority";
    public static final List<String> MODES = List.of("跟随系统", "智能避让", "始终精简", "有流体云时隐藏", "始终隐藏");
    public static final List<String> PRIORITIES = List.of("优先显示图标", "优先显示运营商名称");
    static final int SYSTEM = 0, AUTO = 1, COMPACT = 2, WITH_CLOUD = 3, HIDE = 4;
    static final LockCarrierPolicy DEFAULT = new LockCarrierPolicy(AUTO, true);
    static final LockCarrierPolicy STOCK = new LockCarrierPolicy(SYSTEM, true);
    enum Form { FULL, SHORT, HIDDEN }

    static LockCarrierPolicy from(Map<String, ?> values) {
        if (!Boolean.TRUE.equals(values.get("enabled"))) return DEFAULT;
        int mode = values.get(MODE) instanceof Integer n && n >= 0 && n < MODES.size() ? n : AUTO;
        return new LockCarrierPolicy(mode, !Integer.valueOf(1).equals(values.get(PRIORITY)));
    }

    static String compact(String name) {
        return name.replace("中国移动", "移动").replace("中国联通", "联通")
                .replace("中国电信", "电信").replace("中国广电", "广电")
                .replaceAll("\\s*([|｜/])\\s*", "$1");
    }

    Form choose(boolean capsule, boolean prompt, float space, float icons, float full, float shorter) {
        if (prompt || mode == SYSTEM) return Form.FULL;
        if (mode == HIDE || mode == WITH_CLOUD && capsule) return Form.HIDDEN;
        if (!capsule) return mode == COMPACT ? Form.SHORT : Form.FULL;
        float available = space - (iconsFirst ? icons : 0);
        if (mode != COMPACT && full <= available) return Form.FULL;
        if (shorter <= available) return Form.SHORT;
        return Form.HIDDEN;
    }
}
