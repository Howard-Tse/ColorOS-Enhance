package dev.howard.colorosenhance;

import android.content.Context;
import com.howard.batterypercentweight.PreferenceKeys;
import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.navigation.BackGestureAppearance;
import dev.howard.colorosenhance.navigation.BackGestureHeight;
import dev.howard.colorosenhance.navigation.NavigationBottomInset;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.navigation.NativeNavigationOcrHold;
import dev.howard.colorosenhance.navigation.NavigationLongPress;
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import dev.howard.colorosenhance.controlcenter.CloudCardTint;
import dev.howard.colorosenhance.dock.DockOption;
import dev.howard.colorosenhance.dock.SearchGlass;
import dev.howard.colorosenhance.installer.InstallerPreferences;

import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudPolicy;
import dev.lsposed.fluidcloud.CapsuleMarqueeOptions;
import dev.lsposed.fluidcloud.NotificationAutoHideOptions;
import dev.lsposed.fluidcloud.CapsulePosition;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import dev.lsposed.fluidcloud.CapsuleSize;
import dev.lsposed.fluidcloud.PersistentCapsuleOptions;
import dev.lsposed.fluidcloud.CloudConfig;
import dev.lsposed.fluidcloud.LockCapsuleOptions;
import dev.howard.colorosenhance.icons.LockCarrierPolicy;
import dev.lsposed.fluidcloud.CloudCorners;
import dev.lsposed.fluidcloud.CardSpacing;
import dev.lsposed.fluidcloud.MediaWaveBands;
import dev.lsposed.fluidcloud.MediaWaveOptions;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.StringJoiner;

/** Values use integer units so tenths of a dp persist without float drift. */
public final class SettingsCatalog {
    public static final String RESET_NUMBER_LABEL = "恢复此项默认值";
    public static final String WAVE_BANDS_TITLE = "逐柱频段设置";
    public static final String WAVE_BANDS_HELP = "默认频段按 48 kHz、2048 点预览，播放时适配实际采样。拖动分界点或输入 20–24000 Hz 可固定频段，每种柱数分别保存。频段过窄或超出采样范围时可能没有可用频点。";
    public static final String WAVE_BANDS_ERROR = "请输入 20–24000 Hz 内严格递增的整数。";
    public static final String WAVE_RESET_TITLE = "恢复实时律动默认配置";
    public static final String WAVE_RESET_HELP = "恢复律动外观、频段、采样和延迟参数。";

    public static String waveBandEdgeTitle(int index, int columns) {
        if (index == 0) return "第 1 柱起始频率（Hz）";
        if (index == columns) return "第 " + columns + " 柱结束频率（Hz）";
        return "第 " + index + "／" + (index + 1) + " 柱分界（Hz）";
    }

    public static String waveBandEdgeTitle(Context context, int index, int columns) {
        String fallback = waveBandEdgeTitle(index, columns);
        if (index == 0) return LocalizedText.fromModule(context, R.string.wave_first_edge, fallback);
        if (index == columns) return LocalizedText.fromModule(context, R.string.wave_last_edge, fallback, columns);
        return LocalizedText.fromModule(context, R.string.wave_internal_edge, fallback, index, index + 1);
    }

    public static String waveBandsSummary(MediaWaveBands bands) {
        if (bands.count() > MediaWaveBands.MIN_COLUMNS)
            return bands.count() + " 柱 · " + bands.edgeHz(0) + "–" + bands.edgeHz(bands.count()) + " Hz";
        StringJoiner ranges = new StringJoiner(" · ");
        for (int index = 0; index < bands.count(); index++) {
            ranges.add(bands.edgeHz(index) + "–" + bands.edgeHz(index + 1));
        }
        return ranges + " Hz";
    }

    public static String waveBandsSummary(Context context, MediaWaveBands bands) {
        if (bands.count() <= MediaWaveBands.MIN_COLUMNS) return waveBandsSummary(bands);
        return LocalizedText.fromModule(context, R.string.wave_frequency_range, waveBandsSummary(bands),
                bands.count(), bands.edgeHz(0), bands.edgeHz(bands.count()));
    }

    public static final String INSTALLER_HELP = "首次使用或更新后，请在 LSPosed 勾选“系统框架”并完整重启手机。之后开关对下一次安装生效。\n\n"
            + "安装器替换只接管普通应用打开 APK 的请求。请先在所选应用中配置安装方式与权限。未选择或目标不可用时保留系统流程。\n\n"
            + "ADB 安装确认可单独设置。开启后，已获调试授权的电脑可直接安装应用，请只授权可信电脑。关闭后恢复原厂行为。卸载和普通应用的安装确认不受影响。";
    public record Visibility(String key, boolean value) { }
    public record SceneSummary(String keepKey, String animationKey) { }
    public record Item(String section, String key, String title, String description, boolean defaultFlag,
                       String valueKey, int valueDefault, int min, int max, int step, int divisor, String unit,
                       Visibility visibility, SceneSummary sceneSummary) {
        public boolean adjustable() { return valueKey != null; }
        public boolean valueOnly() { return adjustable() && key.equals(valueKey); }
        public List<String> options() {
            if (SearchGlass.STYLE.equals(key)) return SearchGlass.STYLES;
            if (ControlCenterConfig.MEDIA_STYLE.equals(key)) return List.of("封面渐变", "左侧大封面", "全幅封面");
            if (ControlCenterConfig.LANDSCAPE_MODE.equals(key)) return List.of("原厂布局", "跟随竖屏", "独立布局");
            if (key.startsWith("dock_") && DockOption.find(key)!=null) return DockOption.find(key).choices;
            if (NotificationAutoHideOptions.ACTION.equals(key)) return NotificationAutoHideOptions.ACTIONS;
            if (LockCapsuleOptions.MODE.equals(key)) return LockCapsuleOptions.MODES;
            if (LockCapsuleOptions.INTERVAL.equals(key)) return LockCapsuleOptions.INTERVALS;
            if (LockCarrierPolicy.MODE.equals(key)) return LockCarrierPolicy.MODES;
            if (LockCarrierPolicy.PRIORITY.equals(key)) return LockCarrierPolicy.PRIORITIES;
            if (CapsuleAvoidance.MODE.equals(key)) return CapsuleAvoidance.LABELS;
            if (NavigationLongPress.ACTION.equals(key)) return NavigationLongPress.LABELS;
            if (NavigationFollowModule.BACK_MATERIAL.equals(key)) return List.of("默认", "模糊", "系统材质", "完全隐藏");
            if (CapsuleMarqueeOptions.MODE.equals(key)) return CapsuleMarqueeOptions.Mode.LABELS;
            if (NavigationBottomInset.GLOBAL_MODE.equals(key)) return List.of("自定义尺寸", "保持原厂");
            return NavigationTransitionMotion.OPEN_CURVE.equals(key) || NavigationTransitionMotion.CLOSE_CURVE.equals(key)
                    ? NavigationTransitionMotion.Preset.LABELS : List.of();
        }
        public int selectedOption(Map<String, ?> values) {
            return values.get(valueKey) instanceof Integer index && index >= 0 && index < options().size()
                    ? index : valueDefault;
        }
        public boolean valueEnabled(Map<String,?> values) {
            return valueOnly() || checked(values);
        }
        public boolean checked(Map<String, ?> values) {
            if (CapsuleSize.ENABLED.equals(key)) return CapsuleSize.proportionsEnabled(values);
            return values.get(key) instanceof Boolean enabled ? enabled : defaultFlag;
        }
        public boolean visible(Map<String, ?> values) {
            if ("vertical_portrait".equals(key) && Boolean.TRUE.equals(values.get(ControlCenterConfig.FREE_EDIT))) return false;
            if ("edge_haptics".equals(key)) return Boolean.TRUE.equals(values.get(ControlCenterConfig.FREE_EDIT))
                    || Boolean.TRUE.equals(values.get("vertical_portrait")) || Boolean.TRUE.equals(values.get("vertical_landscape"));
            if (("vertical_landscape".equals(key) || "fade_landscape".equals(key))
                    && Boolean.TRUE.equals(values.get(ControlCenterConfig.FREE_EDIT))
                    && !Integer.valueOf(ControlCenterConfig.NATIVE).equals(values.get(ControlCenterConfig.LANDSCAPE_MODE))) return false;
            if (key.startsWith("dock_") && DockOption.find(key)!=null) return DockOption.find(key).visible(values);
            if (key.startsWith(NotificationAutoHideOptions.PREFIX)) return NotificationAutoHideOptions.visible(key, values);
            if (LockCapsuleOptions.INTERVAL.equals(key) && Integer.valueOf(0).equals(values.get(LockCapsuleOptions.MODE))) return false;
            if (key.startsWith(CapsuleAvoidance.PREFIX)) return CapsuleAvoidance.visible(key, values);
            if (NavigationLongPress.GOOGLE_SCREEN.equals(key))
                return NavigationLongPress.action(values) == NavigationLongPress.GOOGLE_SEARCH;
            if (key.startsWith("landscape_") && !key.equals("landscape_follow_portrait")
                    && Boolean.TRUE.equals(values.get("landscape_follow_portrait"))) return false;
            if (!BackGestureAppearance.visible(key, values)) return false;
            if (CapsuleMarqueeOptions.notificationOption(key)) return CapsuleMarqueeOptions.showNotificationOption(key, values);
            if (NavigationBottomInset.SIZE.equals(key) && NavigationBottomInset.usesStockDefault(values)) return false;
            if (visibility == null) return true;
            if (CapsuleSize.ENABLED.equals(visibility.key()))
                return CapsuleSize.proportionsEnabled(values) == visibility.value();
            if (NavigationFollowModule.TRANSITION_OPTIMIZATIONS.equals(visibility.key()))
                return NavigationTransitionMotion.enabled(values) == visibility.value();
            return Boolean.TRUE.equals(values.get(visibility.key())) == visibility.value();
        }
        public String summary(Map<String, ?> values) {
            if (ControlCenterConfig.TILE_GLASS.equals(key) && !Boolean.TRUE.equals(values.get(ControlCenterConfig.FREE_EDIT)))
                return "需先在「磁贴与媒体」中开启自由编辑磁贴。";
            if (sceneSummary == null) return description;
            String mode = Boolean.TRUE.equals(values.get(sceneSummary.keepKey())) ? "场景期间保持显示"
                    : Boolean.TRUE.equals(values.get(sceneSummary.animationKey())) ? "使用收缩/展开动画"
                    : "跟随系统";
            return description == null || description.isBlank() ? mode : description + " · " + mode;
        }
    }
    public static String displayTitle(Context context, String group, Item item) {
        if ("icons".equals(group) && item.key().startsWith(dev.howard.colorosenhance.icons.StatusIconConfig.PREFIX)) {
            return dev.howard.colorosenhance.icons.StatusIconCatalog.label(context,
                    item.key().substring(dev.howard.colorosenhance.icons.StatusIconConfig.PREFIX.length()));
        }
        return displayItemText(context, group, item, true, item.title());
    }

    public static String displayDescription(Context context, String group, Item item, String description) {
        if (description == null) return null;
        if ("icons".equals(group) && item.key().startsWith(dev.howard.colorosenhance.icons.StatusIconConfig.PREFIX)) {
            String separator = " 图标标识：";
            int identifier = description.lastIndexOf(separator);
            String body = identifier < 0 ? description : description.substring(0, identifier);
            String stackedHint = " 双卡叠加样式使用本项。";
            String shown = body.endsWith(stackedHint)
                    ? displayLabel(context, body.substring(0, body.length() - stackedHint.length()))
                            + displayLabel(context, stackedHint)
                    : displayLabel(context, body);
            return identifier < 0 ? shown : shown + displayLabel(context, separator) + description.substring(identifier + separator.length());
        }
        if (description.equals(item.description())) return displayItemText(context, group, item, false, description);
        if (item.sceneSummary() != null && item.description() != null) {
            String prefix = item.description() + " · ";
            if (description.startsWith(prefix)) {
                return displayItemText(context, group, item, false, item.description())
                        + " · " + displayLabel(context, description.substring(prefix.length()));
            }
        }
        return displayLabel(context, description);
    }

    private static String displayItemText(Context context, String group, Item item, boolean title, String fallback) {
        int resource = switch (group + "/" + item.key()) {
            case "battery/hide_inside_text" -> title ? R.string.catalog_battery_hide_inside_text_title
                    : R.string.catalog_battery_hide_inside_text_help;
            case "battery/weight_enabled" -> title ? R.string.catalog_battery_weight_enabled_title
                    : R.string.catalog_battery_weight_enabled_help;
            case "battery/text_size_enabled" -> title ? R.string.catalog_battery_text_size_enabled_title
                    : R.string.catalog_battery_text_size_enabled_help;
            case "battery/horizontal_offset_enabled" -> title ? R.string.catalog_battery_horizontal_offset_enabled_title
                    : R.string.catalog_battery_horizontal_offset_enabled_help;
            case "battery/vertical_offset_enabled" -> title ? R.string.catalog_battery_vertical_offset_enabled_title
                    : R.string.catalog_battery_vertical_offset_enabled_help;
            case "control_center/disable_background_zoom" -> title ? R.string.catalog_control_center_disable_background_zoom_title
                    : R.string.catalog_control_center_disable_background_zoom_help;
            case "control_center/vertical_portrait" -> title ? R.string.catalog_control_center_vertical_portrait_title
                    : R.string.catalog_control_center_vertical_portrait_help;
            case "control_center/vertical_landscape" -> title ? R.string.catalog_control_center_vertical_landscape_title
                    : R.string.catalog_control_center_vertical_landscape_help;
            case "control_center/edge_haptics" -> title ? R.string.catalog_control_center_edge_haptics_title
                    : R.string.catalog_control_center_edge_haptics_help;
            case "control_center/fade_landscape" -> title ? R.string.catalog_control_center_fade_landscape_title
                    : R.string.catalog_control_center_fade_landscape_help;
            case "aod/block_tap" -> title ? R.string.catalog_aod_block_tap_title
                    : R.string.catalog_aod_block_tap_help;
            case "aod/scale_enabled" -> title ? R.string.catalog_aod_scale_enabled_title
                    : R.string.catalog_aod_scale_enabled_help;
            case "aod/floor_enabled" -> title ? R.string.catalog_aod_floor_enabled_title
                    : R.string.catalog_aod_floor_enabled_help;
            case "aod/dim_enabled" -> title ? R.string.catalog_aod_dim_enabled_title
                    : R.string.catalog_aod_dim_enabled_help;
            case "aod/hide_battery" -> title ? R.string.catalog_aod_hide_battery_title
                    : R.string.catalog_aod_hide_battery_help;
            case "aod/hide_carrier" -> title ? R.string.catalog_aod_hide_carrier_title
                    : R.string.catalog_aod_hide_carrier_help;
            case "aod/hide_widgets" -> title ? R.string.catalog_aod_hide_widgets_title
                    : R.string.catalog_aod_hide_widgets_help;
            case "aod/hide_date" -> title ? R.string.catalog_aod_hide_date_title
                    : R.string.catalog_aod_hide_date_help;
            case "aod/hide_week" -> title ? R.string.catalog_aod_hide_week_title
                    : R.string.catalog_aod_hide_week_help;
            case "aod/hide_lunar" -> title ? R.string.catalog_aod_hide_lunar_title
                    : R.string.catalog_aod_hide_lunar_help;
            case "aod/animate" -> title ? R.string.catalog_aod_animate_title
                    : R.string.catalog_aod_animate_help;
            case "sim/suppress_pin_flash" -> title ? R.string.catalog_sim_suppress_pin_flash_title
                    : R.string.catalog_sim_suppress_pin_flash_help;
            case "installer/skip_confirmation" -> title ? R.string.catalog_installer_skip_confirmation_title
                    : R.string.catalog_installer_skip_confirmation_help;
            default -> 0;
        };
        return resource == 0 ? displayLabel(context, fallback) : LocalizedText.fromModule(context, resource, fallback);
    }

    public static String displayLabel(Context context, String label) {
        if (label != null && LockCapsuleOptions.INTERVALS.contains(label)) {
            return LocalizedText.fromModule(context, R.string.upstream_refresh_interval, "%1$s 秒",
                    label.substring(0, label.indexOf(' ')));
        }
        return "跟随系统".equals(label)
                ? LocalizedText.fromModule(context, R.string.appearance_follow_system, label)
                : CatalogText.display(context, label);
    }

    public static List<String> displayLabels(Context context, List<String> labels) {
        return labels.stream().map(label -> displayLabel(context, label)).toList();
    }

    public static String displayMasterTitle(Context context, Group group) {
        String original = masterTitle(group);
        if (List.of(NavigationFollowModule.GROUP, "installer", DockOption.GROUP, SearchGlass.GROUP).contains(group.key()))
            return displayLabel(context, original);
        boolean enhancement = List.of("aod", "cloud", "battery", "icons", "control_center").contains(group.key());
        int resource = enhancement ? R.string.catalog_enable_enhancements : R.string.catalog_enable_feature;
        return LocalizedText.fromModule(context, resource, original, SettingsLayout.page(group.key()).displayTitle(context));
    }

    public static String displaySection(Context context, String section) {
        int resource = switch (section) {
            case "内显文字" -> R.string.catalog_section_inside_text;
            case "文字位置" -> R.string.catalog_section_text_position;
            case "磁贴布局" -> R.string.catalog_section_tile_layout;
            case "触摸" -> R.string.catalog_section_touch;
            case "亮度与背景" -> R.string.catalog_section_brightness_background;
            case "隐藏元素" -> R.string.catalog_section_hidden_elements;
            case "过渡效果" -> R.string.catalog_section_transitions;
            case "开机显示" -> R.string.catalog_section_startup_display;
            case "跳转行为" -> R.string.catalog_section_installer_handoff;
            default -> 0;
        };
        if (resource != 0) return LocalizedText.fromModule(context, resource, section);
        int separator = section.indexOf(" · ");
        if (separator != -1) {
            return displayLabel(context, section.substring(0, separator)) + " · "
                    + displayLabel(context, section.substring(separator));
        }
        String label = displayLabel(context, section);
        return section.equals(label) ? SettingsLayout.displayPageName(context, section) : label;
    }

    public record Group(String key, String title, String summary, List<Item> items) { }
    static final String NAVIGATION_TRANSITION_SECTION = "应用动画";
    static final String NAVIGATION_BACK_SECTION = "侧滑返回";
    public static final String SIDE_BACK_HINT = "需开启系统全面屏手势，使用左右侧滑返回时生效。";
    static final String NAVIGATION_TIMING_SECTION = "开合时机";
    static final String NAVIGATION_VISIBILITY_SECTION = "显示场景";
    static final String NAVIGATION_OPACITY_SECTION = "交互与静止";
    public static final String NAVIGATION_LAYOUT_SECTION = "导航栏背景与留白";
    public static final String NAVIGATION_INSET_RULES_HELP =
            "设置指定应用的留白和取色补底。页面留白可按 Activity 或控件单独调整。";

    public static String masterTitle(Group group) {
        if ("installer".equals(group.key())) return "启用安装器替换";
        if (DockOption.GROUP.equals(group.key())) return "启用 iOS 27 风格 Dock 栏";
        if (SearchGlass.GROUP.equals(group.key())) return "搜索与页面指示器";
        if (dev.howard.colorosenhance.navigation.NavigationFollowModule.GROUP.equals(group.key())) return "上滑时跟随应用";
        return "启用" + group.title() + (List.of("aod", "cloud", "battery", "icons", "control_center").contains(group.key()) ? "增强" : "");
    }
    private static Item flag(String section,String key,String title,String description) {
        return flag(section,key,title,description,false);
    }
    private static Item flag(String section,String key,String title,String description,boolean fallback) {
        return new Item(section,key,title,description,fallback,null,0,0,0,1,1,"",null,null);
    }
    private static Item value(String section,String key,String title,String description,String valueKey,
                              int valueDefault,int min,int max,int step,int divisor,String unit) {
        return new Item(section,key,title,description,false,valueKey,valueDefault,min,max,step,divisor,unit,null,null);
    }
    private static Item navigationNumber(String key, String title, String description, int initial,
                                         int min, int max, int step, int divisor, String unit) {
        return new Item(NavigationAppearance.SECTION,key,title,description,false,key,initial,min,max,step,divisor,unit,
                new Visibility(NavigationAppearance.ENABLED,true),null);
    }
    private static Item navigationOpacity(String key, String title, String description, int initial) {
        return new Item(NAVIGATION_OPACITY_SECTION,key,title,description,false,key,initial,0,100,1,1,"%",
                new Visibility(NavigationAppearance.OPACITY_ENABLED,true),null);
    }
    private static Item navigationTimingPercent(String key, String title, String description, int initial) {
        return new Item(NAVIGATION_TIMING_SECTION, key, title, description, false, key, initial, 0, 100, 1, 1, "%",
                new Visibility(NavigationFollowModule.TRANSITION_OPTIMIZATIONS, true), null);
    }
    private static Item navigationCurve(String key, String title, NavigationTransitionMotion.Fade fade) {
        return new Item(NAVIGATION_TIMING_SECTION, key, title, null, false, key, fade.preset().ordinal(),
                0, NavigationTransitionMotion.Preset.LABELS.size() - 1, 1, 1, "",
                new Visibility(NavigationFollowModule.TRANSITION_OPTIMIZATIONS, true), null);
    }
    private static Item capsuleDimension(String title, String key, int initial, int min, int max,
                                         String unit, String switchKey) {
        return new Item("小胶囊外观", key, title, null, false, key, initial, min, max, 1, 1, unit,
                new Visibility(switchKey, true), null);
    }
    private static void addNotificationAutoHide(List<Item> items) {
        String section = "胶囊停留时间";
        items.add(flag(section, NotificationAutoHideOptions.ENABLED, "通知胶囊自动隐藏",
                "仅在解锁亮屏、胶囊可见时计时。隐藏不会清除消息。选择保留卡片时，如果原通知已隐藏且通知中心没有可用卡片，将恢复原通知。"));
        items.add(new Item(section, NotificationAutoHideOptions.ACTION, "隐藏后的行为",
                "暂时让位、隐藏胶囊并保留卡片，或结束转换并恢复原通知。", false, NotificationAutoHideOptions.ACTION,
                NotificationAutoHideOptions.Action.HIDE.ordinal(), 0, 2, 1, 1, "", null, null));
        items.add(new Item(section, NotificationAutoHideOptions.SCROLL, "滚动结束后隐藏",
                "完成设定次数后再计时。0 秒立即隐藏，关闭后滚动文字不自动隐藏。", true,
                NotificationAutoHideOptions.AFTER, 2, 0, 30, 1, 1, "秒", null, null));
        items.add(new Item(section, NotificationAutoHideOptions.LOOPS, "循环滚动时的滚动次数",
                "仅限制参与自动隐藏的通知胶囊。0 次持续循环，不自动隐藏。", false,
                NotificationAutoHideOptions.LOOPS, 1, 0, 10, 1, 1, "次", null, null));
        items.add(new Item(section, NotificationAutoHideOptions.STATIC, "未滚动时隐藏",
                "未开启滚动或文字放得下时使用。关闭后静止文字不自动隐藏。", true,
                NotificationAutoHideOptions.SECONDS, 5, 1, 60, 1, 1, "秒", null, null));
        String kinds = "自动隐藏的通知类型";
        items.add(flag(kinds, NotificationAutoHideOptions.ORDINARY, "普通通知", null, true));
        items.add(flag(kinds, NotificationAutoHideOptions.ONGOING, "持续／进度通知", "进度刷新不重新计时。"));
        items.add(flag(kinds, NotificationAutoHideOptions.SILENT, "静默通知", null, true));
        items.add(flag(kinds, NotificationAutoHideOptions.CALL, "通话通知", "仅限已转换的第三方通话通知。"));
    }
    private static List<Item> cloudItems() {
        List<Item> items = new ArrayList<>();
        items.add(flag("通知转流体云", NotificationCloudRules.ENABLED, "通知转流体云",
                "按应用、渠道与通知种类转换，默认空白名单。频繁更新的进度或网速通知会增加 SystemUI 负载，耗电敏感时可排除这些应用或渠道。"));
        items.add(new Item("通知转流体云", "notification_popup_seconds", "自动展开停留时间",
                "仅用于选择了自动展开的通知；不打断操作，勿扰或锁屏时不自动展开。", false,
                "notification_popup_seconds", 3, 1, 15, 1, 1, "秒", new Visibility(NotificationCloudRules.ENABLED, true), null));
        items.add(new Item("通知转流体云", NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND, "横屏时自动展开",
                "默认横屏只显示胶囊。开启后，横屏也按通知种类、应用和渠道的规则自动展开。", false,
                null, 0, 0, 0, 1, 1, "", new Visibility(NotificationCloudRules.ENABLED, true), null));
        items.add(new Item("通知转流体云", "notification_capsule_min_dp", "通知胶囊最小长度",
                "0 dp 不设下限。受最大长度和可用空间限制，固定尺寸优先。", false,
                "notification_capsule_min_dp", 120, 0, 240, 1, 1, "dp", new Visibility(NotificationCloudRules.ENABLED, true), null));
        items.add(new Item("通知转流体云", "notification_capsule_max_dp", "通知胶囊最大长度",
                "0 dp 使用系统上限。开启固定尺寸后，通知胶囊也使用设定的固定长度。", false,
                "notification_capsule_max_dp", 0, 0, 240, 1, 1, "dp", new Visibility(NotificationCloudRules.ENABLED, true), null));
        addNotificationAutoHide(items);
        items.add(flag("媒体","keep_paused_music","保持媒体流体云",
                "有效媒体会话未播放或暂停时也保持显示；会话结束或应用退出后恢复系统处理。"));
        items.add(flag("媒体","media_card_in_shade","在通知中心显示媒体卡片",
                "媒体流体云存在时，也在通知中心显示系统媒体卡片。锁屏按系统处理。"));
        items.add(flag("媒体","realtime_media_wave","媒体实时律动",
                "播放且胶囊可见时采样并计算频谱，可能增加耗电。无法安全采集时暂停律动，显示方式可在频段设置中调整。更新模块后需重载系统界面。"));
        MediaWaveOptions defaults = MediaWaveOptions.DEFAULTS;
        items.add(new Item("媒体实时律动参数",MediaWaveOptions.MIX_COMPATIBILITY_KEY,"音效兼容采样",
                "遇到音效冲突时尝试采集系统输出混音。柱高可能受其他应用声音影响，也可能影响硬件卸载并增加耗电。",false,
                null,0,0,0,1,1,"",new Visibility("realtime_media_wave",true),null));
        items.add(new Item("媒体实时律动参数",MediaWaveOptions.LEGACY_PRIVATE_KEY,"旧版独立采样",
                "使用兼容模式加入前的独立音轨路径，启用期间停用音效兼容采样。可能影响第三方音效。",false,
                null,0,0,0,1,1,"",new Visibility("realtime_media_wave",true),null));
        items.add(waveNumber("wave_interval_ms","读取间隔","间隔越短，采样与频谱计算越频繁，可能更耗电。默认 80 ms。",
                defaults.intervalMs(), MediaWaveOptions.INTERVAL_MIN_MS, MediaWaveOptions.INTERVAL_MAX_MS, MediaWaveOptions.INTERVAL_STEP_MS, "ms"));
        items.add(waveNumber(MediaWaveOptions.BLUETOOTH_DELAY_KEY,"蓝牙显示延迟",
                "使用蓝牙音频输出时，为律动额外延后显示。若画面先于声音变化，可以增加此值。默认 60 ms。",
                defaults.bluetoothDelayMs(), 0, MediaWaveOptions.DELAY_MAX_MS, MediaWaveOptions.DELAY_STEP_MS, "ms"));
        items.add(waveNumber(MediaWaveOptions.WIRED_DELAY_KEY,"有线／USB 显示延迟",
                "使用有线耳机、USB 耳机或解码器时，为律动额外延后显示。默认 0 ms。",
                defaults.wiredDelayMs(), 0, MediaWaveOptions.DELAY_MAX_MS, MediaWaveOptions.DELAY_STEP_MS, "ms"));
        items.add(waveNumber(MediaWaveOptions.SPEAKER_DELAY_KEY,"扬声器显示延迟",
                "使用手机内置扬声器时，为律动额外延后显示。默认 0 ms。",
                defaults.speakerDelayMs(), 0, MediaWaveOptions.DELAY_MAX_MS, MediaWaveOptions.DELAY_STEP_MS, "ms"));
        items.add(waveNumber("wave_sensitivity","灵敏度","调整所有频段的整体柱高。",
                defaults.sensitivityPercent(), MediaWaveOptions.SENSITIVITY_MIN_PERCENT, MediaWaveOptions.SENSITIVITY_MAX_PERCENT, MediaWaveOptions.SENSITIVITY_STEP_PERCENT, "%"));
        items.add(waveNumber(MediaWaveOptions.REACTIVITY_KEY,"节奏增强强度","突出鼓点等突然增强的声音。默认 100%，设为 0% 时关闭增强，保留基础律动。",
                defaults.reactivityPercent(), 0, MediaWaveOptions.REACTIVITY_MAX_PERCENT, MediaWaveOptions.REACTIVITY_STEP_PERCENT, "%"));
        items.add(waveNumber("wave_attack_ms","上升平滑时间","弹簧动效开启时，柱高由弹簧参数控制。关闭弹簧后，此设置恢复生效，值越小上升越快。",
                defaults.attackMs(), MediaWaveOptions.ATTACK_MIN_MS, MediaWaveOptions.ATTACK_MAX_MS, MediaWaveOptions.ATTACK_STEP_MS, "ms"));
        items.add(waveNumber("wave_release_ms","回落平滑时间","弹簧动效开启时，柱高由弹簧参数控制。关闭弹簧后，此设置恢复生效，值越大回落越慢。",
                defaults.releaseMs(), MediaWaveOptions.RELEASE_MIN_MS, MediaWaveOptions.RELEASE_MAX_MS, MediaWaveOptions.RELEASE_STEP_MS, "ms"));
        items.add(new Item("媒体实时律动参数","wave_hold_paused","暂停时保留最后柱高",
                "开启后冻结暂停那一刻的柱高。关闭时平滑回落。暂停后会释放声音采集器。",false,
                null,0,0,0,1,1,"",new Visibility("realtime_media_wave",true),null));
        items.add(new Item("媒体实时律动参数",MediaWaveOptions.REST_ON_FAILURE_KEY,"采样异常时保留律动样式",
                "采样中断或不可用时，柱子平滑回落，胶囊保持当前宽度。采样恢复后继续律动。关闭后，采样失败时使用原厂动画。",
                defaults.restOnFailure(),null,0,0,0,1,1,"",new Visibility("realtime_media_wave",true),null));
        var look = MediaWaveOptions.Appearance.DEFAULTS;
        items.add(waveNumber("wave_bar_count", "柱子数量", "默认按柱数调整低频下限并细分频段。已保存的频段优先，胶囊宽度随柱数调整。",
                look.count(), 6, MediaWaveOptions.Appearance.MAX_COUNT, 1, "根"));
        var waveVisible = new Visibility("realtime_media_wave", true);
        items.add(new Item("媒体实时律动参数", "wave_bar_width", "柱子粗细", "受胶囊可用宽度限制。", false,
                "wave_bar_width", look.widthTenths(), 10, 50, 1, 10, "dp", waveVisible, null));
        items.add(new Item("媒体实时律动参数", "wave_bar_gap", "柱子间距", "受胶囊可用宽度限制。", false,
                "wave_bar_gap", look.gapTenths(), 5, 30, 1, 10, "dp", waveVisible, null));
        items.add(new Item("媒体实时律动参数", "wave_album_tint", "从专辑封面取色",
                "用虚化后的封面呈现柱子渐变。没有封面时使用系统配色。", false, null, 0, 0, 0, 1, 1, "", waveVisible, null));
        items.add(new Item("媒体实时律动参数", "wave_spring", "弹簧动效",
                "柱高带回弹，柱宽随音量轻微变化。", false, null, 0, 0, 0, 1, 1, "", waveVisible, null));
        items.add(waveNumber("wave_spring_ms", "弹簧响应时长", "播放时值越小响应越快，默认 325 ms。暂停时单独平滑收拢。",
                look.springMs(), 150, 600, 5, "ms"));
        items.add(waveNumber("wave_spring_damping", "弹簧阻尼", "值越大，回弹越轻。",
                look.dampingPercent(), 50, 100, 1, "%"));
        items.add(flag("小胶囊外观", CapsuleSize.ENABLED, "按比例调整尺寸",
                "对所有胶囊生效，100% 使用各自的原厂尺寸。开启后自动关闭固定尺寸。"));
        items.add(capsuleDimension("长度比例", CapsuleSize.WIDTH_PERCENT, 100,
                CapsuleSize.MIN_PERCENT, CapsuleSize.MAX_PERCENT, "%", CapsuleSize.ENABLED));
        items.add(capsuleDimension("高度比例", CapsuleSize.HEIGHT_PERCENT, 100,
                CapsuleSize.MIN_PERCENT, CapsuleSize.MAX_PERCENT, "%", CapsuleSize.ENABLED));
        items.add(flag("小胶囊外观", CapsuleSize.FIXED_ENABLED, "使用固定尺寸",
                "为所有胶囊指定长度和高度，实际尺寸受状态栏可用空间限制。开启后自动关闭按比例调整。"));
        items.add(capsuleDimension("固定长度", CapsuleSize.WIDTH_DP, CapsuleSize.DEFAULT_WIDTH_DP,
                CapsuleSize.MIN_WIDTH_DP, CapsuleSize.MAX_WIDTH_DP, "dp", CapsuleSize.FIXED_ENABLED));
        items.add(capsuleDimension("固定高度", CapsuleSize.HEIGHT_DP, CapsuleSize.DEFAULT_HEIGHT_DP,
                CapsuleSize.MIN_HEIGHT_DP, CapsuleSize.MAX_HEIGHT_DP, "dp", CapsuleSize.FIXED_ENABLED));
        String marqueeSection = "小胶囊文字滚动";
        var marquee = CapsuleMarqueeOptions.DEFAULTS;
        items.add(flag(marqueeSection, CapsuleMarqueeOptions.ENABLED, "超长文字滚动",
                "滚动显示放不下的胶囊文字。支持通知转流体云和使用系统文字控件的胶囊。"));
        items.add(marqueeNumber(marqueeSection, CapsuleMarqueeOptions.SPEED, "滚动速度",
                "每秒移动的距离。", marquee.speed(), CapsuleMarqueeOptions.MIN_SPEED, CapsuleMarqueeOptions.MAX_SPEED, "dp/s"));
        items.add(marqueeNumber(marqueeSection, CapsuleMarqueeOptions.PAUSE, "首尾停留时间",
                "每次滚动在开头和末尾各停留的时间。", marquee.pause(), 0, CapsuleMarqueeOptions.MAX_PAUSE, "ms"));
        items.add(marqueeNumber(marqueeSection, CapsuleMarqueeOptions.REPEATS, "滚动次数",
                "0 为持续循环。", marquee.repeats(), 0, CapsuleMarqueeOptions.MAX_REPEATS, "次"));
        var marqueeVisible = new Visibility(CapsuleMarqueeOptions.ENABLED, true);
        items.add(new Item(marqueeSection, CapsuleMarqueeOptions.MODE, "滚动方式",
                "适用于单行文字和静态图标胶囊。复杂胶囊继续在原文字区域滚动。",
                false, CapsuleMarqueeOptions.MODE, marquee.mode().ordinal(), 0, CapsuleMarqueeOptions.Mode.LABELS.size() - 1,
                1, 1, "", marqueeVisible, null));
        items.add(flag(marqueeSection, CapsuleMarqueeOptions.FOLLOW_ICON, "文字始终紧跟图标",
                "通知转流体云时，放得下的短文字也紧跟图标显示，不滚动。"));
        items.add(flag(marqueeSection, CapsuleMarqueeOptions.AVOID_CUTOUT, "滚动时避开摄像头",
                "通知胶囊与屏幕挖孔重叠时，文字和随动图标在挖孔两侧连续显示。"));
        items.add(marqueeNumber(marqueeSection, CapsuleMarqueeOptions.CUTOUT_WIDTH, "摄像头避让宽度",
                "0 dp 跟随系统。手动设置时沿用系统挖孔中心，无法获取位置时按竖屏顶部居中处理。",
                marquee.cutoutWidthDp(), 0, CapsuleMarqueeOptions.MAX_CUTOUT_DP, "dp"));
        items.add(new Item(marqueeSection, CapsuleMarqueeOptions.REVERSE, "反向滚动",
                "开启后从文字末尾滚向开头，关闭时从开头滚向末尾。", marquee.reverse(),
                null, 0, 0, 0, 1, 1, "", marqueeVisible, null));
        items.add(new Item(marqueeSection, CapsuleMarqueeOptions.STOP_AT_END, "滚动结束后停在末尾",
                "完成设定次数后显示末尾，关闭时显示开头。持续循环时不生效。", marquee.stopAtEnd(),
                null, 0, 0, 0, 1, 1, "", marqueeVisible, null));
        items.add(flag("小胶囊外观","hide_capsule_stroke","隐藏小胶囊边框",
                "隐藏深色背景下的原生边框；关闭后按当前背景恢复系统处理。"));
        items.add(flag("小胶囊外观","hide_capsule_arrows","隐藏左右切换提示",
                "隐藏小胶囊两侧的切换指示，不影响左右滑动。关闭后恢复原生提示规则。"));
        items.add(value("小胶囊外观","capsule_corners_enabled","自定义小胶囊圆角",
                "调节胶囊两端的圆角。超过高度的一半后，圆角继续向横向延伸。关闭后恢复原厂外形。","capsule_corner_dp",16,0,24,1,1,"dp"));
        items.add(flag("小胶囊外观","capsule_continuous_corners","小胶囊连续圆角",
                "启用自定义圆角后，使直边与弯曲边缘平滑衔接。"));
        items.add(flag("小胶囊外观","capsule_keep_in_foreground","前台应用内保留流体云胶囊",
                "开启后，来源应用在前台时仍可显示自己的胶囊。关闭时保持 ColorOS 原厂行为。"));
        addCapsulePosition(items, "竖屏", "capsule_");
        addCapsulePosition(items, "横屏", "capsule_landscape_");
        String avoidance = "小胶囊图标避让";
        items.add(value(avoidance, CapsuleAvoidance.MODE, "避让方式",
                "智能避让按移动后的胶囊位置给两侧图标留空。选择不避让时，图标可能与胶囊重叠。",
                CapsuleAvoidance.MODE, 0, 0, 2, 1, 1, ""));
        items.add(flag(avoidance, CapsuleAvoidance.PROTECT, "保护时钟和电池",
                "胶囊与时钟或电池同排时，限制向该侧移动的距离。", true));
        addAvoidanceGaps(items, avoidance, "竖屏", CapsuleAvoidance.PREFIX);
        items.add(flag(avoidance, CapsuleAvoidance.FOLLOW, "横屏间距跟随竖屏", "关闭后可单独调整横屏间距。", true));
        addAvoidanceGaps(items, avoidance, "横屏", CapsuleAvoidance.LAND);
        items.add(flag("小胶囊切换",PersistentCapsuleOptions.ENABLED,"常驻小胶囊",
                "空白档位显示一颗无内容的胶囊。左右滑动可切换，点击或长按时不会展开卡片。开启后无法跳过空白状态。"));
        var persistentVisible = new Visibility(PersistentCapsuleOptions.ENABLED,true);
        items.add(new Item("小胶囊切换",PersistentCapsuleOptions.WIDTH,"常驻胶囊长度",
                "显示长度受摄像头开孔和可用空间限制。",false,PersistentCapsuleOptions.WIDTH,
                PersistentCapsuleOptions.DEFAULT_WIDTH,PersistentCapsuleOptions.MIN_WIDTH,PersistentCapsuleOptions.MAX_WIDTH,
                1,1,"dp",persistentVisible,null));
        items.add(new Item("小胶囊切换",PersistentCapsuleOptions.LANDSCAPE,"横屏显示常驻胶囊",
                "",false,null,0,0,0,1,1,"",persistentVisible,null));
        items.add(flag("小胶囊切换","skip_empty_capsule","跳过空白状态，循环切换",
                "左右滑动只在当前有效胶囊之间循环。「常驻小胶囊」关闭后可用。"));
        items.add(flag("小胶囊切换",CloudConfig.KEEP_CAPSULE_SELECTION,"保持手动选中的胶囊",
                "左右滑动切换后，取消系统几秒后的自动切回。来电及新提醒仍按系统规则处理。"));
        items.add(flag("点击交互","block_capsule_click_top","防止点击流体云触发回顶",
                "点击流体云时只执行原生流体云操作，不同时让当前应用回到顶部；状态栏其他区域保持系统处理。"));
        items.add(value("通知中心",CloudCardTint.TINT_ENABLED,"流体云卡片底色浓度",
                "只调节通知中心内流体云卡片的附加底色。0% 去除底色，100% 保留原色。",
                CloudCardTint.TINT,CloudCardTint.DEFAULT_TINT,0,100,1,1,"%"));
        items.add(flag("展开卡片","selected_card_first","当前胶囊卡片优先置顶",
                "展开时将当前小胶囊对应卡片放在最上面；左右滑动切换胶囊后同步重排，其余卡片保留相对顺序。关闭后恢复原厂排序。"));
        items.add(flag("展开卡片","camera_card_expansion","从摄像头区域展开",
                "卡片顶部贴合摄像头区域，展开与收起使用同一位置，并为内容保留避让空间。横屏挖孔位于侧边时保持系统处理。更新模块后需重启系统界面。"));
        items.add(value("展开卡片","card_dim_enabled","展开时压暗背景",
                "随卡片展开加深、收起减弱；在通知中心或控制中心中也生效。关闭恢复原厂。",
                "card_dim_percent",30,0,100,1,1,"%"));
        items.add(value("展开卡片","card_corners_enabled","自定义展开卡片圆角",
                "调节展开卡片的半径。较大的半径可能增加较矮卡片的高度，重新展开卡片后生效。",
                "card_corner_dp",28,0,CloudCorners.CARD_RADIUS_MAX_DP,1,1,"dp"));
        items.add(flag("展开卡片","card_continuous_corners","展开卡片连续圆角",
                "启用自定义圆角后，使直边与弯曲边缘平滑衔接。重新展开卡片后生效。"));
        addCardSpacing(items, CardSpacing.SIDE, "卡片左右外边距", "调整卡片两侧到屏幕边缘的距离。");
        addCardSpacing(items, CardSpacing.GAP, "卡片间距", "从第二张卡片起调整与上一张的距离。");
        addCardSpacing(items, CardSpacing.HORIZONTAL, "内容水平内边距", "调整卡片正文左右的留白，可缩小的幅度取决于模板。");
        addCardSpacing(items, CardSpacing.VERTICAL, "内容垂直内边距", "调整正文上下的留白，首张卡片仍会避让摄像头。");
        items.add(flag("场景控制","unbind_status_bar","流体云与状态栏解绑",
                "开启后重启系统界面。可在下方为竖屏或横屏选择「保持显示」或「动画补全」。未配置的场景仍跟随系统。动态胶囊可能增加耗电。"));
        items.add(flag("场景控制","capsule_lock_exit","锁屏时收缩胶囊",
                "锁屏时让可见的流体云胶囊收缩并渐隐。可独立开启，目标场景开启「保持显示」时跳过收缩。"));
        items.add(flag("场景控制","capsule_on_top","流体云胶囊置顶",
                "提高胶囊窗口层级，胶囊可显示在展开卡片上方。修改后重启系统界面。"));
        items.add(flag("场景控制","capsule_keep_during_launch","应用转场时保持胶囊显示",
                "跳过同方向应用转场中的胶囊淡出，例如从控制中心打开设置。首次使用需重启手机。之后修改在下次转场生效，显隐仍遵循场景设置。",true));
        items.add(flag("锁屏与息屏", LockCapsuleOptions.LOCK, "锁屏时保持显示",
                "保留系统允许展示的顶部胶囊，自动避让运营商和图标。左右滑动切换可见任务，点击和长按不展开。通知转换需另开「锁屏时保留通知转流体云」。"));
        items.add(flag("锁屏与息屏", LockCapsuleOptions.AOD, "息屏时保持显示",
                "在支持的全景息屏上保留胶囊，停止滚动，实时律动平稳回落。不响应触摸，不唤醒设备。"));
        var ambient = new Visibility(LockCapsuleOptions.AOD, true);
        items.add(new Item("锁屏与息屏", LockCapsuleOptions.MODE, "息屏刷新策略",
                "智能刷新会立即显示切歌等重要变化。定时刷新合并变化，暂停刷新仍会移除失效内容。", false,
                LockCapsuleOptions.MODE, 1, 0, LockCapsuleOptions.MODES.size()-1, 1, 1, "", ambient, null));
        items.add(new Item("锁屏与息屏", LockCapsuleOptions.INTERVAL, "息屏刷新间隔",
                "只在内容变化时刷新，系统休眠期间可能延后。", false,
                LockCapsuleOptions.INTERVAL, 1, 0, LockCapsuleOptions.INTERVALS.size()-1, 1, 1, "", ambient, null));
        items.add(new Item("锁屏与息屏", LockCapsuleOptions.OPACITY, "息屏胶囊不透明度",
                "在系统息屏亮度下调整胶囊的不透明度。", false,
                LockCapsuleOptions.OPACITY, 70, 10, 100, 5, 1, "%", ambient, null));
        addOrientationScenes(items, "竖屏", "");
        items.add(flag("横屏配置", "landscape_follow_portrait", "横屏与竖屏一致",
                "开启后横屏沿用竖屏的全部场景设置；关闭后单独配置横屏，已保存的横屏选项会保留。"));
        addOrientationScenes(items, "横屏", "landscape_");
        return List.copyOf(items);
    }
    static final String CARD_SPACING_HINT = " 正值增加，负值减少，0 dp 恢复原厂。";

    private static void addCardSpacing(List<Item> items, String key, String title, String description) {
        items.add(value("展开卡片", key, title, description + CARD_SPACING_HINT,
                key, 0, CardSpacing.MIN, CardSpacing.MAX, 1, 1, "dp"));
    }
    private static Item waveNumber(String key,String title,String description,int fallback,int min,int max,int step,String unit){
        return new Item("媒体实时律动参数",key,title,description,false,key,fallback,min,max,step,1,unit,
                new Visibility("realtime_media_wave",true),null);
    }
    private static Item marqueeNumber(String section, String key, String title, String description, int fallback,
                                      int min, int max, String unit) {
        return new Item(section, key, title, description, false, key, fallback, min, max, 1, 1, unit,
                new Visibility(CapsuleMarqueeOptions.ENABLED, true), null);
    }
    private static void addAvoidanceGaps(List<Item> items, String section, String orientation, String prefix) {
        items.add(flag(section, prefix + "sync", orientation + "左右间距同步", "开启后，右侧沿用左侧间距。", true));
        items.add(value(section, prefix + "left", orientation + "左侧间距", "胶囊与左侧图标之间的最小距离。",
                prefix + "left", 16, 0, 80, 1, 4, "dp"));
        items.add(value(section, prefix + "right", orientation + "右侧间距", "胶囊与右侧图标之间的最小距离。",
                prefix + "right", 16, 0, 80, 1, 4, "dp"));
        items.add(value(section, prefix + "vertical", orientation + "垂直间距", "胶囊与图标行上下分开达到此距离时，恢复图标。",
                prefix + "vertical", 0, 0, 40, 1, 4, "dp"));
    }
    private static void addCapsulePosition(List<Item> items, String orientation, String prefix) {
        String horizontal = prefix + "offset_x_dp", vertical = prefix + "offset_y_dp";
        items.add(value("小胶囊位置", horizontal, orientation + "横向位置",
                "负值向左，正值向右，0 dp 为原厂位置。偏移受状态栏可用空间限制。",
                horizontal, 0, -CapsulePosition.HORIZONTAL_LIMIT_DP, CapsulePosition.HORIZONTAL_LIMIT_DP, 1, 1, "dp"));
        items.add(value("小胶囊位置", vertical, orientation + "纵向位置",
                "capsule_".equals(prefix)
                        ? "负值向上，正值向下，0 dp 为原厂位置。竖屏解锁后可下移至状态栏下方。"
                        : "负值向上，正值向下，0 dp 为原厂位置。可移动距离随胶囊高度变化。",
                vertical, 0, -CapsulePosition.VERTICAL_LIMIT_DP, CapsulePosition.VERTICAL_LIMIT_DP, 1, 1, "dp"));
    }
    private static void addOrientationScenes(List<Item> items, String orientation, String prefix) {
        addScene(items,orientation+" · 进入/退出全屏",prefix+"fullscreen",prefix+"fullscreen_animation",
                "应用隐藏状态栏时按所选模式处理流体云。",false);
        addScene(items,orientation+" · 进入/退出最近任务",prefix+"recents",prefix+"recents_shrink",
                "使用已适配的最近任务状态栏请求。",false);
        items.add(flag(orientation+" · 下拉状态栏",prefix+"shade_keep","保持显示",
                "下拉通知栏或控制中心时保持普通流体云；锁屏、隐私状态和迷你胶囊仍由系统处理。"));
        items.add(new Item(orientation+" · 下拉状态栏",prefix+"shade_collapse_on_open","展开流体云前收起面板",
                "开启时先收起通知中心或控制中心，再展开流体云；关闭时直接在面板上展开。",false,
                null,0,0,0,1,1,"",new Visibility(prefix+"shade_keep",true),null));
        addScene(items,orientation+" · 其他隐藏场景",prefix+"other_keep",prefix+"other_animation",
                "实验性：仅处理通过安全检查且能够配对恢复的未知隐藏请求。",true);
    }
    private static boolean independentControl(String key) {
        return switch (key) {
            case ControlCenterConfig.DISABLE_BACKGROUND_ZOOM, ControlCenterConfig.IOS_SHADE_BACKGROUND,
                    ControlCenterConfig.KEEP_THEME_IN_DARK_MODE -> true;
            default -> false;
        };
    }
    public static boolean controlEnabled(String group,String key,Map<String,?> values) {
        if (ControlCenterConfig.GROUP.equals(group)) {
            if ("enabled".equals(key) || independentControl(key)) return true;
            return Boolean.TRUE.equals(values.get("enabled")) &&
                    (!ControlCenterConfig.TILE_GLASS.equals(key) || Boolean.TRUE.equals(values.get(ControlCenterConfig.FREE_EDIT)));
        }
        if (PreferenceKeys.GROUP.equals(group) && PreferenceKeys.HIDE_INSIDE_TEXT.equals(key))
            return Boolean.TRUE.equals(values.get(PreferenceKeys.ENABLED));
        if ("icons".equals(group)) return Boolean.TRUE.equals(values.get("enabled"))
                && (!dev.howard.colorosenhance.icons.StatusIconConfig.KEYGUARD_ORDER.equals(key)
                || Boolean.TRUE.equals(values.get("order_enabled")));
        if (NavigationFollowModule.GROUP.equals(group)) {
            if (NavigationFollowModule.TRANSITION_OPTIMIZATIONS.equals(key) || NavigationFollowModule.OVERVIEW_IOS.equals(key))
                return Boolean.TRUE.equals(values.get("enabled"));
            if (NavigationTransitionMotion.isTimingParameter(key)) return NavigationTransitionMotion.timingEditable(key, values);
        }
        if (!"cloud".equals(group)) return true;
        if (!Boolean.TRUE.equals(values.get("enabled"))) return false;
        if (CloudCardTint.TINT_ENABLED.equals(key)) return true;
        if (CloudCardTint.TINT.equals(key)) return Boolean.TRUE.equals(values.get(CloudCardTint.TINT_ENABLED));
        if (key.startsWith(CapsuleAvoidance.PREFIX)) return CapsuleAvoidance.visible(key, values);
        if (PersistentCapsuleOptions.ENABLED.equals(key)) return true;
        boolean persistentCapsule = Boolean.TRUE.equals(values.get(PersistentCapsuleOptions.ENABLED));
        if (PersistentCapsuleOptions.WIDTH.equals(key) || PersistentCapsuleOptions.LANDSCAPE.equals(key)) return persistentCapsule;
        if ("skip_empty_capsule".equals(key)) return !persistentCapsule;
        if (NotificationCloudRules.ENABLED.equals(key)) return true;
        if (key.startsWith(NotificationAutoHideOptions.PREFIX)) return NotificationAutoHideOptions.visible(key, values);
        if ("notification_capsule_min_dp".equals(key) || "notification_capsule_max_dp".equals(key))
            return Boolean.TRUE.equals(values.get(NotificationCloudRules.ENABLED)) && !CapsuleSize.fixedEnabled(values);
        if ("notification_popup_seconds".equals(key) || NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND.equals(key))
            return Boolean.TRUE.equals(values.get(NotificationCloudRules.ENABLED));
        if (key.startsWith("wave_")) {
            if (!Boolean.TRUE.equals(values.get("realtime_media_wave"))) return false;
            boolean spring = Boolean.TRUE.equals(values.get("wave_spring"));
            return switch (key) {
                case MediaWaveOptions.MIX_COMPATIBILITY_KEY -> !Boolean.TRUE.equals(values.get(MediaWaveOptions.LEGACY_PRIVATE_KEY));
                case "wave_spring_ms", "wave_spring_damping" -> spring;
                case "wave_attack_ms", "wave_release_ms" -> !spring;
                default -> true;
            };
        }
        if (CapsuleMarqueeOptions.ENABLED.equals(key)) return true;
        if (CapsuleMarqueeOptions.notificationOption(key)) return CapsuleMarqueeOptions.showNotificationOption(key, values);
        if (key.startsWith("capsule_marquee_")) return Boolean.TRUE.equals(values.get(CapsuleMarqueeOptions.ENABLED));
        if (CapsuleSize.WIDTH_PERCENT.equals(key) || CapsuleSize.HEIGHT_PERCENT.equals(key))
            return CapsuleSize.proportionsEnabled(values);
        if (CapsuleSize.WIDTH_DP.equals(key) || CapsuleSize.HEIGHT_DP.equals(key))
            return CapsuleSize.fixedEnabled(values);
        if ("capsule_continuous_corners".equals(key)) return Boolean.TRUE.equals(values.get("capsule_corners_enabled"));
        if ("card_continuous_corners".equals(key)) return Boolean.TRUE.equals(values.get("card_corners_enabled"));
        if (key.startsWith("landscape_") && !key.equals("landscape_follow_portrait")
                && Boolean.TRUE.equals(values.get("landscape_follow_portrait"))) return false;
        if ("shade_collapse_on_open".equals(key) && !Boolean.TRUE.equals(values.get("shade_keep"))) return false;
        if ("landscape_shade_collapse_on_open".equals(key) && !Boolean.TRUE.equals(values.get("landscape_shade_keep"))) return false;
        return "keep_paused_music".equals(key) || "media_card_in_shade".equals(key) || "realtime_media_wave".equals(key) || "block_capsule_click_top".equals(key)
                || "camera_card_expansion".equals(key) || "unbind_status_bar".equals(key) || "capsule_lock_exit".equals(key)
                || List.of("hide_capsule_stroke","hide_capsule_arrows","capsule_keep_in_foreground","card_dim_enabled",
                        "capsule_corners_enabled","card_corners_enabled",CapsuleSize.ENABLED,CapsuleSize.FIXED_ENABLED,
                        "capsule_offset_x_dp","capsule_offset_y_dp",
                        "capsule_landscape_offset_x_dp","capsule_landscape_offset_y_dp",
                        "selected_card_first", CloudConfig.KEEP_CAPSULE_SELECTION,
                        CardSpacing.SIDE, CardSpacing.GAP, CardSpacing.HORIZONTAL, CardSpacing.VERTICAL).contains(key)
                || Boolean.TRUE.equals(values.get("unbind_status_bar"));
    }
    public static boolean sectionVisible(Group group, String section, Map<String, ?> values) {
        return group.items().stream().anyMatch(item -> item.section().equals(section) && item.visible(values));
    }
    private static void addScene(List<Item> items, String section, String keepKey, String animationKey,
                                 String description, boolean experimental) {
        SceneSummary summary = new SceneSummary(keepKey,animationKey);
        items.add(new Item(section,keepKey,"保持显示",description,false,
                null,0,0,0,1,1,"",null,summary));
        items.add(new Item(section,animationKey,"动画补全",
                description,false,null,0,0,0,1,1,"",
                new Visibility(keepKey,false),summary));
    }
    public static final List<Group> GROUPS = List.of(
        new Group("battery", "状态栏电池", "打开图标样式中的电池、内显文字和位置设置", List.of(
            flag("内显文字",PreferenceKeys.HIDE_INSIDE_TEXT,
                "隐藏内显文字","隐藏所有电池样式的内显数字，保留电量和充电标记。"),
            value("内显文字","weight_enabled","修改字重","关闭后恢复系统字体字重。","weight",570,100,1000,10,1,""),
            value("内显文字","text_size_enabled","修改字号","仅修改电池内部百分比。","text_size_tenths_dp",100,60,140,1,10,"dp"),
            value("文字位置","horizontal_offset_enabled","水平偏移","基于系统原位置叠加，正值向右。","horizontal_offset_tenths_dp",0,-30,30,1,10,"dp"),
            value("文字位置","vertical_offset_enabled","垂直偏移","基于系统原位置叠加，正值向下。","vertical_offset_tenths_dp",0,-30,30,1,10,"dp")
        )),
        new Group("icons", "状态栏图标", "时钟、图标布局与显示规则",
                dev.howard.colorosenhance.icons.StatusIconCatalog.appearanceItems()),
        new Group(NavigationFollowModule.GROUP, "导航小横条",
                "应用转场、显示场景、外观与布局",
                List.of(
                    flag(NAVIGATION_TRANSITION_SECTION, NavigationFollowModule.TRANSITION_OPTIMIZATIONS, "优化应用转场",
                            "小横条随卡片缩放。更新模块后需重载系统桌面和系统界面。"),
                    navigationTimingPercent(NavigationTransitionMotion.OPEN_START, "打开时开始淡入",
                            "卡片达到全屏宽度的此比例时开始显示。", NavigationTransitionMotion.DEFAULT.openStart()),
                    navigationTimingPercent(NavigationTransitionMotion.OPEN_END, "打开时完成淡入",
                            "卡片达到此宽度时，小横条恢复交互态不透明度。", NavigationTransitionMotion.DEFAULT.openEnd()),
                    navigationCurve(NavigationTransitionMotion.OPEN_CURVE, "打开淡入曲线",
                            NavigationTransitionMotion.DEFAULT.openFade()),
                    navigationTimingPercent(NavigationTransitionMotion.OPEN_STRENGTH, "打开曲线强度",
                            "0% 为线性，100% 使用所选曲线。", NavigationTransitionMotion.DEFAULT.openFade().strength()),
                    navigationTimingPercent(NavigationTransitionMotion.CLOSE_START, "退出时开始淡出",
                            "卡片缩到全屏宽度的此比例时开始淡出。", NavigationTransitionMotion.DEFAULT.closeStart()),
                    navigationTimingPercent(NavigationTransitionMotion.CLOSE_END, "退出时完成淡出",
                            "卡片缩到此宽度时，小横条完全淡出。", NavigationTransitionMotion.DEFAULT.closeEnd()),
                    navigationCurve(NavigationTransitionMotion.CLOSE_CURVE, "退出淡出曲线",
                            NavigationTransitionMotion.DEFAULT.closeFade()),
                    navigationTimingPercent(NavigationTransitionMotion.CLOSE_STRENGTH, "退出曲线强度",
                            "0% 为线性，100% 使用所选曲线。", NavigationTransitionMotion.DEFAULT.closeFade().strength()),
                    new Item(NAVIGATION_BACK_SECTION, NavigationFollowModule.BACK_MATERIAL, "侧滑返回材质",
                            SIDE_BACK_HINT + "完全隐藏仅关闭指示器，侧滑返回仍可使用。",
                            false, NavigationFollowModule.BACK_MATERIAL, 0, 0, 3, 1, 1, "", null, null),
                    flag(NAVIGATION_BACK_SECTION, BackGestureAppearance.LIVE_BACKGROUND, "实时更新背景",
                            "侧滑时持续更新模糊和系统材质的背景。默认关闭。"),
                    value(NAVIGATION_BACK_SECTION, BackGestureAppearance.BLUR_RADIUS, "模糊半径",
                            "值越大，指示器下方的画面越模糊。", BackGestureAppearance.BLUR_RADIUS,
                            BackGestureAppearance.DEFAULT_BLUR_RADIUS, BackGestureAppearance.MIN_BLUR_RADIUS,
                            BackGestureAppearance.MAX_BLUR_RADIUS, 1, 1, "dp"),
                    value(NAVIGATION_BACK_SECTION, BackGestureAppearance.BLUR_TINT, "底色强度",
                            "0% 只显示背景模糊，100% 使用原厂底色浓度。", BackGestureAppearance.BLUR_TINT,
                            BackGestureAppearance.DEFAULT_TINT, 0, 100, 1, 1, "%"),
                    value(NAVIGATION_BACK_SECTION, BackGestureAppearance.MATERIAL_RADIUS, "材质模糊强度",
                            "0% 接近无模糊，100% 使用 ColorOS 系统材质的原厂模糊半径。", BackGestureAppearance.MATERIAL_RADIUS,
                            100, BackGestureAppearance.MIN_MATERIAL_RADIUS, 100, 1, 1, "%"),
                    value(NAVIGATION_BACK_SECTION, BackGestureAppearance.MATERIAL_OPACITY, "材质不透明度",
                            "调节材质层的浓淡，保留返回箭头和描边。", BackGestureAppearance.MATERIAL_OPACITY,
                            100, 0, 100, 1, 1, "%"),
                    value(NAVIGATION_BACK_SECTION, BackGestureHeight.KEY, "侧滑触发高度",
                            "从屏幕底部向上计算，左右两侧共用。100% 保持系统默认。", BackGestureHeight.KEY,
                            BackGestureHeight.DEFAULT, BackGestureHeight.MIN, BackGestureHeight.DEFAULT, 1, 1, "%"),
                    flag(NAVIGATION_VISIBILITY_SECTION, NavigationFollowModule.HIDE_HOME_HANDLE, "桌面隐藏小横条",
                            "隐藏桌面的小横条，底部手势仍可使用。"),
                    flag(NAVIGATION_VISIBILITY_SECTION, NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE, "隐藏下拉面板小横条",
                            "在通知中心和控制中心隐藏小横条。底部上滑手势仍可使用。"),
                    flag(NAVIGATION_VISIBILITY_SECTION, NavigationFollowModule.OVERVIEW_IOS, "最近任务隐藏小横条",
                            "隐藏最近任务底部的小横条。需先在「应用转场」开启「上滑时跟随应用」。"),
                    flag(NAVIGATION_VISIBILITY_SECTION, NavigationFollowModule.SHOW_LOCKSCREEN_HANDLE, "锁屏界面显示小横条",
                            "关闭时沿用系统的锁屏显示规则。"),
                    flag(NavigationAppearance.SECTION,NavigationAppearance.ENABLED,"自定义小横条外观",
                            "调节小横条的尺寸、位置和颜色。"),
                    navigationNumber(NavigationAppearance.LENGTH,"长度","100% 使用系统长度。",
                            NavigationAppearance.DEFAULT_PERCENT,NavigationAppearance.MIN_PERCENT,NavigationAppearance.LENGTH_MAX,
                            NavigationAppearance.PERCENT_STEP,1,"%"),
                    navigationNumber(NavigationAppearance.THICKNESS,"粗细","100% 使用系统粗细。",
                            NavigationAppearance.DEFAULT_PERCENT,NavigationAppearance.MIN_PERCENT,NavigationAppearance.THICKNESS_MAX,
                            NavigationAppearance.PERCENT_STEP,1,"%"),
                    navigationNumber(NavigationAppearance.BOTTOM,"纵向偏移","0 dp 使用系统位置，正值向上。",
                            0,NavigationAppearance.MIN_BOTTOM,NavigationAppearance.MAX_BOTTOM,NavigationAppearance.BOTTOM_STEP,10,"dp"),
                    flag(NAVIGATION_OPACITY_SECTION,NavigationAppearance.OPACITY_ENABLED,"自定义小横条不透明度",
                            "调节交互后和静止时的显示强度。将静止时设为 0% 可在闲置时隐藏。"),
                    navigationOpacity(NavigationAppearance.IDLE_OPACITY,"静止时不透明度",
                            "达到静止等待时间后使用。",NavigationAppearance.DEFAULT_IDLE_OPACITY),
                    navigationOpacity(NavigationAppearance.ACTIVE_OPACITY,"交互后不透明度",
                            "在操作小横条和应用转场时使用。",NavigationAppearance.DEFAULT_ACTIVE_OPACITY),
                    new Item(NAVIGATION_OPACITY_SECTION, NavigationAppearance.IDLE_DELAY, "静止等待时间",
                            "结束交互后，经过这段时间再进入静止状态。", false, NavigationAppearance.IDLE_DELAY,
                            NavigationAppearance.DEFAULT_IDLE_DELAY, NavigationAppearance.MIN_IDLE_DELAY,
                            NavigationAppearance.MAX_IDLE_DELAY, NavigationAppearance.IDLE_DELAY_STEP, 10, "秒",
                            new Visibility(NavigationAppearance.OPACITY_ENABLED, true), null),
                    new Item(NAVIGATION_OPACITY_SECTION, NavigationAppearance.OPACITY_ANIMATION, "不透明度渐变",
                            "在交互和静止状态之间平滑过渡。", true, null, 0, 0, 0, 1, 1, "",
                            new Visibility(NavigationAppearance.OPACITY_ENABLED, true), null),
                    new Item("长按小横条", NavigationLongPress.ACTION, "长按操作",
                            "小布识屏、即圈即搜、Android 默认数字助理或 Google 即圈即搜（独立）。", false, NavigationLongPress.ACTION,
                            NavigationLongPress.STOCK, 0, NavigationLongPress.LABELS.size() - 1, 1, 1, "", null, null),
                    flag("长按小横条", NavigationLongPress.GOOGLE_SCREEN, "允许长按时向 Google 提供屏幕内容",
                            "仅在独立模式下长按时，由 Android 将当前画面和可见应用信息交给 Google。保留默认助理及其权限。首次使用需勾选系统框架和系统界面作用域，完整重启手机。"),
                    flag("长按小横条", NativeNavigationOcrHold.ENABLED, "自定义长按时间",
                            "长按操作和时长均需在系统设置中开启长按小横条唤醒小布识屏。"),
                    new Item("长按小横条", NativeNavigationOcrHold.DURATION, "长按触发时间",
                            "从按下小横条到触发所选操作的时间。", false, NativeNavigationOcrHold.DURATION,
                            NativeNavigationOcrHold.DEFAULT_MS, NativeNavigationOcrHold.MIN_MS,
                            NativeNavigationOcrHold.MAX_MS, NativeNavigationOcrHold.STEP_MS, 1, "毫秒",
                            new Visibility(NativeNavigationOcrHold.ENABLED, true), null),
                    flag(NAVIGATION_LAYOUT_SECTION, NavigationFollowModule.TRANSPARENT_BACKGROUND, "透明导航栏背景",
                            "手势导航时隐藏系统绘制的底色，露出下方的应用内容。"),
                    flag(NAVIGATION_LAYOUT_SECTION, NavigationBottomInset.LANDSCAPE_SAMPLING, "横屏小横条局部取色",
                            "横屏应用内按小横条后方的画面判断深浅，可独立于透明背景和底部留白开启。"),
                    flag(NAVIGATION_LAYOUT_SECTION, NavigationBottomInset.ENABLED, "自定义导航栏底部留白",
                            "调整手势导航时系统为应用预留的底部空间。可以设置全局默认，也可以按应用或页面单独调整。"),
                    new Item(NAVIGATION_LAYOUT_SECTION, NavigationBottomInset.GLOBAL_MODE, "全局默认底部留白",
                            "没有单独规则的页面使用这里的设置，可选择保持原厂。", false, NavigationBottomInset.GLOBAL_MODE,
                            NavigationBottomInset.CUSTOM, NavigationBottomInset.CUSTOM, NavigationBottomInset.STOCK, 1, 1, "",
                            new Visibility(NavigationBottomInset.ENABLED, true), null),
                    new Item(NAVIGATION_LAYOUT_SECTION, NavigationBottomInset.SIZE, "自定义留白高度",
                            "0 dp 取消系统预留，应用底栏可能与小横条重叠。留白最多为原厂高度。",
                            false, NavigationBottomInset.SIZE, 0, 0, NavigationBottomInset.MAX_DP, 1, 1, "dp",
                            new Visibility(NavigationBottomInset.ENABLED, true), null)
                )),
        new Group(DockOption.GROUP, "桌面 Dock 栏", "iOS 27 液态玻璃为实验版，效果尚未完善。可调整图标布局与锁屏解锁动画。需勾选系统桌面作用域。", DockOption.items()),
        new Group(SearchGlass.GROUP, "桌面液态玻璃（实验版）",
                "效果尚未完善，适用于 ColorOS 17 系统桌面 17.6.3 和 17.6.4 竖屏。为搜索与页面指示器共用的胶囊添加壁纸折射。文件夹、描边和应用建议可独立开启。需勾选系统桌面作用域并重载桌面。", List.of(
            value("搜索胶囊", SearchGlass.STYLE, "玻璃预设",
                    "可沿用 Dock 曲面透镜的折射和高光参数。无需启用 Dock，使用其他渲染模式时采用标准参数。",
                    SearchGlass.STYLE, SearchGlass.DEFAULT.preset(), 0, SearchGlass.STYLES.size()-1, 1, 1, ""),
            value("搜索胶囊", SearchGlass.REFRACTION, "边缘折射强度", "相对于所选预设调整壁纸弯曲程度。",
                    SearchGlass.REFRACTION, SearchGlass.DEFAULT.refraction(), 0, 150, 1, 1, "%"),
            value("搜索胶囊", SearchGlass.SOFTNESS, "背景柔化", "柔化文字和分页圆点下方的壁纸纹理。",
                    SearchGlass.SOFTNESS, SearchGlass.DEFAULT.softness(), 0, 100, 1, 1, "%"),
            value("搜索胶囊", SearchGlass.TINT, "底色浓度", "壁纸较亮或纹理复杂时，可加深底色以便阅读。",
                    SearchGlass.TINT, SearchGlass.DEFAULT.tint(), 0, 100, 1, 1, "%"),
            flag("文件夹", "folder_glass", "小文件夹与大文件夹", "只替换桌面上 1×1、2×1、1×2、2×2 文件夹的背景，保留原有缩略图和角标。"),
            flag("文件夹", "open_folder_glass", "展开后的文件夹", "为打开的普通文件夹内容区域添加折射，保留标题、图标和翻页操作。"),
            flag("玻璃描边", "icon_glass_rim", "桌面图标", "沿桌面应用图标轮廓显示高光，不改变图标、名称或 Dock。"),
            flag("玻璃描边", "folder_icon_glass_rim", "大文件夹内图标", "为收起的大文件夹内的独立应用图标描边，保留通知角标和右下角的小图组合。"),
            flag("玻璃描边", "widget_glass_rim", "小组件与卡片", "分别沿独立卡片和组合卡中的子卡绘制。无法确认轮廓时保留原样。"),
            flag("小布建议", "suggest_glass", "应用建议背景", "适用于组合卡中的 2×2 应用建议，保留应用图标和点击操作。4×2 暂用原厂背景。若关闭后仍有缓存，可重载桌面。")
        )),
        new Group(ControlCenterConfig.GROUP, "控制中心", "磁贴布局、媒体控件与面板外观", List.of(
            flag("磁贴布局", ControlCenterConfig.FREE_EDIT, "自由编辑磁贴",
                    "竖屏四列，横屏可用双栏。长按拖动，拉右下角缩放，点「＋」添加磁贴。两种排列随控制中心设置备份。关闭后显示系统排列。"),
            new Item("磁贴布局",ControlCenterConfig.LANDSCAPE_MODE,"横屏布局",
                    "跟随竖屏时，两边的编辑会同步。首次选择独立布局会复制竖屏排列，切换模式保留已保存的排列。系统磁贴列表仍然共用。",
                    false,ControlCenterConfig.LANDSCAPE_MODE,ControlCenterConfig.FOLLOW,
                    ControlCenterConfig.NATIVE,ControlCenterConfig.INDEPENDENT,1,1,"",
                    new Visibility(ControlCenterConfig.FREE_EDIT,true),null),
            flag("磁贴图标", dev.howard.colorosenhance.controlcenter.TileStyles.ENABLED, "自定义磁贴图标",
                    "使用 iOS 27 图标和切换动画，或为各尺寸的系统及第三方磁贴导入图片。背景沿用当前设置。"),
            flag("滚动与翻页","vertical_portrait","竖屏磁贴纵向展开","将下方磁贴连成可上下滚动的列表，编辑时也保持展开。浏览时滚到底后再次上滑，或从屏幕底部上滑可收起。"),
            flag("滚动与翻页","vertical_landscape","横屏磁贴纵向展开","保留原生分栏，将右侧磁贴向下展开并纵向滚动。底部上滑可收起，编辑模式保持原厂处理。"),
            new Item("滚动与翻页","fade_landscape","横屏分页边缘渐隐","在原厂左右翻页时，让分页外侧的越界磁贴渐变淡出；静止时不遮挡正常磁贴，外侧范围按相邻控件间距限制。",false,
                    null,0,0,0,1,1,"",new Visibility("vertical_landscape",false),null),
            flag("滚动与翻页","edge_haptics","滚动到边界时震动","仅磁贴纵向展开时生效。拖动或惯性滑动到顶部、底部时使用系统列表触感；回弹不重复震动，跟随系统触感设置。"),
            flag("媒体控件", ControlCenterConfig.MEDIA_RESIZE, "媒体控件支持 4×2",
                    "拖动媒体卡右下角手柄切换 2×2 和 4×2。自由编辑时其他磁贴自动让位。使用系统布局时，需将媒体卡放在左侧并留出右侧两列。想恢复小卡请先缩回再关闭。"),
            new Item("媒体控件", ControlCenterConfig.MEDIA_STYLE, "4×2 媒体样式",
                    "可选封面渐变、左侧大封面或全幅封面。未播放时保留所选布局，换歌时封面背景会淡入淡出。",
                    false, ControlCenterConfig.MEDIA_STYLE, ControlCenterConfig.GRADIENT,
                    ControlCenterConfig.GRADIENT, ControlCenterConfig.FULL_ART, 1, 1, "",
                    new Visibility(ControlCenterConfig.MEDIA_RESIZE, true), null),
            new Item("媒体控件", ControlCenterConfig.MEDIA_SYSTEM_BACKGROUND, "使用系统背景材质",
                    "开启后，4×2 媒体卡始终使用系统材质。关闭后，有封面时使用专辑背景，暂停时保留。无曲目或无封面时自动使用系统材质。",
                    false, null, 0, 0, 0, 1, 1, "",
                    new Visibility(ControlCenterConfig.MEDIA_RESIZE, true), null),
            new Item("媒体控件", ControlCenterConfig.MEDIA_WAVE, "波浪进度条",
                    "播放时，4×2 媒体卡及其详情页的已播放部分显示流动波浪。暂停或拖动时收平。不支持的系统保留原厂进度条。",
                    false, null, 0, 0, 0, 1, 1, "",
                    new Visibility(ControlCenterConfig.MEDIA_RESIZE, true), null),
            flag("下拉面板", ControlCenterConfig.IOS_SHADE_BACKGROUND, "iOS 27 风格下拉背景",
                    "桌面和应用内横竖屏下拉时，通知中心和控制中心共用全屏模糊背景。锁屏时仅用于系统允许下拉的控制中心。无需开启控制中心增强。"),
            flag("下拉面板", ControlCenterConfig.DISABLE_BACKGROUND_ZOOM, "禁止下拉面板背景缩放",
                    "打开或切换通知中心、控制中心时，背景保持原大小，仍会模糊。"),
            flag("液态玻璃", ControlCenterConfig.TILE_GLASS, "控制中心液态玻璃（实验版）",
                    "适用于部分 ColorOS 17 设备。解锁后为磁贴、媒体卡、滑条和详情页添加边缘折射与高光。支持竖屏和横屏双栏自由布局。可能增加耗电或出现掉帧。"),
            flag("主题兼容", ControlCenterConfig.KEEP_THEME_IN_DARK_MODE, "深色模式下保留第三方主题",
                    "让控制中心、通知栏和状态栏继续使用主题素材，包括电池和设备卡片。无需开启控制中心增强。更改后需重启系统界面。")
        )),
        new Group("aod", "全景息屏", "防误触、亮度、背景与隐藏元素", List.of(
            flag("触摸","block_tap","单击防误触，双击唤醒","仅全景息屏生效，保留系统指纹解锁。"),
            value("亮度与背景","scale_enabled","自动亮度比例","保留系统亮度上限；下次亮度更新或重新息屏生效。","scale",100,75,500,1,1,"%"),
            value("亮度与背景","floor_enabled","低亮度下限","与亮度比例独立；0 表示不额外抬高下限。","floor",0,0,20,1,1,"nit"),
            value("亮度与背景","dim_enabled","额外背景压暗","仅压暗背景，保留时钟前景。ColorOS 17 需勾选“多彩引擎”作用域并完整重启；未匹配独立背景节点时保持系统处理。","dim",0,0,100,1,1,"%"),
            flag("隐藏元素","hide_battery","隐藏电池","只影响全景息屏中的锁屏电池。"),
            flag("隐藏元素","hide_carrier","隐藏运营商名称","保留原生布局和触摸区域。"),
            flag("隐藏元素","hide_widgets","隐藏时钟旁小组件","整体隐藏右侧四个小组件，大时钟保持原样。"),
            flag("隐藏元素","hide_date","隐藏日期","隐藏大时钟下方的公历日期。"),
            flag("隐藏元素","hide_week","隐藏星期","仅隐藏星期文字。"),
            flag("隐藏元素","hide_lunar","隐藏农历／附加信息","此行改为天气或步数后仍由本项控制。"),
            flag("过渡效果","animate","隐藏元素淡入淡出","约 280 毫秒；应用内直接息屏立即隐藏，指纹解锁保持隐藏。",true)
        )),
        new Group("cloud", "流体云", "按场景选择保持显示、动画补全或跟随系统", cloudItems()),
        new Group("sim", "SIM PIN 自动解锁", "双卡独立配置，开机时自动输入 PIN", List.of(
            flag("开机显示","suppress_pin_flash","暂缓 PIN 页面闪现","仅在已发起自动验证后最多等待 5 秒，失败或超时恢复手动输入。",true)
        )),
        new Group("installer", "应用安装", "使用选定应用打开 APK 安装请求", List.of(
            flag("跳转行为","skip_confirmation","跳过打开确认","仅跳过 APK 转交所选安装器时的“想要打开”提示，仍需在安装器中确认安装。"),
            flag("ADB 安装", InstallerPreferences.SKIP_ADB_CONFIRMATION, "跳过 ADB 安装确认",
                    "已授权的电脑可通过 ADB 直接安装应用。以 Shell 身份发起同类安装的本机工具也可能免确认。无需启用安装器替换。首次使用需勾选系统框架并完整重启手机。此开关不随备份恢复。")
        ))
    );
    public static Group find(String key) {
        return GROUPS.stream().filter(group -> group.key().equals(key)).findFirst().orElse(null);
    }
    public static Group find(String key, android.content.Context context) {
        Group group = find(key);
        return group != null && "icons".equals(key) ? new Group(group.key(), group.title(), group.summary(),
                dev.howard.colorosenhance.icons.StatusIconCatalog.items(context)) : group;
    }
}
