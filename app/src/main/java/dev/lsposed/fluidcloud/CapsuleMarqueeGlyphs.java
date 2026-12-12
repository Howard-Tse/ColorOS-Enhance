package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.fonts.Font;
import android.graphics.text.PositionedGlyphs;
import android.text.Layout;
import android.text.Spanned;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextShaper;
import android.text.style.ReplacementSpan;
import java.util.ArrayList;
import java.util.Arrays;

/** Shape once at bind time. Assign ink to a grapheme, never cut a rendered line at a caret. */
final class CapsuleMarqueeGlyphs {
    private final ArrayList<Run> runs = new ArrayList<>();
    private final float[] leftInk, rightInk;
    private float widest;

    private CapsuleMarqueeGlyphs(float[] edges, float widest) {
        leftInk = edges.clone();
        rightInk = edges.clone();
        this.widest = widest;
    }

    // Offsets in a run increase in visual order. A fallback font starts a new run.
    private record Run(Font font, TextPaint paint, int[] ids, float[] xy, int[] units, int start, int end) {
        private int lowerBound(int unit) {
            int lo = start, hi = end;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (units[mid] < unit) lo = mid + 1;
                else hi = mid;
            }
            return lo;
        }

        void draw(Canvas canvas, int first, int limit) {
            if (units[start] >= limit || units[end - 1] < first) return;
            int from = lowerBound(first), to = lowerBound(limit);
            if (from < to) canvas.drawGlyphs(ids, from, xy, 2 * from, to - from, font, paint);
        }
    }

    static CapsuleMarqueeGlyphs shape(Layout layout, boolean rtl, float textLeft, float textWidth,
                                       float[] edges, float widest) {
        CharSequence text = layout.getText();
        // These require Layout's own positioning or custom span drawing.
        if (layout.getLineContainsTab(0) || text instanceof Spanned spans
                && spans.getSpans(0, text.length(), ReplacementSpan.class).length != 0) return null;
        var result = new CapsuleMarqueeGlyphs(edges, widest);
        float origin = textLeft + (rtl ? textWidth : 0);
        var base = layout.getPaint();
        var work = new TextPaint();
        work.set(base);
        TextShaper.shapeText(text, 0, text.length(), rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR,
                work, (start, count, glyphs, paint) -> {
                    // TextShaper reuses the span paint. Plain runs follow the live label colour.
                    var style = !(text instanceof Spanned)
                            || paint.getColor() == base.getColor() && paint.equalsForTextMeasurement(base)
                            ? base : new TextPaint(paint);
                    result.add(glyphs, style, origin, layout.getLineBaseline(0) + paint.baselineShift, edges);
                });
        // One ligature may overhang more than one neighbouring caret.
        for (int i = 1; i < edges.length; i++)
            result.leftInk[i] = Math.max(result.leftInk[i], result.leftInk[i - 1]);
        for (int i = edges.length - 2; i >= 0; i--)
            result.rightInk[i] = Math.min(result.rightInk[i], result.rightInk[i + 1]);
        return result;
    }

    private void add(PositionedGlyphs glyphs, TextPaint paint, float origin, int baseline, float[] edges) {
        int n = glyphs.glyphCount();
        if (n == 0) return;
        int[] ids = new int[n], units = new int[n];
        float[] xy = new float[2 * n];
        RectF ink = new RectF();
        Font font = glyphs.getFont(0);
        int start = 0;
        for (int i = 0; i < n; i++) {
            Font current = glyphs.getFont(i);
            ids[i] = glyphs.getGlyphId(i);
            float x = origin + glyphs.getGlyphX(i);
            xy[2 * i] = x;
            xy[2 * i + 1] = baseline + glyphs.getGlyphY(i);
            float advance = current.getGlyphBounds(ids[i], paint, ink);
            // An italic stroke can extend beyond the next caret. Locate its cell by
            // advance, using the ink centre only for zero-advance combining marks.
            int index = Arrays.binarySearch(edges, x + (advance > 0 ? advance / 2 : ink.centerX()));
            int unit = Math.clamp(index < 0 ? -index - 2 : index, 0, edges.length - 2);
            units[i] = unit;
            // Include overhangs and ligatures in the available space for the handoff.
            if (!ink.isEmpty()) {
                float center = (edges[unit] + edges[unit + 1]) / 2;
                widest = Math.max(widest, 2 * Math.max(center - x - ink.left, x + ink.right - center));
                leftInk[unit + 1] = Math.max(leftInk[unit + 1], x + ink.right);
                rightInk[unit] = Math.min(rightInk[unit], x + ink.left);
            }
            if (i > 0 && (current != font || unit < units[i - 1])) {
                runs.add(new Run(font, paint, ids, xy, units, start, i));
                start = i;
                font = current;
            }
        }
        runs.add(new Run(font, paint, ids, xy, units, start, n));
    }

    float widest() { return widest; }

    float clearance(int edge, float x) { return Math.max(leftInk[edge] - x, x - rightInk[edge]); }

    void draw(Canvas canvas, int first, int limit) {
        for (int i = 0; i < runs.size(); i++) runs.get(i).draw(canvas, first, limit);
    }
}
