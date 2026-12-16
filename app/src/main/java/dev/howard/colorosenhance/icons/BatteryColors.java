package dev.howard.colorosenhance.icons;

import android.graphics.Color;

/** The row's opacity is applied to the finished battery, never to these individual colors. */
record BatteryColors(int fill, int track, int digits, int boltInk, float bolt) {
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

    static BatteryColors resolve(BatteryState state, boolean numbered, int tint, float dark) {
        // The palette can stay yellow or red while the lightning indicator is active.
        String palette = state.palette();
        boolean saver = palette.equals("lowpower");
        boolean normal = palette.equals("normal");
        int fill = switch (palette) {
            case "charging" -> 0xff30d158;
            case "lowpower" -> 0xffffcc00;
            case "low" -> 0xffff453a;
            case "paused" -> mix(0xffaeaeb2, 0xff636366, dark);
            default -> tint | Color.BLACK;
        };
        int white = normal || saver ? 0x80ffffff : 0x4dffffff;
        int black = saver ? 0x33000000 : 0x4d000000;
        int digits = normal || palette.equals("paused") ? Color.TRANSPARENT : saver ? Color.BLACK : Color.WHITE;
        // A connected but idle source dims the bolt independently of the battery fill.
        boolean idle = state.charge() == BatteryState.Charge.FULL || state.charge() == BatteryState.Charge.PAUSED;
        int boltInk;
        if (numbered) {
            boltInk = saver ? Color.BLACK : Color.WHITE;
            if (idle && digits != Color.TRANSPARENT) boltInk = (boltInk & 0xffffff) | 0x99000000;
        } else {
            boltInk = idle ? mix(0x80ffffff, 0x4d000000, dark) : tint | Color.BLACK;
        }
        return new BatteryColors(fill, mix(white, black, dark), digits, boltInk, state.bolt(numbered) ? 1 : 0);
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

    /** One clock per host. A power broadcast may arrive in the middle of a tint or level change. */
    static final class Motion {
        private static final int POWER_MS = 500;
        private static final int LABEL_MS = 250;
        private int ink;
        private float dark;
        private BatteryState state;
        private boolean numbered;
        private BatteryColors from, target, current;
        private long colorStart, levelStart, boltStart;
        private float colorDuration, boltDuration;
        private float levelFrom, level, boltFrom, positionFrom, position;
        private boolean moving;

        BatteryColors colors() { return current; }
        float level() { return level; }
        float position() { return position; }
        boolean moving() { return moving; }

        private static float progress(long elapsed, float duration, float scale) {
            if (duration <= 0 || scale <= 0) return 1;
            float t = Math.clamp(elapsed / (duration * scale), 0f, 1f);
            return t * t * (3 - 2 * t);
        }

        boolean update(BatteryState next, boolean numbers, int color, float intensity, long now, float scale) {
            color |= Color.BLACK;
            boolean changed = !next.equals(state) || numbers != numbered || ink != color || dark != intensity;
            if (!changed && !moving) return false;
            if (changed) {
                BatteryColors end = resolve(next, numbers, color, intensity);
                if (current == null || numbered != numbers) {
                    current = end;
                    from = end;
                    levelFrom = level = next.level();
                    boltFrom = positionFrom = position = end.bolt;
                    colorDuration = boltDuration = 0;
                } else {
                    if (next.level() != state.level()) {
                        levelFrom = level;
                        levelStart = now;
                    }
                    if (end.bolt != target.bolt || numbers && next.level() == 100) {
                        boltFrom = current.bolt;
                        positionFrom = position;
                        boltStart = now;
                        // setChargePercent: changes the bolt without animation at the full boundary.
                        boolean full = numbers && (next.level() == 100 || state.level() == 100 && state.bolt(false));
                        boltDuration = full ? 0 : end.bolt == 1 && numbers ? LABEL_MS : POWER_MS;
                    }
                    boolean power = !state.palette().equals(next.palette())
                            || state.charge() != next.charge() && end.boltInk != target.boltInk;
                    if (power || ink != color || dark != intensity) {
                        // Native intermediate tints already have a clock, including reversals.
                        boolean jumped = Math.abs(intensity - dark) == 1;
                        if (power || colorDuration != POWER_MS) {
                            from = current;
                            colorStart = now;
                            colorDuration = power ? POWER_MS : jumped ? 200 : 0;
                        }
                    }
                }
                target = end;
                ink = color;
                dark = intensity;
                state = next;
                numbered = numbers;
            }
            float t = progress(now - colorStart, colorDuration, scale);
            float b = progress(now - boltStart, boltDuration, scale);
            float x = progress(now - boltStart, Math.min(LABEL_MS, boltDuration), scale);
            float f = levelFrom == state.level() ? 1 : progress(now - levelStart, POWER_MS, scale);
            level = levelFrom + (state.level() - levelFrom) * f;
            position = positionFrom + (target.bolt - positionFrom) * x;
            if (t == 1) colorDuration = 0;
            if (b == 1) boltDuration = 0;
            if (f == 1) levelFrom = state.level();
            moving = t < 1 || b < 1 || f < 1;
            current = t == 1 && b == 1 ? target : new BatteryColors(
                    mix(from.fill, target.fill, t), mix(from.track, target.track, t),
                    mix(from.digits, target.digits, t), mix(from.boltInk, target.boltInk, t),
                    boltFrom + (target.bolt - boltFrom) * b);
            return true;
        }
    }
}
