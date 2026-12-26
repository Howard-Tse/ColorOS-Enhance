package dev.howard.colorosenhance.icons;

import android.content.Context;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsCatalog;
import java.util.*;

/** Static editor model. Never polls the device for connectivity or accessory state. */
public final class IconStyleCatalog {
    private static final List<String> PRIMARY = List.of("mobile", "stacked_mobile", "network", "wifi", "battery", "bluetooth");
    public static final String IOS = "iOS 27";
    public static final String STOCK = "原厂";
    public static final int SHADE_TAB = 7;

    private IconStyleCatalog() {}

    public static List<String> slots(Collection<String> firmware) {
        var result = new LinkedHashSet<>(PRIMARY);
        for (var slot : firmware)
            if (StatusIconConfig.validSlot(slot) && !slot.equals("clock") && !slot.equals(IconOrder.NOTIFICATIONS))
                result.add(slot);
        return List.copyOf(result);
    }

    public static String detail(String route, String requested, int tab, List<String> slots) {
        if ("battery".equals(route)) return "battery";
        if (!"icons_styles".equals(route)) return null;
        if (requested != null && slots.contains(requested)) return requested;
        return switch (tab) {
            case 1, 2 -> "network";
            case 3 -> "bluetooth";
            case 4 -> "wifi";
            case 5 -> "mobile";
            case 6 -> "stacked_mobile";
            default -> null;
        };
    }

    public static int group(String slot) {
        return switch (slot) {
            case "clock", "mobile", "stacked_mobile", "network", "wifi", "battery", "nosim_all", "nosim_one", "nosim_two",
                    "network_speed", "networkspeed", "volte", "vowifi", "hd", "airplane", "data_saver" -> 0;
            case "bluetooth", "headset", "hotspot", "cast", "nfc", "vpn", "ethernet", "connected_display" -> 1;
            default -> StatusIconCatalog.hasLabel(slot) ? 2 : 3;
        };
    }

    public static String title(String slot) {
        return switch (slot) {
            case "network" -> "网络类型字标";
            case DynamicStatusEvents.VOICE -> "人声突显";
            case "stacked_mobile" -> "双卡堆叠信号";
            case "mobile" -> "单卡信号";
            default -> StatusIconCatalog.label(slot);
        };
    }

    public static String title(Context context, String slot) {
        return switch (slot) {
            case "network", DynamicStatusEvents.VOICE, "stacked_mobile", "mobile" ->
                    SettingsCatalog.displayLabel(context, title(slot));
            default -> StatusIconCatalog.label(context, slot);
        };
    }

    public static String displaySampleLabel(Context context, Sample sample) {
        String label = sample.label();
        if (label.startsWith("部件 · ")) return LocalizedText.fromModule(
                context, R.string.icon_display_parts_count, label, sample.count());
        if (label.startsWith("自定义 · ")) return LocalizedText.fromModule(
                context, R.string.icon_display_custom_count, label, label.substring("自定义 · ".length()));
        return SettingsCatalog.displayLabel(context, label);
    }

    public static boolean matches(String slot, String query) {
        return matches(null, slot, query);
    }

    public static boolean matches(Context context, String slot, String query) {
        String aliases = switch (slot) {
            case DynamicStatusEvents.GROUP -> "人声突显 通话降噪 privacy_noise";
            case "network" -> "整合 网络文字 字重 字号 字宽微调 字距 后缀 间距 ";
            case "mobile", "stacked_mobile" -> "蜂窝 移动网络 角标 隐藏原厂网络类型 数据箭头 SOS 间距";
            case "wifi" -> "无线 整合 版本号 数据箭头 角标 网络异常 感叹号 不可用 间距";
            case "battery" -> "内显 隐藏文字 数字 充电 满电 已充满 暂停充电 省电 低电量 百分比 间距 部件 外壳 填充 闪电 SVG";
            case "bluetooth" -> "耳机 头戴式 AirPods 连接箭头 配件电量 传输 主图 部件 外壳 填充 SVG";
            case "network_speed", "networkspeed" -> "网速 速率 字体 字号 字重 单位 小数位 单排 双排 KB/s MB/s Mbps";
            default -> "";
        };
        String types = "network".equals(slot) ? String.join(" ", IconStyles.TYPES) : "";
        String needle = normalize(query);
        if (normalize(title(slot) + " " + StatusIconCatalog.label(slot) + " " + slot + " " + aliases + types).contains(needle))
            return true;
        return context != null && normalize(title(context, slot) + " "
                + SettingsCatalog.displayLabel(context, aliases) + types).contains(needle);
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "").replace(" ", "");
    }

    public static List<IconStyles.Flag> options(String slot) {
        return switch (slot) {
            case "mobile", "stacked_mobile" -> List.of(IconStyles.Flag.NO_TYPE, IconStyles.Flag.NO_MOBILE_DATA);
            case "network" -> List.of(IconStyles.Flag.MERGE);
            case "wifi" -> List.of(IconStyles.Flag.MERGE, IconStyles.Flag.NO_WIFI_VERSION, IconStyles.Flag.NO_WIFI_DATA);
            default -> List.of();
        };
    }

    public static String source(IconStyles styles, String slot, String state) {
        if (slot.equals("dynamic_info")) return STOCK;
        if (IconParts.custom(styles, slot, state)) return "自定义部件";
        if (SpeedStyle.slot(slot)) return switch (styles.speed().layout()) {
            case STOCK -> STOCK;
            case DOUBLE -> "双排";
            case SINGLE -> "单排";
        };
        var image = styles.image(slot, state);
        if (image != null) return image.svg() ? "已导入 SVG" : "已导入";
        if (slot.equals("volume") && state.equals("vibrate")) return STOCK;
        return styles.style(slot).ios() ? IOS : STOCK;
    }

    public record Sample(String state, int count, String label) {}

    public static Sample sample(IconStyles styles, String slot) {
        var states = IconStyles.states(slot);
        var preferred = switch (slot) {
            case "mobile" -> "4";
            case "stacked_mobile" -> "4-3";
            case "network" -> "5GA";
            case "wifi" -> "3";
            case "bluetooth" -> "headphones_power";
            default -> states.get(0);
        };
        int count = 0;
        String first = null;
        if (IconParts.layered(slot)) {
            String prefix = slot + "/";
            for (String key : styles.images().keySet()) if (key.startsWith(prefix)) count++;
            if (count > 0) {
                for (String state : states) {
                    if (IconParts.custom(styles, slot, state) && (first == null || preferred.equals(state))) first = state;
                }
                return new Sample(first == null ? preferred : first, count, "部件 · " + count);
            }
        }
        for (var key : states) {
            if (styles.image(slot, key) == null) continue;
            count++;
            if (first == null || preferred.equals(key)) first = key;
        }
        if (first == null) return new Sample(preferred, 0, source(styles, slot, preferred));
        int total = states.size();
        return new Sample(first, count, count == total ? "自定义" : "自定义 · " + count + "/" + total);
    }
}
