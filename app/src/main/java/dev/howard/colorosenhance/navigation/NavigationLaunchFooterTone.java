package dev.howard.colorosenhance.navigation;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.util.LruCache;
import android.view.SurfaceControl;
import dev.howard.colorosenhance.navigation.NavigationAppearance.OpeningTone;
import dev.howard.colorosenhance.navigation.NavigationAppearance.ToneSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Reads a small region of the opening task, independently of Launcher and the desktop shape. */
final class NavigationLaunchFooterTone {
    private static final int FOOTER_HEIGHT_PX = 64;
    private static final int OUTPUT_WIDTH = 24;
    private static final int THROW_ON_PROTECTED_CONTENT = 2;
    private final Constructor<?> builder;
    private final Method crop, scale, includeRoot, secureLayers, protectedLayers, exclude, build;
    private final Method capture, hasSecureLayers, buffer, colorSpace;
    private final Object blockedContent;
    private final AtomicBoolean running = new AtomicBoolean();

    /** One destination only. A desktop card can show an icon, a splash and content of opposite tones. */
    static final class Opening {
        private static final int[] DEFAULT_MS = {16, 105, 245};
        // Sample around the icon reveal, then through the later splash-to-content switch.
        private static final int[] DESKTOP_MS = {64, 128, 192, 300, 450, 580};
        final boolean desktop;
        private final long startedAt;
        private Boolean previous, latest;

        Opening(boolean desktop, long startedAt) {
            this.desktop = desktop;
            this.startedAt = startedAt;
        }

        long nextAt(long now) {
            // Only schedule after the last read returns. Skip elapsed slots under load.
            for (int offset : desktop ? DESKTOP_MS : DEFAULT_MS)
                if (startedAt + offset > now) return startedAt + offset;
            return -1;
        }

        boolean expired(long now) {
            return now - startedAt > (desktop ? 700 : 380);
        }

        OpeningTone observe(OpeningTone current, Boolean light) {
            if (!desktop && light == null) return current;
            previous = latest;
            latest = light;
            if (light == null) return current;
            // A single reliable splash sample describes the visible card, even if it
            // cannot tell us what color to use the next time the task is opened.
            if (!desktop && !light.equals(previous) && !current.acceptsFirstFooter(light)) return current;
            return new OpeningTone(light, ToneSource.RENDERED_FOOTER);
        }

        void remember(WarmCache warm, WarmCache settled, WarmCache.Key key, long now) {
            if (!expired(now) && latest != null && warm.observe(key, previous, latest, now))
                settled.forgetConflict(key, latest);
        }
    }

    /** Recent agreement between actual samples of the same opening card. */
    static final class WarmCache {
        private static final long MAX_AGE_MS = 60_000;
        private final LruCache<Key, Sample> samples = new LruCache<>(12);

        record Key(int taskId, ComponentName activity, int taskNight, int systemNight, int rotation) { }
        private record Sample(boolean light, long sampledAt) { }

        Boolean get(Key key, long now) {
            Sample sample = samples.get(key);
            return sample != null && now - sample.sampledAt <= MAX_AGE_MS ? sample.light : null;
        }

        boolean remember(Key key, boolean light, long now) {
            if (key.taskId < 0 || key.activity == null) return false;
            Boolean previous = get(key, now);
            samples.put(key, new Sample(light, now));
            return previous == null || previous != light;
        }

        void forgetConflict(Key key, boolean light) {
            Sample old = samples.get(key);
            if (old != null && old.light != light) samples.remove(key);
        }

        boolean observe(Key key, Boolean previous, boolean light, long now) {
            // A single successful read can still be from the launch splash.
            if (!Boolean.valueOf(light).equals(previous)) return false;
            remember(key, light, now);
            return true;
        }
    }

    NavigationLaunchFooterTone(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> api;
        boolean hasContentPolicies;
        try {
            api = Class.forName("android.window.ScreenCaptureInternal", false, loader);
            hasContentPolicies = true;
        } catch (ClassNotFoundException olderFirmware) {
            api = Class.forName("android.window.ScreenCapture", false, loader);
            hasContentPolicies = false;
        }
        Class<?> args = Class.forName(api.getName() + "$LayerCaptureArgs", false, loader);
        Class<?> builderType = Class.forName(args.getName() + "$Builder", false, loader);
        Class<?> result = Class.forName(api.getName() + "$ScreenshotHardwareBuffer", false, loader);
        builder = builderType.getConstructor(SurfaceControl.class);
        crop = builderType.getMethod("setSourceCrop", Rect.class);
        scale = builderType.getMethod("setFrameScale", float.class);
        includeRoot = builderType.getMethod("setChildrenOnly", boolean.class);
        if (hasContentPolicies) {
            secureLayers = builderType.getMethod("setSecureContentPolicy", int.class);
            protectedLayers = builderType.getMethod("setProtectedContentPolicy", int.class);
            blockedContent = THROW_ON_PROTECTED_CONTENT;
        } else {
            secureLayers = builderType.getMethod("setCaptureSecureLayers", boolean.class);
            protectedLayers = builderType.getMethod("setAllowProtected", boolean.class);
            blockedContent = false;
        }
        exclude = builderType.getMethod("setExcludeLayers", SurfaceControl[].class);
        build = method(builderType, "build", args);
        capture = method(api, "captureLayers", result, args);
        hasSecureLayers = method(result, "containsSecureLayers", boolean.class);
        buffer = method(result, "getHardwareBuffer", HardwareBuffer.class);
        colorSpace = method(result, "getColorSpace", ColorSpace.class);
    }

    static Rect region(Rect handleFrame, Rect taskFrame) {
        var area = new Rect(handleFrame);
        if (!area.intersect(taskFrame)) return new Rect();
        area.top = Math.max(area.top, area.bottom - FOOTER_HEIGHT_PX);
        area.offset(-taskFrame.left, -taskFrame.top);
        return area;
    }

    static boolean canReadCapturedTone(ColorSpace space) {
        // Vendor HWUI readback requires a numerical RGB transfer curve.
        if (!(space instanceof ColorSpace.Rgb rgb)) return false;
        ColorSpace.Rgb.TransferParameters transfer = rgb.getTransferParameters();
        return transfer != null && transfer.g > 0;
    }

    Boolean read(SurfaceControl task, Rect area, SurfaceControl movingHandle) {
        int[] pixels = readPixels(task, area, movingHandle, OUTPUT_WIDTH);
        return pixels == null ? null : NavigationAppearance.renderedFooterTone(pixels);
    }

    int[] readPixels(SurfaceControl layer, Rect area, SurfaceControl excluded, int width) {
        if (area.width() < width || area.height() < 16 || !layer.isValid() || !running.compareAndSet(false, true))
            return null;
        try {
            Object request = builder.newInstance(layer);
            crop.invoke(request, area);
            scale.invoke(request, width / (float) area.width());
            includeRoot.invoke(request, false);
            secureLayers.invoke(request, blockedContent);
            protectedLayers.invoke(request, blockedContent);
            if (excluded != null && excluded.isValid())
                exclude.invoke(request, (Object) new SurfaceControl[]{excluded});
            Object captured = capture.invoke(null, build.invoke(request));
            if (captured == null) return null;
            try (HardwareBuffer result = (HardwareBuffer) buffer.invoke(captured)) {
                if (result == null || (boolean) hasSecureLayers.invoke(captured)) return null;
                ColorSpace capturedColorSpace = (ColorSpace) colorSpace.invoke(captured);
                if (!canReadCapturedTone(capturedColorSpace)) return null;
                Bitmap hardware = Bitmap.wrapHardwareBuffer(result, capturedColorSpace);
                if (hardware == null) return null;
                try {
                    Bitmap pixels = hardware.copy(Bitmap.Config.ARGB_8888, false);
                    if (pixels == null) return null;
                    try {
                        var colors = new int[pixels.getWidth() * pixels.getHeight()];
                        pixels.getPixels(colors, 0, pixels.getWidth(), 0, 0, pixels.getWidth(), pixels.getHeight());
                        return colors;
                    } finally { pixels.recycle(); }
                } finally { hardware.recycle(); }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        } finally {
            running.set(false);
        }
    }
}
