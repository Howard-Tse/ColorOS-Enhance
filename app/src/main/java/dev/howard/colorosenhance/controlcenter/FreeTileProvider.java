package dev.howard.colorosenhance.controlcenter;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import dev.howard.colorosenhance.EnhanceApplication;
import dev.howard.colorosenhance.SettingsCoordinator;
import java.util.Objects;

/** Only this user's preinstalled SystemUI may submit layout or inventory. No general preferences access. */
public final class FreeTileProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        boolean inventory = TileInventory.METHOD.equals(method);
        if ((!inventory && !"publish".equals(method)) || getContext() == null) return Bundle.EMPTY;
        try {
            ApplicationInfo app = getContext().getPackageManager().getApplicationInfo("com.android.systemui", 0);
            if (app.uid != Binder.getCallingUid()
                    || (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0)
                throw new SecurityException("SystemUI required");
        } catch (PackageManager.NameNotFoundException missing) {
            throw new SecurityException("SystemUI unavailable");
        }
        if (inventory) {
            if (TileInventory.read(arg).isEmpty()) return Bundle.EMPTY;
            long identity = Binder.clearCallingIdentity();
            try {
                var prefs = TileInventory.storage(getContext());
                if (!arg.equals(prefs.getString(TileInventory.LIST, null)))
                    prefs.edit().putString(TileInventory.LIST, arg).apply();
                var reply = new Bundle();
                reply.putBoolean("accepted", true);
                return reply;
            } finally { Binder.restoreCallingIdentity(identity); }
        }
        if (extras == null || !FreeTileSnapshot.valid(arg)) return Bundle.EMPTY;
        String expected = extras.getString("base");
        if (expected != null && !FreeTileSnapshot.valid(expected)) return Bundle.EMPTY;
        var result = new Bundle();
        long token = Binder.clearCallingIdentity();
        try {
            var owner = (EnhanceApplication) getContext().getApplicationContext();
            result.putString("status", publish(owner.settings(), expected, arg));
        } finally { Binder.restoreCallingIdentity(token); }
        return result;
    }

    static String publish(SettingsCoordinator settings, String expected, String next) {
        if (!FreeTileSnapshot.valid(next)) return "invalid";
        synchronized (settings) {
            var state = settings.read(ControlCenterConfig.GROUP);
            if (state == null || !state.writable()) return "unavailable";
            Object current = state.values().get(FreeTileSnapshot.KEY);
            if (next.equals(current)) return "ok";
            if (!Objects.equals(expected, current)) return "conflict";
            return settings.write(ControlCenterConfig.GROUP, FreeTileSnapshot.KEY, next, state.revision()).status();
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
