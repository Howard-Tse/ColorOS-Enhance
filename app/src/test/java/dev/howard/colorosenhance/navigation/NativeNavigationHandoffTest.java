package dev.howard.colorosenhance.navigation;

import org.junit.Test;

import static dev.howard.colorosenhance.navigation.NativeNavigationHandoff.Commit.FINISH;
import static dev.howard.colorosenhance.navigation.NativeNavigationHandoff.Commit.REPLACED;
import static dev.howard.colorosenhance.navigation.NativeNavigationHandoff.Commit.RESTORE;
import static dev.howard.colorosenhance.navigation.NativeNavigationHandoff.Commit.START;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeNavigationHandoffTest {
    @Test public void earlyRestoreAndFinishCannotRetireAnUncommittedStart() {
        var commits = new NativeNavigationHandoff.CarrierCommits();
        commits.record(RESTORE);
        commits.record(FINISH);
        assertFalse(commits.ready());

        commits.record(START);
        assertTrue(commits.ready());
    }

    @Test public void aFinishedGestureCannotRetireBeforeTheNativeRestore() {
        var commits = new NativeNavigationHandoff.CarrierCommits();
        commits.record(START);
        commits.record(FINISH);
        assertFalse(commits.ready());

        commits.record(RESTORE);
        assertTrue(commits.ready());
    }

    @Test public void aCommittedReplacementCanRetireAfterItsOwnFinish() {
        var commits = new NativeNavigationHandoff.CarrierCommits();
        commits.record(START);
        assertEquals(REPLACED, commits.replacementCommit());
        assertTrue(commits.needsCurrentNavigation(true));

        commits.record(REPLACED);
        assertFalse(commits.needsCurrentNavigation(true));
        assertFalse(commits.ready());

        commits.record(FINISH);
        assertTrue(commits.ready());
    }

    @Test public void replacingAQueuedStartStillRequiresRestoringTheCurrentNavigation() {
        var commits = new NativeNavigationHandoff.CarrierCommits();
        var replacement = commits.replacementCommit();
        assertEquals(RESTORE, replacement);
        commits.record(replacement);
        commits.record(FINISH);
        assertFalse(commits.ready());

        commits.record(START);
        assertTrue(commits.ready());
        assertTrue(commits.needsCurrentNavigation(true));
    }
}
