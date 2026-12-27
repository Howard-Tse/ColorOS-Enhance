package dev.howard.colorosenhance;

import android.os.Handler;
import android.os.Looper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import com.howard.simpinautounlock.ModuleApplication;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import dev.howard.aodenhance.SystemUiRestarter;
import dev.howard.colorosenhance.updates.GitHubUpdateClient;
import io.github.libxposed.service.XposedService;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Map;
import java.util.Set;

public final class EnhanceApplication extends ModuleApplication {
    static final String UPDATE_PROMPTS = "update_prompts";
    private static final String SKIPPED_RELEASES = "skipped_releases";
    static final String PREFER_PRERELEASES = "prefer_prereleases";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Runnable> observers = new CopyOnWriteArrayList<>();
    private final dev.howard.colorosenhance.updates.LaunchUpdateCheck launchUpdates =
            new dev.howard.colorosenhance.updates.LaunchUpdateCheck(
                    task->new Thread(task,"coloros-update-check").start(),main::post,
                    this::prefersPrereleases,this::updatePromptsEnabled,this::skippedRelease,new GitHubUpdateClient()::check,BuildConfig.VERSION_CODE,this::notifyViews);
    private final dev.howard.colorosenhance.migration.MigrationController migration = new dev.howard.colorosenhance.migration.MigrationController(this);
    private final SettingsCoordinator settings = new SettingsCoordinator(this::settingsSource,this::notifyViews,
            ()->dev.howard.colorosenhance.icons.StatusIconCatalog.usesColorOsRingerSlot(dev.howard.colorosenhance.icons.StatusIconCatalog.slots(this)));
    boolean restarting;
    SystemUiRestarter.Result restartResult;
    private long managementRevision;
    private ScopeRequestController scopeRequest;
    private AppLanguage lastLanguage;
    private XposedService languageService;
    private AppLanguage publishedLanguage;
    private final ScopeRestartController scopeRestart=new ScopeRestartController(
            task->new Thread(task,"coloros-scope-restart").start(),main::post,this::runScopeRestart,this::managementChanged);
    @Override public void onCreate() {
        scopeRequest = new ScopeRequestController(main, getPackageManager(), this::managementChanged);
        super.onCreate();
        DynamicColors.applyToActivitiesIfAvailable(this, new DynamicColorsOptions.Builder()
                .setPrecondition((activity, overlay) -> usesSystemAccent()).build());
        registerActivityLifecycleCallbacks(new dev.howard.colorosenhance.updates.UpdateAppLifecycle(main,launchUpdates));
        syncLanguage();
    }
    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        syncLanguage();
    }
    @Override protected void onFrameworkServiceChanged(XposedService service) {
        settings.refresh();
        notifyViews();
        main.post(this::syncLanguage);
        migration.frameworkChanged();
        if (scopeRequest != null) main.post(() -> scopeRequest.serviceChanged(service));
    }
    public boolean setAppLanguage(AppLanguage language) {
        try {
            language.apply(this);
            return syncLanguage() == language;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
    AppLanguage syncLanguage() {
        AppLanguage language = AppLanguage.current(this);
        XposedService service = frameworkService();
        if (service == null) {
            languageService = null;
            publishedLanguage = null;
        } else if (service != languageService || language != publishedLanguage) {
            languageService = null;
            publishedLanguage = null;
            try {
                if (AppLanguage.publish(language, service.getRemotePreferences(AppLanguage.REMOTE_GROUP))) {
                    languageService = service;
                    publishedLanguage = language;
                }
            } catch (RuntimeException unavailable) {
                // LocaleManager retains the selection. Publish again when the service reconnects.
            }
        }
        if (language != lastLanguage) {
            lastLanguage = language;
            notifyViews();
        }
        return language;
    }
    public void requestScopes() { scopeRequest.request(frameworkService()); }
    public dev.howard.colorosenhance.migration.MigrationController migration(){return migration;}
    public dev.howard.colorosenhance.updates.LaunchUpdateCheck launchUpdates(){return launchUpdates;}
    public boolean prefersPrereleases() { return updatePreferences().getBoolean(PREFER_PRERELEASES, false); }
    public void setPreferPrereleases(boolean prefer) {
        updatePreferences().edit().putBoolean(PREFER_PRERELEASES, prefer).apply();
        launchUpdates.channelChanged();
    }
    public boolean updatePromptsEnabled() { return updatePreferences().getBoolean(UPDATE_PROMPTS, false); }
    public void setUpdatePromptsEnabled(boolean enabled) {
        updatePreferences().edit().putBoolean(UPDATE_PROMPTS, enabled).apply();
        if (!enabled) launchUpdates.dismiss();
    }
    private boolean skippedRelease(long code) {
        return updatePreferences().getStringSet(SKIPPED_RELEASES, Set.of()).contains(Long.toString(code));
    }
    public void skipRelease(long code) {
        var prefs = updatePreferences();
        var skipped = new java.util.HashSet<>(prefs.getStringSet(SKIPPED_RELEASES, Set.of()));
        skipped.removeIf(saved -> Long.parseLong(saved) <= BuildConfig.VERSION_CODE);
        skipped.add(Long.toString(code));
        prefs.edit().putStringSet(SKIPPED_RELEASES, skipped).apply();
        launchUpdates.dismiss();
    }
    SharedPreferences updatePreferences() { return getSharedPreferences("app_updates", MODE_PRIVATE); }
    void backupSettingsChanged(boolean channelChanged, boolean promptsChanged) {
        main.post(() -> {
            if (channelChanged) launchUpdates.channelChanged();
            if (promptsChanged && !updatePromptsEnabled()) launchUpdates.dismiss();
            notifyViews();
        });
    }
    public void migrationChanged(){settings.refresh();notifyViews();}
    public void observe(Runnable observer) { observers.addIfAbsent(observer); }
    public void removeObserver(Runnable observer) { observers.remove(observer); }
    public SettingsCoordinator settings() { return settings; }
    public String settingsStyle() {
        return SettingsPresentation.style(getSharedPreferences(SettingsPresentation.PREFERENCES, MODE_PRIVATE)
                .getString(SettingsPresentation.STYLE, SettingsPresentation.MIUIX));
    }
    public boolean setSettingsStyle(String style) {
        boolean saved = getSharedPreferences(SettingsPresentation.PREFERENCES, MODE_PRIVATE).edit()
                .putString(SettingsPresentation.STYLE, SettingsPresentation.style(style)).commit();
        if (saved) notifyViews();
        return saved;
    }
    public boolean usesSystemAccent() {
        return getSharedPreferences(SettingsPresentation.PREFERENCES, MODE_PRIVATE).getBoolean(SettingsPresentation.SYSTEM_ACCENT, true);
    }
    public int settingsAccent() {
        return SettingsPresentation.accentIndex(getSharedPreferences(SettingsPresentation.PREFERENCES, MODE_PRIVATE)
                .getInt(SettingsPresentation.ACCENT, 0));
    }
    public boolean setSettingsAccent(boolean system, int index) {
        boolean saved = getSharedPreferences(SettingsPresentation.PREFERENCES, MODE_PRIVATE).edit()
                .putBoolean(SettingsPresentation.SYSTEM_ACCENT, system)
                .putInt(SettingsPresentation.ACCENT, SettingsPresentation.accentIndex(index)).commit();
        if (saved) notifyViews();
        return saved;
    }
    public boolean setLauncherVisible(boolean visible) {
        boolean saved=new LauncherVisibility(this).setVisible(visible); managementChanged(); return saved;
    }
    private void managementChanged() { managementRevision++; notifyViews(); }
    public boolean anyRestarting() { return restarting || scopeRestart.running(); }
    public boolean restartScopes() { return !restarting && scopeRestart.start(); }
    public boolean restart(ScopeRestarter.Action action) {
        return action != null && !restarting && scopeRestart.start(()->runScopeRestart(action));
    }
    public android.os.Bundle managementState() {
        android.os.Bundle state=new android.os.Bundle();
        state.putLong("management_revision",managementRevision);
        state.putBoolean("launcher_visible",new LauncherVisibility(this).visible());
        state.putBoolean("restarting",anyRestarting());
        state.putBoolean("scope_request_available", frameworkService() != null);
        state.putBoolean("scope_request_running", scopeRequest.running());
        state.putString("scope_request_message", SettingsCatalog.displayLabel(this, scopeRequest.message()));
        state.putString("restart_message",scopeRestart.running()
                ? SettingsCatalog.displayLabel(this, "正在等待 root 授权与作用域进程重新加载…")
                : scopeRestart.result()==null?"":scopeRestart.result().message(this));
        return state;
    }
    private ScopeRestarter.Outcome runScopeRestart() {
        return runScopeRestart(ScopeRestarter.Action.STANDARD);
    }
    private ScopeRestarter.Outcome runScopeRestart(ScopeRestarter.Action action) {
        try(InputStream input=getResources().openRawResource(R.raw.restart_scopes)) {
            return ScopeRestarter.restart(getCacheDir(),new String(input.readAllBytes(),StandardCharsets.UTF_8),android.os.Process.myUid()/100000,action);
        } catch(Exception failed) { return ScopeRestarter.failure(ScopeRestarter.Code.FAILED); }
    }
    private SettingsCoordinator.Source settingsSource() {
        if (migration.blocksEditing()) return null;
        XposedService service = frameworkService();
        if (service == null) return null;
        return new SettingsCoordinator.Source() {
            public Object identity() { return service; }
            public PreferenceSession.Store open(String group) {
                return preferenceStore(service.getRemotePreferences(group));
            }
        };
    }
    static PreferenceSession.Store preferenceStore(SharedPreferences prefs) {
        return new PreferenceSession.Store() {
            public Map<String,?> read() { return prefs.getAll(); }
            public boolean replace(Map<String,Object> values) {
                SharedPreferences.Editor editor = prefs.edit().clear();
                values.forEach((key,value) -> {
                    if (value instanceof Boolean v) editor.putBoolean(key,v);
                    else if (value instanceof Integer v) editor.putInt(key,v);
                    else if (value instanceof Long v) editor.putLong(key,v);
                    else if (value instanceof Float v) editor.putFloat(key,v);
                    else if (value instanceof String v) editor.putString(key,v);
                    else if (value instanceof Set<?> v) {
                        Set<String> strings = new java.util.HashSet<>();
                        for (Object item : v) if (item instanceof String s) strings.add(s);
                        editor.putStringSet(key,strings);
                    }
                });
                return editor.commit();
            }
        };
    }
    private void notifyViews() { main.post(() -> observers.forEach(Runnable::run)); }
    void restartSystemUi() {
        if (anyRestarting()) return;
        restarting = true; restartResult = null; managementChanged();
        new Thread(() -> {
            SystemUiRestarter.Result result;
            try (InputStream input = getResources().openRawResource(R.raw.restart_system_ui)) {
                result = SystemUiRestarter.restart(getCacheDir(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
            } catch (Exception e) { result = SystemUiRestarter.Result.FAILED; }
            SystemUiRestarter.Result completed = result;
            main.post(() -> { restarting = false; restartResult = completed; managementChanged(); });
        }, "coloros-systemui-restart").start();
    }
}
