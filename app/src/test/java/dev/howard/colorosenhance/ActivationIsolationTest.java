package dev.howard.colorosenhance;

import static org.junit.Assert.*;

import android.content.Context;
import dev.howard.colorosenhance.migration.PackageActivation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
public class ActivationIsolationTest {
    @Test public void togglingTheEntryAndRestoringABackupOnlyReplaceOrdinarySettings() {
        var context = RuntimeEnvironment.getApplication();
        var gate = context.getSharedPreferences(PackageActivation.GROUP, Context.MODE_PRIVATE);
        var entry = context.getSharedPreferences("integration", Context.MODE_PRIVATE);
        var source = new SettingsCoordinator.Source() {
            public Object identity() { return this; }
            public PreferenceSession.Store open(String group) {
                assertEquals("integration", group);
                return new PreferenceSession.Store() {
                    public Map<String, ?> read() { return entry.getAll(); }
                    public boolean replace(Map<String, Object> values) {
                        var edit = entry.edit().clear();
                        values.forEach((key, value) -> edit.putBoolean(key, (Boolean) value));
                        return edit.commit();
                    }
                };
            }
        };
        var settings = new SettingsCoordinator(() -> source, () -> {});
        assertNull(settings.session(PackageActivation.GROUP));
        assertFalse(SettingsBackup.exportScopes().stream().anyMatch(scope -> scope.key().equals(PackageActivation.GROUP)));
        String file = SettingsBackup.encode(Map.of("integration", Map.of("show_entry", true, PackageActivation.READY, false),
                PackageActivation.GROUP, Map.of(PackageActivation.READY, false)), Set.of("integration"), List.of());
        assertFalse(file.contains(PackageActivation.READY));
        var plan = SettingsBackup.decode(file);
        assertEquals(Map.of("show_entry", true), plan.groups().get("integration"));
        for (boolean ready : new boolean[]{true, false}) {
            gate.edit().putBoolean(PackageActivation.READY, ready).commit();
            var toggle = settings.write("integration", "show_entry", false, settings.read("integration").revision());
            assertEquals("ok", toggle.status());
            assertEquals("ok", settings.restoreGroup("integration", settings.read("integration").revision(),
                    plan.groups().get("integration"), Set.of()));
            assertEquals(Map.of("show_entry", true), entry.getAll());
            assertEquals(Map.of(PackageActivation.READY, ready), gate.getAll());
            assertEquals(ready, PackageActivation.allowed(group -> context.getSharedPreferences(group, Context.MODE_PRIVATE)));
        }
    }
}
