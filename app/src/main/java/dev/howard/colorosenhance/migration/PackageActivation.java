package dev.howard.colorosenhance.migration;

import android.content.SharedPreferences;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Sampled once per injected process. Only the standalone app writes the activation group. */
public final class PackageActivation {
    public static final String GROUP = "package_activation";
    public static final String READY = "package_identity_ready_v1";
    private static final String LEGACY_GROUP = "integration";

    public enum State { READY, LEGACY_READY, BLOCKED, LEGACY_BLOCKED, MISSING, UNREADABLE }
    enum Change { NONE, MIGRATED, RESTORED }

    public static State state(Function<String, SharedPreferences> open) {
        try {
            var gate = open.apply(GROUP);
            if (gate.contains(READY)) return gate.getBoolean(READY, false) ? State.READY : State.BLOCKED;
            // Installed over an earlier version, before the first standalone launch.
            var legacy = open.apply(LEGACY_GROUP);
            if (!legacy.contains(READY)) return State.MISSING;
            return legacy.getBoolean(READY, false) ? State.LEGACY_READY : State.LEGACY_BLOCKED;
        } catch (RuntimeException unavailable) {
            return State.UNREADABLE;
        }
    }

    public static boolean allowed(Function<String, SharedPreferences> open) {
        State current = state(open);
        return current == State.READY || current == State.LEGACY_READY;
    }

    // Fresh installation with no legacy package or snapshot. Never undo a pending handover.
    static boolean initialize(Function<String, SharedPreferences> open) {
        State current = state(open);
        return current == State.READY || ((current == State.MISSING || current == State.LEGACY_READY)
                && install(open, current));
    }

    static Change reconcile(SharedPreferences local, int userId, Function<String, SharedPreferences> open,
                            BooleanSupplier legacyInstalled) {
        try {
            if (userId != 0 || !local.getBoolean("complete", false)) return Change.NONE;
            // Completed imports retain a snapshot. An unacknowledged import must stay closed.
            if (!local.getBoolean("imported", false)
                    && (local.contains("snapshot") || local.getBoolean("attempted", false))) return Change.NONE;
            State current = state(open);
            if (current == State.LEGACY_READY || current == State.LEGACY_BLOCKED)
                return install(open, current) ? Change.MIGRATED : Change.NONE;
            if (current == State.MISSING && !legacyInstalled.getAsBoolean() && install(open, current))
                return Change.RESTORED;
        } catch (RuntimeException unavailable) {
            // Retry on the next service connection or foreground event.
        }
        return Change.NONE;
    }

    private static boolean install(Function<String, SharedPreferences> open, State expected) {
        boolean ready = expected != State.LEGACY_BLOCKED;
        if (state(open) != expected) return false;
        var gate = open.apply(GROUP);
        if (gate.contains(READY)) return false;
        boolean committed = false;
        try {
            committed = gate.edit().putBoolean(READY, ready).commit();
        } finally {
            // RemotePreferences updates its local cache before the framework acknowledges the write.
            // Undo only our attempted insertion, so the next foreground retry sees a missing key.
            if (!committed && gate.contains(READY) && gate.getBoolean(READY, !ready) == ready
                    && !gate.edit().remove(READY).commit())
                android.util.Log.w("PackageActivation", "Could not confirm activation rollback");
        }
        if (!committed) return false;
        if (state(open) != (ready ? State.READY : State.BLOCKED)) return false;
        if (expected == State.LEGACY_READY || expected == State.LEGACY_BLOCKED) {
            // The new group is authoritative even if removing the obsolete key fails.
            if (!open.apply(LEGACY_GROUP).edit().remove(READY).commit())
                android.util.Log.w("PackageActivation", "Could not confirm legacy marker cleanup");
        }
        return true;
    }

    private PackageActivation() { }
}
