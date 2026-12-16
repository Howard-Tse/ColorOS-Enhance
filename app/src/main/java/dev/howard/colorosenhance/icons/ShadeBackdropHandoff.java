package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;

/** Keep an outgoing panel backdrop from covering the first real status bar buffer. */
final class ShadeBackdropHandoff {
    // A window can disappear without committing its last requested frame.
    private record Frame(WeakReference<View> behind, WeakReference<View> bar, WeakReference<View> mirror) {}
    private Frame pending;

    @android.annotation.SuppressLint("PrivateApi") // Optional ColorOS host classes, checked in the SystemUI process.
    static void install(XposedModule module, ClassLoader loader, BooleanSupplier enabled)
            throws ReflectiveOperationException {
        Class<?> listener = Class.forName("com.oplus.systemui.statusbar.shared.lifecycle."
                + "OplusStatusBarViewLifecycleListenerImpl$expandStatusBarInit$sysStateControllerListener$1", false, loader);
        Class<?> scrim = Class.forName("com.android.systemui.scrim.ScrimView", false, loader);
        var changed = listener.getDeclaredMethod("onPanelExpandedChanged", boolean.class, View.class);
        var expanded = listener.getDeclaredField("expanded");
        var home = listener.getDeclaredField("$phoneStatusBarView");
        var draw = scrim.getDeclaredMethod("onDraw", Canvas.class);
        var ext = scrim.getDeclaredMethod("getExt");
        var state = ext.getReturnType().getDeclaredMethod("getScrimState");
        var unlockedField = state.getReturnType().getField("UNLOCKED");
        if (!java.lang.reflect.Modifier.isStatic(unlockedField.getModifiers())
                || unlockedField.getType() != state.getReturnType()) throw new NoSuchFieldException("UNLOCKED");
        Object unlocked = unlockedField.get(null);
        if (unlocked == null || expanded.getType() != boolean.class
                || !View.class.isAssignableFrom(home.getType()) || changed.getReturnType() != void.class
                || draw.getReturnType() != void.class) throw new NoSuchMethodException("Native status bar handoff");
        expanded.setAccessible(true);
        home.setAccessible(true);
        var handoff = new ShadeBackdropHandoff();
        var handle = module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            View view = (View) chain.getThisObject();
            if (!handoff.consume(view) || !enabled.getAsBoolean()
                    || state.invoke(ext.invoke(view)) != unlocked) return chain.proceed();
            // Only replace this recording. Never change the drawable, blur amount or alpha.
            view.postInvalidateOnAnimation();
            return null;
        });
        try {
            module.hook(changed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                boolean closing = !(boolean) chain.getArg(0) && expanded.getBoolean(chain.getThisObject());
                handoff.clear();
                Object result = chain.proceed();
                if (!closing || !enabled.getAsBoolean() || expanded.getBoolean(chain.getThisObject())
                        || !(chain.getArg(1) instanceof View fake)) return result;
                View phone = (View) home.get(chain.getThisObject());
                View behind = backdrop(fake.getRootView());
                if (scrim.isInstance(behind) && state.invoke(ext.invoke(behind)) == unlocked)
                    handoff.arm(behind, phone, fake);
                return result;
            });
        } catch (RuntimeException | LinkageError failure) {
            handle.unhook();
            throw failure;
        }
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private static View backdrop(View root) {
        int id = root.getResources().getIdentifier("scrim_behind", "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    void arm(View behind, View phone, View fake) {
        clear();
        if (!returned(behind, phone, fake)) return;
        Frame frame = new Frame(new WeakReference<>(behind), new WeakReference<>(phone), new WeakReference<>(fake));
        behind.getViewTreeObserver().registerFrameCommitCallback(() -> {
            if (pending == frame) clear();
        });
        pending = frame;
        behind.invalidate();
    }

    boolean consume(View view) {
        Frame frame = pending;
        if (frame == null || frame.behind.get() != view) return false;
        clear();
        return returned(view, frame.bar.get(), frame.mirror.get());
    }

    private static boolean returned(View behind, View bar, View mirror) {
        return bar != null && mirror != null && behind.isAttachedToWindow() && bar.isShown()
                && bar.getAlpha() == 1f && bar.getTransitionAlpha() == 1f
                && mirror.getVisibility() == View.INVISIBLE && mirror.getRootView() == behind.getRootView()
                && bar.getRootView() != behind.getRootView() && bar.getDisplay() != null
                && behind.getDisplay() != null && bar.getDisplay().getDisplayId() == behind.getDisplay().getDisplayId();
    }

    void clear() {
        pending = null;
    }
}
