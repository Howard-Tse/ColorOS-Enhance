package dev.howard.colorosenhance.icons;

import android.graphics.Rect;
import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.text.method.TransformationMethod;
import android.view.View;
import android.widget.TextView;
import static dev.howard.colorosenhance.icons.LockCarrierPolicy.Form;

/** Preserve the controller's full text (and any new SIM state) while drawing a shorter label. */
final class LockCarrierLabel implements TransformationMethod {
    private final TextView label;
    private TransformationMethod original;
    private Form form = Form.FULL;
    private Form pending;
    private long restoreAt;
    private String full = "", compact = "";
    private float fullWidth, shortWidth, textSize;
    private boolean prompt;
    private ValueAnimator fade;
    private float applied = 1;
    private final Runnable restore = () -> refresh();

    LockCarrierLabel(TextView label) { this.label = label; }
    boolean active() { return form != Form.FULL; }
    boolean hidden() { return form == Form.HIDDEN; }
    void stopFade() {
        if (fade == null) return;
        fade.cancel();
        fade = null;
        if (label.getTransitionAlpha() == applied) label.setTransitionAlpha(1f);
        applied = 1;
    }
    private void reveal() {
        if (label.getTransitionAlpha() != 1f || !label.isShown() || !ValueAnimator.areAnimatorsEnabled()) return;
        fade = ValueAnimator.ofFloat(0f,1f);
        fade.setDuration(160);
        fade.addUpdateListener(value -> {
            if (label.getTransitionAlpha() != applied) {
                value.cancel();
                fade = null;
                return;
            }
            applied = (float)value.getAnimatedValue();
            label.setTransitionAlpha(applied);
        });
        fade.start();
    }
    private void refresh() { label.invalidate(); if (label.getRootView() != null) label.getRootView().invalidate(); }

    void measure() {
        CharSequence text = label.getText();
        if (text == null) text = "";
        if (full.contentEquals(text) && textSize == label.getTextSize()) return;
        full = text.toString();
        compact = LockCarrierPolicy.compact(full);
        prompt = CarrierNames.prompt(full);
        textSize = label.getTextSize();
        fullWidth = label.getPaint().measureText(full);
        shortWidth = label.getPaint().measureText(compact);
    }

    boolean protectedLabel(LockCarrierPolicy policy) {
        return prompt || policy.mode() == LockCarrierPolicy.SYSTEM;
    }
    float width() {
        if (!label.isShown() || full.isEmpty()) return 0;
        return label.getCompoundPaddingLeft() + fullWidth;
    }

    boolean update(LockCarrierPolicy policy, boolean cloud, float space, float icons, float margin, boolean animate) {
        measure();
        if (!animate || prompt) stopFade();
        float room = space - label.getCompoundPaddingLeft();
        Form next = policy.choose(cloud, prompt, room, icons, fullWidth, shortWidth);
        if (next.ordinal() < form.ordinal() && animate && !protectedLabel(policy)) {
            if (cloud && policy.choose(true, false, room - margin, icons, fullWidth, shortWidth) != next) next = form;
            if (next != form) {
                long now = SystemClock.uptimeMillis();
                if (pending != next) {
                    cancel();
                    pending = next;
                    restoreAt = now + 220;
                    label.postDelayed(restore, 220);
                }
                if (now < restoreAt) return false;
            }
        }
        cancel();
        if (next == form && (form == Form.FULL || label.getTransformationMethod() == this)) return false;
        stopFade();
        form = next;
        if (next == Form.FULL) {
            if (label.getTransformationMethod() == this) label.setTransformationMethod(original);
        } else {
            if (label.getTransformationMethod() != this) {
                original = label.getTransformationMethod();
                label.setTransformationMethod(this);
            } else label.setText(label.getText());
        }
        if (animate && !protectedLabel(policy) && form != Form.HIDDEN) reveal();
        return true;
    }

    private void cancel() {
        if (pending != null) label.removeCallbacks(restore);
        pending = null;
    }
    void reset() {
        cancel();
        stopFade();
        form = Form.FULL;
        if (label.getTransformationMethod() == this) label.setTransformationMethod(original);
    }
    @Override public CharSequence getTransformation(CharSequence source, View view) {
        if (source == null || CarrierNames.prompt(source.toString())) return source;
        return form == Form.HIDDEN ? "" : LockCarrierPolicy.compact(source.toString());
    }
    @Override public void onFocusChanged(View view, CharSequence text, boolean focused, int direction, Rect rect) {
        if (original != null) original.onFocusChanged(view, text, focused, direction, rect);
    }
}
