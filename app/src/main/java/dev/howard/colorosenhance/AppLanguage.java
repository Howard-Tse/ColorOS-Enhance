package dev.howard.colorosenhance;

import android.app.LocaleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.LocaleList;
import androidx.annotation.StringRes;
import java.util.Locale;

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

    public LocaleList override(LocaleList hostLocales) {
        return this == SYSTEM_DEFAULT ? hostLocales : LocaleList.forLanguageTags(languageTag);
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
        Locale locale = locales.get(0);
        if ("en".equals(locale.getLanguage())) return ENGLISH;
        if (!"zh".equals(locale.getLanguage())) return SYSTEM_DEFAULT;
        String script = locale.getScript();
        String country = locale.getCountry();
        return "Hans".equals(script) || (script.isEmpty()
                && (country.isEmpty() || "CN".equals(country) || "SG".equals(country)))
                ? SIMPLIFIED_CHINESE : SYSTEM_DEFAULT;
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
