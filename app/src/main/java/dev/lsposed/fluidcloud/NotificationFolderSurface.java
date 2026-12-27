package dev.lsposed.fluidcloud;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Optional shade capabilities. Neither background ownership nor geometry is borrowed from a row. */
final class NotificationFolderSurface {
    private final Object ambient;
    private final Field fraction;
    private final View panel;

    NotificationFolderSurface(View stack) {
        panel = notificationPanel(stack);
        Object state = null;
        Field progress = null;
        try {
            state = Reflect.field(stack.getClass(), "mAmbientState", Object.class).get(stack);
            if (state != null) progress = Reflect.field(state.getClass(), "mExpansionFraction", float.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        ambient = state;
        fraction = progress;
    }

    private static View notificationPanel(View stack) {
        for (var parent=stack.getParent();parent instanceof View view;parent=view.getParent()) {
            if ("com.android.systemui.shade.NotificationPanelView".equals(view.getClass().getName())) return view;
        }
        return null;
    }

    void updateSlide(NotificationFolderSlide slide, boolean animate) {
        if (panel==null || !panel.isAttachedToWindow()) { slide.reset(); return; }
        slide.update(panel.getTranslationX(),panel.getWidth(),android.os.SystemClock.uptimeMillis(),animate);
    }

    float progress(boolean focused) {
        if (fraction != null) try {
            float value = fraction.getFloat(ambient);
            if (Float.isFinite(value)) return Math.max(0f, Math.min(1f, value));
        } catch (IllegalAccessException | RuntimeException ignored) { }
        return focused ? 1f : 0f;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    // Extend one radius outside the physical edge so the native stroke only curves on the right.
    @android.annotation.SuppressLint("RtlHardcoded")
    static View background(FrameLayout parent, boolean edge) {
        Context context = parent.getContext();
        int bleed = edge ? dp(context,24) : 0;
        var params = new FrameLayout.LayoutParams(-1,-1, Gravity.TOP|Gravity.LEFT);
        params.leftMargin = -bleed;
        try {
            var loader = context.getClassLoader();
            Class<?> overlay = Reflect.type(loader,
                    "com.oplus.systemui.notification.row.overlay.NotificationOverlayBackgroundView");
            Class<?> dependency = Reflect.type(loader,"com.android.systemui.DependencyEx");
            Class<?> manager = Reflect.type(loader,"com.oplus.systemui.notification.blur.ViewBlurManager");
            Class<?> callback = Reflect.type(loader,"kotlin.jvm.functions.Function1");
            Object unit = Reflect.type(loader,"kotlin.Unit").getField("INSTANCE").get(null);
            Object registry = dependency.getField("sDependency").get(null);
            Object blur = dependency.getMethod("getDependency",Class.class).invoke(registry,manager);
            if (blur == null) throw new IllegalStateException("No shade blur manager");
            Method enable = overlay.getMethod("setEnableBlur", boolean.class);
            Method refresh = manager.getMethod("refreshBlurType",View.class);
            View surface = (View) overlay.getConstructor(Context.class).newInstance(context);
            Object bounds = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, (self,method,args) -> {
                return switch (method.getName()) {
                    case "invoke" -> {
                        if (args != null && args.length == 1 && args[0] instanceof Rect rect)
                            rect.set(0,0,surface.getWidth(),surface.getHeight());
                        yield unit;
                    }
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    default -> "NotificationFolderBounds";
                };
            });
            overlay.getMethod("setDrawBoundsGetter",callback).invoke(surface,bounds);
            surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            surface.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                private final CardMaterial material = new CardMaterial(surface);

                @Override public void onViewAttachedToWindow(View v) {
                    try {
                        enable.invoke(v,true);
                        refresh.invoke(blur,v);
                        v.getViewTreeObserver().addOnPreDrawListener(material);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        release(v); // The native overlay also draws its own system solid background.
                    }
                }
                @Override public void onViewDetachedFromWindow(View v) {
                    material.cancel();
                    release(v);
                }
                private void release(View v) {
                    try { enable.invoke(v,false); }
                    catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
                }
            });
            parent.addView(surface,params);
            return surface;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            View solid = new View(context);
            var shape = new GradientDrawable();
            shape.setCornerRadius(dp(context,16));
            shape.setColor(solidColor(context));
            solid.setBackground(shape);
            parent.addView(solid,params);
            return solid;
        }
    }

    // The shade window can lack a valid drawing surface at attach time.
    static final class CardMaterial implements ViewTreeObserver.OnPreDrawListener {
        private final View surface;

        CardMaterial(View surface) { this.surface = surface; }

        void cancel() {
            var tree = surface.getViewTreeObserver();
            if (tree.isAlive()) tree.removeOnPreDrawListener(this);
        }

        @Override public boolean onPreDraw() {
            if (surface.getWindowVisibility() != View.VISIBLE) return true;
            cancel();
            // ColorOS overlays prefer a keyguard stack drawable even in the unlocked shade.
            // Opt out only on our own proxy, and only if the normal card blur is ready.
            try {
                Object proxy = surface.getClass().getMethod("getCurrentBlurProxy").invoke(surface);
                if (proxy == null || proxy.getClass().getMethod("getView").invoke(proxy) != surface) return true;
                Object stack = proxy.getClass().getMethod("getMultiPlatformBlurHelper").invoke(proxy);
                if (stack == null || !Boolean.TRUE.equals(stack.getClass().getMethod("getBlurEnabled").invoke(stack)))
                    return true;
                Method normal = proxy.getClass().getMethod("getBlurDrawable", Drawable.class);
                if (!(normal.invoke(proxy, (Object) null) instanceof Drawable)) return true;
                stack.getClass().getMethod("setBlurEnabled", boolean.class).invoke(stack, false);
                surface.invalidate();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // Older overlays still render their original material without the optional stack API.
            }
            return true;
        }
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private static int solidColor(Context context) {
        int id = context.getResources().getIdentifier("notification_material_background_color_compass",
                "color","com.android.systemui");
        if (id != 0) return context.getColor(id);
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.colorBackgroundFloating,value,true)) return value.data;
        return context.getColor(android.R.color.background_dark);
    }
}
