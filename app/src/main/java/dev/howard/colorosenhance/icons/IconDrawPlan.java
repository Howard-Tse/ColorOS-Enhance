package dev.howard.colorosenhance.icons;

import java.util.List;
import java.util.ArrayList;

/** Presentation offsets over an unchanged native layout, driven by the native gesture fraction. */
final class IconDrawPlan {
    record Cell(float left, float width, boolean selected, boolean alwaysHidden) {
        Cell(float left,float width,boolean selected){this(left,width,selected,false);}
    }
    record Transform(float dx, float alpha) {
        static final Transform NONE = new Transform(0, 1);
    }
    record Reveal(float left,float right) {}
    // Only the expansion fraction controls the exposed width. Native view
    // opacity and the handoff between the two rows must never crop the glyph.
    static void revealFromRight(android.graphics.Canvas canvas, float x, float y,
                                float width, float height, float progress) {
        if (progress >= 1) return;
        Reveal clip = reveal(x, width, true, progress);
        canvas.clipRect(clip.left, y, clip.right, y + height);
    }
    static Reveal reveal(float left,float width,boolean toRight,float progress) {
        float p=Float.isFinite(progress)?Math.max(0,Math.min(1,progress)):0;
        float w=Math.max(0,width);
        return toRight?new Reveal(left+w*(1-p),left+w):new Reveal(left,left+w*p);
    }
    static List<Transform> at(List<Cell> cells, boolean compactToRight, float fraction) {
        float progress = Float.isFinite(fraction) ? Math.max(0, Math.min(1, fraction)) : 0;
        // LinearLayout supplies logical indices (negated in RTL). Accumulate
        // hidden width once, starting at the anchored edge. Other containers
        // can have coincident or crossing cells and need the coordinate test.
        int size = cells.size();
        boolean ascending = true, descending = true;
        for (int i = 1; i < size; i++) {
            float before = cells.get(i - 1).left, next = cells.get(i).left;
            ascending &= before < next;
            descending &= before > next;
            if (!ascending && !descending) break;
        }
        if (ascending || descending) {
            Transform[] plan = new Transform[size];
            float removed = 0;
            for (int n = 0; n < size; n++) {
                int i = ascending == compactToRight ? size - 1 - n : n;
                Cell cell = cells.get(i);
                plan[i] = transform(cell, removed, compactToRight, progress);
                if (cell.selected) removed += Math.max(0, cell.width) * (cell.alwaysHidden ? 1 : 1-progress);
            }
            return java.util.Arrays.asList(plan);
        }
        List<Transform> result = new ArrayList<>(cells.size());
        for (Cell cell : cells) {
            float removed = 0;
            for (Cell other : cells) if (other.selected && (compactToRight ? other.left > cell.left : other.left < cell.left))
                removed += Math.max(0, other.width) * (other.alwaysHidden ? 1 : 1-progress);
            result.add(transform(cell, removed, compactToRight, progress));
        }
        return result;
    }
    private static Transform transform(Cell cell, float removed, boolean right, float progress) {
        float alpha = cell.alwaysHidden ? 0 : cell.selected ? progress : 1;
        if (removed == 0 && alpha == 1) return Transform.NONE;
        return new Transform(removed == 0 || right ? removed : -removed, alpha);
    }
}
