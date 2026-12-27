package dev.howard.colorosenhance.controlcenter;

import java.util.HashMap;
import java.util.Map;

/** A sequence of gestures is one edit. A concurrent restore/reset takes precedence. */
final class FreeTileDraft {
    private Map<String,Integer> base, pending;

    /** The ROM may replace the entire panel on rotation. Carry only completed edits to
     * the very next panel, never a holder, gesture, or previously committed layout. */
    static final class Rotation {
        private int user;
        private boolean wide;
        private Map<String,Integer> base, pending;

        void leave(FreeTileDraft draft,int user,boolean wide) {
            this.user=user;
            this.wide=wide;
            base=draft.base;
            pending=draft.pending;
        }

        void enter(FreeTileDraft draft,int user,boolean wide,boolean editing,Map<String,?> stored) {
            if (pending!=null && this.user==user && wide!=this.wide && editing && base.equals(positions(stored))) {
                draft.base=base;
                draft.pending=pending;
            }
            base=pending=null;
        }
    }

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

    void stageProfile(Map<String,?> stored,boolean independent,Map<String,Integer> plan) {
        stageProfile(stored,independent,plan,Map.of());
    }

    void stageProfile(Map<String,?> stored,boolean independent,Map<String,Integer> plan,Map<String,Integer> additions) {
        if (pending!=null && !base.equals(positions(stored))) { discard(); return; }
        Map<String,?> current=pending==null?stored:pending;
        var merged=FreeTileProfiles.replace(current,independent,plan);
        if (!additions.isEmpty()) {
            var other=new HashMap<>(FreeTileProfiles.select(current,!independent));
            additions.forEach((id,span)->{
                if (!other.containsKey(id) && !other.containsKey(FreeTileSnapshot.SLOT+id))
                    other.putIfAbsent(FreeTileProfiles.HIDDEN+id,span);
            });
            merged=FreeTileProfiles.replace(merged,!independent,other);
        }
        if (FreeTileSnapshot.encode(merged)!=null) stage(stored,merged);
    }

    Map<String,Integer> finish(Map<String,?> stored) {
        read(stored);
        var result = pending;
        discard();
        return result;
    }

    void discard() { base = pending = null; }
}
