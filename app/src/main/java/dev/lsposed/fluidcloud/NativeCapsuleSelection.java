package dev.lsposed.fluidcloud;

import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Read-only access to the selected notification capsule and its visible content. */
final class NativeCapsuleSelection {
    private final ViewGroup host;
    private final Field key;
    private final Method find;
    private View container;

    static NativeCapsuleSelection resolve(ViewGroup host, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        Class<?> pill = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleView");
        return new NativeCapsuleSelection(host, CapsulePluginContract.key(type, ColorOs16Plugin.originalCapsule(type)),
                Reflect.signature(type, pill, String.class));
    }

    NativeCapsuleSelection(ViewGroup host, Field key, Method find) {
        this.host = host;
        this.key = key;
        this.find = find;
    }

    private View locate(View view) {
        if (key.getDeclaringClass().isInstance(view)) return view;
        if (view instanceof ViewGroup group) for (int i=0; i<group.getChildCount(); i++) {
            View result = locate(group.getChildAt(i));
            if (result != null) return result;
        }
        return null;
    }

    private boolean belongs() {
        for (View v=container; v!=null; v=v.getParent() instanceof View p ? p : null)
            if (v == host) return true;
        return false;
    }

    String key() {
        if (!host.isAttachedToWindow() || host.getDisplay() == null
                || host.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) return null;
        try {
            if (!belongs()) container = locate(host);
            if (container == null) return null;
            String id = (String) Reflect.get(key, container);
            return id == null || id.isBlank() ? null : id;
        } catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    Pill selected() {
        String id = key();
        if (id == null) return null;
        try {
            View pill = (View) Reflect.call(find, container, id);
            return usable(pill) ? new Pill(this, id, pill) : null;
        } catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    private boolean usable(View pill) {
        return pill != null && pill.getParent() == container && pill.isAttachedToWindow()
                && pill.isLaidOut() && drawable(pill);
    }

    private static boolean drawable(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0 || view.getTransitionAlpha() <= 0
                || view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        if (!(view instanceof ViewGroup group)) return true;
        for (int i=0; i<group.getChildCount(); i++) if (drawable(group.getChildAt(i))) return true;
        return false;
    }

    record Pill(NativeCapsuleSelection selection, String key, View view) {
        boolean current() {
            try {
                return key.equals(selection.key()) && selection.usable(view)
                        && view == Reflect.call(selection.find, selection.container, key);
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
    }
}
