package dev.howard.colorosenhance.migration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, acknowledged group writes. Failure never reports a partial import as success. */
public final class MigrationTransaction {
    private static final String GATE = PackageActivation.GROUP;
    private static final Map<String,Object> CLOSED = Map.of(PackageActivation.READY, false);

    public interface Store {
        Map<String,Object> read(String group);
        boolean replace(String group, Map<String,Object> values);
    }
    public record Outcome(boolean success, boolean rollbackConfirmed) { }

    public static Map<String,Map<String,Object>> capture(Store store) {
        var snapshot = new LinkedHashMap<String,Map<String,Object>>();
        snapshot.put(GATE, Map.copyOf(store.read(GATE)));
        for (String group : MigrationProtocol.GROUPS) snapshot.put(group, Map.copyOf(store.read(group)));
        return Map.copyOf(snapshot);
    }

    private static boolean write(Store store, String group, Map<String,Object> values) {
        try {
            return store.replace(group, values) && store.read(group).equals(values);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    public static Outcome apply(Store store, Map<String,Map<String,Object>> expected,
                                Map<String,Map<String,Object>> target) {
        if (!expected.keySet().equals(target.keySet()) || !target.containsKey(GATE)
                || !(target.get(GATE).get(PackageActivation.READY) instanceof Boolean)
                || target.get(GATE).size() != 1 || !target.containsKey("integration")
                || target.get("integration").containsKey(PackageActivation.READY)) return new Outcome(false, true);
        var touched = new ArrayList<String>();
        try {
            if (!capture(store).equals(expected)) return new Outcome(false, true);
        } catch (RuntimeException unavailable) {
            return new Outcome(false, true);
        }
        try {
            // Close before replacing any parameters, including a legacy activation key.
            if (!write(store, GATE, CLOSED)) throw new IllegalStateException();
            for (String group : MigrationProtocol.GROUPS) {
                var values = new LinkedHashMap<>(target.get(group));
                if (!"integration".equals(group)) values.put("enabled", false);
                touched.add(group);
                if (!write(store, group, values)) throw new IllegalStateException();
            }
            for (String group : MigrationProtocol.GROUPS) {
                var values = target.get(group);
                if (!store.read(group).equals(values) && !write(store, group, values)) throw new IllegalStateException();
            }
            if (!write(store, GATE, target.get(GATE))) throw new IllegalStateException();
            return new Outcome(true, true);
        } catch (RuntimeException failure) {
            // A failed commit may already have changed the cache. Never reopen before rollback is verified.
            boolean restored = write(store, GATE, CLOSED);
            Collections.reverse(touched);
            for (String group : touched) restored &= write(store, group, expected.get(group));
            if (restored && write(store, GATE, expected.get(GATE))) return new Outcome(false, true);
            write(store, GATE, CLOSED);
            for (String group : MigrationProtocol.GROUPS) {
                try {
                    var safe = new LinkedHashMap<>(store.read(group));
                    if ("integration".equals(group)) {
                        safe.remove(PackageActivation.READY);
                        safe.put("show_entry", false);
                    } else safe.put("enabled", false);
                    write(store, group, safe);
                } catch (RuntimeException ignored) { }
            }
            return new Outcome(false, false);
        }
    }
    private MigrationTransaction() { }
}
