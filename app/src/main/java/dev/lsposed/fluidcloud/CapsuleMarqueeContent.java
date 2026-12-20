package dev.lsposed.fluidcloud;

import android.content.res.Resources;
import android.graphics.RectF;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.Space;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Recognizes the native compact caption template by its visible content. */
final class CapsuleMarqueeContent {
    private static final String TEMPLATE = "com.oplus.systemui.plugins.shared.template.component.view.";
    private static final WeakHashMap<Resources, Map<Integer, String>> SLOT_NAMES = new WeakHashMap<>();
    private static final ClassValue<Boolean> SMART_CAPTION = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (!Chronometer.class.isAssignableFrom(type) || !type.getName().startsWith("com.oplus.systemui.plugins."))
                return false;
            try {
                return type.getMethod("getPlainText").getReturnType() == CharSequence.class
                        && type.getMethod("setCustomFadingEdgeEnabled", boolean.class).getReturnType() == void.class;
            } catch (NoSuchMethodException unsupported) {
                return false;
            }
        }
    };
    TextView label;
    ImageView icon;

    static CapsuleMarqueeContent find(ViewGroup capsule) {
        CapsuleMarqueeContent content = new CapsuleMarqueeContent();
        return content.collectChildren(capsule) && content.label != null ? content : null;
    }

    static CapsuleMarqueeContent findNotification(View capsule, Consumer<String> rejected) {
        return findNotification(capsule, rejected, () -> {});
    }

    static ImageView notificationIcon(View capsule) {
        View area = slot(capsule, "left_section");
        View picture = primaryPicture(area);
        if (!(picture instanceof ImageView)) picture = slot(capsule, "img_capsule");
        return picture instanceof ImageView image ? image : null;
    }

    private static View primaryPicture(View area) {
        View picture = slot(area, "component_pic");
        if (picture != null && visible(picture)) return picture;
        View primary = slot(area, "img_primary");
        // A hidden component_pic is still a known slot while its replacement loads.
        return primary != null ? primary : picture;
    }

    static CapsuleMarqueeContent findNotification(View capsule, Consumer<String> rejected, Runnable switching) {
        return findNotification(capsule, rejected, switching, false);
    }

    static CapsuleMarqueeContent findNotification(View capsule, Consumer<String> rejected, Runnable switching,
                                                   boolean reserveIcon) {
        return findNotification(capsule, rejected, switching, reserveIcon, null);
    }

    static CapsuleMarqueeContent findNotification(View capsule, Consumer<String> rejected, Runnable switching,
                                                   boolean reserveIcon, String returning) {
        View pictureArea = slot(capsule, "left_section");
        View captionArea = slot(capsule, "right_section");
        if (captionArea == null || !visible(captionArea)) return reject(rejected, "no visible right section");
        View caption = slot(captionArea, "title");
        if (caption == null) return legacyNotification(capsule, rejected, switching, returning);
        View secondaryCaption = slot(captionArea, "content");

        View actions = slot(pictureArea, "button_list");
        if (actions instanceof ViewGroup buttons && visible(buttons) && hasVisibleChildren(buttons))
            return reject(rejected, "visible actions");
        View badge = slot(pictureArea, "img_secondary");
        if (badge instanceof ImageView image && visible(image) && image.getDrawable() != null)
            return reject(rejected, "visible secondary icon");
        View picture = primaryPicture(pictureArea);
        // An ordinary message fades the existing ImageView out, rebinds it and
        // fades it back in. The slot still belongs to the final single-line layout.
        if (reserveIcon && pictureArea != null && pictureArea.getVisibility() == View.VISIBLE
                && picture instanceof ImageView image && !(image.getDrawable() instanceof Animatable)
                && (image.getDrawable() != null || image.getBackground() == null && image.getForeground() == null)) {
            var content = notificationContent(caption, secondaryCaption, null, rejected, switching, returning);
            if (content != null) content.icon = image;
            return content;
        }
        if (pictureArea == null || !visible(pictureArea)) picture = null;
        else if (picture == null) return reject(rejected, "no primary icon slot");
        return notificationContent(caption, secondaryCaption, picture, rejected, switching, returning);
    }

    private static CapsuleMarqueeContent legacyNotification(View capsule, Consumer<String> rejected, Runnable switching,
                                                             String returning) {
        // The older normal capsule alternates two TextViews in the same caption slot.
        View caption = slot(capsule, "capsule_text");
        View nextCaption = slot(capsule, "capsule_text_next");
        View picture = slot(capsule, "img_capsule");
        if (!(caption instanceof TextView) || !(nextCaption instanceof TextView) || !(picture instanceof ImageView))
            return reject(rejected, "no compatible notification template");
        if (!visibleContent(caption)) {
            View previous = caption;
            caption = nextCaption;
            nextCaption = previous;
        }
        if (visibleContent(slot(capsule, "timer"))
                || visibleContent(slot(capsule, "num_tip")) || visibleContent(slot(capsule, "avatars"))
                || hasImage(slot(capsule, "img_mark")) || hasImage(slot(capsule, "lottie_view")))
            return reject(rejected, "additional legacy capsule content");
        if (visibleContent(nextCaption)) {
            switching.run();
            return reject(rejected, "legacy caption is switching");
        }
        return notificationContent(caption, null, picture, rejected, switching, returning);
    }

    private static boolean hasImage(View view) {
        return view instanceof ImageView image && visibleContent(image) && image.getDrawable() != null;
    }

    private static boolean visibleContent(View view) {
        return view != null && visible(view) && view.getWidth() > 0 && view.getHeight() > 0;
    }

    static CapsuleMarqueeContent notificationContent(View caption, View secondaryCaption, View picture,
                                                      Consumer<String> rejected) {
        return notificationContent(caption, secondaryCaption, picture, rejected, () -> {});
    }

    static CapsuleMarqueeContent notificationContent(View caption, View secondaryCaption, View picture,
                                                      Consumer<String> rejected, Runnable switching) {
        return notificationContent(caption, secondaryCaption, picture, rejected, switching, null);
    }

    private static CapsuleMarqueeContent notificationContent(View caption, View secondaryCaption, View picture,
                                                            Consumer<String> rejected, Runnable switching, String returning) {
        if (caption == null || !visible(caption)) return reject(rejected, "title slot is hidden");
        // Newer templates keep the unused secondary ContentSwitchView visible at width 0.
        if (visibleContent(secondaryCaption))
            return reject(rejected, "visible secondary caption");
        CapsuleMarqueeContent content = new CapsuleMarqueeContent();
        if (picture != null) {
            if (!(picture instanceof ImageView image) || image.getDrawable() instanceof Animatable)
                return reject(rejected, "unsupported primary icon");
            if (!content.collect(picture)) {
                if (visible(image) && !stableDrawing(image)) switching.run();
                return reject(rejected, "primary icon is not ready");
            }
        }
        if (!content.collectCaption(caption, rejected, switching, returning)) return null;
        if (content.label == null) return reject(rejected, "title content is empty");
        if (!TextUtils.isEmpty(returning) && !TextUtils.equals(returning, content.label.getText()))
            return reject(rejected, "returning caption changed");
        return content;
    }

    private static CapsuleMarqueeContent reject(Consumer<String> rejected, String reason) {
        if (rejected != null) rejected.accept(reason);
        return null;
    }

    static boolean supportsLabel(TextView text) {
        if (!NativeCapsuleMarquee.standardDraw.get(text.getClass()) || text.getBackground() != null
                || text.getForeground() != null && trailingFade(text) == null) return false;
        for (var drawable : text.getCompoundDrawables()) if (drawable != null) return false;
        return true;
    }

    static boolean isSmartCaption(TextView text) {
        return SMART_CAPTION.get(text.getClass());
    }

    private boolean collectCaption(View view, Consumer<String> rejected, Runnable switching, String returning) {
        if (!visible(view)) return true;
        if (view instanceof TextView text) {
            if (TextUtils.isEmpty(text.getText())) return true;
            // During a card return the plugin clips the title to its old right
            // slot. Only the exact live caption may ignore that temporary slot.
            if (label == null && (stableDrawing(text) || TextUtils.equals(returning, text.getText()))
                    && (isSmartCaption(text) || supportsLabel(text))) {
                label = text;
                return true;
            }
            if (label != null || !stableDrawing(text)) switching.run();
            reject(rejected, label != null ? "multiple title labels"
                    : "title label cannot be drawn, view=" + text.getClass().getSimpleName()
                    + ", stable=" + stableDrawing(text) + ", standard=" + NativeCapsuleMarquee.standardDraw.get(text.getClass()));
            return false;
        }
        if (!(view instanceof ViewGroup group)) {
            reject(rejected, "non-text title view=" + view.getClass().getSimpleName());
            return false;
        }
        if (TextUtils.isEmpty(returning) && !stableDrawing(group)) {
            switching.run();
            return false;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!collectCaption(group.getChildAt(i), rejected, switching, returning)) return false;
        }
        return true;
    }

    private static View slot(View view, String name) {
        if (view == null) return null;
        int id = view.getId();
        if (id >>> 24 != 0 && id != View.NO_ID) {
            var resources = view.getResources();
            var names = SLOT_NAMES.computeIfAbsent(resources, unused -> new HashMap<>());
            String entry = names.computeIfAbsent(id, key -> {
                try { return resources.getResourceEntryName(key); }
                catch (Resources.NotFoundException missing) { return ""; }
            });
            if (name.equals(entry)) return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = slot(group.getChildAt(i), name);
                if (child != null) return child;
            }
        }
        return null;
    }

    static View visiblePayload(ViewGroup parent) {
        View payload = null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (!visible(child)) continue;
            if (payload != null) return null;
            payload = child;
        }
        return payload;
    }

    static View measuredPayload(ViewGroup capsule) {
        // A slide fades the entire template to alpha 0 while the hidden capsule
        // stays measured. Its width is the next slide's destination. Only relax
        // visibility for that single outer wrapper, never for a switching title.
        if (capsule.getChildCount() == 1) {
            View child = capsule.getChildAt(0);
            return child.getVisibility() == View.GONE ? null : child;
        }
        return visiblePayload(capsule);
    }

    /** Read the original caption slot before the parent is compacted or laid out. */
    static int measuredTextWidth(TextView label, ViewGroup capsule) {
        int width = label.getMeasuredWidth() - label.getCompoundPaddingLeft() - label.getCompoundPaddingRight();
        for (View child = label; child.getParent() instanceof ViewGroup parent; child = parent) {
            if (parent == capsule) return width;
            int padding = parent.getClipToPadding() ? parent.getPaddingLeft() + parent.getPaddingRight() : 0;
            width = Math.min(width, parent.getMeasuredWidth() - padding);
        }
        return 0;
    }

    /** The visible text interval in the label's own coordinates. */
    static RectF visibleTextBounds(TextView label, ViewGroup capsule, RectF body) {
        RectF text = new RectF(label.getCompoundPaddingLeft(), 0,
                label.getWidth() - label.getCompoundPaddingRight(), label.getHeight());
        int offset = 0;
        for (View child = label; child.getParent() instanceof ViewGroup parent; child = parent) {
            offset += child.getLeft() - parent.getScrollX();
            float left = parent == capsule ? body.left : parent.getClipToPadding() ? parent.getPaddingLeft() : 0;
            float right = parent == capsule ? body.right
                    : parent.getWidth() - (parent.getClipToPadding() ? parent.getPaddingRight() : 0);
            text.left = Math.max(text.left, left - offset);
            text.right = Math.min(text.right, right - offset);
            if (parent == capsule || text.isEmpty()) return text;
        }
        text.setEmpty();
        return text;
    }

    static boolean captionSwitching(TextView label, ViewGroup capsule) {
        return captionSwitching(label, capsule, visiblePayload(capsule));
    }

    static boolean captionSwitching(TextView label, ViewGroup capsule, View payload) {
        for (View child = label; child.getParent() instanceof ViewGroup parent; child = parent) {
            if (parent == capsule) return payload != child;
            if (parent.getClass().getName().equals(TEMPLATE + "ContentSwitchView")
                    && visiblePayload(parent) != child) return true;
        }
        return false;
    }

    private boolean collectChildren(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!collect(group.getChildAt(i))) return false;
        }
        return true;
    }

    private boolean collect(View view) {
        if (!visible(view)) return true;
        if (!stableDrawing(view)) return false;
        if (view instanceof TextView text) {
            if (!supportsLabel(text)) return false;
            if (TextUtils.isEmpty(text.getText())) return true;
            if (label != null) return false;
            label = text;
            return true;
        }
        if (view instanceof ImageView image) {
            var drawable = image.getDrawable();
            if (drawable == null) return image.getBackground() == null && image.getForeground() == null;
            if (icon != null || drawable instanceof Animatable) return false;
            icon = image;
            return true;
        }
        if (view.getBackground() != null || view.getForeground() != null) return false;
        if (view instanceof LinearLayout buttons && view.getClass().getName().equals(TEMPLATE + "ButtonListView")) {
            // The stock icon slot also inflates this list for notifications without actions.
            if (buttons.getDividerDrawable() != null) return false;
            return !hasVisibleChildren(buttons);
        }
        if (view instanceof ViewGroup group) return isLayout(group) && collectChildren(group);
        return view.getClass() == View.class || view.getClass() == Space.class;
    }

    static boolean stableDrawing(View view) {
        var animation = view.getAnimation();
        return view.getAlpha() == 1f && view.getMatrix().isIdentity() && view.getClipBounds() == null
                && (animation == null || !animation.hasStarted() || animation.hasEnded());
    }

    private static boolean hasVisibleChildren(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            if (visible(group.getChildAt(i))) return true;
        }
        return false;
    }

    private static boolean visible(View view) {
        return view.getVisibility() == View.VISIBLE && view.getAlpha() > 0f;
    }

    private static boolean isLayout(ViewGroup group) {
        Class<?> type = group.getClass();
        if (type == LinearLayout.class) return ((LinearLayout) group).getDividerDrawable() == null;
        if (type == FrameLayout.class || type == RelativeLayout.class) return true;
        String name = type.getName();
        return name.equals("androidx.constraintlayout.widget.ConstraintLayout")
                || name.equals(TEMPLATE + "ContentSwitchView")
                || name.equals(TEMPLATE + "IconLabelView");
    }

    static GradientDrawable trailingFade(TextView view) {
        return view.getForeground() instanceof LayerDrawable layers && layers.getNumberOfLayers() == 1
                && layers.getDrawable(0) instanceof GradientDrawable fade ? fade : null;
    }
}
