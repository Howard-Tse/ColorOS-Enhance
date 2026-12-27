package dev.howard.colorosenhance.settings;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import dev.howard.colorosenhance.AppLanguage;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.bridge.SettingsBridgeClient;
import java.lang.ref.WeakReference;

final class SettingsEntrance {
    static final String CATEGORY = dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".category";
    private final HostReflection host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsBridgeClient languageClient;
    private Runnable languageDeadline;
    SettingsEntrance(HostReflection host) { this.host = host; }
    void refresh(Object fragment, boolean show) throws ReflectiveOperationException {
        Object screen = host.call(fragment, "getPreferenceScreen");
        Context context = (Context) host.call(fragment, "getContext");
        if (screen == null || context == null) return;
        Object existing = host.call(screen, "findPreference", CATEGORY);
        if (!show) { if (existing != null) host.call(screen, "removePreference", existing); return; }
        if (existing != null) {
            updateTitle(fragment);
            return;
        }
        Object category = host.create("com.oplus.settings.widget.preference.SettingsPreferenceCategory", context);
        Object entry = host.create("com.oplus.settings.widget.preference.SettingsSimpleJumpPreference", context);
        host.call(category, "setKey", CATEGORY);
        host.call(category, "setOrder", 75);
        host.call(category, "setPersistent", false);
        host.call(entry, "setKey", entryKey());
        setTitle(entry, context);
        host.call(entry, "setPersistent", false);
        host.listen(entry, "setOnPreferenceClickListener", args -> {
            Intent intent = SettingsRoutes.intent(context, "home");
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        });
        host.call(screen, "addPreference", category);
        try { host.call(category, "addPreference", entry); }
        catch (ReflectiveOperationException failure) { host.call(screen, "removePreference", category); throw failure; }
        dev.howard.colorosenhance.diagnostics.DiagnosticPoint.SETTINGS.observed();
    }

    void refreshLanguage(Object fragment) throws ReflectiveOperationException {
        Context context = (Context)host.call(fragment, "getContext");
        if (context == null) return;
        closeLanguageClient();
        var target = new WeakReference<>(fragment);
        languageClient = new SettingsBridgeClient(context, new SettingsBridgeClient.Listener() {
            @Override public void onConnectionChanged(boolean connected) {
                if (!connected) { closeLanguageClient(); return; }
                Bundle request = new Bundle();
                request.putString("op", "locale_status");
                languageClient.request(request, response -> {
                    AppLanguage selected = AppLanguage.validated(response.get(AppLanguage.KEY));
                    LocalizedText.useBridgeLanguage(selected == null ? AppLanguage.SYSTEM_DEFAULT : selected);
                    closeLanguageClient();
                    Object page = target.get();
                    if (page == null) return;
                    try { updateTitle(page); }
                    catch (ReflectiveOperationException | RuntimeException unavailable) { /* Page already exited. */ }
                });
            }
            @Override public void onChanged() { }
        });
        languageDeadline = this::closeLanguageClient;
        main.postDelayed(languageDeadline, 5500);
        languageClient.connect();
    }

    private void closeLanguageClient() {
        if (languageDeadline != null) main.removeCallbacks(languageDeadline);
        languageDeadline = null;
        if (languageClient != null) languageClient.close();
        languageClient = null;
    }

    private void updateTitle(Object fragment) throws ReflectiveOperationException {
        Object screen = host.call(fragment, "getPreferenceScreen");
        Context context = (Context)host.call(fragment, "getContext");
        if (screen == null || context == null) return;
        Object entry = host.call(screen, "findPreference", entryKey());
        if (entry != null) setTitle(entry, context);
    }

    private void setTitle(Object entry, Context context) throws ReflectiveOperationException {
        host.call(entry, "setTitle", LocalizedText.fromModule(context, R.string.app_name, dev.howard.colorosenhance.BuildConfig.MODULE_NAME));
    }

    private static String entryKey() {
        return dev.howard.colorosenhance.BuildConfig.APPLICATION_ID + ".entry";
    }
}
