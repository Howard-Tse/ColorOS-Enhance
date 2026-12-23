package dev.howard.colorosenhance.controlcenter;

import java.util.List;

final class FreeTileResize {
    private FreeTileResize() {}

    // Distances are in cells from the original grip. Separate enter/leave thresholds
    // keep the same span while the finger jitters near a transition.
    static int choose(List<Integer> sizes, int start, int previous, int column, float dx, float dy) {
        int w = start / 10, h = start % 10;
        float horizontal = previous / 10 == w ? .46f : .27f;
        float vertical = previous % 10 == h ? .46f : .27f;
        if (sizes.contains(42) || sizes.contains(41)) {
            float delta = w == 4 ? -dx : column > 0 ? Math.abs(dx) : dx;
            int alternate = (6-w)*10+h;
            return delta > horizontal && sizes.contains(alternate) ? alternate : start;
        }
        boolean grow = dx > horizontal || w == 1 && column == 3 && dx < -horizontal;
        if (h == 1 && dy > vertical && sizes.contains(22)) return 22;
        if (w == 1 && grow) {
            if (sizes.contains(21)) return 21;
            if (sizes.contains(22)) return 22;
        }
        if (w == 2 && dx < -horizontal && sizes.contains(11)) return 11;
        if (h == 2 && dy < -vertical) {
            if (sizes.contains(21)) return 21;
            if (sizes.contains(11)) return 11;
        }
        return start;
    }
}
