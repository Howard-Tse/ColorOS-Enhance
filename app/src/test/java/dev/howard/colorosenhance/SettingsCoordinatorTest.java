package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class SettingsCoordinatorTest {
    private final Source source = new Source();
    private final SettingsCoordinator coordinator = new SettingsCoordinator(() -> source, () -> {});

    @Test public void firstIndependentSelectionClonesPortraitAtomicallyAndDoesNotReplaceAnExistingProfile() {
        String group="control_center",key="free_layout",mode="free_landscape_mode";
        var initial=coordinator.read(group);
        var saved=coordinator.write(group,key,"v1|a=0",initial.revision()).state();
        assertEquals("conflict",coordinator.write(group,mode,2,initial.revision()).status());
        var selected=coordinator.write(group,mode,2,saved.revision()).state();
        assertEquals("v4|0::v1|a=0;0::v1|a=0",selected.values().get(key));
        String both="v4|0::v1|a=0;2::v1|a=8";
        var edited=coordinator.write(group,key,both,selected.revision()).state();
        for (int choice:List.of(1,0,2)) {
            edited=coordinator.write(group,mode,choice,edited.revision()).state();
            assertEquals(both,edited.values().get(key));
        }
    }

    @Test public void globalResetUsesAllFeatureDefaultsAndNeverOpensOtherFrameworkGroups() {
        var ui = new Store();
        ui.data.put(SettingsPresentation.NAVIGATION_STYLE, 2);
        ui.data.put("appearance", 2);
        var updates = new Store();
        updates.data.put("skipped_releases", Set.of("42"));
        var allowed = new HashSet<>(Set.of("integration"));
        for (var group : SettingsCatalog.GROUPS) {
            allowed.add(group.key());
            source.store(group.key()).data.put("enabled", true);
        }
        source.store("integration").data.put("show_entry", false);
        source.store("sim").data.put("suppress_pin_flash", false);
        source.store("installer").data.put("skip_adb_confirmation", true);
        source.store("navigation").data.put(dev.howard.colorosenhance.navigation.NavigationLongPress.GOOGLE_SCREEN, true);
        source.store("icons").data.put(dev.howard.colorosenhance.icons.IconStyles.KEY, "custom");
        source.store("cloud").data.put(dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY, "rules");
        var oldCloud = coordinator.read("cloud");
        var launcher = new java.util.concurrent.atomic.AtomicBoolean();
        assertEquals(SettingsReset.Result.SAVED, SettingsReset.apply(coordinator, ui, updates, () -> {
            launcher.set(true);
            return true;
        }));
        assertTrue(launcher.get());
        assertTrue(updates.data.isEmpty());
        assertTrue(ui.data.isEmpty());
        assertEquals(allowed, source.stores.keySet());
        assertTrue(source.store("integration").data.isEmpty());
        for (var group : SettingsCatalog.GROUPS) {
            Map<String,?> expected = group.key().equals("control_center")
                    ? Map.of(dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.KEY,
                            dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.EMPTY)
                    : Map.of();
            assertEquals(group.key(), expected, coordinator.read(group.key()).values());
            assertEquals(group.key(), expected, source.store(group.key()).data);
        }
        assertEquals("conflict", coordinator.write("cloud", "enabled", true, oldCloud.revision()).status());
        assertEquals("invalid", coordinator.reset("sim", coordinator.read("sim").revision()).status());
        assertEquals(SettingsReset.Result.SAVED, SettingsReset.apply(coordinator, ui, updates, () -> true));
    }

    @Test public void disconnectedResetDoesNotWriteLocalPreferencesOrLauncher() {
        source.identity = null;
        var local = new Store();
        assertEquals(SettingsReset.Result.UNAVAILABLE, SettingsReset.apply(coordinator, local, local,
                () -> { throw new AssertionError("launcher"); }));
        assertEquals(0, local.writes);
    }

    @Test public void failedResetRestoresPreviousGroupsAndDistinguishesUnconfirmedWrites() {
        var ui = new Store();
        var updates = new Store();
        ui.data.put("style", "material");
        updates.data.put("skipped_releases", Set.of("42"));
        source.store("sim").data.put("enabled", true);
        source.store("cloud").data.put("enabled", true);
        source.store("integration").data.put("show_entry", false);
        assertEquals(SettingsReset.Result.ROLLED_BACK, SettingsReset.apply(coordinator, ui, updates, () -> false));
        assertEquals(Map.of("style","material"), ui.data);
        assertEquals(Map.of("skipped_releases",Set.of("42")), updates.data);
        assertEquals(Map.of("show_entry",false), coordinator.read("integration").values());
        assertEquals(Map.of("enabled",true), coordinator.read("sim").values());
        source.store("sim").failAlways = true;
        assertEquals(SettingsReset.Result.UNCERTAIN, SettingsReset.apply(coordinator, ui, updates,
                () -> { throw new AssertionError("launcher"); }));
        assertEquals(Map.of("enabled",true), coordinator.read("cloud").values());
        assertFalse(coordinator.read("sim").writable());
        assertEquals(SettingsReset.Result.UNAVAILABLE, SettingsReset.apply(coordinator, ui, updates, () -> true));
    }

    @Test public void capsuleSizeSwitchesAreMutuallyExclusiveAndKeepBothSetsOfDimensions() {
        var store = source.store("cloud");
        store.data.put("capsule_size_enabled", true);
        store.data.put("capsule_width_percent", 135);
        store.data.put("capsule_fixed_width_dp", 160);
        var state = coordinator.read("cloud");
        var fixed = coordinator.write("cloud", "capsule_fixed_size_enabled", true, state.revision());
        assertEquals("ok", fixed.status());
        assertEquals(1, store.writes);
        assertEquals(false, fixed.state().values().get("capsule_size_enabled"));
        assertEquals(true, fixed.state().values().get("capsule_fixed_size_enabled"));
        assertEquals("conflict", coordinator.write("cloud", "capsule_size_enabled", true, state.revision()).status());
        var percent = coordinator.write("cloud", "capsule_size_enabled", true, fixed.state().revision());
        assertEquals("ok", percent.status());
        assertEquals(2, store.writes);
        assertEquals(true, percent.state().values().get("capsule_size_enabled"));
        assertEquals(false, percent.state().values().get("capsule_fixed_size_enabled"));
        assertEquals(135, percent.state().values().get("capsule_width_percent"));
        assertEquals(160, percent.state().values().get("capsule_fixed_width_dp"));
    }

    @Test public void readingSettingsDoesNotRewriteInstallerOrIconChoices() {
        var installer = source.store("installer");
        installer.data.put("enabled", true);
        assertEquals(Map.of("enabled", true), coordinator.read("installer").values());
        assertEquals(0, installer.writes);

        var icons = source.store("icons");
        var order = new dev.howard.colorosenhance.icons.IconOrder(List.of("mute"), List.of("wifi", "volume"));
        var saved = Map.of("shade_only.mute", true, "shade_only.volume", false,
                dev.howard.colorosenhance.icons.IconOrder.KEY, order.encode());
        icons.data.putAll(saved);
        assertEquals(saved, coordinator.read("icons").values());
        assertEquals(0, icons.writes);
    }

    @Test public void panelHandleOnlyUsesNavigationAndResetsToNative() {
        String key = dev.howard.colorosenhance.navigation.NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE;
        source.store("control_center").data.put(key, true);
        var state = coordinator.read("navigation");
        assertFalse(state.values().containsKey(key));
        assertEquals(0, source.store("navigation").writes);
        var updated = coordinator.write("navigation", key, true, state.revision());
        assertEquals("ok", updated.status());
        assertEquals(true, updated.state().values().get(key));
        assertEquals("ok", coordinator.reset("navigation", updated.state().revision()).status());
        source.identity = new Object();
        assertFalse(coordinator.read("navigation").values().containsKey(key));
        assertEquals(0, source.store("control_center").writes);
    }

    @Test public void twoFrontendsShareAcknowledgedValuesAndRejectStaleWrite() {
        PreferenceSession a = coordinator.session("battery");
        assertNotNull("Shared configuration owner must exist", a);
        assertSame(a, coordinator.session("battery"));
        long old = coordinator.read("battery").revision();
        assertTrue(a.save("enabled", true));
        assertEquals("conflict", coordinator.write("battery", "weight", 650, old).status());
        long latest = coordinator.read("battery").revision();
        assertEquals("ok", coordinator.write("battery", "weight", 650, latest).status());
        assertEquals(Map.of("enabled",true,"weight",650), source.store("battery").data);
    }

    @Test public void unknownValuesSurviveKnownKeyChangesAndSnapshotsCannotMutateStore() {
        source.store("battery").data.put("future_values", Set.of("x", "y"));
        SettingsCoordinator.State state = coordinator.read("battery");
        assertNotNull(state);
        assertEquals("ok", coordinator.write("battery", "weight", 650, state.revision()).status());
        assertEquals(Set.of("x","y"), source.store("battery").data.get("future_values"));
        assertThrows(UnsupportedOperationException.class, () -> coordinator.read("battery").values().put("enabled",true));
    }

    @Test public void invalidInputsNeverReachPersistence() {
        for (Object[] attempt : List.of(new Object[]{"secret", "pin", "1234"},
                new Object[]{"battery", "pin", 1234}, new Object[]{"battery", "weight", 651},
                new Object[]{"battery", "weight", 1001}, new Object[]{"battery", "enabled", "true"})) {
            assertEquals("invalid", coordinator.write((String)attempt[0], (String)attempt[1], attempt[2], -1).status());
        }
        assertTrue(source.stores.values().stream().allMatch(s -> s.writes == 0));
        assertEquals("invalid", coordinator.reset("sim", -1).status());
    }

    @Test public void failedRollbackRemainsUncertainUntilActualConnectionChanges() {
        PreferenceSession session = coordinator.session("aod");
        assertNotNull(session);
        source.store("aod").failAlways = true;
        long version = coordinator.read("aod").revision();
        assertEquals("uncertain", coordinator.write("aod","enabled",true,version).status());
        coordinator.refresh();
        assertFalse(coordinator.read("aod").writable());
        assertFalse(coordinator.read("aod").values().containsKey("enabled"));
        assertSame(session, coordinator.session("aod"));
        source.identity = new Object(); source.store("aod").failAlways = false;
        assertTrue(coordinator.read("aod").writable());
        assertEquals("conflict", coordinator.write("aod","enabled",true,version).status());
    }

    @Test public void refreshedExternalChangeConflictsWithOldSnapshot() {
        SettingsCoordinator.State old = coordinator.read("cloud");
        assertNotNull(old);
        source.store("cloud").data.put("recents", true);
        coordinator.refresh();
        assertEquals("conflict", coordinator.write("cloud","fullscreen",true,old.revision()).status());
        assertEquals(Boolean.TRUE, coordinator.read("cloud").values().get("recents"));
    }

    @Test public void entryVisibilityDoesNotBecomeAFifthEnabledFeature() {
        assertNotNull(coordinator.session("integration"));
        assertTrue(coordinator.session("integration").flag("show_entry",true));
        long version = coordinator.read("integration").revision();
        assertEquals("ok",coordinator.write("integration","show_entry",false,version).status());
        assertNull(SettingsCatalog.find("integration"));
        assertFalse(coordinator.session("battery").flag("enabled",false));
    }

    @Test public void navigationTransitionParametersRequireBothSwitchesAndRetainTheirValues() {
        var group = dev.howard.colorosenhance.navigation.NavigationFollowModule.GROUP;
        var optimize = dev.howard.colorosenhance.navigation.NavigationFollowModule.TRANSITION_OPTIMIZATIONS;
        var start = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.OPEN_START;
        var width = SettingsCatalog.find(group).items().stream()
                .filter(item -> start.equals(item.key())).findFirst().orElseThrow();
        assertEquals("invalid", coordinator.write(group, optimize, true, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, "enabled", true, coordinator.read(group).revision()).status());
        assertFalse(width.visible(coordinator.read(group).values()));
        assertEquals("invalid", coordinator.write(group, start, 54, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, optimize, true, coordinator.read(group).revision()).status());
        assertTrue(width.visible(coordinator.read(group).values()));
        assertEquals("ok", coordinator.write(group, start, 54, coordinator.read(group).revision()).status());
        assertEquals("invalid", coordinator.write(group, start, 95, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, optimize, false, coordinator.read(group).revision()).status());
        assertFalse(width.visible(coordinator.read(group).values()));
        assertEquals(54, coordinator.read(group).values().get(start));
        assertEquals("ok", coordinator.write(group, optimize, true, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, "enabled", false, coordinator.read(group).revision()).status());
        assertFalse(width.visible(coordinator.read(group).values()));
        assertEquals(Boolean.TRUE, coordinator.read(group).values().get(optimize));
        assertEquals("invalid", coordinator.write(group, start, 55, coordinator.read(group).revision()).status());
    }

    @Test public void navigationFadeStrengthsAreIndependentAndLinearKeepsTheSavedStrength() {
        String group = dev.howard.colorosenhance.navigation.NavigationFollowModule.GROUP;
        String optimize = dev.howard.colorosenhance.navigation.NavigationFollowModule.TRANSITION_OPTIMIZATIONS;
        String openCurve = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.OPEN_CURVE;
        String closeCurve = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.CLOSE_CURVE;
        String openStrength = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.OPEN_STRENGTH;
        String closeStrength = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.CLOSE_STRENGTH;
        assertEquals("invalid", coordinator.write(group, openCurve, 2, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, "enabled", true, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, optimize, true, coordinator.read(group).revision()).status());

        assertEquals("invalid", coordinator.write(group, openCurve, 4, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, openStrength, 25, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, openCurve, 0, coordinator.read(group).revision()).status());
        assertEquals("invalid", coordinator.write(group, openStrength, 95, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, closeCurve, 3, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, closeStrength, 60, coordinator.read(group).revision()).status());
        assertEquals("ok", coordinator.write(group, openCurve, 2, coordinator.read(group).revision()).status());
        var motion = dev.howard.colorosenhance.navigation.NavigationTransitionMotion.from(coordinator.read(group).values());
        assertEquals(25, motion.openFade().strength());
        assertEquals(60, motion.closeFade().strength());
        assertEquals(2, motion.openFade().preset().ordinal());
        assertEquals(3, motion.closeFade().preset().ordinal());
    }

    @Test public void transparentNavigationBackgroundIsOffByDefaultAndIndependentOfHandleSettings() {
        var group = dev.howard.colorosenhance.navigation.NavigationFollowModule.GROUP;
        var key = dev.howard.colorosenhance.navigation.NavigationFollowModule.TRANSPARENT_BACKGROUND;
        var item = SettingsCatalog.find(group).items().stream()
                .filter(option -> key.equals(option.key())).findFirst().orElseThrow();
        assertFalse(item.defaultFlag());
        assertTrue(item.visible(Map.of()));
        assertTrue(SettingsCatalog.controlEnabled(group, key, Map.of()));
        assertEquals("ok", coordinator.write(group, key, true, coordinator.read(group).revision()).status());
        assertEquals(Map.of(key, true), source.store(group).data);
    }

    private static class Source implements SettingsCoordinator.Source {
        Object identity = new Object(); final Map<String,Store> stores = new HashMap<>();
        public Object identity() { return identity; }
        public PreferenceSession.Store open(String group) { return store(group); }
        Store store(String group) { return stores.computeIfAbsent(group,k -> new Store()); }
    }
    private static class Store implements PreferenceSession.Store {
        final Map<String,Object> data = new HashMap<>(); boolean failAlways; int writes;
        public Map<String,?> read() { return new HashMap<>(data); }
        public boolean replace(Map<String,Object> next) { writes++; data.clear(); data.putAll(next); return !failAlways; }
    }
}
