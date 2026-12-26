package dev.howard.colorosenhance.settings;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import java.util.Set;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsLayout;
public final class SettingsRoutes {
    public static final String FRAGMENT = "com.coui.appcompat.preference.COUIPreferenceFragment";
    public static final String MARKER = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".embedded";
    public static final String ROUTE = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".route";
    static final String ROUNDED_PAGE_ENTER = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".rounded_page_enter";
    private static final String SOURCE_APP = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".notification_app";
    private static final Set<String> ROUTES = dev.howard.colorosenhance.SettingsLayout.routes();
    public static final String RESET_TITLE = "恢复全部默认设置";
    public static final String RESET_ACTION = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".review_reset";

    public static void openBackup(Context context) {
        openSettingsTools(context, false);
    }
    public static void openReset(Context context) {
        openSettingsTools(context, true);
    }
    private static void openSettingsTools(Context context, boolean reset) {
        Intent intent = new Intent().setClassName(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,
                "dev.howard.colorosenhance.SettingsBackupActivity");
        if (reset) intent.setAction(RESET_ACTION);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch (RuntimeException unavailable) {
            Toast.makeText(context, SettingsCatalog.displayLabel(context, reset ? "暂时无法打开重置页面。" : "暂时无法打开设置备份与恢复。"), Toast.LENGTH_SHORT).show();
        }
    }
    public static void openAssistantSettings(Context context) {
        for (String action : new String[]{android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS,
                android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS}) {
            Intent intent = new Intent(action);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { context.startActivity(intent); return; }
            catch (android.content.ActivityNotFoundException | SecurityException unavailable) { /* Try default apps. */ }
        }
        Toast.makeText(context, SettingsCatalog.displayLabel(context, "请在系统设置的默认应用中选择数字助理。"), Toast.LENGTH_SHORT).show();
    }
    public static void openNavigationInsetRules(Context context) {
        Intent intent = new Intent().setClassName(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,
                "dev.howard.colorosenhance.NavigationInsetRulesActivity");
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch (RuntimeException unavailable) {
            Toast.makeText(context, SettingsCatalog.displayLabel(context, "暂时无法打开留白规则。"), Toast.LENGTH_SHORT).show();
        }
    }
    public static Intent intent(String route) {
        return intent(route, null, null);
    }
    public static Intent intent(Context context, String route) {
        String canonical = SettingsLayout.canonicalRoute(route);
        var page = SettingsLayout.page(canonical);
        String title = page == null ? dev.howard.colorosenhance.LocalizedText.fromModule(
                context, dev.howard.colorosenhance.R.string.app_name, title(canonical)) : page.displayTitle(context);
        return intent(canonical, null, title);
    }
    public static Intent notificationApp(String pkg, String label) {
        if (!dev.howard.colorosenhance.notifications.NotificationCloudRules.validPackage(pkg))
            throw new IllegalArgumentException("Unknown notification app");
        return intent("cloud_notification_apps", pkg, label);
    }
    static String appPackage(Bundle args) {
        if (!"cloud_notification_apps".equals(route(args))) return null;
        Object source = args.get(SOURCE_APP);
        return source instanceof String pkg
                && dev.howard.colorosenhance.notifications.NotificationCloudRules.validPackage(pkg) ? pkg : null;
    }
    private static Intent intent(String route, String pkg, String label) {
        route = SettingsLayout.canonicalRoute(route);
        if (!ROUTES.contains(route)) throw new IllegalArgumentException("Unknown settings page");
        Bundle args = new Bundle(); args.putBoolean(MARKER,true); args.putString(ROUTE,route);
        if (pkg != null) args.putString(SOURCE_APP, pkg);
        return new Intent().setClassName("com.android.settings","com.android.settings.SubSettings")
                .putExtra(":settings:show_fragment",FRAGMENT)
                .putExtra(":settings:show_fragment_args",args)
                .putExtra(ROUNDED_PAGE_ENTER, !"home".equals(route))
                .putExtra(":settings:show_fragment_title",label == null ? title(route) : label);
    }
    public static boolean accepts(String fragment,Intent intent) {
        try {
            return FRAGMENT.equals(fragment) && intent != null && intent.getComponent() != null
                    && "com.android.settings".equals(intent.getComponent().getPackageName())
                    && "com.android.settings.SubSettings".equals(intent.getComponent().getClassName())
                    && FRAGMENT.equals(intent.getStringExtra(":settings:show_fragment"))
                    && route(intent.getBundleExtra(":settings:show_fragment_args")) != null;
        } catch (RuntimeException error) { return false; }
    }
    public static String route(Bundle arguments) {
        try {
            if (arguments == null || !Boolean.TRUE.equals(arguments.get(MARKER))) return null;
            Object route = arguments.get(ROUTE);
            if (!(route instanceof String value)) return null;
            String target = SettingsLayout.canonicalRoute(value);
            return ROUTES.contains(target) ? target : null;
        } catch (RuntimeException error) { return null; }
    }
    public static String title(String route) {
        var page=dev.howard.colorosenhance.SettingsLayout.page(route);
        if(page!=null)return page.title();
        SettingsCatalog.Group group = SettingsCatalog.find(route);
        return group != null ? group.title() : dev.howard.colorosenhance.BuildConfig.MODULE_NAME;
    }
}
