package dev.howard.colorosenhance.controlcenter;

/** Panel events select the owner of the shared background.
 * The system's animated scrim amount drives the material in both directions. */
final class ShadeTransition {
    private static final float RECIPE_OPAQUE_AT = .05f;
    // Only the handover from the sharp image needs easing. The color and
    // blur radius follow the full scrim range, including during a fast pull.
    private static final float HANDOVER = .35f;
    private static final int CATCH_UP = 20, FAST_STEP = 35;
    private static final class Panel {
        float fraction;
        boolean dragging;
    }
    private final Panel notifications = new Panel(), controls = new Panel();
    private Panel owner;
    private float progress;
    private int visible;
    private boolean pending, closing;
    private float lastDraw;

    boolean active() { return owner != null; }
    boolean controls() { return owner == controls; }
    float progress() { return progress; }

    synchronized void panel(boolean qs, float fraction, boolean tracking) {
        Panel panel = qs ? controls : notifications;
        Panel other = qs ? notifications : controls;
        float old = panel.fraction;
        panel.fraction = fraction;
        if (fraction <= 0) {
            panel.dragging = false;
            if (owner == panel) owner = other.fraction > 0 ? other : null;
            if (owner == null) blur(0);
            return;
        }
        if (owner == null || old <= 0 || (tracking && fraction > old && !owner.dragging)) {
            if (owner != null && owner != panel) owner.dragging = false;
            owner = panel;
        }
        panel.dragging = tracking;
    }

    synchronized void blur(float amount) {
        progress = active() && Float.isFinite(amount) ? Math.max(0, Math.min(1, amount)) : 0;
        if (progress == 0) clearImage();
    }

    private void clearImage() {
        visible = 0;
        lastDraw = 0;
        pending = closing = false;
    }

    private int recipe(int source) {
        return Math.min(Math.max(0, source), Math.round(255f * Math.min(1, progress / RECIPE_OPAQUE_AT)));
    }

    // Called only for a drawable, fitted bitmap. No extrapolation between scrim updates.
    int alpha(int source, boolean unlocked) {
        if (!unlocked || source <= 0 || progress <= 0) {
            clearImage();
            return recipe(source);
        }
        int original = recipe(source);
        float u = Math.min(1, progress / HANDOVER);
        int target = Math.min(original, Math.round(255f * u * (2 - u)));
        int step = lastDraw == 0 ? CATCH_UP :
                Math.clamp(Math.round(255f * (progress - lastDraw) / HANDOVER), CATCH_UP, FAST_STEP);
        // A reversal cancels outstanding catch-up instead of blurring a closing panel.
        if (progress != lastDraw) closing = progress < lastDraw;
        if (closing) target = Math.min(target, visible);
        // The matrix can contribute at most its full strength. Give it enough
        // coverage even when the first valid image arrives late.
        int minimum = (int) Math.ceil(original * progress);
        visible = Math.max(minimum, Math.min(target, visible + step));
        pending = visible < target;
        lastDraw = progress;
        return visible;
    }

    boolean pending() { return pending; }

    // On a uniform background the applied color change is opacity times matrix weight.
    // Keep that product at the recipe value throughout the handover.
    float colorWeight(int source, int alpha) {
        int original = recipe(source);
        return alpha <= 0 || alpha == original ? progress : Math.min(1, progress * original / alpha);
    }
}
