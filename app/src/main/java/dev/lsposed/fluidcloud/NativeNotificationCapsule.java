package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.app.Notification;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;

/** Customizes the collapsed notification template at the OEM capsule parser. */
final class NativeNotificationCapsule {
    static final String SHORT_CRITICAL_TEXT = "android.shortCriticalText";
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private record Render(Notification notification, String caption, Icon icon) { }
    private final ThreadLocal<Render> parsing = new ThreadLocal<>();
    private final NotificationCapsuleIcon icons = new NotificationCapsuleIcon();
    private final ArrayList<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final Context plugin;
    private final NotificationCloudFeature feature;
    private final NotificationCapsuleUpdate update;
    private final Method viewItem;
    private final Field key;
    private final TextPaint captionPaint = new TextPaint();
    private Configuration captionConfiguration;
    private float captionDensity, captionChrome;
    private boolean iconOverride;

    NativeNotificationCapsule(NotificationCloudFeature feature, ClassLoader loader, Context plugin)
            throws ReflectiveOperationException {
        this.plugin = plugin;
        this.feature = feature;
        Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        boolean flattened = CapsulePluginContract.flattened(container);
        boolean original = ColorOs16Plugin.originalCapsule(container);
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> parser = Reflect.type(loader, original ? "p6.r" : flattened ? r8 + "ay0" : "com.oplus.systemui.plugins.shared.data.parse.s");
        var captions = new ArrayList<Method>();
        if (!original) {
            Class<?> label = Reflect.type(loader, flattened ? r8 + "zw" : "com.oplus.systemui.plugins.shared.template.component.model.r");
            captions.add(Reflect.method(parser, "i", label, Notification.class));
            if (flattened) {
                Class<?> specialized = Reflect.type(loader, r8 + "pu0");
                if (parser.isAssignableFrom(specialized)) {
                    Method override = Reflect.method(specialized, "i", label, Notification.class);
                    if (override.getDeclaringClass() == specialized) captions.add(override);
                }
            }
        }
        Class<?> capsule = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleView");
        viewItem = capsule.getDeclaredMethod("getViewItem");
        viewItem.setAccessible(true);
        Class<?> item = viewItem.getReturnType();
        key = Reflect.field(item, "a", String.class);
        var measure = Reflect.method(capsule, "onMeasure", void.class, int.class, int.class);
        update = NotificationCapsuleUpdate.resolve(loader, container, capsule, feature.module);
        try {
            for (Method caption : captions) hooks.add(feature.module.hook(caption)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Render render = parsing.get();
                if (render == null || render.notification() != chain.getArg(0)
                        || TextUtils.isEmpty(render.caption())) return chain.proceed();
                return readWithCaption(plugin, render.notification(), render.caption(), input ->
                        input == render.notification() ? chain.proceed() : chain.proceed(new Object[]{input}));
            }));
            hooks.add(feature.module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                String key = convertedKey(view);
                var entry = key == null ? null : feature.store.get(key);
                if (update != null) update.track(view, entry != null);
                icons.update(view, entry != null, entry != null && feature.cloneSerial(entry.value()) >= 0);
                int limit = widthLimit(view);
                if (limit == Integer.MAX_VALUE) return chain.proceed();
                int requested = (int) chain.getArg(0);
                if (View.MeasureSpec.getMode(requested) != View.MeasureSpec.UNSPECIFIED)
                    limit = Math.min(limit, View.MeasureSpec.getSize(requested));
                return chain.proceed(new Object[]{View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST), chain.getArg(1)});
            }));
        } catch (RuntimeException | LinkageError unavailable) { close(); throw unavailable; }
        try {
            Class<?> template = Reflect.type(loader, original ? "o6.b" : flattened ? r8 + "yb0"
                    : "com.oplus.systemui.plugins.shared.data.model.c");
            var iconParser = capsuleIconParser(parser, template);
            hooks.add(feature.module.hook(iconParser).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                Render render = parsing.get();
                if (render == null || !(chain.getArg(0) instanceof StatusBarNotification sbn)
                        || sbn.getNotification() != render.notification() || !(chain.getArg(1) instanceof Map<?, ?> data))
                    return chain.proceed();
                // p6.r.g reads shortCriticalText directly while composing the small template.
                boolean caption = original && !TextUtils.isEmpty(render.caption());
                if (render.icon() == null && !caption) return chain.proceed();
                // The card reads the original icon from this map after parsing the capsule.
                Object stock = chain.proceed();
                try {
                    var copy = render.icon() != null ? copyWithIcon(sbn, render.icon()) : sbn.clone();
                    if (caption) {
                        Notification notification = copy.getNotification();
                        notification.extras = notification.extras == null ? new Bundle() : new Bundle(notification.extras);
                        notification.extras.putString(SHORT_CRITICAL_TEXT, render.caption());
                    }
                    parsing.set(new Render(copy.getNotification(), render.caption(), null));
                    Object custom = chain.proceed(new Object[]{copy, new LinkedHashMap<>(data)});
                    return custom == null ? stock : custom;
                } catch (RuntimeException | LinkageError unavailable) {
                    return stock;
                } finally { parsing.set(render); }
            }));
            iconOverride = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Notification capsule icon adapter unavailable", unavailable);
        }
        try {
            var drawableWidth = Reflect.method(capsule, "setCapsuleDrawableWidth", void.class, int.class);
            hooks.add(feature.module.hook(drawableWidth).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                int requested = (int) chain.getArg(0);
                int bounded = feature.drawableWidth(view, requested, widthLimit(view));
                return requested == bounded ? chain.proceed() : chain.proceed(new Object[]{bounded});
            }));
            installWidthAnimation(loader, capsule, flattened, original);
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Notification capsule width-animation adapter unavailable", unavailable);
        }
    }

    interface CaptionReader<T> { T read(Notification input) throws Throwable; }

    static Method capsuleIconParser(Class<?> parser, Class<?> template) throws NoSuchMethodException {
        // ColorOS's b(StatusBarNotification, LinkedHashMap) bridge forwards to g(..., Map).
        try { return Reflect.method(parser, "g", template, StatusBarNotification.class, Map.class); }
        catch (NoSuchMethodException noBridgeTarget) {
            return Reflect.method(parser, "b", template, StatusBarNotification.class, Map.class);
        }
    }

    static StatusBarNotification copyWithIcon(StatusBarNotification source, Icon icon) {
        var copy = source.clone();
        var notification = copy.getNotification();
        notification.extras = notification.extras == null ? new Bundle() : new Bundle(notification.extras);
        notification.extras.putParcelable(NotificationCloneBadge.CAPSULE_ICON, icon);
        notification.extras.remove("lottieRes");
        return copy;
    }

    static <T> T readWithCaption(Context context, Notification render, String label, CaptionReader<T> reader) throws Throwable {
        // The render copy is private to this parse. The native caption helper reads
        // this extra synchronously. Restore it before any other template is parsed.
        // Let Android sanitize unusually long strings on the established path.
        if (label.length() <= 512) {
            Bundle original = render.extras;
            Bundle captionExtras = original == null ? new Bundle() : new Bundle(original);
            captionExtras.putString(SHORT_CRITICAL_TEXT, label);
            render.extras = captionExtras;
            try {
                if (label.equals(render.getShortCriticalText())) return reader.read(render);
            } finally { render.extras = original; }
        }
        Notification input = Notification.Builder.recoverBuilder(context, render.clone()).setShortCriticalText(label).build();
        return reader.read(input);
    }

    private void installWidthAnimation(ClassLoader loader, Class<?> capsule, boolean flattened, boolean original) throws ReflectiveOperationException {
        String base = "com.oplus.systemui.plugins.seedling.capsule.";
        Class<?> callback = original ? Reflect.type(loader, "w4.d")
                : flattened ? Reflect.type(loader, CapsulePluginContract.FLATTENED + "f8")
                : CapsuleRepository.callback(name -> Reflect.type(loader, name));
        var owner = original ? Reflect.field(callback, "b", Reflect.type(loader, "v4.f"))
                : flattened ? Reflect.field(callback, "f", Object.class)
                : Reflect.field(callback, "c", Reflect.type(loader, base + "data.model.e"));
        Field templateView = original ? Reflect.field(callback, "a", View.class)
                : flattened ? Reflect.field(callback, "e", Object.class) : templateViewField(callback);
        var start = Reflect.method(callback, original ? "e" : flattened ? "A" : "x", void.class, Bundle.class);
        hooks.add(feature.module.hook(start).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object bound = Reflect.get(owner, chain.getThisObject());
            if (!capsule.isInstance(bound)) return chain.proceed();
            int limit = widthLimit((View) bound);
            int minimum = feature.capsuleMinimum((View) bound);
            View body = (View) bound;
            var marquee = feature.module.config.capsuleMarquee();
            // The plugin takes its start value from the uncompressed two-column
            // template. The visible capsule may already have reached the target.
            int current = marquee.enabled() && marquee.fullWidth() && isConverted(body)
                    && feature.module.config.capsuleSize().mode() != CapsuleSize.Mode.FIXED
                    && body.isShown() && body.getWidth() == body.getMeasuredWidth()
                    ? body.getWidth() : 0;
            if (limit == Integer.MAX_VALUE && minimum == 0 && current == 0) return chain.proceed();
            // Limit the floor to the parent, without capping growth at the previous compact width.
            if (minimum > 0) minimum = Math.min(minimum, feature.module.capsuleDrawableLimit((View) bound, limit));
            Bundle params = (Bundle) chain.getArg(0);
            Object template = templateView == null ? null : Reflect.get(templateView, chain.getThisObject());
            Bundle capped = constrainWidthAnimation(params, minimum, limit, template instanceof View view ? view : null,
                    current);
            if (capped == null) return null;
            return capped == params ? chain.proceed() : chain.proceed(new Object[]{capped});
        }));
    }

    private static Field templateViewField(Class<?> callback) {
        try { return Reflect.field(callback, "b", View.class); }
        catch (NoSuchFieldException missing) { return null; }
    }

    static Bundle constrainWidthAnimation(Bundle params, int limit, View template) {
        return constrainWidthAnimation(params, 0, limit, template);
    }

    static Bundle constrainWidthAnimation(Bundle params, int minimum, int limit, View template) {
        return constrainWidthAnimation(params, minimum, limit, template, 0);
    }

    static Bundle constrainWidthAnimation(Bundle params, int minimum, int limit, View template, int current) {
        String steps = params.getString("animValue");
        if (steps == null || params.getInt("type", -1) != 0) return params;
        WidthAnimation result;
        try { result = boundedAnimation(steps, minimum, limit, current); }
        catch (JSONException invalid) { return params; }
        if (result == null) return params;
        if (result.stationary() && applyStationaryTemplateUpdate(params, template)) return null;
        Bundle capped = new Bundle(params);
        capped.putString("animValue", result.segments());
        return capped;
    }

    private static boolean applyStationaryTemplateUpdate(Bundle params, View template) {
        int tag = params.getInt("animObjTag", 0);
        if (template == null || tag == 0 || !(template.getTag(tag) instanceof Animator animator)) return false;
        // The native width event also starts the template animator that commits the new text.
        // Use ColorOS's zero-duration start for this case without animating the status bar.
        if (!animator.isStarted()) {
            animator.setDuration(0L);
            animator.start();
        }
        return true;
    }

    record WidthAnimation(String segments, boolean stationary) { }

    static WidthAnimation boundedAnimation(String steps, int limit) throws JSONException {
        return boundedAnimation(steps, 0, limit);
    }

    static WidthAnimation boundedAnimation(String steps, int minimum, int limit) throws JSONException {
        return boundedAnimation(steps, minimum, limit, 0);
    }

    static WidthAnimation boundedAnimation(String steps, int minimum, int limit, int current) throws JSONException {
        JSONArray segments = new JSONArray(steps);
        boolean changed = false, stationary = true;
        Integer position = null;
        for (int i = 0; i < segments.length(); i++) {
            var segment = segments.getJSONObject(i);
            int from = segment.getInt("startValue"), to = segment.getInt("endValue");
            int start = i == 0 && current > 0 && from > 0 && to > 0 ? current : from;
            int cappedStart = CapsuleSize.boundedWidth(start, minimum, limit);
            int cappedEnd = CapsuleSize.boundedWidth(to, minimum, limit);
            if (from != cappedStart || to != cappedEnd) {
                segment.put("startValue", cappedStart);
                segment.put("endValue", cappedEnd);
                changed = true;
            }
            if (position == null) position = cappedStart;
            stationary &= cappedStart == position && cappedEnd == position;
        }
        return changed ? new WidthAnimation(segments.toString(), stationary) : null;
    }

    int widthLimit(View view) {
        int max = feature.capsuleMaxDp();
        if (max == 0 || !isConverted(view)) return Integer.MAX_VALUE;
        return Math.round(Math.max(48, max) * view.getResources().getDisplayMetrics().density);
    }

    boolean isConverted(View view) {
        return convertedKey(view) != null;
    }

    String convertedKey(View view) {
        String modelKey = displayedKey(view);
        return modelKey != null && feature.store.get(modelKey) != null ? modelKey : null;
    }

    String displayedKey(View view) {
        if (!feature.enabled() || !viewItem.getDeclaringClass().isInstance(view)) return null;
        Object shown = Reflect.call(viewItem, view);
        return shown == null ? null : (String) Reflect.get(key, shown);
    }

    boolean supportsIconOverride() { return iconOverride; }

    void showIncoming(String key, String caption, java.util.function.BooleanSupplier current) {
        if (update != null && !TextUtils.isEmpty(caption))
            update.selectWhenBound(key, caption, this, current, feature);
    }

    boolean deferUpdate(String key) {
        return update != null && update.defer(key, this, feature::changed);
    }

    void contentChanged(String key, String caption) {
        if (update != null) update.prepare(key, caption, this);
        else if (android.util.Log.isLoggable("COSCapsuleMarquee", android.util.Log.DEBUG))
            android.util.Log.d("COSCapsuleMarquee", "update scene unavailable");
    }

    String caption(StatusBarNotification sbn, Context host, NotificationCloudRules.CapsuleText choice,
                   int maxDp, boolean marquee) {
        String text = captionText(sbn, host, choice);
        return maxDp > 0 && !marquee ? limit(text, maxDp) : text;
    }

    static String captionText(StatusBarNotification sbn, Context host, NotificationCloudRules.CapsuleText choice) {
        Notification n = sbn.getNotification();
        CharSequence label = null;
        if (choice == NotificationCloudRules.CapsuleText.CONTENT && n.extras != null) {
            label = n.extras.getCharSequence(Notification.EXTRA_TEXT);
            if (TextUtils.isEmpty(label)) label = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        }
        if (TextUtils.isEmpty(label)) label = NotificationCollectionPage.appName(host, sbn.getPackageName());
        return WHITESPACE.matcher(label).replaceAll(" ").trim();
    }

    Object parse(Method method, Object parser, StatusBarNotification sbn, String label, Icon icon) {
        if (TextUtils.isEmpty(label) && icon == null) return Reflect.call(method, parser, sbn);
        var previous = parsing.get();
        parsing.set(new Render(sbn.getNotification(), label, icon));
        try { return Reflect.call(method, parser, sbn); }
        finally {
            if (previous == null) parsing.remove(); else parsing.set(previous);
        }
    }

    private String limit(String text, int maxDp) {
        var resources = plugin.getResources();
        var config = resources.getConfiguration();
        float density = resources.getDisplayMetrics().density;
        if (captionConfiguration == null || density != captionDensity || !config.equals(captionConfiguration)) {
            captionConfiguration = new Configuration(config);
            captionDensity = density;
            captionPaint.setTextSize(dimension("capsule_text_size", 13));
            captionChrome = 2 * dimension("capsule_padding_start_end", 10)
                    + dimension("capsule_icon_size", 20) + dimension("capsule_sym_text_margin", 6);
        }
        return TextUtils.ellipsize(text, captionPaint, Math.max(0, Math.max(48, maxDp) * density - captionChrome),
                TextUtils.TruncateAt.END).toString();
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private float dimension(String name, int fallback) {
        var resources = plugin.getResources();
        int id = resources.getIdentifier(name, "dimen", plugin.getPackageName());
        return id == 0 ? fallback * resources.getDisplayMetrics().density : resources.getDimensionPixelSize(id);
    }
    void close() {
        if (update != null) update.close();
        hooks.forEach(XposedInterface.HookHandle::unhook);
        hooks.clear();
        icons.clear();
    }
}
