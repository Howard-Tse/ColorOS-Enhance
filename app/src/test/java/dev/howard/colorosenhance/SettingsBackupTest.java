package dev.howard.colorosenhance;

import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.navigation.NavigationInsetRules;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.notifications.NotificationCloudPolicy;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.lsposed.fluidcloud.CapsuleSize;
import dev.lsposed.fluidcloud.MediaWaveBands;
import dev.lsposed.fluidcloud.NotificationAutoHideOptions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static dev.howard.colorosenhance.SettingsBackup.ImportMode.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class SettingsBackupTest {
    @Test public void bothTileProfilesAndSelectionRoundTripTogether() {
        String text="v4|2:3=11:v3|g0=0|ra=0|sa=21|b=2|hb=1;4:b=1:v2|a=0|sa=22|3=16";
        var values=Map.<String,Object>of("free_edit",true,"free_layout",text,"free_landscape_mode",2);
        var plan=SettingsBackup.decode(SettingsBackup.encode(Map.of("control_center",values),
                Set.of("control_center"),List.of()));
        assertTrue(plan.issues().toString(),plan.issues().isEmpty());
        values.forEach((key,value)->assertEquals(value,plan.groups().get("control_center").get(key)));
    }
    @Test public void sideBackHeightSurvivesBackupWithTheHandleDisabledAndIndicatorHidden() {
        var values = Map.<String, Object>of("enabled", false, "side_back_material", 3, "side_back_height_percent", 39);
        var plan = SettingsBackup.decode(SettingsBackup.encode(Map.of("navigation", values),
                Set.of("navigation"), List.of()));
        assertTrue(plan.issues().toString(), plan.issues().isEmpty());
        values.forEach((key, value) -> assertEquals(value, plan.groups().get("navigation").get(key)));
    }

    @Test public void desktopGlassBackupKeepsDockIndependent() {
        Map<String,Object> saved = new java.util.HashMap<>(Map.of("enabled",true,"search_glass_style",3,"search_glass_refraction",125,
                "search_glass_softness",63,"search_glass_tint",35,
                "folder_glass",true,"open_folder_glass",false,"icon_glass_rim",false,"widget_glass_rim",true,"suggest_glass",true));
        saved.put("folder_icon_glass_rim",true);
        var plan = SettingsBackup.decode(SettingsBackup.encode(Map.of("desktop_glass",saved,"dock",Map.of("enabled",false)),
                Set.of("desktop_glass"),List.of()));
        assertTrue(plan.issues().isEmpty());
        assertEquals(Set.of("desktop_glass"),plan.groups().keySet());
        assertEquals(saved,plan.groups().get("desktop_glass"));
        assertFalse(SettingsCoordinator.validValue("desktop_glass", "dock_hide_dots",true));
    }

    @Test public void darkThemeSwitchRoundTripsIndependentlyOfTileLayout() {
        String key = dev.howard.colorosenhance.controlcenter.ControlCenterConfig.KEEP_THEME_IN_DARK_MODE;
        for (boolean keep : List.of(true, false)) {
            var group = Map.of("enabled", !keep, key, keep);
            var restored = SettingsBackup.decode(SettingsBackup.encode(Map.of("control_center", group),
                    Set.of("control_center"), List.of()));
            assertTrue(restored.issues().isEmpty());
            var values = restored.groups().get("control_center");
            assertEquals(keep, values.get(key));
            assertEquals(!keep, values.get("enabled"));
        }
    }

    @Test public void mediaResizeBacksUpTheSwitchWithoutCopyingSystemTilePositions() {
        var group = Map.of("enabled", true, "media_resize", true, "media_style", 2,
                "media_system_background", true, "media_wave", true, "vertical_portrait", false, "free_edit", true);
        var restored = SettingsBackup.decode(SettingsBackup.encode(Map.of("control_center", group),
                Set.of("control_center"), List.of()));
        assertTrue(restored.issues().isEmpty());
        assertTrue(dev.howard.colorosenhance.controlcenter.ControlCenterConfig
                .from(restored.groups().get("control_center")).wideMedia());
        assertEquals(2,restored.groups().get("control_center").get("media_style"));
        assertEquals(true,restored.groups().get("control_center").get("media_system_background"));
        assertTrue(dev.howard.colorosenhance.controlcenter.ControlCenterConfig
                .from(restored.groups().get("control_center")).waveEnabled());
        assertTrue(dev.howard.colorosenhance.controlcenter.ControlCenterConfig
                .from(restored.groups().get("control_center")).freeTiles(false));
    }

    @Test public void notificationHidePolicyRoundTripsWithoutAnAppList() {
        var cloud = Map.of(NotificationAutoHideOptions.ENABLED, true, NotificationAutoHideOptions.ACTION, 2,
                NotificationAutoHideOptions.SCROLL, true, NotificationAutoHideOptions.AFTER, 0,
                NotificationAutoHideOptions.LOOPS, 7, NotificationAutoHideOptions.STATIC, false,
                NotificationAutoHideOptions.SECONDS, 46, NotificationAutoHideOptions.SILENT, false,
                NotificationAutoHideOptions.ONGOING, true, NotificationAutoHideOptions.CALL, true);
        var plan = SettingsBackup.decode(SettingsBackup.encode(Map.of("cloud", cloud), Set.of("cloud"), List.of()));
        assertTrue(plan.issues().isEmpty());
        cloud.forEach((key, value) -> assertEquals(key, value, plan.groups().get("cloud").get(key)));
        assertEquals(NotificationAutoHideOptions.from(cloud), NotificationAutoHideOptions.from(plan.groups().get("cloud")));
    }
    @Test public void savedWaveBoundariesRoundTripAndMissingLayoutsRemainAutomatic() {
        String old = "40,125,315,800,2000,5000,16000";
        String eight = "30,94,220,450,730,1400,2400,5200,15500";
        var custom = Map.of("wave_bar_count", 8, MediaWaveBands.KEY, old, MediaWaveBands.keyFor(8), eight,
                "wave_reactivity", 155);
        var snapshot = SettingsBackup.encode(Map.of("cloud", custom), Set.of("cloud"), List.of());
        var restored = SettingsBackup.decode(snapshot).groups().get("cloud");
        assertEquals(old, restored.get(MediaWaveBands.KEY));
        assertEquals(155, restored.get("wave_reactivity"));
        assertEquals(eight, MediaWaveBands.from(restored).encode());
        var auto = SettingsBackup.encode(Map.of("cloud", Map.of("wave_bar_count", 35)), Set.of("cloud"), List.of());
        var defaults = SettingsBackup.decode(auto).groups().get("cloud");
        assertEquals(MediaWaveBands.DEFAULTS.expandedTo(35), MediaWaveBands.from(defaults));
    }

    @Test public void capsuleAvoidanceRoundTripsWithoutIconSettings() {
        var cloud = new LinkedHashMap<String, Object>();
        cloud.put("capsule_avoid_mode", 1);
        cloud.put("capsule_avoid_protect", false);
        cloud.put("capsule_avoid_follow", false);
        for (String p : List.of("capsule_avoid_", "capsule_avoid_landscape_")) {
            cloud.put(p + "sync", false);
            cloud.put(p + "left", 13);
            cloud.put(p + "right", 79);
            cloud.put(p + "vertical", 40);
        }
        var encoded = SettingsBackup.encode(Map.of("cloud", cloud), Set.of("cloud"), List.of());
        var plan = SettingsBackup.decode(encoded);
        assertTrue(plan.issues().isEmpty());
        cloud.forEach((key, value) -> assertEquals(key, value, plan.groups().get("cloud").get(key)));
    }
    @Test public void carrierNamesSignalChoiceAndMinimumLengthArePortable() {
        var icons = Map.of("carrier_panel", "面板", "carrier_lock", "锁屏", "signal_source", 4, "carrier_keep_prompts", false);
        var cloud = Map.of("notification_capsule_min_dp", 130);
        var encoded = SettingsBackup.encode(Map.of("icons", icons, "cloud", cloud), Set.of("icons", "cloud"), List.of());
        var restored = SettingsBackup.decode(encoded).groups();
        icons.forEach((key, value) -> assertEquals(value, restored.get("icons").get(key)));
        assertEquals(130, restored.get("cloud").get("notification_capsule_min_dp"));
    }
    @Test public void lockAndAodSettingsRoundTripIndependentlyOfCardSettings() {
        var icons = Map.of("lock_carrier_mode", 3, "lock_carrier_priority", 1);
        var cloud = Map.of("capsule_keep_lock", false, "capsule_keep_aod", true,
                "capsule_aod_refresh", 2, "capsule_aod_interval", 4, "capsule_aod_opacity", 65);
        var plan = SettingsBackup.decode(SettingsBackup.encode(Map.of("icons",icons,"cloud",cloud),
                Set.of("icons","cloud"),List.of()));
        assertTrue(plan.issues().isEmpty());
        icons.forEach((key,value) -> assertEquals(value, plan.groups().get("icons").get(key)));
        cloud.forEach((key,value) -> assertEquals(value, plan.groups().get("cloud").get(key)));
    }

    @Test public void clockAndIconLayoutRoundTripsAtBothEndsOfTheExtendedRanges() {
        for (var icons : List.of(
                Map.of("clock_weight", 0, "clock_size_percent", 50, "clock_offset_x_dp", -32,
                        "clock_offset_y_dp", -16, "clock_gap_dp", -24, "status_icon_gap_dp", -16,
                        "notification_area_gap_dp", -24, "notification_icon_size_percent", 50),
                Map.of("clock_weight", 1000, "clock_size_percent", 150, "clock_offset_x_dp", 32,
                        "clock_offset_y_dp", 16, "clock_gap_dp", 24, "status_icon_gap_dp", 16,
                        "notification_area_gap_dp", 24, "notification_icon_size_percent", 150))) {
            var plan = SettingsBackup.decode(SettingsBackup.encode(Map.of("icons", icons), Set.of("icons"), List.of()));
            assertTrue(plan.issues().isEmpty());
            icons.forEach((key, value) -> assertEquals(key, value, plan.groups().get("icons").get(key)));
        }
    }

    @Test public void statusIconStylesRoundTripWithTheExistingOrder() {
        var preset = dev.howard.colorosenhance.icons.IconStyles.STOCK.preset(true)
                .withStyle("wifi",new dev.howard.colorosenhance.icons.IconStyles.Style(true,105,-.5f,1.25f,.25f))
                .withLettering(new dev.howard.colorosenhance.icons.IconStyles.Lettering(105,650,88,1,95,-1)).withGap(21);
        String key = dev.howard.colorosenhance.icons.IconStyles.KEY;
        var saved = Map.of(key, preset.encode(), "order_layout", "v1|volume|wifi", "wake_contrast", true);
        var encoded = SettingsBackup.encode(Map.of("icons", saved), Set.of("icons"), List.of("wifi"));
        var restored = SettingsBackup.decode(encoded).groups().get("icons");
        assertEquals(preset, dev.howard.colorosenhance.icons.IconStyles.from(restored));
        assertEquals("v1|volume|wifi", restored.get("order_layout"));
        assertEquals(true, restored.get("wake_contrast"));
    }
    @Test public void installerBackupCannotEnableAdbConfirmationSkipping() throws Exception {
        String key = "skip_adb_confirmation";
        var group = Map.of(key, true, "skip_confirmation", true, "enabled", false);
        var backup = SettingsBackup.encode(Map.of("installer", group), Set.of("installer"), List.of());
        assertFalse(backup.contains(key));
        assertEquals(true, SettingsBackup.decode(backup).groups().get("installer").get("skip_confirmation"));
        var imported = SettingsBackup.decode(file(99, 9000, new JSONObject().put("installer", new JSONObject(group))));
        assertFalse(imported.groups().get("installer").containsKey(key));
        assertFalse(imported.issues().isEmpty());
    }
    @Test public void googleSearchChoiceIsPortableButScreenConsentIsNot() throws Exception {
        var group = Map.of("ocr_handle_action", 3, "ocr_handle_google_screen", true);
        var backup = SettingsBackup.encode(Map.of("navigation", group), Set.of("navigation"), List.of());
        assertFalse(backup.contains("ocr_handle_google_screen"));
        assertEquals(3, SettingsBackup.decode(backup).groups().get("navigation").get("ocr_handle_action"));
        var input = new JSONObject().put("navigation", new JSONObject(group));
        var imported = SettingsBackup.decode(file(99, 9000, input));
        assertFalse(imported.groups().get("navigation").containsKey("ocr_handle_google_screen"));
        assertFalse(imported.issues().isEmpty());
    }
    @Test public void applicationInsetRulesHaveTheirOwnBackupScope() {
        String pkg = "com.example.reader";
        var rule = new NavigationInsetRules.Rule(pkg + ":id/bottom_bar", 12);
        var configured = new NavigationInsetRules(Map.of(pkg,
                new NavigationInsetRules.Profile(0, List.of(rule)).withActivity(pkg + ".ReaderActivity", 8)));
        var snapshot = Map.of("navigation", Map.of(NavigationInsetRules.KEY, configured.encode()));
        var insetFile = SettingsBackup.encode(snapshot, Set.of(SettingsBackup.NAVIGATION_INSET_APPS), List.of());
        var plan = SettingsBackup.decode(insetFile);
        assertTrue(plan.issues().isEmpty());
        assertEquals(Set.of(NavigationInsetRules.KEY), plan.groups().get("navigation").keySet());
        assertEquals(configured, NavigationInsetRules.from(plan.groups().get("navigation").get(NavigationInsetRules.KEY)));
        assertFalse(SettingsBackup.decode(insetFile, SKIP, REPLACE).groups().containsKey("navigation"));

        var global = SettingsBackup.decode(SettingsBackup.encode(snapshot, Set.of("navigation"), List.of()));
        assertFalse(global.groups().get("navigation").containsKey(NavigationInsetRules.KEY));
        var all = SettingsBackup.encode(snapshot, Set.of("navigation", SettingsBackup.NAVIGATION_INSET_APPS), List.of());
        assertEquals(global.groups(), SettingsBackup.decode(all, SKIP, REPLACE).groups());
    }

    @Test public void roundTripKeepsDefaultsAndCurrentSettingsWithoutPrivateState() {
        var raw = Map.of("cloud", Map.of("enabled", true, NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND, true),
                "sim", Map.of("enabled", true, "pin", "fake-placeholder"),
                "integration", Map.of("show_entry", false, "unknown_option", true),
                "icons", Map.of("shade_only.custom_slot", true, "hidden.event.privacy_noise", true, "hidden.network", true),
                SettingsBackup.UPDATES, Map.of("update_prompts", true, "skipped_releases", Set.of("1")));
        Set<String> scopes = new java.util.HashSet<>(raw.keySet());
        scopes.add(SettingsBackup.NOTIFICATION_APPS);
        String file = SettingsBackup.encode(raw, scopes, List.of("bluetooth"));
        var plan = SettingsBackup.decode(file);
        assertTrue(plan.issues().isEmpty());
        assertEquals(true, plan.groups().get("cloud").get(NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND));
        assertTrue(plan.groups().get("cloud").containsKey("notification_popup_seconds"));
        assertNull(plan.groups().get("cloud").get("notification_popup_seconds"));
        assertEquals(true, plan.groups().get("icons").get("shade_only.custom_slot"));
        assertTrue(plan.groups().get("icons").containsKey("shade_only.bluetooth"));
        assertTrue(plan.groups().get("icons").containsKey("hidden.bluetooth"));
        assertEquals(true, plan.groups().get("icons").get("hidden.event.privacy_noise"));
        assertEquals(true, plan.groups().get("icons").get("hidden.network"));
        assertFalse(file.contains("fake-placeholder"));
        assertFalse(plan.groups().get("sim").containsKey("pin"));
        assertEquals(Map.of("show_entry", false), plan.groups().get("integration"));
        assertFalse(plan.groups().get(SettingsBackup.UPDATES).containsKey("skipped_releases"));
    }

    @Test public void newerVersionsCanRestoreRecognizedValuesWhileReportingTheRest() throws Exception {
        var incoming = new JSONObject()
                .put("cloud", new JSONObject().put("enabled", true).put("notification_popup_seconds", 90)
                        .put("future_option", JSONObject.NULL))
                .put("future_group", new JSONObject().put("value", false))
                .put("sim", new JSONObject().put("pin", "ignored"));
        var plan = SettingsBackup.decode(file(99, 9000, incoming));
        assertEquals(Map.of("enabled", true), plan.groups().get("cloud"));
        assertEquals(4, plan.issues().size());
        assertTrue(plan.issues().stream().anyMatch(issue -> issue.path().contains("notification_popup_seconds")
                && issue.reason().contains("无效")));
    }

    @Test public void obsoleteFieldsAreReportedWithoutCreatingOrOverridingCurrentSettings() throws Exception {
        String handle = NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE;
        String style = SettingsPresentation.NAVIGATION_STYLE;
        var settings = new JSONObject().put("control_center", new JSONObject().put(handle, true))
                .put(SettingsBackup.UI, new JSONObject().put("liquid_navigation", true))
                .put("dock", new JSONObject().put("dock_follow_wall", true));
        var old = SettingsBackup.decode(file(1, 42, settings));
        assertTrue(old.groups().isEmpty());
        assertEquals(3, old.issues().size());
        var selected = SettingsBackup.decode(file(1, 42, settings), Set.of("navigation"), SKIP, SKIP);
        assertTrue(selected.groups().isEmpty());
        assertTrue(selected.issues().isEmpty());

        settings.put("navigation", new JSONObject().put(handle, false));
        settings.getJSONObject(SettingsBackup.UI).put(style, 1);
        var mixed = SettingsBackup.decode(file(1, 42, settings));
        assertEquals(Map.of("navigation", Map.of(handle, false), SettingsBackup.UI, Map.of(style, 1)), mixed.groups());
        assertEquals(3, mixed.issues().size());
    }

    @Test public void currentInstallerAndNavigationChoicesRoundTripWithoutOldFields() {
        var data = Map.of("installer", Map.of("target_package", "custom.installer"),
                "navigation", Map.of(NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE, true),
                SettingsBackup.UI, Map.of(SettingsPresentation.NAVIGATION_STYLE, 2, "liquid_navigation", false));
        var restored = SettingsBackup.decode(SettingsBackup.encode(data, data.keySet(), List.of()));
        assertTrue(restored.issues().toString(), restored.issues().isEmpty());
        assertEquals("custom.installer", restored.groups().get("installer").get("target_package"));
        assertEquals(true, restored.groups().get("navigation").get(NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE));
        assertEquals(2, restored.groups().get(SettingsBackup.UI).get(SettingsPresentation.NAVIGATION_STYLE));
        assertFalse(restored.groups().get(SettingsBackup.UI).containsKey("liquid_navigation"));
    }

    @Test public void reportsFutureNotificationSubfieldsAndKeepsKnownRules() throws Exception {
        var notification = new JSONObject(NotificationCloudRules.DEFAULT.encode())
                .put("futureSetting", true).put("keepAlerts", false);
        var incoming = new JSONObject().put("cloud", new JSONObject().put(NotificationCloudRules.KEY, notification.toString()));
        var plan = SettingsBackup.decode(file(2, 9100, incoming));
        assertEquals(1, plan.issues().size());
        assertTrue(plan.issues().getFirst().path().endsWith("futureSetting"));
        var rules = (String) plan.groups().get("cloud").get(NotificationCloudRules.KEY);
        assertFalse(rules.contains("futureSetting"));
        assertFalse(NotificationCloudRules.parse(rules).keepAlerts());
    }

    @Test public void systemNotificationSwitchIsGlobalAndAndroidChannelsArePerApp() throws Exception {
        var enabled = NotificationCloudRules.DEFAULT.with("systemNotifications", true)
                .with("allowed", new org.json.JSONArray().put("android"))
                .with("overrides", new JSONObject().put("android/USB", "CAPSULE"));
        var snapshot = Map.of("cloud", Map.of(NotificationCloudRules.KEY, enabled.encode()));
        for (var scope : List.of(Set.of("cloud"), Set.of(SettingsBackup.NOTIFICATION_APPS),
                Set.of("cloud", SettingsBackup.NOTIFICATION_APPS))) {
            var plan = SettingsBackup.decode(SettingsBackup.encode(snapshot, scope, List.of()));
            assertTrue(plan.issues().isEmpty());
            var changes = new LinkedHashMap<>(plan.groups().get("cloud"));
            SettingsBackup.reconcile("cloud", Map.of(), changes, new ArrayList<>());
            var restored = NotificationCloudRules.from(changes);
            assertEquals(scope.contains("cloud"), restored.systemNotifications());
            assertEquals(scope.contains(SettingsBackup.NOTIFICATION_APPS), restored.allowed().contains("android"));
            assertEquals(scope.contains(SettingsBackup.NOTIFICATION_APPS), restored.overrides().containsKey("android/USB"));
        }
        var disabled = Map.of("cloud", Map.of(NotificationCloudRules.KEY, NotificationCloudRules.DEFAULT.encode()));
        var plan = SettingsBackup.decode(SettingsBackup.encode(disabled, Set.of("cloud"), List.of()));
        var changes = new LinkedHashMap<>(plan.groups().get("cloud"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, enabled.encode()), changes, new ArrayList<>());
        assertEquals(enabled.with("systemNotifications", false), NotificationCloudRules.from(changes));
    }

    @Test public void notificationAppScopeCanBeExportedIndependentlyFromGlobalRules() throws Exception {
        var before = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("source.app"))
                .with("keepAlerts", false);
        var target = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("target.app"));
        var snapshot = Map.of("cloud", Map.of(NotificationCloudRules.KEY, before.encode(), "enabled", true));

        var apps = SettingsBackup.decode(SettingsBackup.encode(snapshot, Set.of(SettingsBackup.NOTIFICATION_APPS), List.of()));
        var appsOnly = new LinkedHashMap<>(apps.groups().get("cloud"));
        assertEquals(Set.of(NotificationCloudRules.KEY), appsOnly.keySet());
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, target.encode()), appsOnly, new ArrayList<>());
        var restoredApps = NotificationCloudRules.from(appsOnly);
        assertEquals(Set.of("source.app"), restoredApps.allowed());
        assertTrue(restoredApps.keepAlerts());

        var global = SettingsBackup.decode(SettingsBackup.encode(snapshot, Set.of("cloud"), List.of()));
        var globalOnly = new LinkedHashMap<>(global.groups().get("cloud"));
        assertFalse(((String) globalOnly.get(NotificationCloudRules.KEY)).contains("source.app"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, target.encode()), globalOnly, new ArrayList<>());
        var restoredGlobal = NotificationCloudRules.from(globalOnly);
        assertEquals(Set.of("target.app"), restoredGlobal.allowed());
        assertFalse(restoredGlobal.keepAlerts());
    }

    @Test public void skippingNotificationAppsKeepsCurrentRulesAndRestoresGlobalSettings() throws Exception {
        var target = NotificationCloudRules.DEFAULT
                .with("allowed", new org.json.JSONArray().put("target.app"))
                .with("denied", new org.json.JSONArray().put("denied.app"))
                .with("appFloating", new JSONObject().put("target.app", "ON"))
                .with("overrides", new JSONObject().put("target.app/chat", "EXPAND"))
                .with("clones", new JSONObject().put("100:target.app", new JSONObject().put("inherit", false).put("allowed", true)))
                .with("appCapsule", new JSONObject().put("target.app", new JSONObject().put("capsuleIcon", "APP")));
        var incoming = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("source.app"))
                .with("keepAlerts", false);
        var snapshot = Map.of("cloud", Map.of(NotificationCloudRules.KEY, incoming.encode(), "enabled", true));
        var file = SettingsBackup.encode(snapshot, Set.of("cloud", SettingsBackup.NOTIFICATION_APPS), List.of());
        var plan = SettingsBackup.decode(file, REPLACE, SKIP);
        assertTrue(plan.issues().isEmpty());
        var changes = new LinkedHashMap<>(plan.groups().get("cloud"));
        assertEquals(true, changes.get("enabled"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, target.encode()), changes, new ArrayList<>());
        assertEquals(target.with("keepAlerts", false), NotificationCloudRules.from(changes));

        var included = new LinkedHashMap<>(SettingsBackup.decode(file).groups().get("cloud"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, target.encode()), included, new ArrayList<>());
        assertEquals(incoming, NotificationCloudRules.from(included));
    }

    @Test public void skippingNotificationAppsWorksForAppOnlyFilesAndLegacyResets() throws Exception {
        var snapshot = Map.of("cloud", Map.of(NotificationCloudRules.KEY, NotificationCloudRules.DEFAULT.encode()));
        var appsOnly = SettingsBackup.encode(snapshot, Set.of(SettingsBackup.NOTIFICATION_APPS), List.of());
        assertTrue(SettingsBackup.decode(appsOnly, REPLACE, SKIP).groups().isEmpty());

        var invalidApp = new JSONObject().put("schema", 1).put("keepAlerts", false)
                .put("overrides", new JSONObject().put("source.app", "FUTURE_MODE"));
        var root = new JSONObject().put("cloud", new JSONObject().put(NotificationCloudRules.KEY, invalidApp.toString()));
        var globals = SettingsBackup.decode(file(1, 90, root), REPLACE, SKIP);
        assertTrue(globals.issues().isEmpty());
        assertFalse(new JSONObject((String) globals.groups().get("cloud").get(NotificationCloudRules.KEY)).getBoolean("keepAlerts"));

        var reset = new JSONObject().put("cloud", new JSONObject().put(NotificationCloudRules.KEY, JSONObject.NULL));
        var restored = new LinkedHashMap<>(SettingsBackup.decode(file(1, 90, reset), REPLACE, SKIP).groups().get("cloud"));
        var target = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("target.app"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, target.with("keepAlerts", false).encode()),
                restored, new ArrayList<>());
        assertEquals(target, NotificationCloudRules.from(restored));
    }

    @Test public void mergesInsetRulesBySettingAndKeepsDistinctApplicationsAndPages() {
        String app = "com.example.reader";
        String home = app + ".Home", savedPage = app + ".Local", importedPage = app + ".Imported";
        var saved = new NavigationInsetRules(Map.of("saved.app", new NavigationInsetRules.Profile(7, List.of()),
                app, new NavigationInsetRules.Profile(8, List.of(new NavigationInsetRules.Rule("bottom", 6)))
                        .withDefaultFooterFill(true).withActivity(home, 9, true).withActivity(savedPage, 12)));
        var incoming = new NavigationInsetRules(Map.of("incoming.app", new NavigationInsetRules.Profile(0, List.of()),
                app, new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of(new NavigationInsetRules.Rule("bottom", 0)))
                        .withActivity(home, 0, false).withActivity(importedPage, 4)));
        var snapshot = Map.of("navigation", Map.of(NavigationInsetRules.KEY, incoming.encode()));
        var file = SettingsBackup.encode(snapshot, Set.of(SettingsBackup.NAVIGATION_INSET_APPS), List.of());

        for (var mode : List.of(MERGE_LOCAL, MERGE_FILE)) {
            var plan = SettingsBackup.decode(file, mode, SKIP);
            var changes = new LinkedHashMap<>(plan.groups().get("navigation"));
            var issues = new ArrayList<SettingsBackup.Issue>();
            SettingsBackup.reconcile("navigation", Map.of(NavigationInsetRules.KEY, saved.encode()), changes, issues,
                    plan.navigationMode());
            assertTrue(issues.isEmpty());
            var merged = NavigationInsetRules.from(changes.get(NavigationInsetRules.KEY));
            assertEquals(Set.of(app, "saved.app", "incoming.app"), merged.apps().keySet());
            var profile = merged.apps().get(app);
            boolean localWins = mode == MERGE_LOCAL;
            assertEquals(localWins ? 8 : NavigationInsetRules.INHERIT, profile.dp());
            assertEquals(localWins, profile.defaultFooterFill());
            assertEquals(Map.of(home, localWins ? 9 : 0, savedPage, 12, importedPage, 4), profile.activities());
            assertEquals(Map.of(home, localWins), profile.footerOverrides());
            assertEquals(List.of(new NavigationInsetRules.Rule("bottom", localWins ? 6 : 0)), profile.rules());
        }
    }

    @Test public void mergesNotificationListsAndNestedRulesWithTheSelectedPriority() throws Exception {
        String app = "com.example.reader";
        var saved = NotificationCloudRules.DEFAULT
                .with("allowed", new org.json.JSONArray(List.of(app, "saved.app")))
                .with("overrides", new JSONObject().put(app + "/same", "CAPSULE").put(app + "/saved", "NATIVE"))
                .with("appCapsule", new JSONObject().put(app, new JSONObject().put("capsuleIcon", "APP")))
                .with("clones", new JSONObject().put("100:" + app,
                        new JSONObject().put("inherit", false).put("channels", new JSONObject().put("saved", "EXPAND"))));
        var incoming = NotificationCloudRules.DEFAULT
                .with("denied", new org.json.JSONArray(List.of(app, "incoming.app")))
                .with("overrides", new JSONObject().put(app + "/same", "EXPAND").put(app + "/incoming", "CAPSULE"))
                .with("appCapsule", new JSONObject().put(app, new JSONObject().put("capsuleIcon", "LARGE").put("capsuleText", "APP")))
                .with("clones", new JSONObject().put("100:" + app,
                        new JSONObject().put("inherit", true).put("channels", new JSONObject().put("incoming", "CAPSULE"))))
                .with("keepAlerts", false);
        var snapshot = Map.of("cloud", Map.of(NotificationCloudRules.KEY, incoming.encode()));
        var file = SettingsBackup.encode(snapshot, Set.of("cloud", SettingsBackup.NOTIFICATION_APPS), List.of());

        for (var mode : List.of(MERGE_LOCAL, MERGE_FILE)) {
            var plan = SettingsBackup.decode(file, SKIP, mode);
            var changes = new LinkedHashMap<>(plan.groups().get("cloud"));
            var issues = new ArrayList<SettingsBackup.Issue>();
            SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, saved.encode()), changes, issues,
                    plan.notificationMode());
            assertTrue(issues.isEmpty());
            var merged = NotificationCloudRules.from(changes);
            boolean localWins = mode == MERGE_LOCAL;
            assertEquals(localWins ? Set.of(app, "saved.app") : Set.of("saved.app"), merged.allowed());
            assertEquals(localWins ? Set.of("incoming.app") : Set.of(app, "incoming.app"), merged.denied());
            assertEquals(Map.of(app + "/same", localWins ? NotificationCloudRules.Mode.CAPSULE : NotificationCloudRules.Mode.EXPAND,
                    app + "/saved", NotificationCloudRules.Mode.NATIVE, app + "/incoming", NotificationCloudRules.Mode.CAPSULE),
                    merged.overrides());
            assertEquals(new NotificationCloudRules.CapsuleAppearance(localWins ? NotificationCloudRules.CapsuleIcon.APP
                    : NotificationCloudRules.CapsuleIcon.LARGE, NotificationCloudRules.CapsuleText.APP), merged.appCapsule().get(app));
            assertEquals(!localWins, merged.cloneRule(app, 100).inherit());
            assertEquals(Map.of("saved", NotificationCloudRules.Mode.EXPAND, "incoming", NotificationCloudRules.Mode.CAPSULE),
                    merged.cloneRule(app, 100).app().channels());
            assertFalse(merged.keepAlerts());
        }
    }

    @Test public void ordinaryImportScopesAndPerAppStrategiesAreIndependent() throws Exception {
        var incoming = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("incoming.app"))
                .with("keepAlerts", false);
        var insets = new NavigationInsetRules(Map.of("incoming.app", new NavigationInsetRules.Profile(0, List.of())));
        var snapshot = Map.of("cloud", Map.of("enabled", true, NotificationCloudRules.KEY, incoming.encode()),
                "navigation", Map.of("enabled", true, NavigationInsetRules.KEY, insets.encode()));
        var file = SettingsBackup.encode(snapshot,
                Set.of("cloud", "navigation", SettingsBackup.NOTIFICATION_APPS, SettingsBackup.NAVIGATION_INSET_APPS), List.of());

        var appsOnly = SettingsBackup.decode(file, Set.of(), REPLACE, REPLACE);
        assertTrue(appsOnly.issues().isEmpty());
        assertEquals(Map.of(NavigationInsetRules.KEY, insets.encode()), appsOnly.groups().get("navigation"));
        var appChanges = new LinkedHashMap<>(appsOnly.groups().get("cloud"));
        assertEquals(Set.of(NotificationCloudRules.KEY), appChanges.keySet());
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, NotificationCloudRules.DEFAULT.encode()),
                appChanges, new ArrayList<>(), appsOnly.notificationMode());
        assertEquals(incoming.with("keepAlerts", true), NotificationCloudRules.from(appChanges));

        var cloudOnly = SettingsBackup.decode(file, Set.of("cloud"), SKIP, SKIP);
        assertEquals(Set.of("cloud"), cloudOnly.groups().keySet());
        assertEquals(true, cloudOnly.groups().get("cloud").get("enabled"));
        var globalChanges = new LinkedHashMap<>(cloudOnly.groups().get("cloud"));
        var saved = NotificationCloudRules.DEFAULT.with("allowed", new org.json.JSONArray().put("saved.app"));
        SettingsBackup.reconcile("cloud", Map.of(NotificationCloudRules.KEY, saved.encode()),
                globalChanges, new ArrayList<>(), cloudOnly.notificationMode());
        assertEquals(saved.with("keepAlerts", false), NotificationCloudRules.from(globalChanges));
    }

    @Test public void aRestorePreservesUnspecifiedValuesAndRejectsInvalidTransitionPairs() {
        var app = new Object();
        var store = new PreferenceSessionTest.MemoryStore();
        store.data.putAll(Map.of("enabled", true, "notification_popup_seconds", 8, "keep_paused_music", true));
        var coordinator = new SettingsCoordinator(() -> new SettingsCoordinator.Source() {
            @Override public Object identity() { return app; }
            @Override public PreferenceSession.Store open(String group) { return store; }
        }, () -> {});
        assertEquals("ok", coordinator.restoreGroup("cloud", coordinator.read("cloud").revision(),
                Map.of(NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND, true), Set.of("notification_popup_seconds")));
        assertFalse(store.data.containsKey("notification_popup_seconds"));
        assertEquals(true, store.data.get("keep_paused_music"));

        String start = NavigationTransitionMotion.OPEN_START;
        var changes = new LinkedHashMap<String, Object>(Map.of(start, 96, "enabled", true));
        var issues = new ArrayList<SettingsBackup.Issue>();
        SettingsBackup.reconcile("navigation", Map.of(NavigationTransitionMotion.OPEN_END, 95), changes, issues);
        assertEquals(Map.of("enabled", true), changes);
        assertEquals(1, issues.size());

        changes = new LinkedHashMap<>(Map.of(CapsuleSize.ENABLED, true));
        SettingsBackup.reconcile("cloud", Map.of(CapsuleSize.FIXED_ENABLED, true), changes, issues);
        assertEquals(false, changes.get(CapsuleSize.FIXED_ENABLED));
    }

    @Test public void rejectsMalformedUnrelatedAndOversizedFiles() {
        assertThrows(SettingsBackup.BackupException.class, () -> SettingsBackup.decode("{}"));
        assertThrows(SettingsBackup.BackupException.class, () -> SettingsBackup.decode("{"));
        assertThrows(SettingsBackup.BackupException.class, () -> SettingsBackup.decode(" ".repeat(SettingsBackup.MAX_BYTES + 1)));
    }

    private static String file(int schema, int appVersion, JSONObject groups) throws Exception {
        return new JSONObject().put("format", SettingsBackup.FORMAT).put("schema", schema)
                .put("versionCode", appVersion).put("settings", groups).toString();
    }
}
