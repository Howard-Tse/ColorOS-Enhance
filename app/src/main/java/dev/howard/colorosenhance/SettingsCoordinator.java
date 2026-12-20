package dev.howard.colorosenhance;

import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot;
import dev.lsposed.fluidcloud.CapsuleSize;
import dev.lsposed.fluidcloud.MediaWaveBands;
import dev.lsposed.fluidcloud.MediaWaveOptions;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.function.Supplier;

/** Application-owned configuration boundary shared by both frontends. */
public final class SettingsCoordinator {
    private static final Set<String> WAVE_PARAMETERS = Set.of(MediaWaveBands.KEY, "wave_interval_ms",
            "wave_sensitivity", MediaWaveOptions.REACTIVITY_KEY, "wave_attack_ms", "wave_release_ms", "wave_hold_paused",
            "wave_bar_count", "wave_bar_width", "wave_bar_gap", "wave_album_tint",
            "wave_spring", "wave_spring_ms", "wave_spring_damping",
            MediaWaveOptions.MIX_COMPATIBILITY_KEY, MediaWaveOptions.LEGACY_PRIVATE_KEY, MediaWaveOptions.REST_ON_FAILURE_KEY,
            MediaWaveOptions.BLUETOOTH_DELAY_KEY, MediaWaveOptions.WIRED_DELAY_KEY, MediaWaveOptions.SPEAKER_DELAY_KEY);
    public interface Source { Object identity(); PreferenceSession.Store open(String group); }
    public record State(long revision, Map<String,Object> values, boolean writable) {}
    public record Result(String status, State state) {}
    private final Supplier<Source> source;
    private final Runnable changed;
    private final java.util.function.BooleanSupplier canonicalRinger;
    private final Map<String,PreferenceSession> sessions = new HashMap<>();
    private Object identity;
    public SettingsCoordinator(Supplier<Source> source, Runnable changed) { this(source,changed,()->false); }
    public SettingsCoordinator(Supplier<Source> source,Runnable changed,java.util.function.BooleanSupplier canonicalRinger) {
        this.source=source;this.changed=changed;this.canonicalRinger=canonicalRinger;
    }
    public synchronized PreferenceSession session(String group) {
        if (!knownGroup(group)) return null;
        try {
            Source current = source.get();
            Object next = current == null ? null : current.identity();
            if (identity != next) { sessions.clear(); identity = next; }
            if (next == null) return null;
            PreferenceSession existing = sessions.get(group);
            if (existing != null) return existing;
            PreferenceSession.Store store=current.open(group);
            if ("installer".equals(group)) dev.howard.colorosenhance.installer.InstallerPreferences.initialize(store);
            if ("icons".equals(group) && canonicalRinger.getAsBoolean()) dev.howard.colorosenhance.icons.StatusIconPreferences.initialize(store);
            PreferenceSession created = new PreferenceSession(store,changed,
                    switch (group) {
                        case ControlCenterConfig.GROUP -> Map.of(FreeTileSnapshot.KEY, FreeTileSnapshot.EMPTY);
                        case "installer" -> Map.of("target_package", "");
                        case NavigationFollowModule.GROUP -> Map.of(NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE, false);
                        default -> Map.of();
                    });
            sessions.put(group,created);
            if (NavigationFollowModule.GROUP.equals(group)) restoreControlCenterHandle(created);
            return created;
        } catch (RuntimeException error) { return null; }
    }

    private void restoreControlCenterHandle(PreferenceSession navigation) {
        String key = NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE;
        if (navigation.snapshot().containsKey(key)) return;
        PreferenceSession previous = session(ControlCenterConfig.GROUP);
        if (previous != null && previous.snapshot().get(key) instanceof Boolean value)
            navigation.save(key, value);
    }
    public synchronized State read(String group) {
        PreferenceSession session = session(group);
        if (session == null) return null;
        synchronized (session) { return new State(session.revision(),session.snapshot(),session.available()); }
    }
    public synchronized Result write(String group,String key,Object value,long expectedRevision) {
        if (!validValue(group,key,value)) return new Result("invalid",null);
        if (isColor(group,key))
            value = NavigationAppearance.normalizeColor((String) value);
        PreferenceSession session = session(group);
        if (session == null) return new Result("unavailable",null);
        if ("cloud".equals(group) && Boolean.TRUE.equals(value)
                && (CapsuleSize.ENABLED.equals(key) || CapsuleSize.FIXED_ENABLED.equals(key))) {
            String other = CapsuleSize.ENABLED.equals(key) ? CapsuleSize.FIXED_ENABLED : CapsuleSize.ENABLED;
            return result(group, session.saveAllAtRevision(expectedRevision, Map.of(key, true, other, false)));
        }
        int columns = "cloud".equals(group) ? MediaWaveBands.countForKey(key) : 0;
        if (columns > 0) {
            synchronized (session) {
                if (session.available() && session.revision() == expectedRevision
                        && (waveEditingDisabled(session, expectedRevision)
                            || MediaWaveBands.from(session.snapshot()).count() != columns))
                    return new Result("invalid", read(group));
                String encoded = MediaWaveBands.parse((String) value).encode();
                return result(group, session.saveAtRevision(expectedRevision, key, encoded));
            }
        }
        if (NavigationFollowModule.GROUP.equals(group)
                && (NavigationFollowModule.TRANSITION_OPTIMIZATIONS.equals(key)
                        || NavigationTransitionMotion.isTimingParameter(key))) {
            synchronized (session) {
                if (session.available() && session.revision() == expectedRevision) {
                    var values = session.snapshot();
                    if (!SettingsCatalog.controlEnabled(group, key, values)
                            || value instanceof Integer width && !NavigationTransitionMotion.validEdit(key, width, values))
                        return new Result("invalid", read(group));
                }
                return result(group, session.saveAtRevision(expectedRevision, key, value));
            }
        }
        return result(group,session.saveAtRevision(expectedRevision,key,value));
    }

    public synchronized Result resetWave(long expectedRevision) {
        PreferenceSession session = session("cloud");
        if (session == null) return new Result("unavailable", null);
        synchronized (session) {
            if (waveEditingDisabled(session, expectedRevision)) return new Result("invalid", read("cloud"));
            var keys = new java.util.HashSet<>(WAVE_PARAMETERS);
            for (String key : session.snapshot().keySet()) if (MediaWaveBands.countForKey(key) > 0) keys.add(key);
            return result("cloud", session.clearKeysAtRevision(expectedRevision, keys));
        }
    }

    private static boolean waveEditingDisabled(PreferenceSession session, long expectedRevision) {
        return session.available() && session.revision() == expectedRevision
                && !SettingsCatalog.controlEnabled("cloud", MediaWaveBands.KEY, session.snapshot());
    }
    synchronized String restoreGroup(String group, long revision, Map<String, Object> values, Set<String> defaults) {
        if (values.entrySet().stream().anyMatch(entry -> !validValue(group, entry.getKey(), entry.getValue())))
            return "invalid";
        PreferenceSession session = session(group);
        return session == null ? "unavailable" : result(group, session.patchAtRevision(revision, values, defaults)).status();
    }

    public synchronized Result reset(String group,long expectedRevision) {
        if (SettingsCatalog.find(group) == null || "sim".equals(group)) return new Result("invalid",null);
        PreferenceSession session = session(group);
        return session == null ? new Result("unavailable",null) : result(group,session.resetAtRevision(expectedRevision));
    }
    public synchronized void refresh() {
        // Reconcile identity even when no page is currently open.
        session("integration");
        for (PreferenceSession session : sessions.values()) session.refresh();
    }
    private Result result(String group,PreferenceSession.Change change) {
        return new Result(switch (change) {
            case SAVED -> "ok"; case CONFLICT -> "conflict"; case FAILED -> "failed"; case UNCONFIRMED -> "uncertain";
        },read(group));
    }
    public static boolean knownGroup(String group) { return "integration".equals(group) || SettingsCatalog.find(group) != null; }
    public static boolean isColor(String group,String key) {
        return NavigationFollowModule.GROUP.equals(group) && NavigationAppearance.isColor(key)
                || "dock".equals(group) && dev.howard.colorosenhance.dock.DockConfig.isColor(key);
    }
    public static boolean validValue(String group,String key,Object value) {
        if (ControlCenterConfig.GROUP.equals(group) && FreeTileSnapshot.KEY.equals(key))
            return FreeTileSnapshot.valid(value);
        if ("integration".equals(group)) return "show_entry".equals(key) && value instanceof Boolean;
        SettingsCatalog.Group catalog = SettingsCatalog.find(group);
        if (catalog == null || key == null) return false;
        if ("icons".equals(group)) return dev.howard.colorosenhance.icons.StatusIconConfig.validValue(key,value);
        if (isColor(group,key))
            return value instanceof String text && NavigationAppearance.normalizeColor(text) != null;
        if (NavigationFollowModule.GROUP.equals(group)
                && dev.howard.colorosenhance.navigation.NavigationInsetRules.KEY.equals(key))
            return value instanceof String text
                    && dev.howard.colorosenhance.navigation.NavigationInsetRules.parse(text) != null;
        if ("enabled".equals(key)) return value instanceof Boolean;
        int columns = "cloud".equals(group) ? MediaWaveBands.countForKey(key) : 0;
        if (columns > 0) {
            MediaWaveBands bands = value instanceof String text ? MediaWaveBands.parse(text) : null;
            return bands != null && bands.count() == columns;
        }
        if ("cloud".equals(group) && dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY.equals(key))
            return value instanceof String text && dev.howard.colorosenhance.notifications.NotificationCloudRules.parse(text) != null;
        if ("installer".equals(group) && "target_package".equals(key)) return value instanceof String text
                && dev.howard.colorosenhance.installer.InstallerPreferences.validPackage(text);
        for (SettingsCatalog.Item item : catalog.items()) {
            if (item.adjustable() && item.valueKey().equals(key)) return value instanceof Integer number
                    && number >= item.min() && number <= item.max() && (number-item.min()) % item.step() == 0;
            if (item.key().equals(key) && !item.valueOnly()) return value instanceof Boolean;
        }
        return false;
    }
}
