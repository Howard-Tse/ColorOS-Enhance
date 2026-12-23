package dev.howard.colorosenhance.dock;

import android.graphics.Path;
import android.graphics.Rect;

/** The launcher's weight-three corner, materialized for the software distance mask.
 * A copied vendor round rect can lose its smoothing data during rasterization. */
final class DesktopContour {
    private DesktopContour() {}

    // Only normalize the stock continuous corner and its plain arc representation.
    // Preserve circles and custom launcher masks, even when their bounds are identical.
    static Path fromLauncher(Path nativePath, Rect bounds, int radius) {
        if (radius <= 0 || radius*2 >= Math.min(bounds.width(), bounds.height())
                || nativePath.isEmpty()) return nativePath;
        float[] points = nativePath.approximate(.1f);
        float[] diagonals = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        for (int i=0; i<points.length; i+=3) {
            float x = points[i+1], y = points[i+2];
            int quadrant = (x < bounds.exactCenterX() ? 0 : 1) + (y < bounds.exactCenterY() ? 0 : 2);
            float dx = Math.min(x-bounds.left,bounds.right-x);
            float dy = Math.min(y-bounds.top,bounds.bottom-y);
            diagonals[quadrant] = Math.min(diagonals[quadrant], (dx+dy)*.5f);
        }
        float arc = (1f - (float)Math.sqrt(.5)) * radius;
        float smooth = (1f - (float)Math.cbrt(.5)) * radius;
        for (float diagonal : diagonals) {
            if (Math.min(Math.abs(diagonal-arc), Math.abs(diagonal-smooth)) > 1f) return nativePath;
        }
        return smooth(bounds,radius);
    }

    static Path smooth(Rect bounds, float r) {
        if (!(r > 0 && 2*r <= Math.min(bounds.width(),bounds.height()))) {
            throw new IllegalArgumentException("Invalid smooth radius");
        }
        Path path = new Path();
        path.moveTo(bounds.left+r, bounds.top);
        corner(path, bounds.right-r, bounds.top+r, r,0, 0,-r);
        corner(path, bounds.right-r, bounds.bottom-r, 0,r, r,0);
        corner(path, bounds.left+r, bounds.bottom-r, -r,0, 0,r);
        corner(path, bounds.left+r, bounds.top+r, 0,-r, -r,0);
        path.close();
        return path;
    }

    // Two cubics per quarter of x³+y³=1. The diagonal is at cbrt(1/2).
    // Tangents match at the diagonal and at the adjoining straight edges.
    private static void corner(Path path, float x, float y, float ux, float uy, float vx, float vy) {
        final float mid = .7937005f, tangent = .262f, diagonal = .209f;
        final float a = mid + diagonal, b = mid - diagonal;
        path.lineTo(x+vx, y+vy);
        path.cubicTo(x+vx+tangent*ux, y+vy+tangent*uy,
                x+a*vx+b*ux, y+a*vy+b*uy, x+mid*(vx+ux), y+mid*(vy+uy));
        path.cubicTo(x+b*vx+a*ux, y+b*vy+a*uy,
                x+ux+tangent*vx, y+uy+tangent*vy, x+ux, y+uy);
    }
}
