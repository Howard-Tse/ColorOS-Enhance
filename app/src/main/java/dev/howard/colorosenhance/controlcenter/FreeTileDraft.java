package dev.howard.colorosenhance.controlcenter;

import java.util.HashMap;
import java.util.Map;

/** A sequence of gestures is one edit. A concurrent restore/reset takes precedence. */
final class FreeTileDraft {
    private Map<String,Integer> base, pending;

    private static Map<String,Integer> positions(Map<String,?> stored) {
        var result = new HashMap<String,Integer>();
        stored.forEach((key,v) -> { if (v instanceof Integer value) result.put(key,value); });
        return result;
    }

    Map<String,?> read(Map<String,?> stored) {
        if (pending != null && !base.equals(positions(stored))) discard();
        return pending == null ? stored : pending;
    }

    void stage(Map<String,?> stored, Map<String,Integer> plan) {
        if (pending != null && !base.equals(positions(stored))) { discard(); return; }
        base = positions(stored);
        pending = Map.copyOf(plan);
    }

    Map<String,Integer> finish(Map<String,?> stored) {
        read(stored);
        var result = pending;
        discard();
        return result;
    }

    void discard() { base = pending = null; }
}
