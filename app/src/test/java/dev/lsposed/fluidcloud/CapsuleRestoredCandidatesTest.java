package dev.lsposed.fluidcloud;

import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CapsuleRestoredCandidatesTest {
    @Test public void onlyPreviouslyConvertedItemsReinsertedOnUnlockStayInTheBackground() {
        var restore = new CapsuleRestoredCandidates("media", Set.of("ongoing", "already-active", "priority"));
        var incoming = List.of(candidate("ongoing"), candidate("media"), candidate("already-active"),
                candidate("new"), new CapsuleRestoredCandidates.Candidate("priority", true));
        Set<String> previous = Set.of("media", "already-active");
        assertEquals(Set.of("ongoing"), restore.silentAdds("media", previous, incoming));
        restore.consumed(Set.of("ongoing"));
        assertTrue(restore.silentAdds("media", previous, incoming).isEmpty());
    }

    @Test public void missingMediaOrAnotherSelectionLetsTheNativeChooserRun() {
        var restore = new CapsuleRestoredCandidates("media", Set.of("ongoing"));
        assertTrue(restore.silentAdds("media", Set.of("media"), List.of(candidate("ongoing"))).isEmpty());
        assertTrue(restore.silentAdds("timer", Set.of("media"),
                List.of(candidate("ongoing"), candidate("media"), candidate("timer"))).isEmpty());
    }

    @Test public void withdrawalMakesARepostedNotificationNewAgain() {
        var restore = new CapsuleRestoredCandidates("media", Set.of("ongoing"));
        restore.removed("ongoing");
        assertTrue(restore.silentAdds("media", Set.of("media"),
                List.of(candidate("ongoing"), candidate("media"))).isEmpty());
    }

    private static CapsuleRestoredCandidates.Candidate candidate(String key) {
        return new CapsuleRestoredCandidates.Candidate(key, false);
    }
}
