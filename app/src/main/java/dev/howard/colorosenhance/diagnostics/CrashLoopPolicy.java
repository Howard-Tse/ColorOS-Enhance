package dev.howard.colorosenhance.diagnostics;

import java.util.ArrayList;
import java.util.List;

final class CrashLoopPolicy {
    static final String PREFERENCES = "crash_safety";
    static final int THRESHOLD = 3;
    static final long WINDOW_MS = 120_000;
    static final int MAX_RUNS = 12;

    enum Kind { JAVA, NATIVE, OTHER }

    record Exit(int pid, long time, Kind kind, int status, String detail) {
        boolean crashed() { return kind != Kind.OTHER; }
    }

    record Run(int pid, long start, long elapsed, Exit exit) {
        Run withExit(Exit value) { return new Run(pid, start, elapsed, value); }
    }

    private CrashLoopPolicy() { }

    static String retryKey(DiagnosticPoint.Scope scope) {
        return switch (scope) {
            case UI -> "retry_systemui";
            case LAUNCHER -> "retry_launcher";
            default -> throw new IllegalArgumentException("Unsupported crash-protection scope");
        };
    }

    static List<Run> reconcile(List<Run> runs, List<Exit> exits, long now) {
        List<Run> result = new ArrayList<>(runs.size());
        for (int i = 0; i < runs.size(); i++) {
            Run run = runs.get(i);
            long end = i + 1 < runs.size() ? runs.get(i + 1).start() : now;
            Exit recorded = run.exit();
            for (Exit exit : exits) {
                if (exit.pid() != run.pid() || exit.time() < run.start() || exit.time() > end) continue;
                boolean hasJavaDetail = recorded != null && exit.kind() == Kind.JAVA && !recorded.detail().isEmpty();
                recorded = hasJavaDetail
                        ? new Exit(exit.pid(), recorded.time(), exit.kind(), exit.status(), recorded.detail())
                        : exit;
                break;
            }
            result.add(run.withExit(recorded));
        }
        return result;
    }

    static boolean requiresSafeMode(List<Run> runs, long now, long elapsed, long trackingSince) {
        int crashes = 0;
        for (int i = runs.size() - 1; i >= 0; i--) {
            Run run = runs.get(i);
            if (run.start() < trackingSince) break;
            Exit exit = run.exit();
            long age = elapsed - run.elapsed();
            // A reboot or a wall-clock correction must not join two crash sequences.
            if (age < 0 || Math.abs(now - run.start() - age) > 5_000) break;
            // Native exit details can reach ActivityManager after the next process starts.
            // Only an unresolved newest run may be skipped.
            if (exit == null && i == runs.size() - 1) continue;
            if (exit == null || !exit.crashed() || exit.time() < now - WINDOW_MS || exit.time() > now) break;
            if (++crashes == THRESHOLD) return true;
        }
        return false;
    }
}
