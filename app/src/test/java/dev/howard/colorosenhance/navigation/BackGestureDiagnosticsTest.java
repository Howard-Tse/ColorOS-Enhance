package dev.howard.colorosenhance.navigation;

import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public final class BackGestureDiagnosticsTest {
    private final BackGestureAppearance system = BackGestureAppearance.from(Map.of(
            BackGestureAppearance.MODE, BackGestureAppearance.SYSTEM,
            BackGestureAppearance.MATERIAL_OPACITY, 70));
    private final BackGestureDiagnostics trace = new BackGestureDiagnostics(system, 250, true);

    public record Image(boolean isRelease) { }

    public static final class Material extends ColorDrawable {
        public boolean isRegistered;
        final Object lock = new Object();
        final Paint shaderPaint = new Paint();
        Image pending, drawing;
        int reads;
        public Object getDataLock() { return lock; }
        public Image getPendingImageInfo() { assertTrue(Thread.holdsLock(lock)); reads++; return pending; }
        public Image getDrawingImageInfo() { assertTrue(Thread.holdsLock(lock)); return drawing; }
        public Paint getDrawableShaderPaint() { return shaderPaint; }
    }

    @Test public void registrationAndPendingOrReleasedImagesDoNotProveADrawnImage() {
        var material = new Material();
        material.isRegistered = true;
        Image pending = new Image(false);
        material.pending = pending;
        material.drawing = new Image(true);
        trace.position(true);
        trace.submitted(material);
        String report = trace.summary(SystemClock.uptimeMillis());
        assertEquals(State.WAITING, trace.state());
        assertTrue(report.contains("mode=2 live=false radiusPct=100 opacityPct=70"));
        assertTrue(report.contains("position=true translated=true"));
        assertFalse(report.contains("registeredMs=-1"));
        assertFalse(report.contains("pendingMs=-1"));
        assertTrue(report.contains("imageMs=-1 shaderPaintMs=-1"));
        assertSame(pending, material.pending);
    }

    @Test public void rateLimitsSamplingAndChecksOnceMoreBeforeReleaseWithoutChangingThePaint() {
        var material = new Material();
        trace.submitted(material);
        for (int i = 0; i < 20; i++) trace.submitted(material);
        assertEquals(1, material.reads);
        material.isRegistered = true;
        material.drawing = new Image(false);
        Shader shader = new LinearGradient(0, 0, 1, 1, 0, -1, Shader.TileMode.CLAMP);
        material.shaderPaint.setShader(shader);
        trace.finish(new View(RuntimeEnvironment.getApplication()), material);
        assertEquals(State.ACTIVE, trace.state());
        assertEquals(2, material.reads);
        assertSame(shader, material.shaderPaint.getShader());
        String result = trace.summary(SystemClock.uptimeMillis());
        assertFalse(result.contains("imageMs=-1"));
        assertFalse(result.contains("shaderPaintMs=-1"));
        assertTrue(result.length() < 500 && result.chars().allMatch(c -> c >= 32 && c < 127));
    }

    @Test public void tracksImageAndShaderSeparatelyAndStopsWhenBothWereSeen() {
        var material = new Material();
        material.drawing = new Image(false);
        trace.submitted(material);
        assertTrue(trace.summary(SystemClock.uptimeMillis()).contains("shaderPaintMs=-1"));
        assertEquals(State.PARTIAL, trace.state());
        material.shaderPaint.setShader(new LinearGradient(0, 0, 1, 1, 0, -1, Shader.TileMode.CLAMP));
        SystemClock.sleep(40);
        trace.submitted(material);
        SystemClock.sleep(40);
        trace.submitted(material);
        assertEquals(2, material.reads);
        assertFalse(trace.summary(SystemClock.uptimeMillis()).contains("shaderPaintMs=-1"));
        assertEquals(State.ACTIVE, trace.state());
    }

    @Test public void missingFirmwareMembersStayUnknownAndDoNotDisableOtherEffects() {
        trace.submitted(new ColorDrawable());
        assertEquals(State.PARTIAL, trace.state());
        assertTrue(trace.summary(SystemClock.uptimeMillis()).contains("samples=0 readFailed=true"));
        var other = new BackGestureDiagnostics(system, 250, true);
        other.submitted(new Material());
        assertEquals(State.WAITING, other.state());
        assertEquals("qsDisabled=? lowGaussian=? qsMix=?",
                BackGestureDiagnostics.capabilities(getClass().getClassLoader(), RuntimeEnvironment.getApplication()));
    }

    @Test public void liveBlurWaitsForAnActualImageAndDoesNotRequireAMaterialShader() {
        var blur = BackGestureAppearance.from(Map.of(BackGestureAppearance.MODE, BackGestureAppearance.BLUR,
                BackGestureAppearance.LIVE_BACKGROUND, true));
        var window = new BackGestureDiagnostics(blur, 44, true);
        var drawable = new Material();
        window.submitted(drawable);
        assertEquals(State.WAITING, window.state());
        drawable.drawing = new Image(false);
        SystemClock.sleep(40);
        window.submitted(drawable);
        assertEquals(State.ACTIVE, window.state());
        assertTrue(window.summary(SystemClock.uptimeMillis()).contains("samples=2 readFailed=false"));
    }
}
