package dev.howard.colorosenhance.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public final class DiagnosticStoreTest {
    @Before public void clearDiagnosticTables() {
        var db = DiagnosticStore.get(RuntimeEnvironment.getApplication()).getWritableDatabase();
        for (String table : List.of("events", "latest", "crash_events", "crash_latest", "feature_events", "feature_latest"))
            db.delete(table, null, null);
    }

    @Test public void latestSkipsUnrecognizedRowsWithoutDeletingThemOrLosingCrashStatus() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        var db = store.getWritableDatabase();
        db.execSQL("INSERT INTO latest VALUES ('OTHER_BUILD', 'ACTIVE', 1, 1, 1)");
        db.execSQL("INSERT INTO feature_latest VALUES ('ICON_STYLE', 'NEW_STATE', 2, 1, 1)");
        db.execSQL("INSERT INTO crash_latest VALUES ('OTHER_HOST', 'READY', 3, 1, 1)");
        var battery = new DiagnosticStore.Signal(DiagnosticPoint.BATTERY, DiagnosticPoint.State.ACTIVE, 4);
        var guard = new DiagnosticStore.Signal(DiagnosticPoint.CRASH_SYSTEM_UI, DiagnosticPoint.State.SAFE_MODE, 5);
        store.record(List.of(battery, guard), 2, 5);

        assertEquals(Map.of(battery.point(), new DiagnosticStore.Latest(battery, 2, store.appUpdated()),
                guard.point(), new DiagnosticStore.Latest(guard, 2, store.appUpdated())), store.latest());
        try (var rows = db.rawQuery("SELECT point FROM latest WHERE point = 'OTHER_BUILD' UNION ALL "
                + "SELECT point FROM feature_latest WHERE state = 'NEW_STATE' UNION ALL "
                + "SELECT point FROM crash_latest WHERE point = 'OTHER_HOST'", null)) {
            assertEquals(3, rows.getCount());
        }
    }

    @Test public void latestDetailsUsesNewestRecognizedStateWhenNewerRowsAreUnknown() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        var db = store.getWritableDatabase();
        var detail = new DiagnosticStore.Signal(DiagnosticPoint.ICON_STYLE, DiagnosticPoint.State.ACTIVE, 2, "current");
        store.record(List.of(new DiagnosticStore.Signal(detail.point(), detail.state(), 1, "older"), detail), 1, 4);
        db.execSQL("INSERT INTO feature_events (point,state,time,detail) VALUES ('ICON_STYLE','NEW_STATE',3,'unknown')");
        db.execSQL("INSERT INTO events (point,state,time,detail) VALUES ('OTHER_BUILD','ACTIVE',4,'unknown')");

        assertEquals(Map.of(detail.point(), detail), store.latestDetails());
    }

    @Test public void recentExportsRecognizedEventsInOrderAcrossIncompatibleRows() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        var db = store.getWritableDatabase();
        var first = new DiagnosticStore.Signal(DiagnosticPoint.SETTINGS, DiagnosticPoint.State.ACTIVE, 1, "first");
        var last = new DiagnosticStore.Signal(DiagnosticPoint.CRASH_LAUNCHER, DiagnosticPoint.State.READY, 5);
        store.record(List.of(first, last), 1, 5);
        db.execSQL("INSERT INTO events (point,state,time) VALUES ('SETTINGS','NEW_STATE',2)");
        db.execSQL("INSERT INTO feature_events (point,state,time,detail) VALUES ('OTHER_BUILD','READY',3,'unknown')");
        db.execSQL("INSERT INTO crash_events (point,state,time) VALUES ('CRASH_SYSTEM_UI','NEW_STATE',4)");

        assertEquals(List.of(first, last), store.recent(5, 5));
    }

    @Test public void keepsHomePanelAndLockReportsIndependentAcrossHistoryTrim() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        long now = 2 * DiagnosticStore.RETENTION_MS;
        var batch = new ArrayList<DiagnosticStore.Signal>();
        batch.add(new DiagnosticStore.Signal(DiagnosticPoint.ICON_SHADE_HANDOFF, DiagnosticPoint.State.INSTALLED, now));
        batch.add(new DiagnosticStore.Signal(DiagnosticPoint.ICON_LOCK_ORDER, DiagnosticPoint.State.WAITING, now));
        for (int i = 0; i < 150; i++) batch.add(new DiagnosticStore.Signal(DiagnosticPoint.ICON_HOME_ORDER,
                DiagnosticPoint.State.ACTIVE, now));
        store.record(batch, 3, now);
        assertEquals(129, store.recent(now, 1000).size());
        var latest = store.latest();
        assertEquals(DiagnosticPoint.State.ACTIVE, latest.get(DiagnosticPoint.ICON_HOME_ORDER).signal().state());
        assertEquals(DiagnosticPoint.State.INSTALLED, latest.get(DiagnosticPoint.ICON_SHADE_HANDOFF).signal().state());
        assertEquals(DiagnosticPoint.State.WAITING, latest.get(DiagnosticPoint.ICON_LOCK_ORDER).signal().state());
    }

    @Test public void boundsHistoryByAgeAndCountWithoutDiscardingLastFeatureStatus() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        long now = 2 * DiagnosticStore.RETENTION_MS;
        store.record(List.of(new DiagnosticStore.Signal(DiagnosticPoint.SETTINGS, DiagnosticPoint.State.INSTALLED,
                now - DiagnosticStore.RETENTION_MS - 1)), 2, now);
        List<DiagnosticStore.Signal> batch = new ArrayList<>();
        for (int i = 527; i >= 0; i--) batch.add(new DiagnosticStore.Signal(DiagnosticPoint.MEDIA_WAVE_CAPTURE,
                DiagnosticPoint.State.ACTIVE, now - i));
        store.record(batch, 3, now);

        var events = store.recent(now, DiagnosticStore.RETENTION_MS);
        assertEquals(DiagnosticStore.LIMIT, events.size());
        assertEquals(now - DiagnosticStore.LIMIT + 1, events.getFirst().time());
        assertEquals(now, events.getLast().time());
        assertEquals(3, store.recent(now, 2).size());
        assertTrue(store.latest().containsKey(DiagnosticPoint.SETTINGS));
        assertEquals(3, store.latest().get(DiagnosticPoint.MEDIA_WAVE_CAPTURE).boot());
    }

    @Test public void runtimeDetailsAreExportableWithoutReplacingTheLiveState() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        long now = 2 * DiagnosticStore.RETENTION_MS;
        DiagnosticPoint point = DiagnosticPoint.MEDIA_WAVE_CAPTURE;
        var detail = new DiagnosticStore.Signal(point, DiagnosticPoint.State.NATIVE, now,
                "active-a2dp=LHDCV5 route=UNSAFE reason=output=OFFLOAD");
        store.record(List.of(new DiagnosticStore.Signal(point, DiagnosticPoint.State.ACTIVE, now - 1), detail), 2, now);
        assertEquals(detail, store.recent(now, 0).getLast());
        assertEquals(DiagnosticPoint.State.ACTIVE, store.latest().get(point).signal().state());
    }

    @Test public void crashHistoryUsesTheActualExitTimeAndSurvivesRepeatedReports() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        long now = 2 * DiagnosticStore.RETENTION_MS;
        var point = DiagnosticPoint.CRASH_SYSTEM_UI;
        var incident = new DiagnosticStore.Signal(point, DiagnosticPoint.State.FAILED,
                now - 25_000, "Native crash, signal=11");
        store.record(List.of(incident, new DiagnosticStore.Signal(point, DiagnosticPoint.State.SAFE_MODE, now)), 2, now);
        store.record(List.of(incident), 2, now);
        assertEquals(1, store.recent(now, 60_000).stream().filter(incident::equals).count());
        assertFalse(store.recent(now, 10_000).contains(incident));
        assertEquals(DiagnosticPoint.State.SAFE_MODE, store.latest().get(point).signal().state());
        try (var rows = store.getReadableDatabase().rawQuery(
                "SELECT point FROM events WHERE point = ? UNION ALL SELECT point FROM latest WHERE point = ?",
                new String[]{point.name(), point.name()})) {
            assertFalse(rows.moveToFirst()); // An earlier APK can still read its own tables.
        }
    }

    @Test public void olderEventRowsSurviveOpeningAndKeepTheOldInsertContract() {
        DiagnosticStore store = DiagnosticStore.get(RuntimeEnvironment.getApplication());
        try (var db = android.database.sqlite.SQLiteDatabase.create(null)) {
            db.execSQL("CREATE TABLE events (_id INTEGER PRIMARY KEY, point TEXT, state TEXT, time INTEGER)");
            db.execSQL("INSERT INTO events (point, state, time) VALUES ('SETTINGS', 'ACTIVE', 1)");
            store.onOpen(db);
            store.onOpen(db);
            db.execSQL("INSERT INTO events (point, state, time) VALUES ('SETTINGS', 'ACTIVE', 2)");
            try (var rows = db.rawQuery("SELECT detail FROM events ORDER BY time", null)) {
                assertEquals(2, rows.getCount());
                while (rows.moveToNext()) assertEquals("", rows.getString(0));
            }
        }
    }

    @Test public void failureDetailContainsSymbolsWithoutTheExceptionTextOrPaths() {
        var error = new IllegalStateException("private-content", new SecurityException("private-cause"));
        error.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("dev.lsposed.fluidcloud.HookEntry", "initialize", "/private-path", 32),
                new StackTraceElement("other.application.Screen", "resume", "Screen.kt", 50)});
        String detail = DiagnosticFailure.describe(error);
        assertTrue(detail.contains("HookEntry.initialize:32"));
        assertTrue(detail.contains("caused-by=java.lang.SecurityException"));
        assertFalse(detail.contains("private"));
        assertFalse(detail.contains("other.application"));
    }
}
