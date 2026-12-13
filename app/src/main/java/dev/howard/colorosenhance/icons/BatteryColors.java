package dev.howard.colorosenhance.icons;

import android.graphics.Color;

/** The row's opacity is applied to the finished battery, never to these individual colors. */
record BatteryColors(int fill, int track, int digits, float bolt) {
    // DarkIconDispatcher measures the amount of dark ink (0 = white icons).
    static float inferredDark(int tint) {
        // Some mirrors only expose a tint. Leave room for near-black/white OEM endpoints.
        float brightness = .2126f * Color.red(tint) + .7152f * Color.green(tint) + .0722f * Color.blue(tint);
        return Math.clamp((230 - brightness) / 205f, 0f, 1f);
    }

    static float appliedDark(int tint, float reported) {
        // The shade can override the icon's tint after onDarkChanged, leaving the
        // app's intensity behind. Trust the applied endpoint in that case. Keep
        // native fractions when both sources are actually transitioning.
        float applied = inferredDark(tint);
        return applied > 0 && applied < 1 && reported > 0 && reported < 1 ? reported : applied;
    }

    static BatteryColors resolve(String state, int tint, float dark) {
        // UIKitCore 24B156: _UIBatteryView.inactiveColor and _batteryTextIsCutout.
        boolean charging = state.equals("charging");
        boolean saver = state.equals("lowpower");
        boolean normal = state.equals("normal");
        int fill = switch (state) {
            case "charging" -> 0xff30d158;
            case "lowpower" -> 0xffffcc00;
            case "low" -> 0xffff453a;
            default -> tint | Color.BLACK;
        };
        int white = normal || saver ? 0x80ffffff : 0x4dffffff;
        int black = saver ? 0x33000000 : 0x4d000000;
        int digits = normal ? Color.TRANSPARENT : saver ? Color.BLACK : Color.WHITE;
        return new BatteryColors(fill, mix(white, black, dark), digits, charging ? 1 : 0);
    }

    // Interpolate in premultiplied space so a clear glyph fading to white never turns gray.
    private static int mix(int a, int b, float t) {
        if (a == b || t <= 0) return a;
        if (t >= 1) return b;
        float left = (1 - t) * Color.alpha(a), right = t * Color.alpha(b);
        float alpha = left + right;
        if (alpha == 0) return Color.TRANSPARENT;
        return Color.argb(Math.round(alpha),
                Math.round((Color.red(a) * left + Color.red(b) * right) / alpha),
                Math.round((Color.green(a) * left + Color.green(b) * right) / alpha),
                Math.round((Color.blue(a) * left + Color.blue(b) * right) / alpha));
    }

    private BatteryColors toward(BatteryColors other, float t) {
        return new BatteryColors(mix(fill, other.fill, t), mix(track, other.track, t),
                mix(digits, other.digits, t), bolt + (other.bolt - bolt) * t);
    }

    /** One per battery view. Draw-driven, no running clock or reference to a detached host. */
    static final class Motion {
        private String state;
        private int ink;
        private float dark;
        private BatteryColors from, target, current;
        private long start;
        private boolean powerChange;

        BatteryColors colors() { return current; }
        boolean moving() { return from != null; }

        void update(String nextState, int color, float intensity, long now, float durationScale) {
            color |= Color.BLACK;
            if (ink != color || dark != intensity || !nextState.equals(state)) {
                boolean changed = !nextState.equals(state);
                // A fractional OEM update (including reversal) already belongs to a transition.
                // Only bridge abrupt endpoint changes when no intermediate values were supplied.
                boolean jumped = Math.abs(intensity - dark) == 1f;
                if (current != null && (changed || jumped && !powerChange)) {
                    from = current;
                    start = now;
                    powerChange = changed;
                } else if (!powerChange && intensity != dark) {
                    from = null;
                }
                state = nextState;
                ink = color;
                dark = intensity;
                target = resolve(state, ink, dark);
            }
            if (from != null && durationScale > 0) {
                float t = Math.clamp((now - start) / (200f * durationScale), 0f, 1f);
                if (t < 1) {
                    current = from.toward(target, t * t * (3 - 2 * t));
                    return;
                }
            }
            from = null;
            powerChange = false;
            current = target;
        }
    }
}
