package dev.howard.colorosenhance;

import android.app.LocaleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.LocaleList;
import androidx.annotation.StringRes;
import android.content.res.Configuration;

/** Android stores this language setting for the standalone app package. */
public enum AppLanguage {
    SYSTEM_DEFAULT("", R.string.language_system_default, "System default"),
    ENGLISH("en", R.string.language_english, "English"),
    SIMPLIFIED_CHINESE("zh-Hans", R.string.language_simplified_chinese, "简体中文");

    public static final String KEY = "module_locale";
    public static final String REMOTE_GROUP = "module_presentation";
    private final String languageTag;
    private final int label;
    private final String fallbackLabel;

    AppLanguage(String languageTag, @StringRes int label, String fallbackLabel) {
        this.languageTag = languageTag;
        this.label = label;
        this.fallbackLabel = fallbackLabel;
    }

    @StringRes
    public int label() {
        return label;
    }

    public String tag() { return languageTag; }

    public String displayLabel(Context context) {
        return LocalizedText.fromModule(context, label, fallbackLabel);
    }

    public LocaleList override(LocaleList phoneLocales) {
        AppLanguage effective = this;
        if (effective == SYSTEM_DEFAULT) {
            // Android may otherwise choose a secondary Chinese locale on a non-Chinese phone.
            effective = !phoneLocales.isEmpty() && "zh".equals(phoneLocales.get(0).getLanguage())
                    ? SIMPLIFIED_CHINESE : ENGLISH;
        }
        return LocaleList.forLanguageTags(effective.tag());
    }

    /** Accept only the wire values this module itself can publish. */
    public static AppLanguage validated(Object value) {
        if (!(value instanceof String tag)) return null;
        return switch (tag) {
            case "" -> SYSTEM_DEFAULT;
            case "en" -> ENGLISH;
            case "zh-Hans" -> SIMPLIFIED_CHINESE;
            default -> null;
        };
    }

    static AppLanguage fromAndroid(LocaleList locales) {
        if (locales.isEmpty()) return SYSTEM_DEFAULT;
        return switch (locales.get(0).getLanguage()) {
            case "en" -> ENGLISH;
            case "zh" -> SIMPLIFIED_CHINESE;
            default -> SYSTEM_DEFAULT;
        };
    }

    LocaleList resolve(Context context) {
        if (this != SYSTEM_DEFAULT) return LocaleList.forLanguageTags(languageTag);
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        LocaleList system = manager == null ? null : manager.getSystemLocales();
        if (system == null || system.isEmpty()) system = context.getResources().getConfiguration().getLocales();
        return override(system);
    }

    // An empty application locale list is the saved "System default" choice and also
    // the upgrade path for pre-localization installs. Never persist a guessed locale.
    public static Context forModule(Context base) {
        var display = base.getResources().getConfiguration().getLocales();
        var desired = current(base).resolve(base);
        if (!display.isEmpty() && (desired.get(0).equals(display.get(0))
                || "en".equals(desired.get(0).getLanguage()) && "en".equals(display.get(0).getLanguage()))) return base;
        Configuration override = new Configuration();
        override.setLocales(desired);
        return base.createConfigurationContext(override);
    }

    public void apply(Context context) {
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        if (manager == null) return;
        LocaleList selected = LocaleList.forLanguageTags(languageTag);
        if (!selected.equals(manager.getApplicationLocales())) manager.setApplicationLocales(selected);
    }

    public static AppLanguage current(Context context) {
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        return manager == null ? SYSTEM_DEFAULT : fromAndroid(manager.getApplicationLocales());
    }

    static boolean publish(AppLanguage language, SharedPreferences remote) {
        return remote.edit().putString(KEY, language.tag()).commit();
    }

    static AppLanguage read(SharedPreferences remote) {
        if (remote != null) {
            try {
                AppLanguage language = validated(remote.getString(KEY, null));
                if (language != null) return language;
            } catch (RuntimeException unavailable) {
                // A disconnected or older framework uses the host locale.
            }
        }
        return SYSTEM_DEFAULT;
    }

    public static final class LocaleChangedReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_LOCALE_CHANGED.equals(intent.getAction())
                    && context.getApplicationContext() instanceof EnhanceApplication app) {
                app.syncLanguage();
            }
        }
    }
}
