package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.view.View;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** The full-width strip replaces drawChild, so its pixels miss the payload's RenderNode. */
final class CapsuleMarqueeTransition {
    private final WeakHashMap<View, RenderNode> layers = new WeakHashMap<>();

    // View has no public effect getter. Keep the exact effect supplied by the
    // plugin, including its animation-level policy and cancellation frames.
    void effect(View payload, RenderEffect effect) {
        if (effect == null) {
            RenderNode node = layers.remove(payload);
            if (node != null) node.discardDisplayList();
        } else {
            layers.computeIfAbsent(payload, ignored -> new RenderNode("ColorOSEnhance-Marquee"))
                    .setRenderEffect(effect);
        }
    }

    void clear() {
        for (RenderNode node : layers.values()) node.discardDisplayList();
        layers.clear();
    }

    boolean hasEffect(View payload) { return layers.containsKey(payload); }

    // The shell animates its layout bounds while the child scales from its
    // measured size. Reflowing the strip into every intermediate width as well
    // would shrink it twice and start a marquee even for a stationary label.
    static boolean scaling(View payload) {
        return payload != null && (payload.getScaleX() != 1f || payload.getScaleY() != 1f);
    }

    static void layout(View capsule, View payload, RectF bounds) {
        if (scaling(payload)
                && capsule.getMeasuredWidth() > 0 && capsule.getMeasuredHeight() > 0)
            bounds.set(0, 0, capsule.getMeasuredWidth(), capsule.getMeasuredHeight());
    }

    void draw(Canvas canvas, View payload, RectF bounds, Consumer<Canvas> strip) {
        float alpha = Math.clamp(payload.getAlpha() * payload.getTransitionAlpha(), 0f, 1f);
        if (alpha <= 0) return;
        RenderNode node = canvas.isHardwareAccelerated() ? layers.get(payload) : null;
        if (node == null && alpha == 1f && payload.getMatrix().isIdentity()) {
            strip.accept(canvas);
            return;
        }
        int save = canvas.save();
        try {
            // The compact strip can be narrower than the native two-column
            // template. Apply its motion around the strip's own centre.
            canvas.translate(payload.getTranslationX(), payload.getTranslationY());
            canvas.scale(payload.getScaleX(), payload.getScaleY(), bounds.centerX(), bounds.centerY());
            if (node == null) {
                if (alpha < 1f) canvas.saveLayerAlpha(bounds, Math.round(alpha * 255));
                strip.accept(canvas);
                return;
            }
            int left = (int) bounds.left, top = (int) bounds.top;
            node.setPosition(left, top, (int) bounds.right, (int) bounds.bottom);
            node.setAlpha(alpha);
            Canvas recording = node.beginRecording();
            try {
                recording.translate(-left, -top);
                strip.accept(recording);
            } finally { node.endRecording(); }
            canvas.drawRenderNode(node);
        } finally { canvas.restoreToCount(save); }
    }
}
