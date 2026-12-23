package dev.howard.colorosenhance;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Only ordinary settings participate in rollback. Credential deletion must be a separate, final step. */
final class SettingsReset {
    enum Result { SAVED, UNAVAILABLE, ROLLED_BACK, UNCERTAIN }

    static Result apply(EnhanceApplication app) {
        var launcher = new LauncherVisibility(app);
        var ui = app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE);
        var result = apply(app.settings(), EnhanceApplication.preferenceStore(ui),
                EnhanceApplication.preferenceStore(app.updatePreferences()),
                () -> launcher.visible() || app.setLauncherVisible(true));
        if (result == Result.SAVED || result == Result.UNCERTAIN) app.backupSettingsChanged(true, true);
        return result;
    }

    static Result apply(SettingsCoordinator settings, PreferenceSession.Store ui,
                        PreferenceSession.Store updates, BooleanSupplier showLauncher) {
        synchronized (settings) {
            settings.refresh();
            var entry = settings.session("integration");
            if (entry == null || !entry.available()) return Result.UNAVAILABLE;
            var sessions = new ArrayList<PreferenceSession>();
            // The SIM feature group holds only its switches. Staged and confirmed PINs live elsewhere.
            for (var group : SettingsCatalog.GROUPS) {
                var session = settings.session(group.key());
                if (session == null || !session.available()) return Result.UNAVAILABLE;
                sessions.add(session);
            }
            sessions.add(entry);
            sessions.add(new PreferenceSession(ui));
            sessions.add(new PreferenceSession(updates));
            if (entry != settings.session("integration")) return Result.UNAVAILABLE;

            var written = new ArrayList<Undo>();
            for (var session : sessions) {
                synchronized (session) {
                    var before = session.snapshot();
                    // Older installs may still have the activation marker in the integration group.
                    var change = session == entry
                            ? session.clearKeysAtRevision(session.revision(), Set.of("show_entry"))
                            : session.resetAtRevision(session.revision());
                    if (change != PreferenceSession.Change.SAVED)
                        return rollback(written, change == PreferenceSession.Change.UNCONFIRMED);
                    written.add(new Undo(session, session.revision(), before));
                }
            }
            if (entry != settings.session("integration")) return rollback(written, true);
            try {
                if (showLauncher.getAsBoolean()) return Result.SAVED;
            } catch (RuntimeException unavailable) {
                return rollback(written, true);
            }
            return rollback(written, false);
        }
    }

    private record Undo(PreferenceSession session, long revision, Map<String,Object> values) {}

    private static Result rollback(List<Undo> written, boolean uncertain) {
        for (int i = written.size() - 1; i >= 0; i--) {
            var undo = written.get(i);
            var session = undo.session();
            if (session.patchAtRevision(undo.revision(), undo.values(), session.snapshot().keySet())
                    != PreferenceSession.Change.SAVED) uncertain = true;
        }
        return uncertain ? Result.UNCERTAIN : Result.ROLLED_BACK;
    }

    private SettingsReset() {}
}
