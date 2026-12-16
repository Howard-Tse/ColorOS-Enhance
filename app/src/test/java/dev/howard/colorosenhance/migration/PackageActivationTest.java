package dev.howard.colorosenhance.migration;

import static dev.howard.colorosenhance.migration.PackageActivation.*;
import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
public class PackageActivationTest {
    private SharedPreferences open(String group) {
        return RuntimeEnvironment.getApplication().getSharedPreferences(group, Context.MODE_PRIVATE);
    }
    private final SharedPreferences integration = open("integration");
    private final SharedPreferences gate = open(GROUP);
    private final SharedPreferences local = open("package_migration_v1");
    private Change reconnect() { return reconcile(local, 0, this::open, () -> false); }

    @Test public void freshInstallInitializesOnlyTheDedicatedGroup() {
        assertFalse(allowed(this::open));
        assertTrue(initialize(this::open));
        assertTrue(allowed(this::open));
        assertEquals(Map.of(READY, true), gate.getAll());
        assertTrue(integration.getAll().isEmpty());
    }

    @Test public void ordinaryUpgradeWorksBeforeLaunchAndMigratesOnlyTheMarker() {
        local.edit().putBoolean("complete", true).commit();
        integration.edit().putBoolean("show_entry", false).putBoolean(READY, true).commit();
        assertEquals(State.LEGACY_READY, state(this::open));
        assertTrue(allowed(this::open));
        assertEquals(Change.MIGRATED, reconnect());
        assertEquals(State.READY, state(this::open));
        assertEquals(Map.of("show_entry", false), integration.getAll());
        integration.edit().clear().putBoolean("show_entry", true).commit();
        assertTrue(allowed(this::open));
        assertEquals(Change.NONE, reconnect());
    }

    @Test public void completedHandoverRestoresOnlyTheMissingMarkerOnce() {
        local.edit().putBoolean("complete", true).commit();
        integration.edit().putBoolean("show_entry", true).putString("other", "kept").commit();
        assertFalse(allowed(this::open));
        assertEquals(Change.RESTORED, reconnect());
        assertTrue(allowed(this::open));
        assertEquals(Map.of("show_entry", true, "other", "kept"), integration.getAll());
        assertEquals(Change.NONE, reconcile(local, 0, this::open, () -> { throw new AssertionError(); }));
    }

    @Test public void neitherADisabledGateNorAReadFailureFallsBackToLegacyTrue() {
        local.edit().putBoolean("complete", true).commit();
        integration.edit().putBoolean(READY, true).commit();
        gate.edit().putBoolean(READY, false).commit();
        assertEquals(Change.NONE, reconnect());
        assertFalse(initialize(this::open));
        assertFalse(allowed(this::open));
        gate.edit().putString(READY, "invalid").commit();
        assertEquals(Change.NONE, reconnect());
        assertFalse(allowed(this::open));
        assertEquals(State.UNREADABLE, state(group -> {
            if (GROUP.equals(group)) throw new IllegalStateException();
            throw new AssertionError("read legacy after an error");
        }));
    }

    @Test public void legacyFalseMigratesAsFalseAndSurvivesClearingSettings() {
        local.edit().putBoolean("complete", true).commit();
        integration.edit().putBoolean(READY, false).commit();
        assertFalse(initialize(this::open));
        assertEquals(Change.MIGRATED, reconnect());
        integration.edit().clear().commit();
        assertEquals(Change.NONE, reconnect());
        assertEquals(State.BLOCKED, state(this::open));
    }

    @Test public void refusesIncompleteMigrationSecondaryUserAndPossibleLegacyConflict() {
        assertEquals(Change.NONE, reconnect());
        local.edit().putBoolean("complete", true).commit();
        assertEquals(Change.NONE, reconcile(local, 10, this::open, () -> false));
        assertEquals(Change.NONE, reconcile(local, 0, this::open, () -> true));
        assertEquals(Change.NONE, reconcile(local, 0, this::open, () -> { throw new SecurityException(); }));
        assertEquals(Change.NONE, reconcile(local, 0, group -> { throw new IllegalStateException(); }, () -> false));
        local.edit().putBoolean("attempted", true).commit();
        assertEquals(Change.NONE, reconnect());
        local.edit().remove("attempted").putString("snapshot", "pending").commit();
        assertEquals(Change.NONE, reconnect());
        assertFalse(gate.contains(READY));
        local.edit().putBoolean("imported", true).commit();
        assertEquals(Change.RESTORED, reconnect());
    }

    @Test public void rechecksTheRemoteMarkerBeforeWriting() {
        local.edit().putBoolean("complete", true).commit();
        assertEquals(Change.NONE, reconcile(local, 0, this::open, () -> {
            gate.edit().putBoolean(READY, false).commit();
            return false;
        }));
        assertFalse(allowed(this::open));
    }

    @Test public void failedCommitThatModifiedTheCacheCanBeRetriedOnForeground() {
        local.edit().putBoolean("complete", true).commit();
        var editor = Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "putBoolean" -> proxy;
                    case "commit" -> {
                        gate.edit().putBoolean(READY, true).commit();
                        yield false;
                    }
                    default -> throw new AssertionError(method);
                });
        var prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) ->
                        method.getName().equals("edit") && !gate.contains(READY) ? editor : method.invoke(gate, args));
        assertEquals(Change.NONE, reconcile(local, 0, group -> GROUP.equals(group) ? prefs : open(group), () -> false));
        assertFalse(allowed(this::open));
        assertEquals(Change.RESTORED, reconnect());
    }

    @Test public void failedCommitAndMissingReadbackKeepTheLegacyKey() {
        local.edit().putBoolean("complete", true).commit();
        integration.edit().putBoolean(READY, true).commit();
        for (boolean commit : new boolean[]{false, true}) {
            var editor = Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{SharedPreferences.Editor.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "putBoolean" -> proxy;
                        case "commit" -> commit;
                        default -> throw new AssertionError(method);
                    });
            var prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "contains", "getBoolean" -> false;
                        case "edit" -> editor;
                        default -> throw new AssertionError(method);
                    });
            assertEquals(Change.NONE, reconcile(local, 0, group -> GROUP.equals(group) ? prefs : open(group), () -> false));
            assertTrue(integration.getBoolean(READY, false));
        }
    }
}
