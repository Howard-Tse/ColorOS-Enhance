package dev.lsposed.fluidcloud;

import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** One template collector installs the foreground, another updates the existing gradient's color. */
record ColorOs16TemplateStroke(Method update, Field branch, Field owner, Field root) {
    static ColorOs16TemplateStroke resolve(NativeCameraCard.Lookup lookup) throws ReflectiveOperationException {
        Class<?> collector = lookup.load("a7.g0");
        Class<?> page = lookup.load("a7.l0");
        collector.getDeclaredConstructor(page, int.class);
        Method update = Reflect.method(collector, "b", Object.class, Object.class, lookup.load("kotlin.coroutines.Continuation"));
        Reflect.method(collector, "a", Object.class, boolean.class);
        Field branch = Reflect.field(collector, "m", int.class);
        Field owner = Reflect.field(collector, "n", page);
        Field root = Reflect.field(page, "j", ViewGroup.class);
        Field width = Reflect.field(page, "k", int.class);
        if (Modifier.isStatic(update.getModifiers()) || !Reflect.instance(branch) || !Reflect.instance(owner)
                || !Reflect.instance(root) || !Reflect.instance(width)) throw new NoSuchFieldException("Template stroke");
        return new ColorOs16TemplateStroke(update, branch, owner, root);
    }

    ViewGroup before(Object collector, NativeCameraCard cards) throws IllegalAccessException {
        int phase = branch.getInt(collector);
        if (phase != 0 && phase != 1) return null;
        Object template = owner.get(collector);
        if (template == null) return null;
        ViewGroup page = (ViewGroup) root.get(template);
        if (page != null && phase == 1) cards.exposeSharedStroke(page);
        return page;
    }

    void after(ViewGroup page, NativeCameraCard cards) {
        if (page != null && page.getForeground() instanceof GradientDrawable) {
            cards.registerSharedStroke(page);
            page.invalidate();
        }
    }
}
