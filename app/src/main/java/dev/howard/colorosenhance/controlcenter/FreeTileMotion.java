package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import android.view.ViewGroup;
import java.util.Arrays;

/** Sample the ROM springs after each row update. Reproject them once, after both pagers have
 * updated and before drawing. A displaced holder must never feed its projected pose back in. */
final class FreeTileMotion {
    private static final class Row {
        float alpha = 1, scale = 1, y;
        boolean known;
    }

    private final Row[] rows = new Row[96];
    private boolean pending, scaling;
    private int firstLower = -1, page = -1;

    FreeTileMotion() { Arrays.setAll(rows, i -> new Row()); }

    void reset() {
        if (firstLower < 0) return;
        pending = scaling = false;
        firstLower = page = -1;
        for (var row : rows) {
            row.known = false;
            row.alpha = row.scale = 1;
            row.y = 0;
        }
    }

    void sample(FreeTileGrid grid, ViewGroup owner, int local, int currentPage, boolean transform) {
        if (local < 0 || currentPage < 0) return;
        boolean upper = owner == grid.items.get(0).owner();
        if (grid.topRows != firstLower || !upper && page >= 0 && page != currentPage) reset();
        firstLower = grid.topRows;
        if (!upper) page = currentPage;
        int row = upper ? local : firstLower + local;
        if (row >= rows.length || upper && local >= firstLower || !upper && local >= grid.pageRows) return;
        int originalRow = upper ? local : row + currentPage * grid.pageRows;
        int start = upper ? 0 : grid.topCount + (originalRow - firstLower) * 4;
        int end = upper ? grid.topCount : Math.min(grid.items.size(), start + 1);
        for (int i = start; i < end; i++) {
            if (grid.original.get(i).cell() / 4 != originalRow) continue;
            View view = grid.items.get(i).view();
            if (view.getParent() != owner) return;
            Row pose = rows[row];
            if (transform) {
                pose.scale = view.getScaleX();
                pose.alpha = view.getTransitionAlpha();
                scaling = true;
            }
            pose.y = view.getTranslationY();
            pose.known = pending = true;
            return;
        }
    }

    void draw(FreeTileGrid grid) {
        if (!pending) return;
        pending = false;
        int end = Math.min(rows.length, firstLower + grid.pageRows);
        for (int i = 0; i < grid.items.size(); i++) {
            var item = grid.items.get(i);
            View view = item.view();
            if (view.getParent() != item.owner() || view.getRight() <= 0 || view.getLeft() >= item.owner().getWidth()) continue;
            int row = grid.saved.get(i).cell() / 4;
            if (row >= firstLower) row = firstLower + (row - firstLower) % grid.pageRows;
            if (row >= end) continue;
            int a = row, b = row;
            while (a > 0 && !rows[a].known) a--;
            while (b + 1 < end && !rows[b].known) b++;
            if (!rows[a].known) a = b;
            if (!rows[b].known) b = a;
            if (!rows[a].known) continue;
            // A two-row card leaves no native animation node for its second row.
            float fraction = a == b ? 0 : (float) (row - a) / (b - a);
            Row from = rows[a], to = rows[b];
            float y = from.y + (to.y - from.y) * fraction;
            if (view.getTranslationY() != y) view.setTranslationY(y);
            if (!scaling) continue;
            float scale = from.scale + (to.scale - from.scale) * fraction;
            float alpha = from.alpha + (to.alpha - from.alpha) * fraction;
            // Scale the entire row around one axis. Keep the system progress, direction,
            // spring and reduced-motion endpoints, with a smaller scale excursion.
            scale = 1 + (scale - 1) * .78f;
            if (scale != 1) {
                view.setPivotX(grid.left + 2f * grid.cell - item.owner().getLeft() - view.getLeft());
                view.setPivotY(0);
            } else if (view.isPivotSet()) view.resetPivot();
            if (view.getScaleX() != scale) view.setScaleX(scale);
            if (view.getScaleY() != scale) view.setScaleY(scale);
            if (view.getTransitionAlpha() != alpha) view.setTransitionAlpha(alpha);
        }
        scaling = false;
    }
}
