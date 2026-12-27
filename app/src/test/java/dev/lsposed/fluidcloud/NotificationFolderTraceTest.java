package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import dev.lsposed.fluidcloud.NotificationFolderTrace.End;
import dev.lsposed.fluidcloud.NotificationFolderTrace.Source;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class NotificationFolderTraceTest {
    private final List<String> output = new ArrayList<>();
    private final NotificationFolderTrace trace = new NotificationFolderTrace(output::add);
    private final FrameLayout stack = new FrameLayout(RuntimeEnvironment.getApplication());

    @Test public void onlySettledLivePageWithTheSameSnapshotCanSkipRebuild() {
        var section = new NotificationFolderIndex.Section(NotificationFolders.BUILTIN, List.of(), Set.of(), Set.of());
        var pages = List.of(section);
        var index = new NotificationFolderIndex(pages, Map.of(), Set.of());
        var id = section.id();
        assertTrue(NotificationFolderRail.settledPreview(pages, index, id, id, id, false));
        assertTrue(NotificationFolderRail.settledPreview(pages, index, null, null, null, false));
        assertFalse(NotificationFolderRail.settledPreview(pages, index, id, id, id, true));
        assertFalse(NotificationFolderRail.settledPreview(pages, index, null, id, id, false));
        assertFalse(NotificationFolderRail.settledPreview(pages, index, id, null, id, false));
        assertFalse(NotificationFolderRail.settledPreview(pages, index, id, id, null, false));
        assertFalse(NotificationFolderRail.settledPreview(new ArrayList<>(pages), index, id, id, id, false));
    }

    @Test public void releaseTracksEqualSizeReplacementAndAggregatesFiltersWithoutLoggingContents() {
        var v = new View(stack.getContext());
        v.setContentDescription("private text");
        stack.addView(v);
        stack.addView(new View(stack.getContext()));
        trace.input(Source.UP, 1234, false);
        var sample = trace.begin(true, false);
        trace.endInput(false);
        sample.projecting(stack);
        assertSame(sample, trace.rendering);
        sample.projected = System.nanoTime();
        long t = System.nanoTime();
        sample.filter(t-4000, t-3000);
        sample.filter(t-2000, t-1000);
        stack.removeViewAt(1);
        stack.addView(new View(stack.getContext()));
        sample.rendered(false, stack);
        assertNull(trace.rendering);
        sample.visible(stack);
        sample.committed();
        assertTrue(output.isEmpty());
        sample.finish(End.COMPLETE);
        assertEquals(1,output.size());
        String line = output.get(0);
        assertTrue(line.contains("source=UP end=COMPLETE"));
        assertTrue(line.contains("eventMs=1234 "));
        assertTrue(line.contains("before=2 after=2 added=1 removed=1"));
        assertTrue(line.contains("filters=2 "));
        assertTrue(line.contains("nativeFilterUs=2 "));
        assertFalse(line.contains("commit=-1 "));
        assertFalse(line.contains("private text"));
    }

    @Test public void lateCommitCannotCompleteAReplacementOrEmitTwice() {
        trace.input(Source.LIVE, 0, false);
        var previous = trace.begin(true, false);
        previous.projecting(stack);
        previous.rendered(false, stack);
        previous.visible(stack);
        previous.finish(End.INTERRUPTED);
        trace.input(Source.CANCEL, 0, false);
        var replacement = trace.begin(true, true);
        replacement.projecting(stack);
        previous.committed();
        previous.finish(End.COMPLETE);
        assertSame(replacement,trace.rendering);
        assertEquals(0,previous.commit);
        assertEquals(0,replacement.commit);
        replacement.rendered(true, stack);
        replacement.finish(End.COMPLETE);
        assertEquals(2,output.size());
        assertTrue(output.get(0).contains("seq=1 source=LIVE end=INTERRUPTED"));
        assertTrue(output.get(1).contains("seq=2 source=CANCEL end=COMPLETE"));
        assertTrue(output.get(1).contains("home=true timeout=true"));
        assertTrue(output.get(1).contains("commit=-1 "));
    }

    @Test public void noOpReleaseCannotLeakIntoAnotherSwap() {
        trace.input(Source.UP, 10, false);
        trace.endInput(true);
        trace.input(Source.UP, 20, true);
        trace.endInput(false);
        var next = trace.begin(false, false);
        next.projecting(stack);
        next.finish(End.INTERRUPTED);
        assertNull(trace.rendering);
        assertTrue(output.get(0).contains("end=REUSED"));
        assertFalse(output.get(0).contains("commit="));
        assertTrue(output.get(1).contains("end=SKIPPED"));
        assertTrue(output.get(1).contains("deferred=true"));
        assertTrue(output.get(2).contains("source=NAVIGATION"));
        assertTrue(output.get(2).contains("eventMs=0 "));
    }

    @Test public void unavailableLogSinkDoesNotInterruptCleanup() {
        var unavailable = new NotificationFolderTrace(line -> { throw new IllegalStateException(); });
        var sample = unavailable.begin(true, false);
        sample.projecting(stack);
        sample.finish(End.DETACHED);
        assertNull(unavailable.rendering);
    }
}
