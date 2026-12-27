package dev.howard.colorosenhance;

import android.content.Context;
import dev.howard.colorosenhance.dock.DockOption;
import dev.howard.colorosenhance.icons.StatusIconConfig;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import java.util.List;
import java.util.Set;

/** Presentation routes only. Existing preference namespaces and keys are never renamed. */
public final class SettingsLayout {
    public static final String FOLDERS = "notification_folders";
    public static final String TILE_ICONS = dev.howard.colorosenhance.controlcenter.TileStyles.ROUTE;
    public static final String SIDE_BACK = "side_back";
    public static final String DOCK_ADVANCED = "dock_advanced";
    public record Page(String route,String group,String title,String summary,String parent) {
        public String displayTitle(Context context) {
            return pageText(context, route, true, title);
        }

        public String displaySummary(Context context) {
            return pageText(context, route, false, summary);
        }
    }

    private static String pageText(Context context, String route, boolean title, String fallback) {
        int resource = switch (route) {
            case "cloud_notifications" -> title ? R.string.page_cloud_notifications_title : R.string.page_cloud_notifications_summary;
            case "cloud_notification_apps" -> title ? R.string.page_cloud_notification_apps_title : R.string.page_cloud_notification_apps_summary;
            case "cloud_media" -> title ? R.string.page_cloud_media_title : R.string.page_cloud_media_summary;
            case "cloud_capsule" -> title ? R.string.page_cloud_capsule_title : R.string.page_cloud_capsule_summary;
            case "cloud_cards" -> title ? R.string.page_cloud_cards_title : R.string.page_cloud_cards_summary;
            case "cloud_scenes" -> title ? R.string.page_cloud_scenes_title : R.string.page_cloud_scenes_summary;
            case "cloud_portrait" -> title ? R.string.page_cloud_portrait_title : R.string.page_cloud_portrait_summary;
            case "cloud_landscape" -> title ? R.string.page_cloud_landscape_title : R.string.page_cloud_landscape_summary;
            case "icons_appearance" -> title ? R.string.page_icons_appearance_title : R.string.page_icons_appearance_summary;
            case "icons_styles" -> title ? R.string.page_icons_styles_title : R.string.page_icons_styles_summary;
            case "icons_order" -> title ? R.string.page_icons_order_title : R.string.page_icons_order_summary;
            case "side_back" -> title ? R.string.page_side_back_title : R.string.page_side_back_summary;
            case "battery" -> title ? R.string.page_battery_title : R.string.page_battery_summary;
            case "icons" -> title ? R.string.page_icons_title : R.string.page_icons_summary;
            case "navigation" -> title ? R.string.page_navigation_title : R.string.page_navigation_summary;
            case "control_center" -> title ? R.string.page_control_center_title : R.string.page_control_center_summary;
            case "aod" -> title ? R.string.page_aod_title : R.string.page_aod_summary;
            case "cloud" -> title ? R.string.page_cloud_title : R.string.page_cloud_summary;
            case "sim" -> title ? R.string.page_sim_title : R.string.page_sim_summary;
            case "installer" -> title ? R.string.page_installer_title : R.string.page_installer_summary;
            default -> 0;
        };
        return resource == 0 ? SettingsCatalog.displayLabel(context, fallback) : LocalizedText.fromModule(context, resource, fallback);
    }
    private static final List<Page> PAGES=List.of(
            new Page(FOLDERS,"cloud","通知收纳","自定义收纳夹、条件、优先级和左侧翻页","home"),
            new Page(TILE_ICONS,"control_center","磁贴图标","iOS 27 图标、开关动画、按状态和尺寸导入图片","control_center"),
            new Page(DOCK_ADVANCED, DockOption.GROUP, "高级设置", "Dock 布局、玻璃光影、动画与显示场景", DockOption.GROUP),
            new Page("cloud_notifications","cloud","通知转流体云","应用与渠道、通知种类、收纳和卡片交互","cloud"),
            new Page("cloud_notification_apps","cloud","逐应用设置","名单、浮窗打开与渠道规则","cloud_notifications"),
            new Page("cloud_media","cloud","媒体与实时律动","媒体常驻、逐柱频段与采样参数","cloud"),
            new Page("cloud_capsule","cloud","小胶囊与交互","尺寸、位置、圆角、边框、循环切换与点击","cloud"),
            new Page("cloud_cards","cloud","展开卡片","卡片间距、圆角、摄像头区域展开与背景压暗","cloud"),
            new Page("cloud_scenes","cloud","场景与方向","状态栏解绑、锁屏动画与横竖屏场景","cloud"),
            new Page("cloud_portrait","cloud","竖屏场景","全屏、最近任务、下拉与其他场景","cloud_scenes"),
            new Page("cloud_landscape","cloud","横屏场景","独立配置，或沿用竖屏选择","cloud_scenes"),
            new Page("icons_appearance","icons","时钟与图标布局","调整时钟字体、位置与图标间距","icons"),
            new Page("icons_styles","icons","图标样式与网络整合","iOS 27 图标、按状态导入图片、大小和间距、双卡信号、网络文字、电池内显与下拉显示规则","icons"),
            new Page("icons_order","icons","编辑图标顺序","拖动调整左右区域和顺序","icons"),
            new Page(SIDE_BACK, NavigationFollowModule.GROUP, "侧滑返回", "触发高度、指示器材质与显示", "home")
    );
    public static final List<String> DISPLAY_GROUPS=List.of("cloud",FOLDERS,"control_center","icons","battery","dock","desktop_glass","navigation",SIDE_BACK,"aod");
    public static final List<String> HOME_GROUPS=List.of("cloud","control_center","icons","aod","battery","navigation");
    public static final List<String> SYSTEM_GROUPS=List.of("installer","sim");
    private SettingsLayout() { }
    public static Page page(String route) {
        for(Page page:PAGES)if(page.route().equals(route))return page;
        SettingsCatalog.Group group=SettingsCatalog.find(route);
        return group==null?null:new Page(route,route,group.title(),group.summary(),"home");
    }
    public static boolean known(String route){return "home".equals(route)||page(route)!=null;}
    public static String group(String route){Page page=page(route);return page==null?route:page.group();}
    static String displayPageName(Context context, String original) {
        for (Page page : PAGES) {
            if (page.title().equals(original)) return page.displayTitle(context);
        }
        for (SettingsCatalog.Group group : SettingsCatalog.GROUPS) {
            if (group.title().equals(original)) return page(group.key()).displayTitle(context);
        }
        return original;
    }
    public static List<Page> children(String route){return PAGES.stream().filter(page->page.parent().equals(route)).toList();}
    public static String masterSummary(SettingsCatalog.Group group) {
        if ("control_center".equals(group.key())) return "磁贴、媒体和控制中心液态玻璃受此开关控制。其他外观选项可独立使用。";
        return NavigationFollowModule.GROUP.equals(group.key())
                ? "首次使用需在 LSPosed 勾选系统框架、系统界面和系统桌面，并重启手机。"
                : group.summary();
    }
    public static String displayMasterSummary(Context context, SettingsCatalog.Group group) {
        if ("control_center".equals(group.key())) return SettingsCatalog.displayLabel(context, masterSummary(group));
        return NavigationFollowModule.GROUP.equals(group.key())
                ? LocalizedText.fromModule(context, R.string.catalog_navigation_master_help, masterSummary(group))
                : page(group.key()).displaySummary(context);
    }
    public static boolean showGroupReset(String route) {
        if("cloud".equals(route))return false;
        SettingsCatalog.Group group=SettingsCatalog.find(route);
        return group!=null && group.items().stream().filter(item -> item.adjustable() && belongs(route,item))
                .limit(3).count()==3;
    }
    public static boolean isSceneSetupItem(SettingsCatalog.Item item) {
        return "unbind_status_bar".equals(item.key()) || "capsule_lock_exit".equals(item.key())
                || "landscape_follow_portrait".equals(item.key());
    }
    public static List<SettingsCatalog.Item> items(Context context,String route){
        Page page=page(route);if(page==null)return List.of();
        SettingsCatalog.Group group=SettingsCatalog.find(page.group(),context);
        if(group==null)return List.of();
        return group.items().stream().filter(item->belongs(page.route(),item)).toList();
    }
    private static boolean belongs(String route,SettingsCatalog.Item item){
        String section=item.section();
        return switch(route){
            case TILE_ICONS -> dev.howard.colorosenhance.controlcenter.TileStyles.ENABLED.equals(item.key());
            case "control_center" -> !dev.howard.colorosenhance.controlcenter.TileStyles.ENABLED.equals(item.key());
            case DockOption.GROUP -> DockOption.find(item.key()).commonSection() != null;
            case DOCK_ADVANCED -> DockOption.find(item.key()).commonSection() == null;
            case "cloud" -> section.equals("通知中心");
            case FOLDERS, "cloud_notification_apps" -> false;
            case "cloud_notifications" -> section.equals("通知转流体云")
                    || item.key().startsWith(dev.lsposed.fluidcloud.NotificationAutoHideOptions.PREFIX);
            case "cloud_media" -> section.equals("媒体")||section.equals("媒体实时律动参数");
            case "cloud_capsule" -> section.startsWith("小胶囊")||section.equals("点击交互");
            case "cloud_cards" -> section.equals("展开卡片");
            case "cloud_scenes" -> section.equals("场景控制")||section.equals("锁屏与息屏")||item.key().equals("landscape_follow_portrait");
            case "cloud_portrait" -> section.startsWith("竖屏");
            case "cloud_landscape" -> section.startsWith("横屏")&&!item.key().equals("landscape_follow_portrait");
            case "icons" -> !item.key().startsWith(StatusIconConfig.PREFIX)
                    && dev.howard.colorosenhance.icons.StatusBarAppearance.setting(item.key()) == null;
            case "icons_appearance" -> dev.howard.colorosenhance.icons.StatusBarAppearance.setting(item.key()) != null;
            case "icons_styles" -> item.key().startsWith(StatusIconConfig.PREFIX);
            case "icons_order" -> false;
            case SIDE_BACK -> SettingsCatalog.NAVIGATION_BACK_SECTION.equals(section);
            case NavigationFollowModule.GROUP -> !SettingsCatalog.NAVIGATION_BACK_SECTION.equals(section);
            default -> true;
        };
    }
    public static Set<String> routes(){
        var routes=new java.util.LinkedHashSet<String>();routes.add("home");
        for(var group:SettingsCatalog.GROUPS)routes.add(group.key());
        for(var page:PAGES)routes.add(page.route());return Set.copyOf(routes);
    }
}
