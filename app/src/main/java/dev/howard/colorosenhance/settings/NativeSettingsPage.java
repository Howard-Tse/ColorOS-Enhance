package dev.howard.colorosenhance.settings;

import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.dock.DockConfig;
import dev.howard.colorosenhance.navigation.NavigationLongPress;
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot;
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.navigation.BackGestureHeight;
import dev.howard.colorosenhance.navigation.BackGesturePreview;
import com.howard.simpinautounlock.ui.SlotPresentation;
import android.content.Context;
import android.content.Intent;
import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import android.view.View;
import android.view.ViewGroup;
import android.view.Menu;
import dev.howard.colorosenhance.SettingsPresentation;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.AppLanguage;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsLayout;
import dev.howard.colorosenhance.ScopeRestarter;
import dev.howard.colorosenhance.RoundedPageEnter;
import dev.howard.colorosenhance.EnhanceApplication;
import dev.howard.colorosenhance.bridge.SettingsBridgeClient;
import dev.lsposed.fluidcloud.MediaWaveBands;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.lang.ref.WeakReference;
import dev.howard.colorosenhance.notifications.NotificationAppLabels;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
final class NativeSettingsPage {
    interface Backend { void connect(); void close(); boolean isConnected(); void request(Bundle request, Consumer<Bundle> reply); }
    interface Factory { Backend create(Context context, SettingsBridgeClient.Listener listener); }
    private static final String CATEGORY="com.oplus.settings.widget.preference.SettingsPreferenceCategory";
    private static final String JUMP="com.oplus.settings.widget.preference.SettingsSimpleJumpPreference";
    private static final String SWITCH="com.coui.appcompat.preference.COUISwitchPreference";
    private static final String NUMBER="com.coui.appcompat.preference.COUIPreference";
    private static final String SIM_CARDS = "sim_credentials";
    private final Object fragment;
    private final HostReflection host;
    private final String route;
    private final String pageRoute;
    private final String notificationApp;
    private final Context context;
    private final Factory factory;
    private final NativeDialogs dialogs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Object> controls=new LinkedHashMap<>();
    private final Map<Object,NativeNumberRow> numberRows=new IdentityHashMap<>();
    private NativePageInsets pageInsets;
    private RoundedPageEnter pageEnter;
    private ViewGroup hostList;
    private final View.OnAttachStateChangeListener attachListener = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {
            // Let the Settings window finish attaching its RecyclerView before adding another child.
            view.post(() -> { if (active && view == hostList) render(); });
        }
        @Override public void onViewDetachedFromWindow(View view) { }
    };
    private EmbeddedSettingsContent embedded;
    private boolean embeddedUnavailable;
    private String style;
    private AppLanguage language = LocalizedText.bridgeLanguage();
    private int selectedTab;
    private final Map<Object, Integer> tabCategories = new IdentityHashMap<>();
    private final Map<Object, String> itemSections = new IdentityHashMap<>();
    private final Set<Object> switchRows = Collections.newSetFromMap(new IdentityHashMap<>());
    private Bundle appEditSnapshot;
    private Bundle installerChoices;
    private boolean installerLoading;
    private boolean systemAccent = true;
    private int accent;
    private final Map<String, Supplier<EmbeddedSettingsContent.Choice>> choices = new HashMap<>();
    private final Map<String, WeakReference<View>> choiceAnchors = new HashMap<>();
    private boolean insetsInitialized;
    private final Map<String,Bundle> states=new HashMap<>();
    private final Set<String> freshGroups=new HashSet<>();
    private final Map<String,Integer> numberPreviews=new HashMap<>();
    private final Map<String,String> readNotices=new LinkedHashMap<>();
    private final Set<String> busy=new HashSet<>(),reading=new HashSet<>(),readAgain=new HashSet<>();
    private final Set<String> visibleBusy=new HashSet<>();
    private final Map<String,Long> busyTickets=new HashMap<>();
    private long nextBusyTicket;
    private Object screen,statusRow;
    private Backend backend;
    private Bundle simState;
    private Bundle managementState;
    private Menu restartMenu;
    private boolean restartFromPage;
    private boolean active,simLoaded,refreshQueued;
    private int generation;
    private String notice;

    NativeSettingsPage(Object fragment,HostReflection host,String route) throws ReflectiveOperationException {
        this(fragment,host,route,(context,listener)-> {
            SettingsBridgeClient client=new SettingsBridgeClient(context,listener);
            return new Backend() {
                public void connect() { client.connect(); }
                public void close() { client.close(); }
                public boolean isConnected() { return client.isConnected(); }
                public void request(Bundle request,Consumer<Bundle> reply) { client.request(request,reply); }
            };
        });
    }
    NativeSettingsPage(Object fragment,HostReflection host,String route,Factory factory) throws ReflectiveOperationException {
        if(!SettingsLayout.known(route))throw new IllegalArgumentException("Unknown page");
        this.fragment=fragment; this.host=host; this.pageRoute=route;
        this.route=SettingsLayout.group(pageRoute); this.factory=factory;
        context=(Context)host.call(fragment,"getContext");
        notice = text(R.string.native_connecting, "正在连接…");
        notificationApp = "cloud_notification_apps".equals(route) ? readNotificationApp() : null;
        dialogs=new NativeDialogs(context,host,this::message);
    }
    private String readNotificationApp() {
        try { return SettingsRoutes.appPackage((Bundle)host.call(fragment, "getArguments")); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }
    void create() throws ReflectiveOperationException {
        screen=host.call(host.call(fragment,"getPreferenceManager"),"createPreferenceScreen",context);
        host.call(screen,"setPersistent",false);
        boolean scenePage = "cloud_scenes".equals(pageRoute);
        if (scenePage) buildSubpages(SettingsLayout.items(context, pageRoute).stream()
                .filter(SettingsLayout::isSceneSetupItem).toList());
        Object information=category("information",null);
        statusRow=jump(information,"status",text(R.string.native_connection_status, "连接状态"),()->retry());
        if("home".equals(route)) {
            for(var section:List.of(SettingsLayout.DISPLAY_GROUPS,SettingsLayout.SYSTEM_GROUPS)){
                Object groups=category(section==SettingsLayout.DISPLAY_GROUPS?"display":"system",
                        section==SettingsLayout.DISPLAY_GROUPS?text(R.string.settings_display_features, "界面与显示"):text(R.string.settings_system_features, "系统与安全"));
                for(String key:section){var page=SettingsLayout.page(key);
                    jump(groups,"open_"+page.route(),page.displayTitle(context),()->open(page.route()));}
            }
            Object integration=category("integration",text(R.string.native_module_management, "模块管理"));
            choice(integration, "settings_style", text(R.string.appearance_style, "界面风格"), this::styleChoice, null);
            choice(integration, AppLanguage.KEY, text(R.string.language_title, "语言"), this::languageChoice, null);
            Object languageHelp=jump(integration,"language_help",text(R.string.language_help, "仅影响 ColorOS 增强的文字。"),()->{});
            host.call(languageHelp,"setSelectable",false);
            toggle(integration, "settings_system_accent", text(R.string.appearance_system_accent, "使用系统强调色"), null, value -> setAccent(value, accent));
            choice(integration, "settings_accent", text(R.string.appearance_accent, "强调色"), () -> new EmbeddedSettingsContent.Choice(
                    accentLabels(), accent, index -> setAccent(false, index)), null);
            Object diagnostics=jump(integration,"module_diagnostics",text(R.string.settings_status_tab, "模块状态"),()->dev.howard.colorosenhance.diagnostics.DiagnosticLinks.open(context));
            host.call(diagnostics,"setSummary",text(R.string.native_diagnostics_help, "查看固件版本、Hook 状态与回退记录，保存诊断包"));
            toggle(integration,"launcher_visible",text(R.string.show_launcher_icon, "显示桌面图标"),text(R.string.native_launcher_visible_help, "隐藏后可从此页面或 LSPosed 模块设置恢复，桌面刷新可能稍有延迟。"),value->{
                Bundle request=command("launcher_visibility"); request.putBoolean("visible",value); managementAction(request);
            });
            toggle(integration,"integration.show_entry",text(R.string.settings_show_system_settings_entry, "在系统设置中显示入口"),text(R.string.native_settings_entry_help, "关闭后可在独立应用中重新开启。"),
                    value->put("integration","show_entry",value));
            jump(integration, "settings_backup", text(R.string.settings_backup_restore, "设置备份与恢复"),
                    () -> SettingsRoutes.openBackup(context));
            jump(integration, "settings_reset", SettingsCatalog.displayLabel(context, SettingsRoutes.RESET_TITLE),
                    () -> SettingsRoutes.openReset(context));
            var restartScopes = ScopeRestarter.Action.STANDARD;
            jump(integration,"restart_scopes",restartScopes.menuTitle(context),()->dialogs.confirm(
                    restartScopes.menuTitle(context),restartScopes.confirmation(context),()->{
                Bundle request=command("restart_scopes"); request.putBoolean("confirmed",true); managementAction(request);
            }));
            Object about=category("about",text(R.string.settings_about, "关于"));
            Object updates=jump(about,"check_updates",text(R.string.settings_check_updates, "检查更新"),()->dev.howard.colorosenhance.updates.UpdateLinks.check(context));
            host.call(updates,"setSummary",LocalizedText.fromModule(context, R.string.settings_manual_update_options,
                    "当前版本 %1$s · 手动检查与版本选项", dev.howard.colorosenhance.BuildConfig.VERSION_NAME));
            Object repository=jump(about,"github_repository",text(R.string.settings_github_repository, "GitHub 仓库"),()->dev.howard.colorosenhance.updates.UpdateLinks.repository(context));
            host.call(repository,"setSummary",text(R.string.settings_github_repository_help, "源码、使用说明与问题反馈"));
            jump(about,"coolapk_feedback",text(R.string.settings_coolapk_feedback, "酷安反馈"),()->dev.howard.colorosenhance.updates.UpdateLinks.coolapkFeedback(context));
            Object qqGroup = jump(about, "qq_group", text(R.string.settings_qq_group, "QQ 交流群"),
                    () -> dev.howard.colorosenhance.updates.UpdateLinks.joinQqGroup(context));
            host.call(qqGroup, "setSummary", text(R.string.settings_qq_group_help, "模块交流与问题反馈"));
        } else {
            SettingsCatalog.Group group=SettingsCatalog.find(route,context);
            if(group==null) throw new IllegalArgumentException("Unknown page");
            boolean navigationPage = NavigationFollowModule.GROUP.equals(pageRoute);
            if (pageRoute.equals(route) && !navigationPage) buildMaster(group);
            if ("dock".equals(route))
                jump(category("dock_preview", null), "preview_dock", SettingsCatalog.displayLabel(context, "预览 Dock 与锁屏解锁动画"),
                        () -> dialogs.dockPreview(valueMap(route)));
            if (!scenePage && !"dock".equals(pageRoute) && !ControlCenterConfig.GROUP.equals(pageRoute)) buildSubpages(List.of());
            if ("installer".equals(route))
                choice(category("installer_target",text(R.string.native_installer_category, "安装器")), "target_package", text(R.string.settings_choose_installer, "选择安装器"), this::installerChoice,
                        () -> loadInstallers(true));
            if ("icons".equals(pageRoute))
                choice(category("bluetooth_rules",text(R.string.native_bluetooth_category, "蓝牙")), "bluetooth_mode", text(R.string.settings_bluetooth_visibility, "蓝牙显示规则"), this::bluetoothChoice, null);
            var tabs = SettingsCatalog.displayLabels(context, SettingsPresentation.tabs(pageRoute));
            var pageItems = SettingsLayout.items(context, pageRoute);
            for (SettingsCatalog.Item item : pageItems) {
                if (SettingsPresentation.pinned(item.key())) {
                    toggle(category("feature_switch", null), item.key(), SettingsCatalog.displayTitle(context, route, item),
                            SettingsCatalog.displayDescription(context, route, item, item.description()), value -> put(route, item.key(), value));
                }
            }
            if (!tabs.isEmpty()) choice(category("feature_tabs", null), "feature_tabs", text(R.string.native_setting_categories, "设置分类"),
                    () -> new EmbeddedSettingsContent.Choice(tabs, selectedTab, this::selectTab), null);
            if (navigationPage) tabCategories.put(buildMaster(group), SettingsPresentation.NAVIGATION_TRANSITION_TAB);
            Map<String, Object> itemCategories = new LinkedHashMap<>();
            for(SettingsCatalog.Item item:pageItems) {
                if (SettingsLayout.isSceneSetupItem(item) || SettingsPresentation.pinned(item.key())) continue;
                int tab = SettingsPresentation.itemTab(pageRoute, item);
                String categoryKey = "section_" + item.section() + (tabs.isEmpty() ? "" : ":" + tab);
                Object current = itemCategories.get(categoryKey);
                if (current == null) {
                    current = category(categoryKey, SettingsCatalog.displaySection(context, item.section()));
                    itemCategories.put(categoryKey, current);
                    itemSections.put(current, item.section());
                    if (!tabs.isEmpty()) tabCategories.put(current, tab);
                }
                if (!item.options().isEmpty()) {
                    choice(current, item.key(), SettingsPresentation.rowTitle(context, route, item), () -> {
                        Bundle state = states.get(route);
                        if (state == null) return null;
                        long revision = state.getLong("revision");
                        var labels = SettingsCatalog.displayLabels(context, item.options());
                        return new EmbeddedSettingsContent.Choice(labels, item.selectedOption(valueMap(route)),
                                index -> putChoice(route, item.key(), index, revision));
                    }, null);
                    if (NavigationLongPress.ACTION.equals(item.key()))
                        jump(current, "assistant_settings", SettingsCatalog.displayLabel(context, NavigationLongPress.SETTINGS_TITLE),
                                () -> SettingsRoutes.openAssistantSettings(context));
                    if (ControlCenterConfig.LANDSCAPE_MODE.equals(item.key())) {
                        jump(current, "manage_tile_layouts", SettingsCatalog.displayLabel(context, "布局管理"), this::manageTileLayouts);
                        var icons = SettingsLayout.page(SettingsLayout.TILE_ICONS);
                        Object iconGroup = category("tile_icons", icons.displayTitle(context));
                        tabCategories.put(iconGroup, tab);
                        Object link = jump(iconGroup, "open_" + icons.route(), SettingsCatalog.displayLabel(context, "自定义磁贴图标"),
                                () -> open(icons.route()));
                        summary(link, icons.displaySummary(context));
                    }
                    continue;
                }
                String title = SettingsPresentation.rowTitle(context, route, item);
                if(!item.valueOnly())toggle(current,item.key(),title,
                        SettingsCatalog.displayDescription(context, route, item, item.description()),value->put(route,item.key(),value));
                if ("order_enabled".equals(item.key()))
                    jump(current, "edit_order", text(R.string.page_icons_order_title, "编辑图标顺序"), this::editIconOrder);
                if(item.adjustable()) {
                    Object numeric=preference(current,NUMBER,item.valueKey(),title+(item.valueOnly()?"":text(R.string.native_value_suffix, "数值")));
                    Runnable manual=()->{
                        long revision=numberState(item).revision();
                        dialogs.number(item,title,number(route,item.valueKey(),item.valueDefault()),value->saveNumber(item,value,revision));
                    };
                    host.listen(numeric,"setOnPreferenceClickListener",args->{if(active)manual.run();return true;});
                    numberRows.put(numeric,new NativeNumberRow(item,()->numberState(item),(value,revision)->saveNumber(item,value,revision),manual));
                }
            }
            if ("cloud_media".equals(pageRoute)) {
                Object waveParameters = itemCategories.get("section_媒体实时律动参数:1");
                jump(waveParameters, MediaWaveBands.KEY,
                        LocalizedText.fromModule(context, R.string.wave_bands_title, SettingsCatalog.WAVE_BANDS_TITLE),
                        this::editWaveBands);
                jump(waveParameters, "reset_wave", SettingsCatalog.displayLabel(context, SettingsCatalog.WAVE_RESET_TITLE), this::resetWave);
            }
            if ("dock".equals(pageRoute)) buildSubpages(List.of());
            if (SettingsLayout.DOCK_ADVANCED.equals(pageRoute)) {
                Object groupColors = itemCategories.get("section_颜色与外观:1");
                for (var option : DockConfig.COLORS)
                    jump(groupColors, option.key(), SettingsCatalog.displayLabel(context, option.title()), () -> editNavigationColor(option));
                jump(itemCategories.get("section_桌面元素:3"), "dock_navigation", SettingsCatalog.displayLabel(context, "前往导航栏设置桌面隐藏小横条"),
                        () -> open(NavigationFollowModule.GROUP));
            }
            if (navigationPage) {
                Object appearance = itemCategories.get("section_" + NavigationAppearance.SECTION + ":"
                        + SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
                for (var option : NavigationAppearance.COLORS)
                    jump(appearance, option.key(), SettingsCatalog.displayLabel(context, option.title()), () -> editNavigationColor(option));
                Object inset = itemCategories.get("section_" + SettingsCatalog.NAVIGATION_LAYOUT_SECTION + ":"
                        + SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
                Object rulesPage = jump(inset, "navigation_inset_rules", text(R.string.settings_navigation_inset_per_app, "按应用与页面设置留白"),
                        () -> SettingsRoutes.openNavigationInsetRules(context));
                host.call(rulesPage, "setSummary", SettingsCatalog.displayLabel(context, SettingsCatalog.NAVIGATION_INSET_RULES_HELP));
            }
            if ("cloud_notifications".equals(pageRoute)) buildNotificationOptions();
            if ("icons_order".equals(pageRoute)) jump(information, "edit_order_fallback", text(R.string.page_icons_order_title, "编辑图标顺序"), this::editIconOrder);
            if ("icons_styles".equals(pageRoute)) jump(information, "edit_icon_styles", text(R.string.page_icons_styles_title, "图标样式与网络整合"),
                    () -> open("icons_styles"));
            if ("cloud_notification_apps".equals(pageRoute)) jump(information, "notification_apps_fallback",
                    text(R.string.native_open_standalone_notification_apps, "在独立应用打开逐应用设置"), this::openStandaloneNotificationApps);
            if ("sim".equals(route)) buildSimCards();
            Object management=null;
            boolean groupReset=SettingsLayout.showGroupReset(pageRoute);
            if(groupReset || Set.of("icons","icons_styles","installer").contains(pageRoute))
                management=category("management",null);
            if("installer".equals(route)) {
                Object help=jump(management,"installer_help",text(R.string.native_installer_help_title, "使用说明"),()->{});
                host.call(help,"setSummary",LocalizedText.fromModule(context, R.string.settings_installer_full_help, SettingsCatalog.INSTALLER_HELP));
                host.call(help,"setSelectable",false);
            }
            if(management!=null && "icons".equals(route)) {
                Object help=jump(management,"icons_help",text(R.string.native_icons_help_title, "显示说明"),()->{});
                host.call(help,"setSummary",text(R.string.native_icons_help, "在图标样式与网络整合的「显示方式」中，可逐项选择跟随系统、仅下拉后显示或始终隐藏。蓝牙显示条件仍然生效。锁屏默认沿用隐藏规则，可单独关闭。不影响应用通知小图标、锁屏大时钟与息屏。更新模块后重启系统界面加载，之后可即时调整。"));
                host.call(help,"setSelectable",false);
            }
            if(groupReset) jump(management,"reset",text(R.string.settings_reset_group, "恢复本组默认设置"),()->confirmReset(route));
        }
        host.call(fragment,"setPreferenceScreen",screen);
        render();
    }
    private void buildSimCards() throws ReflectiveOperationException {
        for (int slot = 0; slot < 2; slot++) {
            final int id = slot;
            String key = "slot" + id;
            String title = LocalizedText.fromModule(context, R.string.sim_slot_title, "卡槽 %1$d", id + 1);
            Object card = category(key, title);
            Object state = jump(card, key + ".status", text(R.string.native_sim_status, "当前状态"), () -> refresh(true));
            host.call(state, "setSummary", text(R.string.native_reading, "正在读取…"));
            toggle(card, key + ".enabled", text(R.string.sim_unlock_at_boot, "开机自动解锁此 SIM"), null, value -> {
                Bundle request = command("sim_toggle");
                request.putInt("slot", id);
                request.putBoolean("enabled", value);
                simAction(request);
            });
            jump(card, key + ".save", text(R.string.sim_configure_pin, "配置 PIN"), () -> editSimPin(id));
            jump(card, key + ".clear", text(R.string.sim_clear_slot_description, "清除此卡槽的 PIN 配置"), () ->
                    dialogs.confirm(LocalizedText.fromModule(context, R.string.native_sim_slot_clear_title, "清除%1$s的 PIN 配置", title),
                            text(R.string.native_sim_slot_clear_help, "将删除此卡槽已保存的 PIN 和暂存配置。"), () -> {
                        Bundle request = command("sim_clear");
                        request.putInt("slot", id);
                        simAction(request);
                    }));
        }
        jump(category("sim_management", null), "sim_clear_all", text(R.string.sim_clear_all_config, "清除所有卡槽配置"), () ->
                dialogs.confirm(text(R.string.sim_clear_all_config, "清除所有卡槽配置"), text(R.string.native_sim_all_clear_help, "将删除两个卡槽已保存的 PIN 和暂存配置。"),
                        () -> simAction(command("sim_clear_all"))));
    }
    private void editSimPin(int slot) {
        Bundle data = simState == null ? null : simState.getBundle("slot" + slot);
        String action = simPinAction(data != null && data.getBoolean("can_clear"));
        BiConsumer<String, String> save = (pin, confirmation) -> {
            Bundle request = command("sim_save");
            request.putInt("slot", slot);
            request.putString("pin", pin);
            request.putString("confirmation", confirmation);
            try { simAction(request); } finally { request.remove("pin"); request.remove("confirmation"); }
        };
        if (embedded != null) embedded.editSimPin(slot, action, save);
        else dialogs.pin(slot, action, save);
    }
    private void manageTileLayouts() {
        if (!writable(route) || !flag(route, "enabled", false) || !flag(route, ControlCenterConfig.FREE_EDIT, false)) return;
        long revision = states.get(route).getLong("revision");
        String saved = values(route).getString(FreeTileSnapshot.KEY);
        var actions = FreeTileProfiles.actions(saved);
        java.util.function.Consumer<FreeTileProfiles.Action> choose = action -> {
            String next = action.apply(saved);
            if (next == null) { message(explain("invalid")); return; }
            dialogs.confirm(SettingsCatalog.displayLabel(context, action.title), SettingsCatalog.displayLabel(context, action.message),
                    () -> putChoice(route, FreeTileSnapshot.KEY, next, revision));
        };
        if (embedded != null) embedded.manageTileLayouts(actions, choose);
        else dialogs.choice(SettingsCatalog.displayLabel(context, "布局管理"),
                actions.stream().map(a -> SettingsCatalog.displayLabel(context, a.title)).toArray(String[]::new),
                -1, index -> choose.accept(actions.get(index)));
    }
    private Object buildMaster(SettingsCatalog.Group group) throws ReflectiveOperationException {
        Object master = category("master", null);
        toggle(master, "enabled", SettingsCatalog.displayMasterTitle(context, group), SettingsLayout.displayMasterSummary(context, group),
                value -> put(route, "enabled", value));
        return master;
    }
    private void buildSubpages(List<SettingsCatalog.Item> sceneSetup) throws ReflectiveOperationException {
        Object pages = sceneSetup.isEmpty() ? null : category("pages", null);
        for (SettingsCatalog.Item item : sceneSetup) {
            toggle(pages, item.key(), SettingsCatalog.displayTitle(context, route, item),
                    SettingsCatalog.displayDescription(context, route, item, item.description()), value -> put(route, item.key(), value));
        }
        for (var child : SettingsLayout.children(pageRoute)) {
            if (child.route().equals("cloud_notification_apps") || child.route().equals("icons_order")) continue;
            boolean dockAdvanced = SettingsLayout.DOCK_ADVANCED.equals(child.route());
            if (pages == null) pages = category("pages", dockAdvanced ? null : text(R.string.native_features_category, "功能分类"));
            Object link = jump(pages, "open_" + child.route(), child.displayTitle(context), () -> open(child.route()));
            if (dockAdvanced) host.call(link, "setSummary", child.displaySummary(context));
        }
    }
    private Object category(String key,String title) throws ReflectiveOperationException {
        Object category=host.create(CATEGORY,context);
        host.call(category,"setKey","coloros."+key); host.call(category,"setPersistent",false);
        if(title!=null) host.call(category,"setTitle",title);
        host.call(screen,"addPreference",category); return category;
    }
    private Object preference(Object parent,String type,String key,String title) throws ReflectiveOperationException {
        Object preference=JUMP.equals(type) ? host.summaryJump(context) : NUMBER.equals(type) ? host.numberPreference(context) : host.create(type,context);
        host.call(preference,"setKey",key); host.call(preference,"setTitle",title); host.call(preference,"setPersistent",false);
        try { host.call(preference, "setSingleLineTitle", false); }
        catch (ReflectiveOperationException ignored) { /* Older host preferences use their own title layout. */ }
        host.call(parent,"addPreference",preference); controls.put(key,preference); return preference;
    }
    private Object jump(Object parent,String key,String title,Runnable click) throws ReflectiveOperationException {
        Object preference=preference(parent,JUMP,key,title);
        host.listen(preference,"setOnPreferenceClickListener",args->{ if(active) click.run(); return true; }); return preference;
    }
    private void choice(Object parent, String key, String title, Supplier<EmbeddedSettingsContent.Choice> supplier,
                        Runnable requestMissing) throws ReflectiveOperationException {
        choices.put(key, supplier);
        jump(parent, key, title, () -> {
            var options = supplier.get();
            if (options != null) showChoice(key, title, options);
            else if (requestMissing != null) requestMissing.run();
        });
    }
    private void showChoice(String key, String title, EmbeddedSettingsContent.Choice options) {
        WeakReference<View> bound = choiceAnchors.get(key);
        View anchor = bound == null ? null : bound.get();
        if (anchor == null || !anchor.isAttachedToWindow()) {
            // Retain access on hosts without the preference holder binding hook.
            dialogs.choice(title, options.getOptions().toArray(CharSequence[]::new), options.getSelected(), options.getChoose());
            return;
        }
        var popup = new android.widget.PopupMenu(anchor.getContext(), anchor, android.view.Gravity.END);
        for (int i = 0; i < options.getOptions().size(); i++) popup.getMenu().add(0, i, i, options.getOptions().get(i));
        popup.getMenu().setGroupCheckable(0, true, true);
        if (options.getSelected() >= 0 && options.getSelected() < options.getOptions().size())
            popup.getMenu().getItem(options.getSelected()).setChecked(true);
        popup.setOnMenuItemClickListener(item -> {
            if (active) options.getChoose().accept(item.getItemId());
            return true;
        });
        popup.show();
    }
    private void toggle(Object parent,String key,String title,String summary,Consumer<Boolean> change) throws ReflectiveOperationException {
        Object preference=preference(parent,SWITCH,key,title);
        switchRows.add(preference);
        if(summary!=null) host.call(preference,"setSummary",summary);
        host.listen(preference,"setOnPreferenceChangeListener",args->{
            if(active && args.length>1 && args[1] instanceof Boolean value) change.accept(value);
            return false;
        });
    }
    void start() {
        if(active) return;
        // Retain the acknowledged presentation while reconnecting. Clearing it changes row
        // visibility/heights during the back transition; cached values are read-only until refreshed.
        active=true; int epoch=++generation; freshGroups.clear(); numberPreviews.clear(); readNotices.clear(); simLoaded=false; notice=text(R.string.native_connecting, "正在连接…"); render();
        try {
            Object owner=host.call(fragment,"getActivity");Object list=host.call(fragment,"getListView");
            if(owner instanceof Activity activity && list instanceof ViewGroup group){
                if (hostList != group) {
                    if (hostList != null) releaseView();
                    hostList = group;
                    hostList.addOnAttachStateChangeListener(attachListener);
                }
                if (activity.getIntent().getBooleanExtra(SettingsRoutes.ROUNDED_PAGE_ENTER,false)) {
                    activity.getIntent().removeExtra(SettingsRoutes.ROUNDED_PAGE_ENTER);
                    pageEnter=RoundedPageEnter.begin(activity);
                }
                if (embedded != null) embedded.resume();
                installRestartMenu(activity);
                group.post(()->{
                    if(active && hostList==group && restartMenu==null) { installRestartMenu(activity); renderEmbedded(); }
                });
                attachInsets(embedded == null ? group : embedded.getView(), activity);
                renderEmbedded();
            }
        }catch(ReflectiveOperationException|RuntimeException unavailable){ /* Older host retains its own padding. */ }
        backend=factory.create(context,new SettingsBridgeClient.Listener() {
            public void onConnectionChanged(boolean connected) {
                if(!active || epoch!=generation) return;
                if(connected) { notice=""; refresh(true); }
                else {
                    if ("cloud_media".equals(pageRoute)) dialogs.clear();
                    freshGroups.clear(); states.clear(); numberPreviews.clear(); managementState=null; simLoaded=false; busy.clear(); visibleBusy.clear(); busyTickets.clear();
                    applyLanguage(AppLanguage.SYSTEM_DEFAULT);
                    notice=text(R.string.native_connection_retry, "连接不可用，点按重试。请确认模块已启用。");
                    render();
                }
            }
            public void onChanged() {
                if(!active || epoch!=generation || refreshQueued) return;
                refreshQueued=true;
                main.post(()-> { if(!active || epoch!=generation) return; refreshQueued=false; refresh(false); });
            }
        });
        backend.connect();
    }
    void stop() {
        if (SettingsLayout.SIDE_BACK.equals(pageRoute)) BackGesturePreview.dismiss(hostList);
        finishPageEnter();
        active=false; installerLoading=false; installerChoices=null; generation++; refreshQueued=false; freshGroups.clear(); busy.clear(); numberPreviews.clear(); visibleBusy.clear(); busyTickets.clear(); reading.clear(); readAgain.clear();
        clearInputs(); removeRestartMenu(); if(backend!=null) backend.close(); backend=null; render();
        if(pageInsets!=null)pageInsets.pause();
        if(embedded!=null)embedded.pause();
    }
    void releaseView(){
        if (SettingsLayout.SIDE_BACK.equals(pageRoute)) BackGesturePreview.dismiss(hostList);
        finishPageEnter();
        removeRestartMenu();
        if(pageInsets!=null){pageInsets.close();pageInsets=null;}
        if(embedded!=null){embedded.close();embedded=null;}
        if (hostList != null) hostList.removeOnAttachStateChangeListener(attachListener);
        hostList=null;
        choiceAnchors.clear();
        appEditSnapshot = null;
    }
    void clearInputs() { dialogs.clear(); if(embedded!=null)embedded.clearDialog(); }
    void onEnterAnimationComplete(Activity owner) throws ReflectiveOperationException {
        if (pageEnter != null && host.call(fragment,"getActivity")==owner) finishPageEnter();
    }
    private void finishPageEnter() {
        if (pageEnter != null) {
            pageEnter.finish();
            pageEnter=null;
        }
    }
    void bindNumber(Object preference,android.view.ViewGroup row){
        if (embedded != null) return;
        try {
            String key = (String)host.call(preference, "getKey");
            choiceAnchors.values().removeIf(anchor -> anchor.get() == row);
            if (choices.containsKey(key)) choiceAnchors.put(key, new WeakReference<>(row));
        } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Numeric controls keep their own fallback. */ }
        NativeNumberRow binding=numberRows.get(preference);if(binding!=null)binding.bind(row,host);
    }
    private NativeNumberRow.State numberState(SettingsCatalog.Item item){
        Bundle snapshot=states.get(route);
        Map<String,Object> values=valueMap(route);
        boolean allowed=displayedWritable(route) && SettingsCatalog.controlEnabled(route,item.key(),values) && item.valueEnabled(values);
        return new NativeNumberRow.State(displayedNumber(item),allowed,snapshot==null?-1:snapshot.getLong("revision"));
    }
    private int displayedNumber(SettingsCatalog.Item item){
        // Preserve the gesture's target while the bridge is saving; only the reply confirms it.
        Integer preview=busy.contains(route) ? numberPreviews.get(item.valueKey()) : null;
        return preview==null ? number(route,item.valueKey(),item.valueDefault()) : preview;
    }
    private void saveNumber(SettingsCatalog.Item item,int value,long revision){
        NativeNumberRow.State current=numberState(item);
        if(!current.writable() || !writable(route))return;
        if(current.revision()!=revision){message(explain("conflict"));render();return;}
        if (BackGestureHeight.KEY.equals(item.key())) BackGesturePreview.show(hostList, value);
        numberPreviews.put(item.valueKey(),value);
        put(route,item.valueKey(),value);
    }
    private void retry() {
        if(backend!=null && backend.isConnected()) { notice=""; refresh(true); }
        else { stop(); start(); }
    }
    private void open(String target) {
        if ("icons_styles".equals(target) || "battery".equals(target) || SettingsLayout.TILE_ICONS.equals(target) || SettingsLayout.FOLDERS.equals(target)) {
            // Keep the document grant and bitmap decoding in the module process.
            Intent intent = new Intent().setClassName(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,
                    "dev.howard.colorosenhance.MainActivity").putExtra("group", target)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { context.startActivity(intent); }
            catch (RuntimeException failure) { message(text(R.string.native_page_unavailable, "无法打开此设置页面。")); }
            return;
        }
        Intent intent=SettingsRoutes.intent(context, target);
        if(!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); } catch(RuntimeException failure) { message(text(R.string.native_standalone_required, "无法打开此页面，请使用独立应用。")); }
    }
    private boolean connected() { return active && backend!=null && backend.isConnected(); }
    private List<String> groups() {
        if(!"home".equals(route)) return List.of(route);
        List<String> groups=new ArrayList<>();
        for(SettingsCatalog.Group group:SettingsCatalog.GROUPS) groups.add(group.key());
        groups.add("integration"); return groups;
    }
    private void refresh(boolean requestPhoneStatus) {
        if(!connected()) return;
        for(String group:groups()) read(group);
        if("sim".equals(route)) readSim(requestPhoneStatus);
        if("home".equals(route) || restartFromPage) readManagement();
        if ("installer".equals(pageRoute) && hostList != null) loadInstallers(false);
    }
    private void readManagement() {
        if(!reading.add("management")) { readAgain.add("management"); return; }
        send(command("management_status"),response->{
            reading.remove("management"); boolean current=receiveManagement(response);
            String status=response.getString("status","failed");
            if(!"ok".equals(status)) readNotices.put("management",explain(status));
            else if(current) readNotices.remove("management");
            else if(managementState==null) readNotices.put("management",explain("failed"));
            if(restartFromPage && current && !response.getBoolean("restarting")) {
                restartFromPage=false;
                String message=response.getString("restart_message","");
                if(!message.isBlank())Toast.makeText(context,message,Toast.LENGTH_LONG).show();
            }
            render();
            if(readAgain.remove("management")) readManagement();
        });
    }
    void selectTab(int index) {
        if (index < 0 || index >= SettingsPresentation.tabs(pageRoute).size() || selectedTab == index) return;
        selectedTab = index;
        render();
    }
    private void attachInsets(ViewGroup view, Activity activity) {
        if (pageInsets != null && pageInsets.owns(view)) { pageInsets.resume(); return; }
        if (pageInsets != null) pageInsets.close();
        pageInsets = new NativePageInsets(view, activity.getWindow().getDecorView(), !insetsInitialized);
        insetsInitialized = true;
    }
    private void installRestartMenu(Activity activity) {
        if ("home".equals(pageRoute) || restartMenu != null) return;
        View root=activity.getWindow().getDecorView();
        ArrayDeque<View> views=new ArrayDeque<>();
        views.add(root);
        while(!views.isEmpty()) {
            View view=views.remove();
            if(view.isShown() && view.getClass().getSimpleName().endsWith("Toolbar")) {
                try {
                    if(host.call(view,"getMenu") instanceof Menu menu) {
                        useCompactToolbarTitle(activity,view);
                        restartMenu=menu;
                        return;
                    }
                } catch(ReflectiveOperationException | RuntimeException unavailable) { /* Try the next toolbar. */ }
            }
            if(view instanceof ViewGroup group)
                for(int i=0;i<group.getChildCount();i++) views.add(group.getChildAt(i));
        }
    }
    private void useCompactToolbarTitle(Activity activity, View toolbar) {
        try {
            if (host.call(toolbar,"getNavigationIcon")==null) return;
            String title=activity.getIntent().getStringExtra(":settings:show_fragment_title");
            if (title!=null && !title.isBlank()) host.call(toolbar,"setTitle",title);
            host.call(toolbar,"setTitleTextAppearance",activity,android.R.style.TextAppearance_Material_Widget_ActionBar_Title);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // Older Settings hosts manage their own title.
        }
        try { host.call(toolbar,"setTitleCentered",false); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { /* Android Toolbar already aligns at start. */ }
    }
    private void removeRestartMenu() {
        if(embedded!=null) embedded.detachRestartMenu();
        restartMenu=null;
    }
    private void restartScope(ScopeRestarter.Action action) {
        if(!connected() || restartFromPage) {
            Toast.makeText(context,restartFromPage?text(R.string.native_restarting_scopes, "正在重启作用域…"):text(R.string.native_connect_to_config, "请先连接配置服务。"),Toast.LENGTH_SHORT).show();
            return;
        }
        restartFromPage=true;
        Bundle request=command("restart_scopes"); request.putBoolean("confirmed",true);
        request.putString("action",action.name());
        send(request,response->{
            String status=response.getString("status","failed");
            if("accepted".equals(status)) readManagement();
            else {
                restartFromPage=false;
                Toast.makeText(context,"busy".equals(status)?text(R.string.native_restart_busy, "已有重启任务正在执行。"):explain(status),Toast.LENGTH_LONG).show();
            }
            render();
        });
        render();
    }
    private void renderEmbedded() {
        if (style == null || hostList == null || !hostList.isAttachedToWindow() || !active || embeddedUnavailable) return;
        try {
            Consumer<EmbeddedSettingsContent> draw;
            Bundle cloud = states.get("cloud");
            if ("icons_order".equals(pageRoute)) {
                Bundle icons=states.get("icons");
                var current=dev.howard.colorosenhance.icons.StatusIconConfig.from(valueMap("icons")).order();
                long revision=icons==null?-1:icons.getLong("revision",-1);
                var slots=dev.howard.colorosenhance.icons.StatusIconCatalog.orderingSlots(context);
                draw = target -> target.renderOrder(style, systemAccent, accent, current, slots, revision,
                        displayedWritable("icons"), encoded -> saveIconOrder(encoded,revision,true));
            } else if ("cloud_notification_apps".equals(pageRoute) && cloud != null) {
                if (notificationApp != null && appEditSnapshot == null && displayedWritable("cloud")) appEditSnapshot = cloud;
                Bundle snapshot = notificationApp == null ? cloud : appEditSnapshot;
                if (snapshot == null) return;
                var config = snapshot.getBundle("values");
                var rules = NotificationCloudRules.from(config == null ? Map.of() : asMap(config));
                long revision = snapshot.getLong("revision");
                draw = target -> target.renderPicker(style, systemAccent, accent, notificationApp, rules,
                        displayedWritable("cloud"), this::openNotificationApp, draft -> saveAppDraft(draft, revision));
            } else {
                var groups = embeddedGroups();
                draw = target -> target.render(style, selectedTab, groups, systemAccent, accent);
            }
            if (embedded == null) {
                embedded = EmbeddedSettingsContent.mount(hostList, pageRoute, this::selectTab, draw);
                if (embedded == null) { embeddedUnavailable = true; return; }
                if (context instanceof Activity activity) attachInsets(embedded.getView(), activity);
            } else draw.accept(embedded);
            boolean enabled=connected() && !restartFromPage;
            embedded.renderRestartMenu(pageRoute,restartMenu,!"home".equals(pageRoute)?this::restartScope:null,enabled);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            embeddedUnavailable = true;
            if (embedded != null) {
                if (pageInsets != null) { pageInsets.close(); pageInsets = null; }
                embedded.close();
                embedded = null;
                if (context instanceof Activity activity) attachInsets(hostList, activity);
            }
        }
    }
    List<EmbeddedSettingsContent.Group> embeddedGroups() throws ReflectiveOperationException {
        List<EmbeddedSettingsContent.Group> groups = new ArrayList<>();
        int count = (Integer)host.call(screen, "getPreferenceCount");
        for (int i = 0; i < count; i++) {
            Object category = host.call(screen, "getPreference", i);
            if (!Boolean.TRUE.equals(host.call(category, "isVisible"))) continue;
            List<EmbeddedSettingsContent.Row> rows = new ArrayList<>();
            int size = (Integer)host.call(category, "getPreferenceCount");
            for (int index = 0; index < size; index++) {
                Object row = host.call(category, "getPreference", index);
                if (!Boolean.TRUE.equals(host.call(row, "isVisible"))) continue;
                String key = (String)host.call(row, "getKey");
                String title = Objects.toString(host.call(row, "getTitle"), "");
                String description = Objects.toString(host.call(row, "getSummary"), null);
                var binding = numberRows.get(row);
                if (binding != null) description = binding.item().valueOnly() ? binding.item().description() : null;
                boolean enabled = Boolean.TRUE.equals(host.call(row, "isEnabled"));
                Boolean checked = switchRows.contains(row) ? (Boolean)host.call(row, "isChecked") : null;
                Runnable click = Boolean.TRUE.equals(host.call(row, "isSelectable")) || checked != null ? () -> clickEmbedded(row) : null;
                String setting = key.startsWith("notification_option_") ? key.substring("notification_option_".length()) : key;
                String summary = SettingsPresentation.summary(setting, description);
                String tip = SettingsPresentation.help(setting, description);
                if (ControlCenterConfig.TILE_GLASS.equals(key) && !flag(route, ControlCenterConfig.FREE_EDIT, false)) {
                    summary = description;
                    tip = null;
                } else if (binding != null && binding.item().valueOnly()) {
                    summary = SettingsCatalog.displayDescription(context, route, binding.item(), summary);
                    tip = SettingsCatalog.displayDescription(context, route, binding.item(), tip);
                } else if (!Objects.equals(summary, description)) {
                    // A compact summary may be supplied by SettingsPresentation after the native row was localized.
                    summary = SettingsCatalog.displayLabel(context, summary);
                }
                rows.add(new EmbeddedSettingsContent.Row(key, title, summary, tip, enabled, checked, click, binding,
                        binding == null ? null : binding.snapshot(), choices.containsKey(key) ? choices.get(key).get() : null));
            }
            if (!rows.isEmpty()) groups.add(new EmbeddedSettingsContent.Group((String)host.call(category, "getKey"),
                    Objects.toString(host.call(category, "getTitle"), null), rows));
        }
        return groups;
    }
    private void clickEmbedded(Object row) {
        if (!active) return;
        try { host.call(row, "performClick"); }
        catch (ReflectiveOperationException | RuntimeException error) { message(text(R.string.native_option_unavailable, "此选项暂时无法打开。")); }
    }
    private List<String> accentLabels() {
        return LocalizedText.array(context, R.array.settings_preference_accents, SettingsPresentation.ACCENTS);
    }
    private EmbeddedSettingsContent.Choice styleChoice() {
        return new EmbeddedSettingsContent.Choice(List.of("Miuix", "Material 3"),
                SettingsPresentation.MATERIAL.equals(style) ? 1 : 0, index -> {
                    Bundle request = command("settings_style");
                    request.putString("style", index == 0 ? SettingsPresentation.MIUIX : SettingsPresentation.MATERIAL);
                    managementAction(request);
                });
    }
    private EmbeddedSettingsContent.Choice languageChoice() {
        var labels = Arrays.stream(AppLanguage.values()).map(option -> option.displayLabel(context)).toList();
        return new EmbeddedSettingsContent.Choice(labels, language.ordinal(), index -> {
            Bundle request = command("settings_language");
            request.putString(AppLanguage.KEY, AppLanguage.values()[index].tag());
            managementAction(request);
        });
    }

    private void applyLanguage(AppLanguage selected) {
        LocalizedText.useBridgeLanguage(selected);
        if (selected == language) return;
        language = selected;
        clearInputs();
        if (embedded != null) {
            if (pageInsets != null) { pageInsets.close(); pageInsets = null; }
            embedded.close();
            embedded = null;
        }
        controls.clear();
        numberRows.clear();
        tabCategories.clear();
        itemSections.clear();
        switchRows.clear();
        choices.clear();
        choiceAnchors.clear();
        readNotices.clear();
        notice = "";
        try {
            create();
            if (context instanceof Activity activity && notificationApp == null) {
                var page = SettingsLayout.page(pageRoute);
                activity.setTitle(page == null ? text(R.string.app_name, SettingsRoutes.title(pageRoute)) : page.displayTitle(context));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            notice = text(R.string.language_help, "请重新打开此页面。");
        }
    }
    private void setAccent(boolean system, int value) {
        Bundle request = command("settings_accent");
        request.putBoolean("system", system);
        request.putInt("accent", value);
        managementAction(request);
    }
    private boolean receiveManagement(Bundle response) {
        if(response.containsKey("launcher_visible") && response.containsKey("management_revision")) {
            if(!freshGroups.contains("management") || managementState==null || response.getLong("management_revision")>=managementState.getLong("management_revision")) {
                managementState=new Bundle(response); freshGroups.add("management"); return true;
            }
        } else {managementState=null;freshGroups.remove("management");}
        return false;
    }
    private void managementAction(Bundle request) {
        if(!connected() || !freshGroups.contains("management") || managementState==null || busy.contains("management")) return;
        if("restart_scopes".equals(request.getString("op")) && managementState.getBoolean("restarting")) return;
        beginBusy("management",text(R.string.sim_working, "正在处理…"));
        send(request,response->{
            finishBusy("management"); receiveManagement(response);
            String status=response.getString("status","failed");
            notice=Set.of("ok","accepted","busy").contains(status)?"":explain(status);
            render();
        });
    }
    private void read(String group) {
        if(!reading.add(group)) { readAgain.add(group); return; }
        Bundle request=command("snapshot"); request.putString("group",group);
        send(request,response->{
            reading.remove(group);
            boolean current=receiveConfig(group,response);
            String status=response.getString("status","failed");
            if(!"ok".equals(status)) readNotices.put(group,explain(status));
            else if(current) readNotices.remove(group);
            render();
            if(readAgain.remove(group)) read(group);
        });
    }
    private boolean receiveConfig(String group,Bundle response) {
        Bundle previous=freshGroups.contains(group)?states.get(group):null;
        if(response.containsKey("revision") && response.getBundle("values")!=null) {
            if(previous==null || response.getLong("revision")>=previous.getLong("revision")) {
                states.put(group,new Bundle(response)); freshGroups.add(group); return true;
            }
        } else {states.remove(group);freshGroups.remove(group);}
        return false;
    }
    private boolean writable(String group) {
        Bundle state=states.get(group);
        return connected() && freshGroups.contains(group) && !busy.contains(group) && state!=null && state.getBoolean("writable");
    }
    private boolean displayedWritable(String group) {
        Bundle state=states.get(group);
        return connected() && freshGroups.contains(group) && !visibleBusy.contains(group) && state!=null && state.getBoolean("writable");
    }
    private Bundle values(String group) { Bundle state=states.get(group); return state==null ? null : state.getBundle("values"); }
    private boolean flag(String group,String key,boolean fallback) { Bundle values=values(group); return values==null ? fallback : values.getBoolean(key,fallback); }
    private int number(String group,String key,int fallback) { Bundle values=values(group); return values==null ? fallback : values.getInt(key,fallback); }
    private void put(String group,String key,Object value) {
        if(!writable(group)) return;
        Bundle request=command("put"); request.putString("group",group); request.putString("key",key);
        request.putLong("revision",states.get(group).getLong("revision"));
        if(value instanceof Boolean v) request.putBoolean("value",v);
        else if(value instanceof String v)request.putString("value",v);else request.putInt("value",(Integer)value);
        write(group,request);
    }
    private void loadInstallers(boolean show) {
        if (installerLoading || installerChoices != null || !connected()) return;
        installerLoading = true;
        send(command("installer_choices"), response -> {
            installerLoading = false;
            String[] packages = response.getStringArray("packages"), labels = response.getStringArray("labels");
            if (!"ok".equals(response.getString("status")) || packages == null || labels == null || packages.length != labels.length) {
                if (show) message(text(R.string.native_installer_list_unavailable, "无法读取安装器列表，请重试。"));
                return;
            }
            installerChoices = response;
            render();
            var options = installerChoice();
            if (show && options != null) showChoice("target_package", text(R.string.settings_choose_installer, "选择安装器"), options);
        });
    }
    private EmbeddedSettingsContent.Choice installerChoice() {
        if (installerChoices == null || values("installer") == null) return null;
        long revision = states.get("installer").getLong("revision");
        String selected = values("installer").getString("target_package", "");
        String[] packages = installerChoices.getStringArray("packages");
        var labels = new ArrayList<String>();
        labels.add(text(R.string.appearance_follow_system, "跟随系统"));
        labels.addAll(Arrays.asList(installerChoices.getStringArray("labels")));
        int checked = Arrays.asList(packages).indexOf(selected) + 1;
        return new EmbeddedSettingsContent.Choice(labels, checked, index ->
                putChoice("installer", "target_package", index == 0 ? "" : packages[index - 1], revision));
    }
    private EmbeddedSettingsContent.Choice bluetoothChoice() {
        if (values("icons") == null) return null;
        long revision = states.get("icons").getLong("revision");
        var config = dev.howard.colorosenhance.icons.StatusIconConfig.from(valueMap("icons"));
        return new EmbeddedSettingsContent.Choice(SettingsCatalog.displayLabels(context,
                Arrays.asList(dev.howard.colorosenhance.icons.StatusIconConfig.BLUETOOTH_LABELS)),
                config.bluetoothMode(), index -> putChoice("icons", "bluetooth_mode", index, revision));
    }
    private void putChoice(String group, String key, Object value, long revision) {
        if (!writable(group)) return;
        if (states.get(group).getLong("revision") != revision) { message(explain("conflict")); return; }
        put(group, key, value);
    }
    private void editNavigationColor(NavigationAppearance.ColorOption option) {
        if (!writable(route) || (!"dock".equals(route) && !flag(route, NavigationAppearance.ENABLED, false))) return;
        long revision = states.get(route).getLong("revision");
        String value = NavigationAppearance.storedColor(valueMap(route), option.key());
        java.util.function.Consumer<String> save = color -> putChoice(route, option.key(), color, revision);
        if (embedded != null) embedded.editNavigationColor(option, value, save);
        else dialogs.handleColor(option, value, save);
    }
    private void editIconOrder(){
        if(!writable("icons"))return;
        if(embedded!=null && !"icons_order".equals(pageRoute)){open("icons_order");return;}
        long revision=states.get("icons").getLong("revision");
        var config=dev.howard.colorosenhance.icons.StatusIconConfig.from(valueMap("icons"));
        var slots=dev.howard.colorosenhance.icons.StatusIconCatalog.orderingSlots(context);
        dialogs.iconOrder(config.order(),slots,encoded->saveIconOrder(encoded,revision,false));
    }
    private void saveIconOrder(String encoded,long revision,boolean finish){
        if(!writable("icons"))return;
        Bundle request=command("put");request.putString("group","icons");
        request.putString("key",dev.howard.colorosenhance.icons.IconOrder.KEY);
        request.putString("value",encoded);request.putLong("revision",revision);
        write("icons",request,status->{
            if(finish && "ok".equals(status) && context instanceof Activity activity)activity.finish();
        });
    }
    private void buildNotificationOptions() throws ReflectiveOperationException {
        var categories = new LinkedHashMap<String, Object>();
        for (var option : dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL) {
            int tab = SettingsPresentation.notificationTab(option.section(), option.key());
            String section = option.section();
            String categoryKey = "notification_" + section + ":" + tab;
            Object parent = categories.get(categoryKey);
            if (parent == null) {
                parent = category(categoryKey, tab == 1 && "原通知处理".equals(section)
                        ? text(R.string.settings_notification_card_locations, "显示位置") : SettingsCatalog.displayLabel(context, section));
                categories.put(categoryKey, parent);
                tabCategories.put(parent, tab);
            }
            if ("original".equals(option.key()))
                jump(parent, "manage_folders", text(R.string.folder_manage, "管理收纳夹"), () -> open(SettingsLayout.FOLDERS));
            String key = "notification_option_" + option.key();
            String title = SettingsCatalog.displayLabel(context, option.title());
            if (option.toggle()) toggle(parent, key, title, SettingsCatalog.displayLabel(context, option.summary()), checked -> {
                var rules = dev.howard.colorosenhance.notifications.NotificationCloudRules.from(valueMap("cloud"));
                put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY, option.change(rules, checked ? 1 : 0).encode());
            });
            else choice(parent, key, title, () -> {
                if (values("cloud") == null) return null;
                var rules = NotificationCloudRules.from(valueMap("cloud"));
                long revision = states.get("cloud").getLong("revision");
                return new EmbeddedSettingsContent.Choice(SettingsCatalog.displayLabels(context, option.labels()), option.selection(rules), index ->
                        saveNotificationRules(option.change(rules, index).encode(), revision));
            }, null);
            if (option.key().equals("denylist")) jump(parent, "notification_apps", text(R.string.settings_choose_apps, "选择应用"), this::editNotificationRules);
        }
        Object exceptions = category("notification_exceptions", text(R.string.native_channel_exceptions, "应用与渠道例外"));
        tabCategories.put(exceptions, 0);
        jump(exceptions, "notification_channels", text(R.string.page_cloud_notification_apps_title, "逐应用设置"), () -> open("cloud_notification_apps"));
        Object help = jump(exceptions, "notification_help", text(R.string.native_channel_instructions, "渠道获取与处理规则"), () -> { });
        host.call(help, "setSummary", text(R.string.native_channel_help, "选择应用后可查询渠道名称与 ID。应用尚未创建渠道时，可先发一条通知再刷新。静默通知按系统重要程度分类。系统关键提醒、已有流体云和媒体通知沿用系统处理。通知转成的卡片只在解锁后自动弹出。"));
        host.call(help, "setSelectable", false);
        jump(exceptions, "notification_test", text(R.string.settings_notification_self_test, "发送模块自测通知"), () -> context.startActivity(new android.content.Intent()
                .setClassName(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,
                        "dev.howard.colorosenhance.notifications.NotificationTestActivity").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)));
    }
    private void saveNotificationRules(String encoded, long revision) {
        saveNotificationRules(encoded, revision, status -> {});
    }
    private void saveNotificationRules(String encoded, long revision, Consumer<String> complete) {
        if (!writable("cloud")) return;
        Bundle request = command("put"); request.putString("group", "cloud");
        request.putString("key", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY);
        request.putString("value", encoded); request.putLong("revision", revision); write("cloud", request, complete);
    }
    private void editNotificationRules() {
        if (!writable("cloud")) return;
        long revision = states.get("cloud").getLong("revision");
        var rules = NotificationCloudRules.from(valueMap("cloud"));
        if (embedded != null) embedded.chooseNotificationApps(rules, encoded -> saveNotificationRules(encoded, revision));
        else dialogs.notificationRules(rules, encoded -> saveNotificationRules(encoded, revision));
    }
    private void openNotificationApp(String pkg) {
        Intent intent = SettingsRoutes.notificationApp(pkg, NotificationAppLabels.label(context, pkg));
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch (RuntimeException failure) { message(text(R.string.native_app_settings_unavailable, "无法打开此应用设置。")); }
    }
    private void openStandaloneNotificationApps() {
        Intent intent = new Intent().setClassName(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,
                "dev.howard.colorosenhance.MainActivity").putExtra("group", "cloud_notification_apps")
                .putExtra(dev.howard.colorosenhance.MainActivity.NOTIFICATION_APP, notificationApp)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    private void saveAppDraft(NotificationCloudRules draft, long revision) {
        try {
            saveNotificationRules(draft.encode(), revision, status -> {
                if (!"ok".equals(status)) {
                    if ("conflict".equals(status)) {
                        appEditSnapshot = null;
                        render();
                    }
                    showAppDraftMessage(explain(status));
                    return;
                }
                try { if (host.call(fragment, "getActivity") instanceof Activity owner) owner.finish(); }
                catch (ReflectiveOperationException unavailable) { showAppDraftMessage(text(R.string.native_settings_saved, "设置已保存")); }
            });
        } catch (IllegalArgumentException exceeded) {
            showAppDraftMessage(text(R.string.native_too_many_channels, "规则过多，请减少所选渠道后重试。"));
        }
    }
    private void showAppDraftMessage(String value) {
        android.widget.Toast.makeText(context, value, android.widget.Toast.LENGTH_LONG).show();
    }
    private void editWaveBands() {
        Map<String,Object> values = valueMap(route);
        if (!writable(route) || !SettingsCatalog.controlEnabled(route, MediaWaveBands.KEY, values)) return;
        long revision = states.get(route).getLong("revision");
        MediaWaveBands bands = MediaWaveBands.from(values);
        dialogs.waveBands(bands, encoded -> {
            if (!writable(route)) return;
            if (states.get(route).getLong("revision") != revision) {
                message(explain("conflict"));
                return;
            }
            if (SettingsCatalog.controlEnabled(route, MediaWaveBands.KEY, valueMap(route))) {
                put(route, MediaWaveBands.keyFor(bands.count()), encoded);
            }
        });
    }
    private void resetWave() {
        if (!writable(route) || !SettingsCatalog.controlEnabled(route, MediaWaveBands.KEY, valueMap(route))) return;
        Bundle request = command("reset_wave");
        request.putString("group", route);
        request.putLong("revision", states.get(route).getLong("revision"));
        write(route, request);
    }
    private void confirmReset(String group) {
        if(!writable(group))return;
        long revision=states.get(group).getLong("revision");
        dialogs.confirm(text(R.string.settings_reset_group, "恢复本组默认设置"),text(R.string.native_reset_help, "本组总开关将关闭，其余参数恢复默认值。"),()->reset(group,revision));
    }
    private void reset(String group,long revision) {
        if(!writable(group)) return;
        if(states.get(group).getLong("revision")!=revision){message(explain("conflict"));return;}
        Bundle request=command("reset"); request.putString("group",group); request.putLong("revision",revision); write(group,request);
    }
    private void write(String group,Bundle request) {
        write(group, request, status -> {});
    }
    private void write(String group,Bundle request,Consumer<String> complete) {
        beginBusy(group,text(R.string.native_saving, "正在保存…"));
        send(request,response->{
            finishBusy(group);
            String status=response.getString("status","failed");
            notice="ok".equals(status) ? "" : explain(status);
            receiveConfig(group,response); render();
            complete.accept(status);
        });
    }
    private void beginBusy(String group,String message) {
        busy.add(group);
        long ticket=++nextBusyTicket; busyTickets.put(group,ticket);
        int epoch=generation;
        // Serialize immediately, but avoid a whole-page disabled/enabled flash for fast replies.
        main.postDelayed(()->{
            if(!active || epoch!=generation || !Objects.equals(busyTickets.get(group),ticket)) return;
            visibleBusy.add(group); notice=message; render();
        },250);
    }
    private void finishBusy(String group) {
        busy.remove(group); visibleBusy.remove(group); busyTickets.remove(group);
        if(route.equals(group))numberPreviews.clear();
    }
    private void readSim(boolean phone) {
        if(!reading.add(SIM_CARDS)) { readAgain.add(SIM_CARDS); return; }
        Bundle request=command("sim_status"); request.putBoolean("refresh",phone);
        send(request,response->{
            reading.remove(SIM_CARDS); receiveSim(response); render();
            if(readAgain.remove(SIM_CARDS)) readSim(false);
        });
    }
    private void simAction(Bundle request) {
        if(!connected() || !simLoaded || busy.contains(SIM_CARDS)) return;
        beginBusy(SIM_CARDS,text(R.string.sim_working, "正在处理…"));
        send(request,response->{ finishBusy(SIM_CARDS); receiveSim(response); render(); });
    }
    private void receiveSim(Bundle response) {
        String status=response.getString("status","failed");
        simLoaded=("ok".equals(status)||"accepted".equals(status)) && response.getBundle("slot0")!=null && response.getBundle("slot1")!=null;
        if(simLoaded) { simState=new Bundle(response); notice=response.getString("message",""); }
        else notice=explain(status);
    }
    private void send(Bundle request,Consumer<Bundle> reply) {
        int epoch=generation;
        backend.request(request,response->{
            if(!active || epoch!=generation) return;
            if (response != null && response.containsKey("settings_style")) {
                style = SettingsPresentation.style(response.getString("settings_style"));
                systemAccent = response.getBoolean("settings_system_accent", true);
                accent = SettingsPresentation.accentIndex(response.getInt("settings_accent", 0));
                AppLanguage selected = AppLanguage.validated(response.get(AppLanguage.KEY));
                applyLanguage(selected == null ? AppLanguage.SYSTEM_DEFAULT : selected);
            }
            reply.accept(response==null ? failed() : response);
        });
    }
    private void render() {
        if(screen==null) return;
        try {
            String state=notice;
            if(state.isEmpty() && !readNotices.isEmpty()) state=readNotices.values().iterator().next();
            if(state.isEmpty()) state=connected() ? text(R.string.native_synced, "设置与独立应用同步") : text(R.string.native_disconnected, "连接已断开，点按重试。");
            summary(statusRow,state);
            if("home".equals(route)) {
                summary(controls.get("settings_style"), style == null ? text(R.string.native_reading, "正在读取…") :
                        SettingsPresentation.MATERIAL.equals(style) ? "Material 3" : "Miuix");
                boolean appearanceReady = style != null && displayedWritable("integration");
                enabled("settings_style", appearanceReady);
                checked("settings_system_accent", systemAccent);
                enabled("settings_system_accent", appearanceReady);
                visible("settings_accent", !systemAccent);
                enabled("settings_accent", appearanceReady);
                summary(controls.get("settings_accent"), accentLabels().get(accent));
                checked("integration.show_entry",flag("integration","show_entry",true)); enabled("integration.show_entry",displayedWritable("integration"));
                boolean managementReady=connected() && freshGroups.contains("management") && managementState!=null && !visibleBusy.contains("management");
                enabled(AppLanguage.KEY, managementReady);
                summary(controls.get(AppLanguage.KEY), language.displayLabel(context));
                checked("launcher_visible",managementState==null || managementState.getBoolean("launcher_visible"));
                enabled("launcher_visible",managementReady);
                enabled("restart_scopes",managementReady && !managementState.getBoolean("restarting"));
                summary(controls.get("restart_scopes"),managementState==null?readNotices.getOrDefault("management",text(R.string.native_reading, "正在读取…")):
                        managementState.getString("restart_message","").isEmpty()
                                ? LocalizedText.fromModule(context, R.string.settings_scope_root_required, "%1$s · 需要 root",
                                        ScopeRestarter.Action.STANDARD.targetSummary(context))
                                : managementState.getString("restart_message"));
            } else {
                boolean writable=displayedWritable(route);
                checked("enabled",flag(route,"enabled",false)); enabled("enabled",writable);
                if ("sim".equals(route)) renderSim();
                if (NavigationFollowModule.GROUP.equals(pageRoute) || SettingsLayout.DOCK_ADVANCED.equals(pageRoute)) {
                    boolean dock = SettingsLayout.DOCK_ADVANCED.equals(pageRoute);
                    boolean appearance = dock || flag(route, NavigationAppearance.ENABLED, false);
                    Map<String,Object> values = valueMap(route);
                    for (var option : dock ? DockConfig.COLORS : NavigationAppearance.COLORS) {
                        visible(option.key(), appearance);
                        enabled(option.key(), writable && appearance);
                        summary(controls.get(option.key()), SettingsCatalog.displayLabel(context, DockConfig.colorLabel(option.key(),
                                NavigationAppearance.storedColor(values, option.key()))));
                    }
                }
                if("installer".equals(route)) {
                    enabled("target_package",writable);
                    Bundle stateBundle=states.get(route);
                    summary(controls.get("target_package"),stateBundle==null?text(R.string.native_reading, "正在读取…"):stateBundle.getString("target_label",text(R.string.native_default_installer, "未选择 · 跟随系统")));
                }
                if("icons".equals(route)) {
                    enabled("edit_order",writable);
                    summary(controls.get("edit_order"),text(R.string.settings_apply_icon_order_help, "开启上方开关后应用排序。"));
                    enabled("bluetooth_mode",writable && flag(route,"enabled",false));
                    int mode=dev.howard.colorosenhance.icons.StatusIconConfig.from(valueMap(route)).bluetoothMode();
                    summary(controls.get("bluetooth_mode"),SettingsCatalog.displayLabel(context,
                            dev.howard.colorosenhance.icons.StatusIconConfig.BLUETOOTH_LABELS[mode]));
                }
                if(pageRoute.equals("cloud_scenes"))visible("open_cloud_landscape",!flag(route,"landscape_follow_portrait",false));
                if (ControlCenterConfig.GROUP.equals(pageRoute)) {
                    visible("manage_tile_layouts", flag(route, ControlCenterConfig.FREE_EDIT, false));
                    enabled("manage_tile_layouts", writable && flag(route, "enabled", false));
                }
                for(SettingsCatalog.Item item:SettingsLayout.items(context,pageRoute)) {
                    Map<String,Object> values=valueMap(route);
                    boolean masterEnabled=SettingsCatalog.controlEnabled(route,item.key(),values);
                    if(!item.valueOnly())checked(item.key(),item.checked(values));
                    visible(item.key(),item.visible(values));
                    enabled(item.key(),writable && masterEnabled);
                    var options = SettingsCatalog.displayLabels(context, item.options());
                    if (!options.isEmpty()) {
                        String selected = options.get(item.selectedOption(values));
                        if (NavigationFollowModule.BACK_MATERIAL.equals(item.key())) selected += "\n" + SettingsCatalog.displayLabel(context, SettingsCatalog.SIDE_BACK_HINT);
                        summary(controls.get(item.key()), selected);
                        if (NavigationLongPress.ACTION.equals(item.key())) {
                            String help = NavigationLongPress.help(item.selectedOption(values));
                            visible("assistant_settings", help != null);
                            if (help != null) summary(controls.get("assistant_settings"), SettingsCatalog.displayLabel(context, help));
                        }
                        continue;
                    }
                    summary(controls.get(item.key()),SettingsCatalog.displayDescription(context, route, item, item.summary(values)));
                    if(item.adjustable()) {
                        visible(item.valueKey(),item.visible(values));
                        enabled(item.valueKey(),writable && masterEnabled && item.valueEnabled(values));
                        String description = item.valueOnly() && item.description() != null
                                ? SettingsCatalog.displayDescription(context, route, item, item.description()) + "\n" : "";
                        summary(controls.get(item.valueKey()), description + NativeDialogs.format(displayedNumber(item),item.divisor())+" "+SettingsCatalog.displayLabel(context, item.unit()));
                    }
                }
                if ("cloud_media".equals(pageRoute)) {
                    Map<String,Object> values = valueMap(route);
                    boolean waveVisible = flag(route, "realtime_media_wave", false);
                    boolean waveWritable = writable && SettingsCatalog.controlEnabled(route, MediaWaveBands.KEY, values);
                    visible(MediaWaveBands.KEY, waveVisible);
                    enabled(MediaWaveBands.KEY, waveWritable);
                    summary(controls.get(MediaWaveBands.KEY), SettingsCatalog.waveBandsSummary(context, MediaWaveBands.from(values)));
                    visible("reset_wave", waveVisible);
                    enabled("reset_wave", waveWritable);
                    summary(controls.get("reset_wave"), SettingsCatalog.displayLabel(context, SettingsCatalog.WAVE_RESET_HELP));
                }
                if ("cloud_notifications".equals(pageRoute)) {
                    var rules = dev.howard.colorosenhance.notifications.NotificationCloudRules.from(valueMap("cloud"));
                    for (var option : dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL) {
                        String key = "notification_option_" + option.key(); enabled(key, writable && option.available(rules));
                        if (option.toggle()) checked(key, option.selection(rules) == 1);
                        summary(controls.get(key), SettingsCatalog.displayLabel(context, option.description(rules)));
                    }
                    Object folders = controls.get("manage_folders");
                    if (folders != null) {
                        setVisible(folders, rules.original() == NotificationCloudRules.Original.COLLECT);
                        summary(folders, dev.howard.colorosenhance.notifications.NotificationFolders.from(valueMap("cloud")).hint(context));
                    }
                    enabled("notification_apps", writable); enabled("notification_channels", writable);
                    boolean denylist = rules.denylist();
                    int count = denylist ? rules.denied().size() : rules.allowed().size();
                    summary(controls.get("notification_apps"), LocalizedText.quantity(context,
                            denylist ? R.plurals.settings_denylisted_apps : R.plurals.settings_allowlisted_apps,
                            count, (denylist ? "黑名单 · " : "白名单 · ") + count + " 个应用"));
                }
                for(NativeNumberRow row:numberRows.values())row.update();
                var tabs = SettingsCatalog.displayLabels(context, SettingsPresentation.tabs(pageRoute));
                if (!tabs.isEmpty()) summary(controls.get("feature_tabs"), tabs.get(selectedTab));
                for (var entry : tabCategories.entrySet()) {
                    setVisible(entry.getKey(), entry.getValue() == selectedTab &&
                            (!"cloud_media".equals(pageRoute) || entry.getValue() == 0 || flag(route, "realtime_media_wave", false)));
                }
                SettingsCatalog.Group group = SettingsCatalog.find(route, context);
                for (var entry : itemSections.entrySet()) {
                    Integer tab = tabCategories.get(entry.getKey());
                    boolean activeTab = tab == null || tab == selectedTab;
                    setVisible(entry.getKey(), activeTab && SettingsCatalog.sectionVisible(group, entry.getValue(), valueMap(route)));
                }
                if(!"sim".equals(route)) enabled("reset",writable);
            }
            renderEmbedded();
        } catch(ReflectiveOperationException | RuntimeException failure) { Toast.makeText(context,text(R.string.native_controls_unavailable, "此系统版本的设置控件不可用，请使用独立应用。"),Toast.LENGTH_LONG).show(); }
    }
    private void renderSim() throws ReflectiveOperationException {
        boolean available=connected() && simLoaded && !visibleBusy.contains(SIM_CARDS);
        boolean anyClear=false,anyBusy=false;
        for(int slot=0;slot<2;slot++) {
            Bundle data=simState==null ? null : simState.getBundle("slot"+slot);
            boolean busy=data!=null && data.getBoolean("busy"); anyBusy|=busy;
            String summary=data==null ? text(R.string.native_reading, "正在读取…") : data.getString("message");
            if(summary==null || summary.isEmpty()) summary=data==null ? text(R.string.native_reading, "正在读取…") : data.getString("summary","");
            if(data!=null && data.getBoolean("pending")) summary+="\n"+text(R.string.native_sim_pending_warning, "首次导入完成前请勿换卡或交换卡槽。");
            if(busy) summary+="\n"+text(R.string.sim_working, "正在处理…");
            summary(controls.get("slot"+slot+".status"),summary);
            checked("slot"+slot+".enabled",data!=null && data.getBoolean("enabled"));
            enabled("slot"+slot+".enabled",available && !busy && data!=null && data.getBoolean("can_toggle"));
            host.call(controls.get("slot"+slot+".save"), "setTitle",
                    simPinAction(data != null && data.getBoolean("can_clear")));
            enabled("slot"+slot+".save",available && !busy);
            boolean canClear=data!=null && data.getBoolean("can_clear"); anyClear|=canClear;
            enabled("slot"+slot+".clear",available && !busy && canClear);
        }
        enabled("sim_clear_all",available && anyClear && !anyBusy);
    }
    private void checked(String key,boolean value) throws ReflectiveOperationException {
        Object control=controls.get(key);
        if(control==null)return;
        if(Boolean.TRUE.equals(host.call(control,"isChecked"))!=value) host.call(control,"setChecked",value);
    }
    private void enabled(String key,boolean value) throws ReflectiveOperationException {
        Object control=controls.get(key);
        if(control==null)return;
        if(Boolean.TRUE.equals(host.call(control,"isEnabled"))!=value) host.call(control,"setEnabled",value);
    }
    private void visible(String key,boolean value) throws ReflectiveOperationException {
        Object control=controls.get(key);
        if(control==null)return;
        setVisible(control, value);
    }
    private void setVisible(Object control, boolean visible) throws ReflectiveOperationException {
        if(Boolean.TRUE.equals(host.call(control,"isVisible")) != visible) host.call(control,"setVisible",visible);
    }
    private void summary(Object control,String value) throws ReflectiveOperationException {
        if(control==null)return;
        if(!android.text.TextUtils.equals((CharSequence)host.call(control,"getSummary"),value)) host.call(control,"setSummary",value);
    }
    private Map<String,Object> valueMap(String group) {
        Bundle values=values(group);
        return values==null ? Map.of() : asMap(values);
    }
    private static Map<String,Object> asMap(Bundle values) {
        Map<String,Object> result=new HashMap<>();
        for(String key:values.keySet()) result.put(key,values.get(key));
        return result;
    }
    private void message(String message) { notice=message; render(); }
    private static Bundle command(String op) { Bundle request=new Bundle(); request.putString("op",op); return request; }
    private static Bundle failed() { Bundle result=new Bundle(); result.putString("status","failed"); return result; }
    private String simPinAction(boolean configured) {
        return text(SlotPresentation.pinActionTitleResource(configured), SlotPresentation.pinActionTitle(configured));
    }

    private String text(int resource, String fallback) {
        return LocalizedText.fromModule(context, resource, fallback);
    }

    private String explain(String status) {
        return switch(status) {
            case "conflict" -> text(R.string.native_conflict, "配置已在另一页面更改，已读取最新值，请重新操作。");
            case "uncertain" -> text(R.string.native_uncertain, "保存状态未确认，已暂停修改；请重新连接配置服务后重试。");
            case "timeout" -> text(R.string.native_timeout, "处理超时，结果未确认。点按刷新后检查实际状态。");
            case "unavailable" -> text(R.string.native_unavailable, "配置服务不可用，点按重试。请确认模块已启用。");
            case "invalid" -> text(R.string.native_invalid, "设置参数无效，未保存。");
            default -> text(R.string.native_failed, "操作未完成，请刷新后检查状态。");
        };
    }
}
