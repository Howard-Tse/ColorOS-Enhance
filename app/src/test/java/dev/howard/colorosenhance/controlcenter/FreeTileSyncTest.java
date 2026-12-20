package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.os.Process;
import dev.howard.colorosenhance.PreferenceSession;
import dev.howard.colorosenhance.SettingsCoordinator;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class FreeTileSyncTest {
    final Context app = RuntimeEnvironment.getApplication();
    final SharedPreferences remote = app.getSharedPreferences("remote", Context.MODE_PRIVATE);
    final int user = Process.myUid() / 100000;
    final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    final Map<String,Object> data = new HashMap<>();
    final SettingsCoordinator.Source source = new SettingsCoordinator.Source() {
        public Object identity() { return this; }
        public PreferenceSession.Store open(String group) {
            assertEquals(ControlCenterConfig.GROUP, group);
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
    final SettingsCoordinator settings = new SettingsCoordinator(() -> source, () -> {});
    final FreeTileSync sync = new FreeTileSync(remote, tasks::add,
            (expected, next) -> FreeTileProvider.publish(settings, expected, next));

    void send() {
        tasks.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    void deliver() {
        remote.edit().putString(KEY, (String)data.get(KEY)).apply();
        sync.changed();
    }

    @Test public void snapshotIsStableAndRejectsMalformedOrOverlappingRecords() {
        var cells = Map.of("f",0,"123",8,FreeTileGrid.WIDTH+"123",4,"ffffffffffffffff",16);
        String encoded = encode(cells);
        assertEquals("v1|123=8|f=0|ffffffffffffffff=16|m123=4", encoded);
        assertEquals(cells, decode(encoded));
        assertEquals(Map.of(), decode(EMPTY));
        assertNull(encode(Map.of("f=0|1",1)));
        assertFalse(valid(0));
        for (String broken : List.of("", "v1|", "v1|a=-1","v1|a=644","v2|a=1","v1|a=0|a=4",
                "v1|aa=1|b=1","v1|a=1|ma=4","v1|a=8|ma=4|b=15","v1|ma=2","v1|a=0|ma=3",
                "v1|a=0|ma=2|b=8|mb=2","v1|app.name=1","v1|a=2|","v1|a=1".repeat(2000)))
            assertFalse(broken, valid(broken));
    }

    @Test public void legacyProjectionMigratesEvenWhileDisabledAndOtherUsersStayLocal() {
        var original = app.createDeviceProtectedStorageContext()
                .getSharedPreferences("colorosenhance_qs_positions_v1_" + user, Context.MODE_PRIVATE);
        original.edit().putInt("b",8).putInt(FreeTileGrid.WIDTH+"b",4).apply();
        var local = sync.bind(app,user);
        send();
        assertEquals("v1|b=8|mb=4",data.get(KEY));
        deliver();
        assertEquals(Map.of("b",8,FreeTileGrid.WIDTH+"b",4),local.getAll());
        var other = sync.bind(app,user+1);
        sync.save(other, Map.of("c",3));
        assertTrue(tasks.isEmpty());
        assertEquals(Map.of("c",3),other.getAll());
        assertEquals("v1|b=8|mb=4",data.get(KEY));
    }

    @Test public void delayedAcknowledgementDoesNotUndoTheLatestDrag() {
        var storage = sync.bind(app,user);
        sync.save(storage,Map.of("a",1));
        sync.save(storage,Map.of("a",2));
        assertEquals(1,tasks.size());
        send();
        assertEquals("v1|a=1",data.get(KEY));
        deliver();
        assertEquals(2,storage.getInt("a",-1));
        send();
        deliver();
        assertEquals("v1|a=2",data.get(KEY));
        assertEquals(Map.of("a",2),storage.getAll());
        assertTrue(tasks.isEmpty());
    }

    @Test public void importedLayoutAndExplicitResetWinAgainstPendingStaleSaves() {
        var storage = sync.bind(app,user);
        sync.save(storage,Map.of("b",1));
        assertEquals("ok",FreeTileProvider.publish(settings,null,"v1|c=8|mc=4"));
        send();
        deliver();
        assertEquals(Map.of("c",8,FreeTileGrid.WIDTH+"c",4),storage.getAll());
        sync.save(storage,Map.of("c",16));
        assertEquals("ok",settings.write(ControlCenterConfig.GROUP,KEY,EMPTY,
                settings.read(ControlCenterConfig.GROUP).revision()).status());
        deliver();
        send();
        assertTrue(storage.getAll().isEmpty());
        assertEquals(EMPTY,data.get(KEY));
        assertEquals("conflict",FreeTileProvider.publish(settings,"v1|c=8|mc=4","v1|c=16"));
        assertEquals("invalid",FreeTileProvider.publish(settings,EMPTY,"v1|invalid"));
    }

    @Test public void restartWithExplicitStockDoesNotReimportOldPositions() {
        var original = app.createDeviceProtectedStorageContext()
                .getSharedPreferences("colorosenhance_qs_positions_v1_" + user, Context.MODE_PRIVATE);
        original.edit().putInt("a",7).apply();
        remote.edit().putString(KEY, EMPTY).apply();
        assertTrue(sync.bind(app,user).getAll().isEmpty());
        assertTrue(tasks.isEmpty());
    }

    @Test public void unpublishedDragSurvivesUnavailableServiceAndRestart() {
        remote.edit().putString(KEY,"v1|a=0").apply();
        data.put(KEY, "v1|a=0");
        var offline = new FreeTileSync(remote, tasks::add, (expected,next) -> "unavailable");
        var local = offline.bind(app,user);
        offline.save(local, Map.of("a",5));
        send();
        assertEquals(5, local.getInt("a",-1));
        var restarted = sync.bind(app,user);
        send();
        deliver();
        assertEquals("v1|a=5",data.get(KEY));
        assertEquals(Map.of("a",5),restarted.getAll());
    }

    @Test public void firstBootMigrationWaitsForUnlockAndRechecksImportedLayout() {
        var users = shadowOf(app.getSystemService(android.os.UserManager.class));
        users.setUserUnlocked(false);
        var local = sync.bind(app,user);
        sync.save(local,Map.of("b",4));
        assertTrue(tasks.isEmpty());
        remote.edit().putString(KEY, "v1|a=8").apply();
        users.setUserUnlocked(true);
        app.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_USER_UNLOCKED));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Map.of("a",8),local.getAll());
        assertTrue(tasks.isEmpty());
        sync.save(local,Map.of("a",4));
        assertEquals(1,tasks.size());
    }

    @Test public void providerRejectsNonSystemUiCaller() {
        var provider = new FreeTileProvider();
        var info = new android.content.pm.ProviderInfo();
        info.authority = "test.free_tiles";
        provider.attachInfo(app, info);
        assertThrows(SecurityException.class, () -> provider.call("publish",EMPTY,new android.os.Bundle()));
        assertNull(provider.query(android.net.Uri.parse("content://test.free_tiles"), null, null, null, null));
    }
}
