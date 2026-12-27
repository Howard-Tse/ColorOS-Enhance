package dev.howard.colorosenhance;

import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.lsposed.fluidcloud.MediaWaveOptions;
import dev.lsposed.fluidcloud.CapsuleMarqueeOptions;
import java.util.List;
import java.util.Map;

/** Layout and explanatory copy shared by the standalone and embedded settings. */
public final class SettingsPresentation {
    public static final String MIUIX = "miuix";
    public static final String MATERIAL = "material";
    public static final String PREFERENCES = "ui_presentation";
    public static final String STYLE = "style";
    public static final String SYSTEM_ACCENT = "system_accent";
    public static final String ACCENT = "accent";
    public static final String NAVIGATION_STYLE = "navigation_style";
    public static final String NAVIGATION_LABELS = "navigation_labels";
    public static final int NAVIGATION_TRANSITION_TAB = 0;
    public static final int NAVIGATION_VISIBILITY_TAB = 1;
    public static final int NAVIGATION_APPEARANCE_TAB = 2;
    public static final List<String> ACCENTS = List.of("蓝色", "青色", "绿色", "紫色", "玫红", "橙色", "无强调色");
    public static final int NEUTRAL_ACCENT = ACCENTS.size() - 1;
    private static final int[] ACCENT_COLORS = {0xff2864d8, 0xff087d84, 0xff32734a, 0xff7954b8, 0xffa03972, 0xffb25717, 0xff666666};
    public static final List<String> NAVIGATION_STYLES = List.of("贴底", "悬浮", "液态玻璃");
    public static final List<String> NAVIGATION_LABEL_OPTIONS = List.of("图标和文字", "仅图标", "仅显示选中文字");

    private static final Map<String, String> SUMMARIES = Map.ofEntries(
            Map.entry(ControlCenterConfig.FREE_EDIT, "拖动排列和缩放，自动纵向滚动。"),
            Map.entry("vertical_portrait", "上下滚动浏览和编辑下方磁贴。"),
            Map.entry("vertical_landscape", "上下滚动浏览右栏磁贴。"),
            Map.entry("fade_landscape", "左右翻页时，边缘磁贴逐渐淡出。"),
            Map.entry("edge_haptics", "跟随系统触感，回弹时不重复。"),
            Map.entry(ControlCenterConfig.MEDIA_RESIZE, "关闭前请先缩回 2×2。"),
            Map.entry(ControlCenterConfig.MEDIA_SYSTEM_BACKGROUND, "关闭后优先使用专辑封面背景。"),
            Map.entry(ControlCenterConfig.MEDIA_WAVE, "播放时在卡片和详情页显示。"),
            Map.entry(ControlCenterConfig.IOS_SHADE_BACKGROUND, "通知与控制中心共用全屏模糊。"),
            Map.entry(ControlCenterConfig.DISABLE_BACKGROUND_ZOOM, "保持背景原大小，保留模糊效果。"),
            Map.entry(dev.howard.colorosenhance.installer.InstallerPreferences.SKIP_ADB_CONFIRMATION,
                    "已授权的电脑可直接安装应用。请只授权可信电脑。无需启用安装器替换。"),
            Map.entry(dev.howard.colorosenhance.controlcenter.ControlCenterConfig.KEEP_THEME_IN_DARK_MODE,
                    "更改后需重启系统界面。"),
            Map.entry(dev.howard.colorosenhance.navigation.NavigationLongPress.GOOGLE_SCREEN,
                    "保留默认助理。首次使用需勾选系统框架和系统界面，完整重启手机。"),
            Map.entry("notification_cloud_enabled", "按应用、渠道与通知种类转换。"),
            Map.entry("systemNotifications", "按名单转换 Android 系统和系统界面等通知，静默系统通知默认仅显示胶囊。"),
            Map.entry("notification_popup_seconds", "自动展开的卡片停留多久。"),
            Map.entry("notification_capsule_min_dp", "0 dp 不设下限。受最大长度和可用空间限制，固定尺寸优先。"),
            Map.entry("notification_capsule_max_dp", "0 dp 使用系统上限。"),
            Map.entry("realtime_media_wave", "柱子随声音变化，更新模块后需重载系统界面。"),
            Map.entry("wave_interval_ms", "间隔越短，波形更新越快。"),
            Map.entry("wave_attack_ms", "关闭弹簧动效时使用。"),
            Map.entry("wave_release_ms", "关闭弹簧动效时使用。"),
            Map.entry("wave_hold_paused", "暂停时冻结柱子的高度。"),
            Map.entry(MediaWaveOptions.REST_ON_FAILURE_KEY, "采样中断时柱子回落，保留实时律动的样式和宽度。"),
            Map.entry("capsule_size_enabled", "100% 使用系统尺寸。"),
            Map.entry(CapsuleMarqueeOptions.CUTOUT_WIDTH, "0 dp 跟随系统，可手动调整避让宽度。"),
            Map.entry("camera_card_expansion", "从摄像头处展开和收起卡片。"),
            Map.entry("capsule_on_top", "胶囊显示在展开的卡片上方。"),
            Map.entry("unbind_status_bar", "开启后，在下方配置竖屏和横屏场景。"),
            Map.entry("capsule_keep_during_launch", "应用切换时保持可见，首次使用需重启手机。"),
            Map.entry("suppressOriginalBanner", "保留通知中心里的通知，隐藏横幅。"),
            Map.entry("keepAlerts", "解锁时跟随系统通知设置。"),
            Map.entry("keepAlertsOnLock", "锁屏时跟随系统通知设置。"),
            Map.entry("retainOnLock", "锁屏时继续使用已选的收纳或隐藏方式。"),
            Map.entry("lockCards", "在锁屏通知列表中显示卡片。"),
            Map.entry("groupApps", "把同一应用或会话的通知放在一张可翻页的卡片里。"),
            Map.entry("history", "保留被新消息替换的旧消息。"),
            Map.entry("swipeDismiss", "横滑展开的通知卡片即可清除。"),
            Map.entry("floating", "支持浮窗的通知在卡片上显示按钮。")
    );

    private SettingsPresentation() { }

    public static String style(String value) {
        return MATERIAL.equals(value) ? MATERIAL : MIUIX;
    }

    public static int accentIndex(int index) {
        return index >= 0 && index < ACCENTS.size() ? index : 0;
    }

    public static int accentColor(int index) { return ACCENT_COLORS[accentIndex(index)]; }

    public static List<String> tabs(String route) {
        return switch (route) {
            case ControlCenterConfig.GROUP -> List.of("磁贴与媒体", "外观与材质");
            case SettingsLayout.DOCK_ADVANCED -> List.of("布局", "玻璃", "动画", "场景");
            case "cloud_media" -> List.of("媒体卡片", "频段设置", "采样延迟");
            case "cloud_notifications" -> List.of("转换规则", "卡片显示", "原通知");
            case "cloud_capsule" -> List.of("外观", "文字滚动", "交互");
            case NavigationFollowModule.GROUP -> List.of("应用转场", "显示场景", "外观与布局");
            default -> List.of();
        };
    }

    public static int itemTab(String route, SettingsCatalog.Item item) {
        if (ControlCenterConfig.GROUP.equals(route)) return switch (item.section()) {
            case "下拉面板", "液态玻璃", "主题兼容" -> 1;
            default -> 0;
        };
        if (SettingsLayout.DOCK_ADVANCED.equals(route)) return dev.howard.colorosenhance.dock.DockOption.find(item.key()).tab();
        if (NavigationFollowModule.GROUP.equals(route)) return switch (item.section()) {
            case SettingsCatalog.NAVIGATION_TRANSITION_SECTION, SettingsCatalog.NAVIGATION_TIMING_SECTION ->
                    NAVIGATION_TRANSITION_TAB;
            case SettingsCatalog.NAVIGATION_VISIBILITY_SECTION -> NAVIGATION_VISIBILITY_TAB;
            default -> NAVIGATION_APPEARANCE_TAB;
        };
        if ("cloud_notifications".equals(route))
            return "notification_capsule_max_dp".equals(item.key()) || "notification_capsule_min_dp".equals(item.key())
                    || item.key().startsWith(dev.lsposed.fluidcloud.NotificationAutoHideOptions.PREFIX) ? 1 : 0;
        if ("cloud_capsule".equals(route)) return switch (item.section()) {
            case "小胶囊文字滚动" -> 1;
            case "小胶囊切换", "点击交互" -> 2;
            default -> 0;
        };
        if (!"cloud_media".equals(route) || "媒体".equals(item.section())) return 0;
        return switch (item.key()) {
            case "wave_sensitivity", MediaWaveOptions.REACTIVITY_KEY, "wave_attack_ms", "wave_release_ms", "wave_hold_paused",
                    MediaWaveOptions.REST_ON_FAILURE_KEY,
                    "wave_bar_count", "wave_bar_width", "wave_bar_gap", "wave_album_tint",
                    "wave_spring", "wave_spring_ms", "wave_spring_damping" -> 1;
            default -> 2;
        };
    }

    // Search and diagnostics keep the longer, standalone names.
    public static String rowTitle(android.content.Context context, String group, SettingsCatalog.Item item) {
        if (ControlCenterConfig.GROUP.equals(group)) {
            if (ControlCenterConfig.MEDIA_RESIZE.equals(item.key())) return SettingsCatalog.displayLabel(context, "支持 4×2 布局");
            if (ControlCenterConfig.MEDIA_STYLE.equals(item.key())) return SettingsCatalog.displayLabel(context, "媒体样式");
        }
        return SettingsCatalog.displayTitle(context, group, item);
    }

    public static boolean pinned(String key) {
        return "realtime_media_wave".equals(key) || "notification_cloud_enabled".equals(key);
    }

    public static int notificationTab(String section, String key) {
        if ("shadeCards".equals(key) || "lockCards".equals(key)) return 1;
        return switch (section) {
            case "原通知处理" -> 2;
            case "卡片与交互", "胶囊外观" -> 1;
            default -> 0;
        };
    }

    public static String tip(String description) {
        if (description == null) return null;
        return description.codePointCount(0, description.length()) > 43 ? description : null;
    }

    public static String summary(String key, String description) {
        String shortText = SUMMARIES.get(key);
        if (shortText != null) return shortText;
        if (tip(description) == null) return description;
        int scene = description.lastIndexOf(" · ");
        return scene >= 0 ? description.substring(scene + 3) : null;
    }

    public static String help(String key, String description) {
        if (description == null || description.isBlank()) return null;
        String summary = summary(key, description);
        return description.equals(summary) ? null : description;
    }
}
