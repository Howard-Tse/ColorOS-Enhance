package dev.howard.colorosenhance.controlcenter;

/** Panel events select the owner of the shared background.
 * The system's animated scrim amount drives the material in both directions. */
final class ShadeTransition {
    private static final float RECIPE_OPAQUE_AT = .05f;
    private static final float HANDOVER = .75f;
    private static final int CATCH_UP = 20, FAST_STEP = 35;
    private static final class Panel {
        float fraction;
        boolean dragging;
    }
    private final Panel notifications = new Panel(), controls = new Panel();
    private Panel owner;
    private float progress, tone;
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
        // The cubic starts gently enough to keep the RGB correction within
        // the available coverage, then rejoins the scrim at its original speed.
        float u = Math.min(1, progress / HANDOVER);
        tone = progress * u * (3 - u * u) * .5f;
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
        // Ease the blurred image in and out without immediately spreading
        // the paper colour into fine strokes or hiding the sharp glass rim.
        int target = Math.min(original, Math.round(255f * u * u * (3 - 2 * u)));
        int step = lastDraw == 0 ? CATCH_UP :
                Math.clamp(Math.round(255f * (progress - lastDraw) / HANDOVER), CATCH_UP, FAST_STEP);
        // A reversal cancels outstanding catch-up instead of blurring a closing panel.
        if (progress != lastDraw) closing = progress < lastDraw;
        if (closing) target = Math.min(target, visible);
        // The matrix can contribute at most its full strength. Give it enough
        // coverage even when the first valid image arrives late.
        int minimum = (int) Math.ceil(original * tone);
        visible = Math.max(minimum, Math.min(target, visible + step));
        pending = visible < target;
        lastDraw = progress;
        return visible;
    }

    boolean pending() { return pending; }

    // Compensate for the coverage of the blurred layer. This also keeps the
    // recipe's black level independent of how late the first image arrived.
    float baseWeight(int source, int alpha, boolean unlocked) {
        if (!unlocked) return progress;
        int original = recipe(source);
        return alpha <= 0 || alpha == original ? tone : Math.min(1, tone * original / alpha);
    }

    float rgbWeight(float base, boolean unlocked) {
        if (!unlocked) return base;
        // Blur keeps spreading highlights after the desktop handover ends.
        // Ease the extra attenuation out over the full scrim animation.
        float remaining = 1 - tone;
        return Math.min(1, base * (1 + remaining * remaining));
    }

    float biasWeight(float base, boolean unlocked) {
        // Delay the positive RGB offset so it doesn't lift the blurred shadows
        // while the panel opens or linger as it closes.
        return unlocked ? base * tone : base;
    }
}
