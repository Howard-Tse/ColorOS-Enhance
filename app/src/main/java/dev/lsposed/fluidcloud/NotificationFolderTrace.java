package dev.lsposed.fluidcloud;

import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.BuildConfig;
import java.util.IdentityHashMap;
import java.util.function.Consumer;

/** Debug builds only. One monotonic summary per selection, never log from a filter or draw loop. */
final class NotificationFolderTrace {
    static final boolean ENABLED = BuildConfig.NOTIFICATION_FOLDER_TRACE;
    enum Source { UP, LIVE, CANCEL, NAVIGATION }
    enum End { COMPLETE, INTERRUPTED, DETACHED, REUSED, SKIPPED }

    private final Consumer<String> output;
    private int sequence;
    private Sample input;
    // Only the projection awaiting dispatchOnAfterRenderEntries owns pipeline measurements.
    Sample rendering;

    NotificationFolderTrace() { this(line -> Log.i("COSFolderSwap", line)); }
    NotificationFolderTrace(Consumer<String> output) { this.output = output; }

    void input(Source source, long eventMs, boolean deferredRebuild) {
        input = new Sample(source, eventMs);
        input.deferredRebuild = deferredRebuild;
    }

    void endInput(boolean reused) {
        Sample unused = input;
        input = null;
        if (unused != null) {
            unused.finish(reused ? End.REUSED : End.SKIPPED);
        }
    }

    Sample begin(boolean rail, boolean leaving) {
        Sample sample = input != null ? input : new Sample(Source.NAVIGATION, 0);
        input = null;
        sample.rail = rail;
        sample.leaving = leaving;
        sample.start = System.nanoTime();
        return sample;
    }

    final class Sample {
        final int seq = ++sequence;
        final long origin = System.nanoTime();
        final Source source;
        final long eventMs;
        boolean rail, leaving, deferredRebuild, timeout;
        int before = -1, after = -1, added = -1, removed = -1, nodes = -1;
        private IdentityHashMap<View, Boolean> oldChildren;
        int requests, posts, rebuilds, filters, specs, rebinds;
        long start, project, projected, queued, rebuild, firstFilter, lastFilter;
        long spec, specDone, dispatch, rendered, scrolled, preDraw, resumed, visible, commit;
        long iconsNs, nativeFilterNs, moduleFilterNs, specNs, railNs;
        private boolean finished;
        private ViewTreeObserver observer;
        private final Runnable onCommit = this::committed;

        Sample(Source source, long eventMs) {
            this.source = source;
            this.eventMs = eventMs;
        }

        void projecting(ViewGroup list) {
            // Equal child counts can hide a full replacement. Retain identities only until render.
            before = list.getChildCount();
            oldChildren = new IdentityHashMap<>(before);
            for (int i = 0; i < before; i++) oldChildren.put(list.getChildAt(i), true);
            rendering = this;
            project = System.nanoTime();
        }

        void filter(long begin, long nativeEnd) {
            long now = System.nanoTime();
            if (filters++ == 0) firstFilter = begin;
            lastFilter = now;
            nativeFilterNs += nativeEnd - begin;
            moduleFilterNs += now - nativeEnd;
        }

        void rendered(boolean fallback, ViewGroup list) {
            rendered = System.nanoTime();
            timeout = fallback;
            if (rendering == this) rendering = null;
            after = list.getChildCount();
            added = 0;
            for (int i = 0; i < after; i++)
                if (oldChildren.remove(list.getChildAt(i)) == null) added++;
            removed = oldChildren.size();
            oldChildren = null;
        }

        void visible(View list) {
            if (visible != 0 || finished) return;
            visible = System.nanoTime();
            try {
                if (!list.isHardwareAccelerated()) return;
                var tree = list.getViewTreeObserver();
                if (!tree.isAlive()) return;
                tree.registerFrameCommitCallback(onCommit);
                observer = tree;
            } catch (RuntimeException | LinkageError ignored) { }
        }

        void committed() {
            if (!finished) commit = System.nanoTime();
            observer = null;
        }

        // Offsets are in microseconds from originNs. A missing milestone is distinct from zero work.
        private long offset(long t) { return t == 0 ? -1 : (t - origin) / 1000; }

        void finish(End reason) {
            if (finished) return;
            finished = true;
            oldChildren = null;
            long end = System.nanoTime();
            if (rendering == this) rendering = null;
            try {
                if (observer != null && observer.isAlive()) observer.unregisterFrameCommitCallback(onCommit);
            } catch (RuntimeException | LinkageError ignored) { }
            observer = null;
            try {
                String header = "v=1 seq="+seq+" source="+source+" end="+reason+" originNs="+origin
                        +" eventMs="+eventMs+" totalUs="+offset(end)+" deferred="+deferredRebuild;
                if (start == 0) { output.accept(header); return; }
                output.accept(header+" rail="+rail+" home="+leaving+" timeout="+timeout
                        +" start="+offset(start)+" project="+offset(project)+" projected="+offset(projected)
                        +" queued="+offset(queued)+" rebuild="+offset(rebuild)
                        +" firstFilter="+offset(firstFilter)+" lastFilter="+offset(lastFilter)
                        +" spec="+offset(spec)+" specDone="+offset(specDone)+" dispatch="+offset(dispatch)
                        +" rendered="+offset(rendered)+" scrolled="+offset(scrolled)
                        +" preDraw="+offset(preDraw)+" resumed="+offset(resumed)
                        +" visible="+offset(visible)+" commit="+offset(commit)
                        +" requests="+requests+" posts="+posts+" rebuilds="+rebuilds
                        +" filters="+filters+" specs="+specs+" rebinds="+rebinds
                        +" before="+before+" after="+after+" added="+added+" removed="+removed+" nodes="+nodes
                        +" iconsUs="+iconsNs/1000+" nativeFilterUs="+nativeFilterNs/1000
                        +" moduleFilterUs="+moduleFilterNs/1000+" specUs="+specNs/1000+" railUs="+railNs/1000);
            } catch (RuntimeException | LinkageError ignored) { }
        }
    }
}
