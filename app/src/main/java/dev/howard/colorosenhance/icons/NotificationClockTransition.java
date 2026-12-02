package dev.howard.colorosenhance.icons;

import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Aligns the two native clock drawings at the end of notification shade motion. */
final class NotificationClockTransition {
    private NotificationClockTransition() {}

    static void install(XposedModule module, ClassLoader loader, HomeIconOrder home)
            throws ReflectiveOperationException {
        String name = "com.oplus.systemui.separate.OplusSimpleQSFakeController";
        Class<?> controller = Class.forName(name, false, loader);
        Class<?> mirror = Class.forName("com.oplus.systemui.seamless.widget.ClockFakeFrame", false, loader);
        var update = controller.getDeclaredMethod("access$updateSimpleQSTranslation", controller, float.class);
        var frameField = controller.getDeclaredField("fakeClockViewContainer");
        var headerField = controller.getDeclaredField("oplusQSSimpleHeader");
        var headerClock = IconReflection.method(headerField.getType(), "getClockView");
        var source = IconReflection.method(mirror, "getMView");
        if (!ViewGroup.class.isAssignableFrom(frameField.getType())
                || !View.class.isAssignableFrom(headerClock.getReturnType())
                || !View.class.isAssignableFrom(source.getReturnType()))
            throw new NoSuchMethodException("Native notification clock handoff");
        frameField.setAccessible(true);
        headerField.setAccessible(true);

        Class<?> listener = Class.forName(name + "$fractionChangeListener$1", false, loader);
        var fractionChanged = listener.getDeclaredMethod("onFractionChanged", float.class);
        module.deoptimize(fractionChanged);
        module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (!home.hasCustomClock()) return result;
            Object owner = chain.getArg(0);
            ViewGroup frame = (ViewGroup) frameField.get(owner);
            Object header = headerField.get(owner);
            if (frame == null || header == null) return result;
            for (int i = 0; i < frame.getChildCount(); i++) {
                View child = frame.getChildAt(i);
                if (!mirror.isInstance(child)) continue;
                var appearance = home.clockMotion((View) source.invoke(child));
                if (appearance != null && headerClock.invoke(header) instanceof View clock)
                    align(frame, clock, appearance, (float) chain.getArg(1));
                break;
            }
            return result;
        });
    }

    static void align(View mirror, View header, StatusBarClock.Motion appearance, float progress) {
        if (!Float.isFinite(progress)) return;
        float remaining = 1 - Math.clamp(progress, 0f, 1f);
        float ratio = appearance.sizeRatio();
        float extraScale = (ratio - 1) * remaining;
        float fakeScale = (mirror.getScaleX() + extraScale) / ratio;
        mirror.setScaleX(fakeScale);
        mirror.setScaleY(fakeScale);
        header.setScaleX(header.getScaleX() + extraScale);
        header.setScaleY(header.getScaleY() + extraScale);

        // The source offset is already inside the mirror and is multiplied by its scale.
        // Keep its visible portion equal to the offset on the incoming clock.
        float sourceY = appearance.offsetY() + appearance.baselineShift();
        mirror.setTranslationX(mirror.getTranslationX() + appearance.offsetX() * (remaining - fakeScale));
        mirror.setTranslationY(mirror.getTranslationY() + sourceY * (remaining - fakeScale));
        header.setTranslationX(header.getTranslationX() + appearance.offsetX() * remaining);
        header.setTranslationY(header.getTranslationY() + sourceY * remaining);
    }
}
