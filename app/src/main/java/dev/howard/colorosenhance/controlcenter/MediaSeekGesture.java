package dev.howard.colorosenhance.controlcenter;

import android.widget.AbsSeekBar;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Use the same COUI change listener as the detail player. Keep pre-existing OEM listeners. */
final class MediaSeekGesture {
    private final AbsSeekBar bar;
    private final Field model, progress, listener;
    private final Method available, attach, setListener;
    private Object boundModel, installed;

    MediaSeekGesture(Class<?> panel, AbsSeekBar bar) throws ReflectiveOperationException {
        this.bar = bar;
        model = field(panel, "seekBarViewModel");
        progress = field(model.getType(), "_data");
        available = method(progress.getType(), "getSeekAvailable");
        // The listener moved from COUISeekBar to COUISeekBarCore on newer firmware.
        listener = field(bar.getClass(), "mOnSeekBarChangeListener");
        Class<?> owner = listener.getDeclaringClass();
        attach = method(model.getType(), "attachTouchSeekBarHandlers", owner);
        setListener = method(owner, "setOnSeekBarChangeListener", listener.getType());
        if (available.getReturnType() != boolean.class || attach.getReturnType() != void.class
                || setListener.getReturnType() != void.class) throw new NoSuchMethodException("COUI media seek");
    }

    boolean down(Object panel) {
        Object current = get(model, panel);
        Object state = current == null ? null : get(progress, current);
        if (state == null || !(boolean) call(available, state) || !bar.isEnabled() || !bar.isClickable()
                || !bar.isShown() || bar.getMax() <= bar.getMin() || bar.getParent() == null) {
            close();
            return false;
        }
        if (current != boundModel) close();
        if (get(listener, bar) == null) {
            call(attach, current, bar);
            installed = get(listener, bar);
            if (installed == null) return false;
            boundModel = current;
        }
        // COUI normally does this only after touch slop, too late for the horizontal panel pager.
        // Android clears the request on UP/CANCEL. The original bar receives the whole stream.
        bar.getParent().requestDisallowInterceptTouchEvent(true);
        return true;
    }

    void close() {
        if (installed != null && get(listener, bar) == installed) call(setListener, bar, (Object) null);
        installed = null;
        boundModel = null;
    }
}
