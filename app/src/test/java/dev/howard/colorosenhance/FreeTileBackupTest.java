package dev.howard.colorosenhance;

import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.GROUP;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=android.app.Application.class)
public class FreeTileBackupTest {
    private static final String WIDE = "v1|a=8|b=0|ma=4";
    private static final String UNIFIED = "v2|a=0|b=8|c=10|d=16|e=20|ma=4|sb=21|sc=22|sd=41|se=11";
    private static final String CARDS = "v3|a=8|b=2|g0=0|g1=16|hb=1|ma=4|rc=0|rd=2|re=5|sc=21|sd=11|se=22";
    private final Map<String,Object> data = new HashMap<>();
    private final SettingsCoordinator.Source source = new SettingsCoordinator.Source() {
        public Object identity() { return this; }
        public PreferenceSession.Store open(String group) {
            return new PreferenceSession.Store() {
                public Map<String,?> read() { return Map.copyOf(data); }
                public boolean replace(Map<String,Object> next) {
                    data.clear();
                    data.putAll(next);
                    return true;
                }
            };
        }
    };
    private final SettingsCoordinator settings = new SettingsCoordinator(() -> source, () -> {});

    @Test public void controlCenterScopeRoundTripsPositionsWidthAndExplicitStock() {
        for (String layout : List.of(WIDE, UNIFIED, CARDS, EMPTY)) {
            var snapshot = Map.of(GROUP, Map.of("enabled", true, "free_edit", false, KEY, layout));
            var json = SettingsBackup.encode(snapshot, Set.of(GROUP), List.of());
            var plan = SettingsBackup.decode(json);
            assertTrue(plan.issues().isEmpty());
            assertEquals(layout, plan.groups().get(GROUP).get(KEY));
            assertFalse(SettingsBackup.encode(snapshot, Set.of("dock"), List.of()).contains(KEY));
            assertEquals("ok", settings.restoreGroup(GROUP, settings.read(GROUP).revision(),
                    Map.of(KEY, plan.groups().get(GROUP).get(KEY)), Set.of()));
            assertEquals(layout, data.get(KEY));
        }
    }

    @Test public void missingAndInvalidLayoutsLeaveLivePositionsIntact() {
        data.put(KEY, WIDE);
        var old = SettingsBackup.encode(Map.of(GROUP, Map.of("free_edit",true)), Set.of(GROUP), List.of());
        assertFalse(SettingsBackup.decode(old).groups().get(GROUP).containsKey(KEY));
        String json = SettingsBackup.encode(Map.of(GROUP, Map.of("free_edit", true, KEY, WIDE)), Set.of(GROUP), List.of());
        var bad = SettingsBackup.decode(json.replace(WIDE, "v1|a=1|ma=4"));
        assertFalse(bad.issues().isEmpty());
        assertFalse(bad.groups().get(GROUP).containsKey(KEY));
        assertEquals(true, bad.groups().get(GROUP).get("free_edit"));
        assertEquals("invalid", settings.restoreGroup(GROUP, settings.read(GROUP).revision(), Map.of(KEY,"v2"), Set.of()));
        assertEquals(WIDE, data.get(KEY));
    }

    @Test public void alignmentOnlyClearsProjectionAndRespectsConcurrentChanges() {
        data.putAll(Map.of(KEY, CARDS, "enabled",true, "media_style",2, "free_edit",true));
        long revision = settings.read(GROUP).revision();
        assertEquals("ok", settings.write(GROUP, KEY, EMPTY, revision).status());
        assertEquals(Map.of(KEY, EMPTY, "enabled",true, "media_style",2, "free_edit",true), data);
        assertEquals("conflict", settings.write(GROUP, KEY, WIDE, revision).status());
        assertFalse(SettingsCoordinator.validValue("dock", KEY, EMPTY));
        assertEquals("ok", settings.reset(GROUP, settings.read(GROUP).revision()).status());
        assertEquals(FreeTileSnapshot.EMPTY, data.get(KEY));
    }

    @Test public void invalidNewSpansNeverOverwriteAWorkingGridOrOtherPreferences() {
        data.putAll(Map.of(KEY,UNIFIED,"free_edit",true));
        String json=SettingsBackup.encode(Map.of(GROUP, Map.of("free_edit",true,KEY,UNIFIED)),Set.of(GROUP),List.of());
        for (var malformed : List.of(UNIFIED.replace("sc=22","sc=12"),UNIFIED.replace("d=16","d=15"),
                UNIFIED.replace("e=20","e=14"),UNIFIED+"|sd=21")) {
            var decoded=SettingsBackup.decode(json.replace(UNIFIED,malformed));
            assertFalse(decoded.issues().isEmpty());
            assertFalse(decoded.groups().get(GROUP).containsKey(KEY));
            assertEquals(true,decoded.groups().get(GROUP).get("free_edit"));
            assertEquals("invalid",settings.restoreGroup(GROUP,settings.read(GROUP).revision(),
                    Map.of(KEY,malformed),Set.of()));
            assertEquals(UNIFIED,data.get(KEY));
        }
    }
}
