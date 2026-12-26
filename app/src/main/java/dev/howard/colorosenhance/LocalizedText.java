package dev.howard.colorosenhance;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import androidx.annotation.PluralsRes;
import androidx.annotation.StringRes;
import java.util.function.Supplier;

/** Resolves module resources for native surfaces running inside an Android host. */
public final class LocalizedText {
    private static volatile AppLanguage bridgeLanguage = AppLanguage.SYSTEM_DEFAULT;
    private static volatile Supplier<SharedPreferences> remoteLanguage;

    private LocalizedText() { }

    public static void useBridgeLanguage(AppLanguage language) {
        bridgeLanguage = language;
    }

    public static AppLanguage bridgeLanguage() { return bridgeLanguage; }

    public static void useRemoteLanguage(Supplier<SharedPreferences> open) {
        remoteLanguage = open;
    }

    private static AppLanguage hostLanguage() {
        var remote = remoteLanguage;
        if (remote == null) return bridgeLanguage;
        try {
            return AppLanguage.read(remote.get());
        } catch (RuntimeException unavailable) {
            return AppLanguage.SYSTEM_DEFAULT;
        }
    }

    public static String fromModule(Context context, @StringRes int id, String fallback) {
        try {
            return resources(context).getString(id);
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) {
            return fallback;
        }
    }

    public static String fromModule(Context context, @StringRes int id, String fallback, Object... arguments) {
        try {
            return resources(context).getString(id, arguments);
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) {
            return String.format(context.getResources().getConfiguration().getLocales().get(0), fallback, arguments);
        }
    }

    public static String quantity(Context context, @PluralsRes int id, int quantity, String fallback) {
        return quantity(context, id, quantity, fallback, quantity);
    }

    public static String quantity(Context context, @PluralsRes int id, int quantity, String fallback, Object... arguments) {
        try {
            return resources(context).getQuantityString(id, quantity, arguments);
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) {
            return fallback;
        }
    }

    public static Resources resources(Context context) throws PackageManager.NameNotFoundException {
        if (BuildConfig.APPLICATION_ID.equals(context.getPackageName())) return context.getResources();
        Context module = context.createPackageContext(BuildConfig.APPLICATION_ID, 0);
        Configuration override = new Configuration();
        override.setLocales(hostLanguage().override(context.getResources().getConfiguration().getLocales()));
        return module.createConfigurationContext(override).getResources();
    }
}
