package dev.howard.colorosenhance.diagnostics;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class DiagnosticStore extends SQLiteOpenHelper {
    static final long RETENTION_MS = 86_400_000;
    static final int LIMIT = 512;
    private static final int CRASH_LIMIT = 64;
    private static final Map<String, DiagnosticPoint> POINTS = byName(DiagnosticPoint.values());
    private static final Map<String, DiagnosticPoint.State> STATES = byName(DiagnosticPoint.State.values());
    private static DiagnosticStore instance;
    record Signal(DiagnosticPoint point, DiagnosticPoint.State state, long time, String detail) {
        Signal(DiagnosticPoint point, DiagnosticPoint.State state, long time) { this(point, state, time, ""); }
    }
    record Latest(Signal signal, int boot, long update) { }
    private final long updated;

    static synchronized DiagnosticStore get(Context context) {
        if (instance == null) instance = new DiagnosticStore(context.getApplicationContext());
        return instance;
    }

    private DiagnosticStore(Context context) {
        super(context, "module_diagnostics.db", null, 1);
        long update;
        try { update = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime; }
        catch (android.content.pm.PackageManager.NameNotFoundException absent) { update = -1; }
        updated = update;
    }

    static int boot(Context context) { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
    long appUpdated() { return updated; }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE events (_id INTEGER PRIMARY KEY, point TEXT NOT NULL, state TEXT NOT NULL, time INTEGER NOT NULL, detail TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE TABLE latest (point TEXT PRIMARY KEY, state TEXT NOT NULL, time INTEGER NOT NULL, boot INTEGER NOT NULL, app_update INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    @Override public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        // Isolate the new identifiers so an older APK can still read its diagnostic tables.
        db.execSQL("CREATE TABLE IF NOT EXISTS crash_events (_id INTEGER PRIMARY KEY, point TEXT NOT NULL, state TEXT NOT NULL, time INTEGER NOT NULL, detail TEXT NOT NULL DEFAULT '', UNIQUE(point,state,time,detail))");
        db.execSQL("CREATE TABLE IF NOT EXISTS crash_latest (point TEXT PRIMARY KEY, state TEXT NOT NULL, time INTEGER NOT NULL, boot INTEGER NOT NULL, app_update INTEGER NOT NULL)");
        // This optional column is additive. Older APKs use explicit column lists
        // and can still read the database when a test build is rolled back.
        // Old versions parse enum names strictly. Keep newer probes out of their queries.
        db.execSQL("CREATE TABLE IF NOT EXISTS feature_events (_id INTEGER PRIMARY KEY, point TEXT NOT NULL, state TEXT NOT NULL, time INTEGER NOT NULL, detail TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS feature_latest (point TEXT PRIMARY KEY, state TEXT NOT NULL, time INTEGER NOT NULL, boot INTEGER NOT NULL, app_update INTEGER NOT NULL)");
        try (Cursor columns = db.rawQuery("PRAGMA table_info(events)", null)) {
            int name = columns.getColumnIndexOrThrow("name");
            while (columns.moveToNext()) if ("detail".equals(columns.getString(name))) return;
        }
        db.execSQL("ALTER TABLE events ADD COLUMN detail TEXT NOT NULL DEFAULT ''");
    }

    void record(List<Signal> signals, int boot, long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Signal signal : signals) {
                ContentValues values = new ContentValues();
                values.put("point", signal.point.name()); values.put("state", signal.state.name()); values.put("time", signal.time);
                boolean crash = signal.point.isCrashGuard();
                if (signal.time >= now - RETENTION_MS) {
                    values.put("detail", signal.detail);
                    if (crash) db.insertWithOnConflict("crash_events", null, values, SQLiteDatabase.CONFLICT_IGNORE);
                    else db.insertOrThrow(signal.point.extended() ? "feature_events" : "events", null, values);
                    values.remove("detail");
                }
                if (!signal.detail.isEmpty()) continue;
                values.put("boot", boot); values.put("app_update", updated);
                db.replaceOrThrow(crash ? "crash_latest" : signal.point.extended() ? "feature_latest" : "latest", null, values);
            }
            trim(db, now);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private static void trim(SQLiteDatabase db, long now) {
        String[] cutoff = {Long.toString(now - RETENTION_MS)};
        db.delete("events", "time < ?", cutoff);
        db.delete("feature_events", "time < ?", cutoff);
        db.execSQL("DELETE FROM feature_events WHERE _id IN (SELECT _id FROM feature_events ORDER BY _id DESC LIMIT -1 OFFSET 128)");
        db.delete("crash_events", "time < ?", cutoff);
        db.execSQL("DELETE FROM crash_events WHERE _id IN (SELECT _id FROM crash_events ORDER BY time DESC, _id DESC LIMIT -1 OFFSET "
                + CRASH_LIMIT + ")");
        db.execSQL("DELETE FROM events WHERE _id IN (SELECT _id FROM events ORDER BY _id DESC LIMIT -1 OFFSET ("
                + LIMIT + " - (SELECT COUNT(*) FROM crash_events) - (SELECT COUNT(*) FROM feature_events)))");
    }

    List<Signal> recent(long now, long duration) {
        SQLiteDatabase db = getWritableDatabase();
        trim(db, now);
        List<Signal> result = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT point,state,time,detail FROM ("
                + "SELECT _id,point,state,time,detail,0 AS crash FROM events UNION ALL "
                + "SELECT _id,point,state,time,detail,0 AS crash FROM feature_events UNION ALL "
                + "SELECT _id,point,state,time,detail,1 AS crash FROM crash_events"
                + ") WHERE time >= ? AND time <= ? ORDER BY time ASC, crash ASC, _id ASC",
                new String[]{Long.toString(now - Math.min(duration, RETENTION_MS)), Long.toString(now)})) {
            while (cursor.moveToNext()) {
                Signal signal = signal(cursor, true);
                if (signal != null) result.add(signal);
            }
        }
        return result;
    }

    Map<DiagnosticPoint, Latest> latest() {
        Map<DiagnosticPoint, Latest> result = new EnumMap<>(DiagnosticPoint.class);
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT point,state,time,boot,app_update FROM latest UNION ALL "
                + "SELECT point,state,time,boot,app_update FROM feature_latest UNION ALL "
                + "SELECT point,state,time,boot,app_update FROM crash_latest", null)) {
            while (cursor.moveToNext()) {
                Signal signal = signal(cursor, false);
                if (signal != null) result.put(signal.point, new Latest(signal, cursor.getInt(3), cursor.getLong(4)));
            }
        }
        return result;
    }

    Map<DiagnosticPoint, Signal> latestDetails() {
        Map<DiagnosticPoint, Signal> result = new EnumMap<>(DiagnosticPoint.class);
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT point,state,time,detail FROM events WHERE detail <> '' "
                + "UNION ALL SELECT point,state,time,detail FROM feature_events WHERE detail <> '' ORDER BY time DESC", null)) {
            while (cursor.moveToNext()) {
                Signal signal = signal(cursor, true);
                if (signal != null) result.putIfAbsent(signal.point, signal);
            }
        }
        return result;
    }

    // Other builds may have recorded different probes or states. Leave those rows for builds that understand them.
    private static Signal signal(Cursor cursor, boolean withDetail) {
        DiagnosticPoint point = POINTS.get(cursor.getString(0));
        DiagnosticPoint.State state = STATES.get(cursor.getString(1));
        if (point == null || state == null) return null;
        return new Signal(point, state, cursor.getLong(2), withDetail ? cursor.getString(3) : "");
    }

    private static <E extends Enum<E>> Map<String, E> byName(E[] values) {
        Map<String, E> result = new HashMap<>();
        for (E value : values) result.put(value.name(), value);
        return result;
    }
}
