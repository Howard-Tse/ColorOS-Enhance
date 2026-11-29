package dev.howard.colorosenhance.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public final class DiagnosticStoreTest {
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
