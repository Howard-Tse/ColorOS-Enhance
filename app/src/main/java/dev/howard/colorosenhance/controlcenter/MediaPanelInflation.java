package dev.howard.colorosenhance.controlcenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.XmlResourceParser;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import java.lang.reflect.Method;
import java.util.Set;
import org.xmlpull.v1.XmlPullParser;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Some builds ship an older large XML with a newer base panel. Use this ROM's small XML as the contract. */
final class MediaPanelInflation {
    private static final String MEDIA = "com.oplus.systemui.qs.media.";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Set<String> PLACEHOLDERS = Set.of(
            "oplus_media_blur_overlay_placeholder", "oplus_media_volume_seekbar_placeholder",
            "oplus_media_container_seekbar_placeholder", "oplus_media_container_couiseekbar_placeholder",
            "oplus_media_favorite_placeholder", "oplus_media_lyric_placeholder", "oplus_media_output_placeholder");
    final Class<?> panel;
    final Method finish;
    private final Method container;
    private Boolean ready;
    volatile boolean repaired;

    MediaPanelInflation(Class<?> panel, Class<?> holder) throws ReflectiveOperationException {
        this.panel = panel;
        finish = method(panel.getSuperclass(), "onFinishInflate");
        container = method(holder, "getDeformationContainer");
        if (!finish.getDeclaringClass().getName().equals(MEDIA + "OplusQsBaseMediaPanelView")
                || !View.class.isAssignableFrom(container.getReturnType()))
            throw new NoSuchMethodException("QS media layout");
    }

    @SuppressLint("DiscouragedApi")
    private static int resource(Context context, String type, String name) {
        int id = context.getResources().getIdentifier(name, type, context.getPackageName());
        if (id == 0) throw new IllegalStateException(name);
        return id;
    }

    // Try an unattached panel once before offering the gesture. No controller, playback or layout writes.
    boolean ready(Object holder) {
        if (ready != null) return ready;
        ready = false;
        Context context = ((View) call(container, holder)).getContext();
        View probe = LayoutInflater.from(context).inflate(resource(context, "layout", "oplus_qs_large_media_panel"), null, false);
        if (!panel.isInstance(probe)) return false;
        ready = true;
        return true;
    }

    void prepare(ViewGroup root) throws Exception {
        Context context = root.getContext();
        ViewGroup content = root.requireViewById(resource(context, "id", "oplus_qs_media_panel_layout"));
        try (XmlResourceParser xml = context.getResources().getLayout(resource(context, "layout", "oplus_qs_media_panel"))) {
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.getEventType() != XmlPullParser.START_TAG) continue;
                int id = xml.getAttributeResourceValue(ANDROID, "id", View.NO_ID);
                if (id <= 0) continue;
                String name = context.getResources().getResourceEntryName(id);
                View child = content.findViewById(id);
                if (PLACEHOLDERS.contains(name) && child == null && "View".equals(xml.getName())) {
                    content.addView(new View(context, xml), content.generateLayoutParams(xml));
                    repaired = true;
                } else if (child instanceof ImageButton button && action(name, xml.getName())) {
                    Class<?> type = Class.forName(xml.getName(), false, root.getClass().getClassLoader());
                    View replacement = (View) type.getConstructor(Context.class, AttributeSet.class).newInstance(context, xml);
                    ImageView icon = (ImageView) call(method(type, "getImageView"), replacement);
                    replace(content, button, replacement, icon);
                    repaired = true;
                }
            }
        }
    }

    static boolean action(String id, String type) {
        return switch (id) {
            case "oplus_media_panel_action_pre", "oplus_media_panel_action_next" -> type.equals(MEDIA + "OplusLottieButton");
            case "oplus_media_panel_action_play_or_pause" -> type.equals(MEDIA + "OplusQsPlayPauseButton")
                    || type.equals(MEDIA + "OplusLottieButton");
            default -> false;
        };
    }

    static void replace(ViewGroup content, ImageButton old, View replacement, ImageView icon) {
        int index = content.indexOfChild(old);
        if (index < 0) throw new IllegalStateException("QS media action parent");
        replacement.setId(old.getId());
        replacement.setVisibility(old.getVisibility());
        replacement.setContentDescription(old.getContentDescription());
        icon.setScaleType(old.getScaleType());
        icon.setImageDrawable(old.getDrawable());
        ViewGroup.LayoutParams params = old.getLayoutParams();
        content.removeViewAt(index);
        content.addView(replacement, index, params);
    }
}
