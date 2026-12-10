package dev.howard.colorosenhance;

import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.notifications.NotificationCloudPolicy;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.lsposed.fluidcloud.CapsuleSize;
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

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class SettingsBackupTest {
    @Test public void roundTripKeepsDefaultsAndCurrentSettingsWithoutPrivateState() {
        var raw = Map.of("cloud", Map.of("enabled", true, NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND, true),
                "sim", Map.of("enabled", true, "pin", "fake-placeholder"),
                "integration", Map.of("show_entry", false, "ready", true),
                "icons", Map.of("shade_only.custom_slot", true),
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
        assertFalse(file.contains("fake-placeholder"));
        assertFalse(plan.groups().get("sim").containsKey("pin"));
        assertFalse(plan.groups().get("integration").containsKey("ready"));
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

    @Test public void legacyKeysAreMappedAndAFileCannotOverrideTheirCanonicalValues() throws Exception {
        String moved = NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE;
        var old = new JSONObject().put("control_center", new JSONObject().put(moved, true))
                .put(SettingsBackup.UI, new JSONObject().put("liquid_navigation", true));
        var plan = SettingsBackup.decode(file(1, 42, old));
        assertTrue(plan.issues().isEmpty());
        assertEquals(true, plan.groups().get("navigation").get(moved));
        assertEquals(2, plan.groups().get(SettingsBackup.UI).get(SettingsPresentation.NAVIGATION_STYLE));

        old.put("navigation", new JSONObject().put(moved, false));
        assertEquals(false, SettingsBackup.decode(file(1, 42, old)).groups().get("navigation").get(moved));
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
