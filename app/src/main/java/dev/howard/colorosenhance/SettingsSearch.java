package dev.howard.colorosenhance;

import android.content.Context;
import dev.howard.colorosenhance.dock.DockOption;
import dev.howard.colorosenhance.icons.IconStyleCatalog;
import dev.howard.colorosenhance.icons.SpeedStyle;
import dev.howard.colorosenhance.icons.StatusIconConfig;
import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Searches presentation metadata only; never reads configured values, credentials or controller state. */
public final class SettingsSearch {
    public record Result(String route,String title,String summary,int tab,String iconSlot, SettingsCatalog.Item item) {
        public Result(String route,String title,String summary,int tab,String iconSlot) { this(route,title,summary,tab,iconSlot,null); }
        public Result(String route,String title,String summary,int tab) { this(route,title,summary,tab,null); }
        public Result(String route,String title,String summary) { this(route,title,summary,0); }

        public String displayTitle(Context context) {
            if (isWaveBands()) return context.getString(R.string.wave_bands_title);
            if (item != null) return SettingsCatalog.displayTitle(context, SettingsLayout.group(route), item);
            var page = SettingsLayout.page(route);
            return page != null && page.title().equals(title) ? page.displayTitle(context)
                    : SettingsCatalog.displayLabel(context, title);
        }

        public String displaySummary(Context context) {
            if (isWaveBands()) return context.getString(R.string.wave_bands_search_summary);
            var page = SettingsLayout.page(route);
            if (page != null && page.summary().equals(summary)) return page.displaySummary(context);
            if (summary == null) return null;
            int newline = summary.indexOf('\n');
            if (newline < 0) {
                String label = SettingsCatalog.displayLabel(context, summary);
                return summary.equals(label) ? SettingsLayout.displayPageName(context, summary) : label;
            }
            if (item != null && page != null) {
                // Preserve composite section names and the group/key used by the settings page itself.
                var routeNames = new LinkedHashSet<String>();
                if (!"home".equals(page.parent()) || page.route().equals(page.group()))
                    routeNames.add(SettingsLayout.page(page.group()).displayTitle(context));
                if (!page.route().equals(page.group())) routeNames.add(page.displayTitle(context));
                if ("control_center".equals(route))
                    routeNames.add(SettingsCatalog.displayLabel(context, SettingsPresentation.tabs(route).get(tab)));
                routeNames.add(SettingsCatalog.displaySection(context, item.section()));
                String body = SettingsCatalog.displayDescription(context, page.group(), item, item.description());
                String hints = summary.endsWith(SPEED_HINTS) ? SettingsCatalog.displayLabel(context, SPEED_HINTS) : "";
                return String.join(" · ", routeNames) + "\n" + Objects.toString(body, "") + hints;
            }
            String location = java.util.Arrays.stream(summary.substring(0, newline).split(" · "))
                    .map(part -> SettingsCatalog.displaySection(context, part))
                    .collect(java.util.stream.Collectors.joining(" · "));
            String description = summary.substring(newline + 1);
            return location + "\n" + SettingsCatalog.displayLabel(context, description);
        }

        private boolean isWaveBands() {
            return "cloud_media".equals(route) && SettingsCatalog.WAVE_BANDS_TITLE.equals(title);
        }
    }
    private static final String SPEED_HINTS = " · 网速布局、单排、双排、字体、字重、小数位、自定义单位、Mbps";
    private record ItemKey(String group,String key) { }
    private static final List<Result> ACTIONS=List.of(
            new Result("icons_styles","导入状态栏图标","图标样式与网络整合 · 静态 SVG 矢量图、PNG、WebP、JPEG"),
            new Result("icons_styles","仅下拉后显示","图标样式与网络整合 · 集中选择时钟、电池与系统图标",IconStyleCatalog.SHADE_TAB),
            new Result("icons_styles","始终隐藏图标","图标样式与网络整合 · 显示方式 · 系统、仅下拉、隐藏",IconStyleCatalog.SHADE_TAB),
            new Result("icons_styles","人声突显","动态信息 · 通话降噪图标、显示方式与导入图片",0,"dynamic_info"),
            new Result("icons_styles","图标显示动画","仅下拉后显示 · 淡入淡出、从右向左展开并淡入",IconStyleCatalog.SHADE_TAB),
            new Result("icons_styles","网络文字高级设置","图标样式与网络整合 · 5GA、字重、字号、字宽微调、字距、后缀大小与垂直偏移",1),
            new Result("icons_styles","网络与电池间距","图标样式与网络整合 · 组合预览、信号、Wi-Fi、网络类型",2),
            new Result("icons_styles","蓝牙图标","图标样式与网络整合 · 自动切换耳机图标、头戴式、AirPods、显示连接箭头、配件电量和文件传输、主图和部件导入",3),
            new Result("icons_styles","Wi-Fi 网络异常提示","图标样式与网络整合 · WiFi 已连接但互联网不可用、需要登录、感叹号、隐藏 Wi-Fi 版本号和数据箭头",4),
            new Result("icons_styles","单卡信号","图标样式与网络整合 · 隐藏原厂网络类型、移动数据箭头",5),
            new Result("icons_styles","双卡堆叠信号","图标样式与网络整合 · iOS 27 双卡堆叠、移动网络角标",6),
            new Result("battery","iOS 27 电池内显数字","图标样式与网络整合 · 电量、充电中、暂停充电、已充满、省电模式、部件导入、电池外壳、满电填充、充电闪电"),
            new Result("icons","蓝牙显示规则","状态栏图标 · 选择蓝牙仅连接、耳机或有电量设备时显示的规则"),
            new Result("icons","多卡信号显示","状态栏图标 · 仅显示卡 1、卡 2、默认拨号卡或默认上网卡的信号"),
            new Result("icons","运营商名称","状态栏图标 · 自定义下拉面板、锁屏的运营商名称，保留系统提示、飞行模式、无卡"),
            new Result("installer","选择安装器","安装器替换 · 选择已安装且能处理 APK 的应用，也可恢复跟随系统"),
            new Result("cloud_media", SettingsCatalog.WAVE_BANDS_TITLE, "媒体实时律动 · 按柱数配置频率分界和恢复默认频率", 1),
            new Result("cloud_media", SettingsCatalog.WAVE_RESET_TITLE, "媒体实时律动 · 一次恢复全部调节参数", 1)
    );
    private SettingsSearch() { }

    /** Groups precede subpages, actions and individual options, with deterministic ordering in each tier. */
    public static List<Result> search(Context context,String query){
        String needle=normalize(query);
        if(needle.isEmpty())return List.of();
        return matches(context, needle);
    }

    static List<Result> matches(Context context, String needle) {
        Objects.requireNonNull(context,"context");
        var results=new ArrayList<Result>();
        var localizedResults=new ArrayList<Result>();
        var pages=orderedPages();
        // Keep feature groups ahead of their options: PIN must first offer the SIM and slot pages.
        for (var page : pages.values())
            addMatch(context, results, localizedResults, new Result(page.route(), page.title(), page.summary()), needle);
        for(var action:ACTIONS)addMatch(context, results, localizedResults, action,needle);
        var centerTabs = SettingsPresentation.tabs("control_center");
        for (int index=0;index<centerTabs.size();index++)
            addMatch(context, results, localizedResults, new Result("control_center", centerTabs.get(index), "控制中心", index), needle);
        addMatch(context, results, localizedResults, new Result("control_center", "布局管理", "磁贴与媒体"), needle);
        for (var color : dev.howard.colorosenhance.dock.DockConfig.COLORS)
            addMatch(context, results, localizedResults, new Result(SettingsLayout.DOCK_ADVANCED,color.title(),"桌面 Dock 栏 · 高级设置 · 颜色与外观",DockOption.THEME.tab()),needle);
        var navigation = SettingsCatalog.find(NavigationFollowModule.GROUP);
        var navigationTabs = SettingsPresentation.tabs(navigation.key());
        for (int index = 0; index < navigationTabs.size(); index++)
            addMatch(context, results, localizedResults, new Result(navigation.key(),navigationTabs.get(index),navigation.title(),index),needle);
        addMatch(context, results, localizedResults, new Result(navigation.key(),SettingsCatalog.masterTitle(navigation),
                "导航小横条 · 应用转场",SettingsPresentation.NAVIGATION_TRANSITION_TAB),needle);
        for (var color : NavigationAppearance.COLORS)
            addMatch(context, results, localizedResults, new Result(navigation.key(),color.title(),"导航小横条 · 外观与布局",
                    SettingsPresentation.NAVIGATION_APPEARANCE_TAB),needle);

        var seen=new LinkedHashSet<ItemKey>();
        for(var page:pages.values()){
            if(page.route().equals("home"))continue;
            for(var item:SettingsLayout.items(context,page.route())){
                if (DockOption.GROUP.equals(page.group()) && !DockOption.find(item.key()).available()) continue;
                if(!seen.add(new ItemKey(page.group(),item.key())))continue;
                var group=SettingsCatalog.find(page.group());
                var location=new LinkedHashSet<String>();
                if (!"home".equals(page.parent()) || page.route().equals(page.group())) location.add(group.title());
                if(!page.route().equals(page.group()))location.add(page.title());
                location.add(item.section());
                String summary=String.join(" · ",location)+"\n"+Objects.toString(item.description(),"");
                if (page.route().equals("icons_styles") && item.key().startsWith(StatusIconConfig.PREFIX)) {
                    String slot = item.key().substring(StatusIconConfig.PREFIX.length());
                    if (SpeedStyle.slot(slot)) summary += SPEED_HINTS;
                    // Clock has visibility settings but no replaceable artwork.
                    addMatch(context, results, localizedResults, new Result(page.route(),item.title(),summary,IconStyleCatalog.SHADE_TAB,
                            slot.equals("clock") ? null : slot, item),needle);
                } else addMatch(context, results, localizedResults, new Result(page.route(),item.title(),summary,SettingsPresentation.itemTab(page.route(),item),null,item),needle);
            }
        }
        for (var option : dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL)
            addMatch(context, results, localizedResults, new Result("cloud_notifications", option.title(), "通知转流体云 · " + option.section() +
                    "\n" + option.summary(), SettingsPresentation.notificationTab(option.section(), option.key())), needle);
        // Keep the upstream ordering for existing matches, even when a translation adds a match.
        results.addAll(localizedResults);
        return List.copyOf(results);
    }

    private static LinkedHashMap<String,SettingsLayout.Page> orderedPages(){
        var pages=new LinkedHashMap<String,SettingsLayout.Page>();
        // Start with all groups in the same stable order as the feature library.
        for(String key:SettingsLayout.DISPLAY_GROUPS)putPage(pages,key);
        for(String key:SettingsLayout.SYSTEM_GROUPS)putPage(pages,key);
        for(var group:SettingsCatalog.GROUPS)putPage(pages,group.key());
        for(var group:SettingsCatalog.GROUPS)putChildren(pages,group.key());
        // The route registry returns a Set: sort any later additions rather than relying on its iteration order.
        SettingsLayout.routes().stream().sorted().forEach(route->putPage(pages,route));
        return pages;
    }
    private static void putPage(LinkedHashMap<String,SettingsLayout.Page> pages,String route){
        var page=SettingsLayout.page(route);if(page!=null)pages.putIfAbsent(route,page);
    }
    private static void putChildren(LinkedHashMap<String,SettingsLayout.Page> pages,String route){
        for(var child:SettingsLayout.children(route)){
            if(pages.putIfAbsent(child.route(),child)==null)putChildren(pages,child.route());
        }
    }
    private static void addMatch(Context context, List<Result> results, List<Result> localizedResults,
                                 Result candidate, String needle) {
        boolean previousBandTitle = SettingsCatalog.WAVE_BANDS_TITLE.equals(candidate.title()) && "六频段设置".contains(needle);
        String text = normalize(candidate.title()+" "+candidate.summary());
        boolean shadeAlias = candidate.title().equals("仅下拉后显示") && "图标仅下拉显示".contains(needle);
        if (previousBandTitle || shadeAlias || text.contains(needle)
                || text.contains("ios27") && text.replace("ios27","ios").contains(needle)) {
            results.add(candidate);
        } else if (normalize(candidate.displayTitle(context) + " " + candidate.displaySummary(context)).contains(needle)
                || "control_center".equals(candidate.route()) && candidate.item() != null
                && normalize(SettingsPresentation.rowTitle(context, candidate.route(), candidate.item())).contains(needle)) {
            localizedResults.add(candidate);
        }
    }
    private static String normalize(String value){
        if(value==null)return "";
        return Normalizer.normalize(value,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}]+","").toLowerCase(Locale.ROOT);
    }
}
