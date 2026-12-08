package dev.howard.colorosenhance.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import dev.howard.colorosenhance.diagnostics.CrashLoopPolicy.Exit;
import dev.howard.colorosenhance.diagnostics.CrashLoopPolicy.Kind;
import dev.howard.colorosenhance.diagnostics.CrashLoopPolicy.Run;
import java.util.List;
import org.junit.Test;

public final class CrashLoopPolicyTest {
    private static final long BOOT = 1_000_000;
    private static final long NOW = BOOT + 200_000;

    @Test public void threeJavaOrNativeCrashesEnterSafeMode() {
        var runs = List.of(run(1, 3_000, Kind.JAVA), run(2, 2_000, Kind.NATIVE), run(3, 1_000, Kind.JAVA));
        assertTrue(requiresSafeMode(runs, 0));
        assertFalse(requiresSafeMode(runs.subList(1, 3), 0));
        assertFalse(requiresSafeMode(runs, NOW - 2_500)); // A manual retry starts a new count.
    }

    @Test public void aNormalExitBreaksTheCrashSequence() {
        var runs = List.of(run(1, 4_000, Kind.JAVA), run(2, 3_000, Kind.OTHER),
                run(3, 2_000, Kind.NATIVE), run(4, 1_000, Kind.JAVA));
        assertFalse(requiresSafeMode(runs, 0));
    }

    @Test public void doesNotGuessACrashFromAnUnknownProcessExit() {
        var middle = new Run(2, NOW - 2_000, 198_000, null);
        var runs = List.of(run(1, 3_000, Kind.JAVA), middle, run(3, 1_000, Kind.NATIVE));
        assertFalse(requiresSafeMode(runs, 0));
        var previous = List.of(run(1, 4_000, Kind.JAVA), run(2, 3_000, Kind.NATIVE),
                run(3, 2_000, Kind.JAVA), new Run(4, NOW - 1_000, 199_000, null));
        assertTrue(requiresSafeMode(previous, 0)); // Three earlier exits are confirmed.
    }

    @Test public void oldCrashesAndAnEarlierBootDoNotCount() {
        var outsideWindow = List.of(run(1, 130_000, Kind.JAVA), run(2, 2_000, Kind.JAVA), run(3, 1_000, Kind.JAVA));
        assertFalse(requiresSafeMode(outsideWindow, 0));
        var recent = List.of(run(1, 3_000, Kind.JAVA), run(2, 2_000, Kind.JAVA), run(3, 1_000, Kind.JAVA));
        assertFalse(CrashLoopPolicy.requiresSafeMode(recent, NOW, 5_000, 0));
    }

    @Test public void historyOnlyMatchesAnEnrolledProcessWithinItsLifetime() {
        var old = new Run(7, NOW - 5_000, 195_000, null);
        var current = new Run(7, NOW - 1_000, 199_000, null);
        var crash = new Exit(7, NOW - 4_000, Kind.NATIVE, 11, "");
        var unrelated = new Exit(8, NOW - 500, Kind.NATIVE, 11, "");
        var runs = CrashLoopPolicy.reconcile(List.of(old, current), List.of(unrelated, crash), NOW);
        assertEquals(crash, runs.getFirst().exit());
        assertNull(runs.getLast().exit());
    }

    @Test public void confirmedManualExitOverridesRecordedEarlyJavaFailure() {
        var pending = run(1, 3_000, Kind.JAVA);
        var normal = new Exit(1, NOW - 1_000, Kind.OTHER, 15, "");
        var reviewed = CrashLoopPolicy.reconcile(List.of(pending), List.of(normal), NOW);
        assertEquals(Kind.OTHER, reviewed.getFirst().exit().kind());
        assertEquals("", reviewed.getFirst().exit().detail());
    }

    private static boolean requiresSafeMode(List<Run> runs, long trackingSince) {
        return CrashLoopPolicy.requiresSafeMode(runs, NOW, NOW - BOOT, trackingSince);
    }

    private static Run run(int pid, long ago, Kind kind) {
        long start = NOW - ago;
        return new Run(pid, start, start - BOOT, new Exit(pid, start + 1, kind, 0, ""));
    }
}
