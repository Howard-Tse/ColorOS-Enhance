package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import java.util.WeakHashMap;
import java.util.function.ObjDoubleConsumer;

/** Blends the closing card into the black capsule and hands back the native material on reversal. */
final class CapsuleCardFade {
    private static final float DARKEN_START = .46f;
    private static final float DARKEN_END = .79f;
    private static final float CLOSE_START = .88f;
    private static final float REOPEN_END = .4f;
    private final WeakHashMap<View, Alpha> owned = new WeakHashMap<>();
    private final ObjDoubleConsumer<View> updateMaterial;

    CapsuleCardFade(ObjDoubleConsumer<View> updateMaterial) { this.updateMaterial = updateMaterial; }

    static final class Transition {
        final View card;
        final Object token = new Object();
        Alpha alpha;
        float from, fromBlack;

        Transition(View card) { this.card = card; }
    }

    private final class Alpha implements View.OnAttachStateChangeListener {
        final float original;
        float applied, black;
        Object owner;

        Alpha(float original) { this.original = this.applied = original; }

        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { release(view, this); }
    }

    void close(Transition motion, ValueAnimator clock) {
        bind(motion, clock, true);
    }

    void open(View card, ValueAnimator clock) {
        if (!owned.containsKey(card)) return;
        Transition motion = new Transition(card);
        bind(motion, clock, false);
        finishWith(motion, clock);
    }

    void finishWith(Transition motion, Animator scene) {
        scene.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator animation) { cancelled = true; }

            @Override public void onAnimationEnd(Animator animation) {
                if (!owns(motion)) return;
                if (cancelled) recover(motion);
                else release(motion.card, motion.alpha);
            }
        });
    }

    private void bind(Transition motion, ValueAnimator clock, boolean closing) {
        View card = motion.card;
        clock.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationStart(Animator animation) {
                float current = card.getTransitionAlpha();
                Alpha previous = owned.get(card);
                if (previous != null && previous.applied != current) {
                    release(card, previous);
                    previous = null;
                }
                if (!closing && previous == null) return;
                Alpha alpha = previous == null ? new Alpha(current) : previous;
                if (previous == null) {
                    owned.put(card, alpha);
                    card.addOnAttachStateChangeListener(alpha);
                }
                motion.alpha = alpha;
                motion.from = current;
                motion.fromBlack = alpha.black;
                alpha.owner = motion.token;
            }
        });
        clock.addUpdateListener(animation -> {
            if (!owns(motion)) return;
            float progress = animation.getAnimatedFraction();
            float target = closing ? 0f : motion.alpha.original;
            float blend = blend(progress, closing);
            float black = closing ? motion.fromBlack + (1f - motion.fromBlack) * darken(progress)
                    : motion.fromBlack * (1f - blend);
            apply(motion, motion.from + (target - motion.from) * blend, black);
        });
    }

    static float blend(float progress, boolean closing) {
        float t = closing ? (progress - CLOSE_START) / (1f - CLOSE_START) : progress / REOPEN_END;
        return smooth(t);
    }

    static float darken(float progress) {
        return smooth((progress - DARKEN_START) / (DARKEN_END - DARKEN_START));
    }

    private static float smooth(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private boolean owns(Transition motion) {
        return motion.alpha != null && motion.alpha.owner == motion.token && owned.get(motion.card) == motion.alpha;
    }

    private void apply(Transition motion, float value, float black) {
        Alpha alpha = motion.alpha;
        if (motion.card.getTransitionAlpha() != alpha.applied) {
            release(motion.card, alpha);
        } else if (value != alpha.applied || black != alpha.black) {
            if (value != alpha.applied) motion.card.setTransitionAlpha(value);
            alpha.applied = value;
            alpha.black = black;
            updateMaterial.accept(motion.card, black);
        }
    }

    private void recover(Transition motion) {
        // An interrupted native open normally takes ownership of this exact alpha.
        // If another path cancels the close, restore smoothly using the live value.
        motion.card.postOnAnimation(() -> {
            if (!owns(motion)) return;
            Alpha alpha = motion.alpha;
            float from = alpha.applied, fromBlack = alpha.black;
            ValueAnimator returnAlpha = ValueAnimator.ofFloat(0f, 1f);
            returnAlpha.setDuration(120L);
            returnAlpha.addUpdateListener(value -> {
                if (owns(motion)) {
                    float progress = (float) value.getAnimatedValue();
                    apply(motion, from + (alpha.original - from) * progress, fromBlack * (1f - progress));
                }
                else value.cancel();
            });
            returnAlpha.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (owns(motion)) release(motion.card, motion.alpha);
                }
            });
            returnAlpha.start();
        });
    }

    private void release(View card, Alpha alpha) {
        if (!owned.remove(card, alpha)) return;
        card.removeOnAttachStateChangeListener(alpha);
        if (card.getTransitionAlpha() == alpha.applied) card.setTransitionAlpha(alpha.original);
        updateMaterial.accept(card, 0f);
    }
}
