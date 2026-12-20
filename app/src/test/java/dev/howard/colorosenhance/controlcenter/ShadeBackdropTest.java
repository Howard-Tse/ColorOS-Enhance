package dev.howard.colorosenhance.controlcenter;

import android.app.Activity;
import android.app.KeyguardManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.View;
import io.github.libxposed.api.XposedInterface.Chain;
import java.lang.reflect.Proxy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=android.app.Application.class, qualifiers="port")
public class ShadeBackdropTest {
    private final ThemeHookHarness host = new ThemeHookHarness();
    private final Scrim behind = new Scrim();
    private final Platform platform = new Platform();
    private ShadeBackdrop backdrop;
    private boolean enabled = true;

    public enum State { UNLOCKED, KEYGUARD, AOD, BOUNCER, BOUNCER_SCRIMMED, OFF, SHADE_LOCKED }
    public static class Scrim {
        public boolean isBehind = true;
        View view;
        State state = State.UNLOCKED;
        public State getScrimState() { return state; }
        public View getScrimView() { return view; }
        public void setBlurAmount(float value, String source) { }
    }
    public static class Blur {
        View view;
        int radius = 250;
        public View getView() { return view; }
        public Blur getBlurConfig() { return this; }
        public int getBlurRadius() { return radius; }
        public boolean getScaleBlurRadiusWithAmount() { return true; }
        public boolean getPlatformBlurDrawableFullOpacity() { return false; }
        public Blur getPlatformMixConfig() { return this; }
        public boolean getAlphaWithBlurAmount() { return false; }
        public void setBlurAmount(float value) { }
    }
    public static class Platform {
        final Blend blend = new Blend();
        public Blend getBlurDrawable() { return blend; }
        public Blend applyBlurConfig(Blur config, float value) { return blend; }
    }
    public static class Blend {
        final Matrix original = new Matrix();
        boolean released;
        public Blend getDrawingImageInfo() { return this; }
        public boolean isRelease() { return released; }
        public Blend getImage() { return this; }
        public Bitmap get() { return Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888); }
        public Matrix getBitmapMatrix() { return original; }
        public Blend getDrawingParam() { return this; }
        public int getBlurRadius() { return 205; }
        public int getPaintAlpha() { return 255; }
        public void onDrawContent(Canvas canvas) { }
    }
    private static final class Surface extends Canvas {
        int alpha = -1;
        @Override public boolean isHardwareAccelerated() { return true; }
        @Override public int getWidth() { return 100; }
        @Override public int getHeight() { return 200; }
        @Override public void drawBitmap(Bitmap image, Matrix matrix, Paint paint) { alpha = paint.getAlpha(); }
    }

    @Before public void install() {
        var activity = Robolectric.buildActivity(Activity.class).setup().get();
        behind.view = activity.getWindow().getDecorView();
        String blur = "com.oplusos.systemui.common.blurability.";
        host.types.put("com.oplus.systemui.scrim.ScrimViewExImp", Scrim.class);
        host.types.put(blur + "ViewBlurProxy", Blur.class);
        host.types.put(blur + "BlurConfig", Blur.class);
        host.types.put(blur + "BlurMixConfig$BlurMixSingleWithShader", Blur.class);
        host.types.put(blur + "platformblur.PlatformBlurDrawable", Platform.class);
        host.types.put("com.oplus.posteffect.drawable.BlendDrawable", Blend.class);
        backdrop = ShadeBackdrop.install(host.module, host, () -> enabled);
        assertNotNull(backdrop);
        assertEquals(4, host.hooks.size());
    }

    private void pull(boolean qs, Blur blur) throws Throwable {
        backdrop.panel(qs, .9f, true);
        blur(blur);
    }

    private void blur(Blur blur) throws Throwable {
        blur(blur, 1f);
    }

    private void blur(Blur blur, float amount) throws Throwable {
        host.invoke(Scrim.class.getMethod("setBlurAmount", float.class, String.class), behind, () -> null, amount, "");
        blur.view = behind.view;
        host.invoke(Blur.class.getMethod("setBlurAmount", float.class), blur, () -> null, amount);
    }

    private Object call(Object receiver, String method, Object... args) throws Throwable {
        var entry = host.hooks.entrySet().stream().filter(e -> e.getKey().getName().equals(method)).findFirst().orElseThrow();
        var chain = (Chain) Proxy.newProxyInstance(Chain.class.getClassLoader(), new Class<?>[]{Chain.class},
                (self, invoked, values) -> switch (invoked.getName()) {
                    case "getThisObject" -> receiver;
                    case "getArg" -> args[(int) values[0]];
                    case "proceed" -> values == null ? "native" : ((Object[]) values[0])[1];
                    default -> throw new AssertionError(invoked);
                });
        return entry.getValue().intercept(chain);
    }

    @Test public void matchesOnlyTheBehindDrawableOnEitherPanelAndNeverMutatesItsMatrix() throws Throwable {
        for (boolean qs : new boolean[]{true, false}) {
            var config = new Blur();
            pull(qs, config);
            assertEquals("native", call(platform, "applyBlurConfig", new Blur(), 1f));
            assertEquals(ShadeMaterial.request(1), call(platform, "applyBlurConfig", config, 1f));
            var canvas = new Surface();
            assertEquals("native", call(new Blend(), "onDrawContent", canvas));
            platform.blend.original.setScale(.94f, .94f, 50, 100);
            var before = new Matrix(platform.blend.original);
            assertNull(call(platform.blend, "onDrawContent", canvas));
            assertEquals(before, platform.blend.original);
            platform.blend.released = true;
            assertEquals("native", call(platform.blend, "onDrawContent", canvas));
            platform.blend.released = false;
            config.radius = 150;
            assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
            assertEquals("native", call(platform.blend, "onDrawContent", canvas));
            backdrop.reset();
        }
    }

    @Test public void disabledForegroundAndUntrackedPanelsUseTheOriginalPath() throws Throwable {
        var config = new Blur();
        enabled = false;
        pull(false, config);
        assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
        enabled = true;
        behind.isBehind = false;
        pull(true, config);
        assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
        behind.isBehind = true;
        backdrop.panel(true, 0, false);
        backdrop.panel(false, 1, false);
        blur(config);
        assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
    }

    @Test public void landscapePullNeedsNoStatusBarTouchAndClearsEvenIfBlurIsLate() throws Throwable {
        var config = new Blur();
        backdrop.panel(false, .10889787f, true);
        blur(config);
        assertEquals(ShadeMaterial.request(1), call(platform, "applyBlurConfig", config, 1f));
        backdrop.panel(false, .99913794f, true);
        backdrop.panel(false, .99913794f, false);
        backdrop.panel(false, 0, false);
        assertEquals("native", call(platform.blend, "onDrawContent", new Surface()));
    }

    @Test public void lockScreenOnlyStylesAnActualControlCenterPullAndDropsItOnAuthentication() throws Throwable {
        var config = new Blur();
        var lock = shadowOf(behind.view.getContext().getSystemService(KeyguardManager.class));
        lock.setKeyguardLocked(true);
        try {
            behind.state = State.KEYGUARD;
            backdrop.panel(false, 1, false);
            blur(config);
            assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
            pull(false, config);
            assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
            pull(true, config);
            assertEquals(ShadeMaterial.request(1), call(platform, "applyBlurConfig", config, 1f));
            behind.state = State.BOUNCER;
            assertEquals("native", call(platform.blend, "onDrawContent", new Surface()));
            assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
            for (var state : State.values()) {
                if (state == State.KEYGUARD) continue;
                behind.state = state;
                pull(true, config);
                assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
            }
        } finally { lock.setKeyguardLocked(false); }
    }

    @Test public void authAndSleepStatesAreExcludedEvenBeforeTheLockFlagChanges() throws Throwable {
        var config = new Blur();
        for (var state : State.values()) {
            if (state == State.UNLOCKED) continue;
            behind.state = state;
            pull(true, config);
            assertEquals("native", call(platform, "applyBlurConfig", config, 1f));
        }
    }

    @Test public void bothPanelsUseTheSameMaterialInDayAndNightWithLateImageArrival() throws Throwable {
        for (String mode : new String[]{"notnight", "night"}) {
            RuntimeEnvironment.setQualifiers("port-" + mode);
            for (boolean qs : new boolean[]{false, true}) {
                var config = new Blur();
                var canvas = new Surface();
                backdrop.panel(qs, .48f, true);
                int[] expected = {20, 40, 115, 255, 28};
                int index = 0;
                for (float w : new float[]{.025f, .05f, .45f, 1f, .02f}) {
                    blur(config, w);
                    assertEquals(ShadeMaterial.request(w), call(platform, "applyBlurConfig", config, w));
                    platform.blend.released = true;
                    assertEquals("native", call(platform.blend, "onDrawContent", canvas));
                    platform.blend.released = false;
                    assertNull(call(platform.blend, "onDrawContent", canvas));
                    assertEquals(expected[index++], canvas.alpha);
                }
                backdrop.reset();
            }
        }
    }
}
