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
    private int firstLower = -1;

    FreeTileMotion() { Arrays.setAll(rows, i -> new Row()); }

    void reset() {
        if (firstLower < 0) return;
        pending = scaling = false;
        firstLower = -1;
        for (var row : rows) {
            row.known = false;
            row.alpha = row.scale = 1;
            row.y = 0;
        }
    }

    void sample(FreeTileGrid grid, ViewGroup owner, int local, boolean transform) {
        if (local < 0) return;
        boolean upper = owner == grid.items.get(0).owner();
        if (grid.topRows != firstLower) reset();
        firstLower = grid.topRows;
        int row = upper ? local : firstLower + local;
        if (row >= rows.length || upper && local >= firstLower || !upper && local >= grid.pageRows) return;
        int i=grid.hosts.sample(row);
        if (i<0) return;
        View view=grid.items.get(i).view();
        if (view.getParent()!=owner) return;
        Row pose=rows[row];
        if (transform) {
            pose.scale=view.getScaleX();
            pose.alpha=view.getTransitionAlpha();
            scaling=true;
        }
        pose.y=view.getTranslationY();
        pose.known=pending=true;
    }

    void draw(FreeTileGrid grid) {
        if (!pending) {
            if (!grid.surfaces.isEmpty()) {
                for (int i=0;i<grid.hosts.groups.size();i++) {
                    var surface=grid.surface(grid.hosts.groups.get(i));
                    if (surface!=null) surface.followPager(grid);
                }
            }
            return;
        }
        pending = false;
        int end = Math.min(rows.length, firstLower + grid.pageRows);
        for (int n=0;n<grid.hosts.items.size();n++) {
            var host=grid.hosts.items.get(n);
            int row=Math.min(grid.rows.localRow(host.tile.cell()/4),end-1);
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
            float scale = from.scale + (to.scale - from.scale) * fraction;
            float alpha = from.alpha + (to.alpha - from.alpha) * fraction;
            // Scale the entire row around one axis. Keep the system progress, direction,
            // spring and reduced-motion endpoints, with a smaller scale excursion.
            scale = 1 + (scale - 1) * .78f;
            var surface=grid.surface(host);
            if (surface!=null) {
                surface.pull(grid,y,scaling,scale,alpha);
                continue;
            }
            for (int slot=0;slot<host.size();slot++) {
                int index=host.index(slot);
                if (index<0) continue;
                var item=grid.items.get(index);
                View view=item.view();
                if (view.getParent()!=item.owner() || !grid.wide &&
                        (view.getRight()<=0 || view.getLeft()>=item.owner().getWidth())) continue;
                if (view.getTranslationY()!=y) view.setTranslationY(y);
                if (!scaling) continue;
                applyScale(grid,item,grid.bank(host.tile.cell()/4),host.group()?slot:-1,scale,alpha);
            }
        }
        scaling = false;
    }

    private static void applyScale(FreeTileGrid grid,FreeTileGrid.Item item,int bank,int slot,float scale,float alpha) {
        View view=item.view();
        scale(view,bank+2f*grid.cell-item.owner().getLeft()-view.getLeft(),
                slot<0?0:-FreeTileRow.offset(grid.innerSide,slot),scale,alpha);
    }

    static void scale(View view,float px,float py,float scale,float alpha) {
        if (scale != 1) {
            boolean unset=!view.isPivotSet();
            if (unset || view.getPivotX()!=px) view.setPivotX(px);
            if (unset || view.getPivotY()!=py) view.setPivotY(py);
        } else if (view.isPivotSet()) view.resetPivot();
        if (view.getScaleX() != scale) view.setScaleX(scale);
        if (view.getScaleY() != scale) view.setScaleY(scale);
        if (view.getTransitionAlpha() != alpha) view.setTransitionAlpha(alpha);
    }
}
