package dev.howard.colorosenhance.navigation;

import android.view.SurfaceControl;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class LauncherAnimationTargetTest {
    @Test public void resolvesTheOriginalWrapperSharedByBothRunnerEntries() throws Exception {
        var access = NavigationCardCrop.LauncherTarget.resolve(OriginalRunner.class, FrameworkTarget.class);
        assertEquals(OriginalWrapper.class, access.constructor().getDeclaringClass());
        assertEquals("asTarget", access.toFrameworkTarget().getName());
    }

    @Test public void resolvesTheRenamedWrapperAndUsesItsExportedAnimationSurface() throws Exception {
        var access = NavigationCardCrop.LauncherTarget.resolve(FeedbackRunner.class, FrameworkTarget.class);
        assertEquals(FeedbackWrapper.class, access.constructor().getDeclaringClass());
        var original = new FrameworkTarget(new Object());
        var wrapper = new FeedbackWrapper(original, false, true, null);
        var converted = (FrameworkTarget) access.toFrameworkTarget().invoke(wrapper);
        assertSame(wrapper.animation, converted.leash());
    }

    @Test public void skipsStandardCallbacksAndWrappersWithoutAnUnambiguousConversion() {
        assertThrows(NoSuchMethodException.class,
                () -> NavigationCardCrop.LauncherTarget.resolve(StandardRunner.class, FrameworkTarget.class));
        assertThrows(NoSuchMethodException.class,
                () -> NavigationCardCrop.LauncherTarget.resolve(AmbiguousRunner.class, FrameworkTarget.class));
    }

    @Test public void rejectsConflictingWrapperTypesFromTheRunnerEntries() {
        assertThrows(NoSuchMethodException.class,
                () -> NavigationCardCrop.LauncherTarget.resolve(ConflictingRunner.class, FrameworkTarget.class));
    }

    private record FrameworkTarget(Object leash) { }

    private static final class OriginalWrapper {
        private final FrameworkTarget target;

        OriginalWrapper(FrameworkTarget target, boolean flag, boolean wrap, SurfaceControl.Transaction tx) {
            this.target = target;
        }

        FrameworkTarget asTarget() { return target; }
    }

    private static final class FeedbackWrapper {
        final Object animation = new Object();
        final Object original;
        final Object task = new Object();

        FeedbackWrapper(FrameworkTarget target, boolean flag, boolean wrap, SurfaceControl.Transaction tx) {
            original = target.leash();
        }

        FrameworkTarget export() { return new FrameworkTarget(animation); }
        static FrameworkTarget fakeExport() { return null; }
    }

    private static final class AmbiguousWrapper {
        AmbiguousWrapper(FrameworkTarget target, boolean flag, boolean wrap, SurfaceControl.Transaction tx) { }
        FrameworkTarget exportTask() { return null; }
        FrameworkTarget exportWindow() { return null; }
    }

    private static final class OriginalRunner {
        void onAnimationStart(int type, FrameworkTarget[] apps, FrameworkTarget[] wallpaper,
                              FrameworkTarget[] others, OriginalWrapper[] wrapped, Runnable done) { }
        void startParallelOpenAnim(FrameworkTarget[] apps, OriginalWrapper[] wrapped) { }
    }

    private static final class FeedbackRunner {
        void onAnimationStart(int type, FrameworkTarget[] apps, FrameworkTarget[] wallpaper,
                              FrameworkTarget[] others, FeedbackWrapper[] wrapped, Runnable done) { }
    }

    private static final class StandardRunner {
        void onAnimationStart(int type, FrameworkTarget[] apps, FrameworkTarget[] wallpaper,
                              FrameworkTarget[] others, Runnable done) { }
    }

    private static final class AmbiguousRunner {
        void startParallelOpenAnim(FrameworkTarget[] apps, AmbiguousWrapper[] wrapped) { }
    }

    private static final class ConflictingRunner {
        void onAnimationStart(int type, FrameworkTarget[] apps, FrameworkTarget[] wallpaper,
                              FrameworkTarget[] others, OriginalWrapper[] wrapped, Runnable done) { }
        void startParallelOpenAnim(FrameworkTarget[] apps, FeedbackWrapper[] wrapped) { }
    }
}
