package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.icu.text.BreakIterator;
import android.text.Layout;
import java.util.Arrays;

/** A single scrolling coordinate system, optionally projected onto both sides of a camera. */
record CapsuleMarqueeTrack(float left, float right, float seam, float shift, float overlap) {
    static float inset(float density) { return 5 * density; }
    // Match the native icon-to-caption gap at the text end of a converted strip.
    static float captionGap(float density) { return 4 * density; }
    static float iconExtent(int width, float density) { return width > 0 ? width + captionGap(density) : 0; }

    static int fittedWidth(int height, float density, int iconWidth, float textWidth,
                           float holeWidth, float slack) {
        float content = iconExtent(iconWidth, density) + textWidth;
        // Leave enough space on the leading side to show the complete icon at rest.
        if (holeWidth > 0) content = Math.max(content + slack, 2f * iconWidth) + holeWidth;
        // The native two-column template may already have truncated the label.
        // NativeCapsuleSize applies the user and parent bounds to the final strip.
        return Math.max(height, (int) Math.ceil(content + 2 * inset(density) + captionGap(density)));
    }

    /** Logical graphemes in visual order. Never re-shape substrings while scrolling. */
    record Units(float[] edges, float widest, int iconWidth, CapsuleMarqueeGlyphs glyphs) {
        static Units measure(Layout layout, boolean rtl, int movingIcon, float density) {
            String text = layout.getText().toString();
            int length = text.length();
            float[] boxes = new float[4 * length];
            layout.fillCharacterBounds(0, length, boxes, 0);
            var iterator = BreakIterator.getCharacterInstance();
            iterator.setText(text);
            float[] edges = new float[length + 4];
            int count = 0;
            edges[count++] = 0;
            float extent = iconExtent(movingIcon, density);
            float textLeft = rtl ? 0 : extent;
            float textWidth = NativeCapsuleMarquee.visibleLineWidth(layout);
            if (movingIcon > 0) {
                edges[count++] = rtl ? textWidth + extent - movingIcon : movingIcon;
                edges[count++] = rtl ? textWidth + extent : extent;
            }
            float origin = layout.getLineLeft(0);
            for (int from = iterator.first(), to = iterator.next(); to != BreakIterator.DONE;
                 from = to, to = iterator.next()) {
                float end = 0;
                for (int i = from; i < to; i++) end = Math.max(end, boxes[4 * i + 2] - origin);
                edges[count++] = textLeft + Math.min(end, textWidth);
            }
            edges[count++] = textLeft + textWidth;
            Arrays.sort(edges, 0, count);
            int used = 1;
            float widest = 0;
            for (int i = 1; i < count; i++) {
                float width = edges[i] - edges[used - 1];
                if (width > 0) {
                    widest = Math.max(widest, width);
                    edges[used++] = edges[i];
                }
            }
            edges = Arrays.copyOf(edges, used);
            var glyphs = CapsuleMarqueeGlyphs.shape(layout, rtl, textLeft, textWidth, edges, widest);
            if (glyphs == null) {
                // Keep custom-drawn content together on the larger side.
                float width = textWidth + extent;
                return new Units(new float[]{0, width}, width, movingIcon, null);
            }
            return new Units(edges, glyphs.widest(), movingIcon, glyphs);
        }

        float overlap(float density) { return widest + 3 * density; }

        float width() { return edges[edges.length - 1]; }

        int unitAt(float x) {
            int index = Arrays.binarySearch(edges, x);
            return Math.clamp(index < 0 ? -index - 2 : index, 0, edges.length - 2);
        }

        private float clearance(float x) {
            int index = Arrays.binarySearch(edges, x);
            if (index < 0) {
                index = -index - 1;
                if (index == edges.length || index > 0 && x < (edges[index - 1] + edges[index]) / 2) index--;
            }
            return glyphs == null ? Math.abs(x - edges[index]) : glyphs.clearance(index, x);
        }

        // At rest the cut can sit between two graphemes. Reserve only the
        // difference between the two sides, not a whole extra moving character.
        int stationaryWidth(int height, float density, int fixedIconWidth, RectF hole, int displayWidth,
                            boolean captionOnLeft) {
            float offset = hole.centerX() - displayWidth / 2f;
            float fixed = iconExtent(fixedIconWidth, density);
            // The shell is centred on the hole, the asymmetric text viewport is not.
            float extra = captionGap(density) * (captionOnLeft ? -1 : 1);
            float slack = 2 * clearance((width() - fixed + extra) / 2 + offset);
            int fitted = fittedWidth(height, density, fixedIconWidth, width(), hole.width(), slack);
            // The centred view is laid out on whole pixels. A half-pixel shift
            // can put the last glyph across the cut and trigger the moving track.
            return fitted + ((displayWidth ^ fitted) & 1);
        }
    }

    static CapsuleMarqueeTrack create(float left, float right, RectF hole, Units units, float density) {
        if (hole == null || hole.right <= left || hole.left >= right)
            return new CapsuleMarqueeTrack(left, right, 0, 0, 0);
        float a = hole.left - left, b = right - hole.right;
        float spare = a + b - units.width();
        if (spare >= 0 && spare < units.overlap(density)
                && units.clearance(a - spare / 2) <= spare / 2 + .01f)
            return new CapsuleMarqueeTrack(left, right, hole.left - spare / 2, hole.width() + spare, spare);
        // A narrow, off-centre or fixed-size capsule may only have one usable side.
        if (Math.min(a, b) < units.widest())
            return a > b ? new CapsuleMarqueeTrack(left, hole.left, 0, 0, 0)
                    : new CapsuleMarqueeTrack(hole.right, right, 0, 0, 0);
        float overlap = Math.min(Math.min(a, b), units.overlap(density));
        return new CapsuleMarqueeTrack(left, right, hole.left - overlap / 2, hole.width() + overlap, overlap);
    }

    float end() { return right - shift; }
    float width() { return end() - left; }

    interface Strip { void draw(int first, int limit); }

    // The head and tail are the only positions where a scrolling line can dwell.
    // Keep both outside the fade, even on the frames entering/leaving a pause.
    int leftAlpha(float x, float from, float to, Units units) {
        float middle = (from + to) / 2;
        float blend = Math.min(to - from, overlap - units.widest());
        float travel = units.width() - width();
        if (blend <= 0 || travel < .01f) return x >= middle ? 255 : 0;
        float lo = middle - blend / 2, hi = middle + blend / 2;
        float head = seam - left, tail = head + travel;
        if (head < middle) lo = Math.max(lo, head);
        else hi = Math.min(hi, head);
        if (tail < middle) lo = Math.max(lo, tail);
        else hi = Math.min(hi, tail);
        if (hi <= lo) return x >= middle ? 255 : 0;
        return Math.round(255 * Math.clamp((x - lo) / (hi - lo), 0f, 1f));
    }

    /** Both copies move at the same velocity. Clip only at the physical camera and viewport. */
    void draw(Canvas canvas, RectF viewport, float start, float y, Units units, Strip copy) {
        if (shift == 0) {
            part(canvas, viewport, start, y, left, right, 0, Integer.MAX_VALUE, 255, copy);
            return;
        }
        float[] edges = units.edges();
        float x = seam - start;
        int index = units.unitAt(x) + 1;
        int alpha = leftAlpha(x, edges[index - 1], edges[index], units);
        float holeLeft = seam + overlap / 2, holeRight = seam + shift - overlap / 2;
        // Avoid submitting an entire long notification to the GPU on every frame.
        int first = units.unitAt(left - start - units.widest());
        int limit = units.unitAt(end() - start + units.widest()) + 1;
        part(canvas, viewport, start, y, left, holeLeft, first, alpha == 255 ? index : index - 1, 255, copy);
        part(canvas, viewport, start + shift, y, holeRight, right, alpha == 0 ? index - 1 : index, limit, 255, copy);
        if (alpha > 0 && alpha < 255) {
            part(canvas, viewport, start, y, left, holeLeft, index - 1, index, alpha, copy);
            part(canvas, viewport, start + shift, y, holeRight, right, index - 1, index, 255 - alpha, copy);
        }
    }

    private static void part(Canvas canvas, RectF viewport, float x, float y, float from, float to,
                             int first, int limit, int alpha, Strip copy) {
        if (from >= to || first >= limit) return;
        int save = canvas.save();
        try {
            if (!canvas.clipRect(from, viewport.top, to, viewport.bottom)) return;
            if (alpha < 255) canvas.saveLayerAlpha(from, viewport.top, to, viewport.bottom, alpha);
            canvas.translate(x, y);
            copy.draw(first, limit);
        } finally { canvas.restoreToCount(save); }
    }
}
