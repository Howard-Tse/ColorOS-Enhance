package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.os.Handler;

/** Gives the OEM cover view a short lead when switching to a new track. */
final class MediaWaveArtworkTransition {
    private static final long COVER_LEAD_MS = 180;
    private final Handler main;
    private final Runnable changed;
    private final Runnable commit = this::commitPending;
    private Bitmap displayed, pending;
    private boolean queued;

    MediaWaveArtworkTransition(Handler main, Runnable changed) {
        this.main = main;
        this.changed = changed;
    }

    Bitmap displayed() { return displayed; }

    void update(Bitmap cover, boolean delay) {
        if (delay && queued && same(pending, cover)) return;
        main.removeCallbacks(commit);
        queued = false;
        pending = null;
        if (same(displayed, cover)) return;
        if (delay) {
            pending = cover;
            queued = main.postDelayed(commit, COVER_LEAD_MS);
            if (!queued) commitPending();
        } else {
            displayed = cover;
            changed.run();
        }
    }

    private void commitPending() {
        displayed = pending;
        pending = null;
        queued = false;
        changed.run();
    }

    private static boolean same(Bitmap first, Bitmap second) {
        return first == second || first != null && second != null && first.sameAs(second);
    }
}
