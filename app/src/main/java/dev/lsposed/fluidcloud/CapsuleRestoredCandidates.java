package dev.lsposed.fluidcloud;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A pre-lock selection and the converted items that may be re-published on unlock. */
final class CapsuleRestoredCandidates {
    record Candidate(String key, boolean priority) { }

    final String selected;
    private final Set<String> remaining;

    CapsuleRestoredCandidates(String selected, Set<String> beforeLock) {
        this.selected = selected;
        remaining = new HashSet<>(beforeLock);
    }

    Set<String> silentAdds(String current, Set<String> previous, List<Candidate> incoming) {
        if (!selected.equals(current) || remaining.isEmpty()
                || incoming.stream().noneMatch(item -> selected.equals(item.key()))) return Set.of();
        var restored = new HashSet<String>();
        for (Candidate item : incoming) {
            if (!item.priority() && remaining.contains(item.key()) && !previous.contains(item.key()))
                restored.add(item.key());
        }
        return restored;
    }

    void consumed(Set<String> keys) { remaining.removeAll(keys); }
    void removed(String key) { remaining.remove(key); }
}
