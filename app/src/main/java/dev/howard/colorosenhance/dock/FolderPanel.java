package dev.howard.colorosenhance.dock;

import android.content.res.Resources;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

/** The expansion container includes the launcher's empty dismissal area.
 * The content background and visible page dots determine the actual plate. */
final class FolderPanel {
    final ViewGroup root;
    private final View header, dots;
    private final Rect rect = new Rect();
    private final float density;
    private final int gap;
    private Paint fade;
    private int fadeWidth;

    FolderPanel(ViewGroup root) {
        this.root = root;
        header = find((ViewGroup)root.getParent(),"folder_header");
        dots = find(root,"folder_page_indicator");
        density = root.getResources().getDisplayMetrics().density;
        gap = Math.round(12 * density);
    }

    private static View find(View view, String name) {
        if (view.getId()!=View.NO_ID) {
            try {
                if (name.equals(view.getResources().getResourceEntryName(view.getId()))) return view;
            } catch (Resources.NotFoundException ignored) {}
        }
        if (view instanceof ViewGroup g) {
            for (int i=0;i<g.getChildCount();i++) {
                View found = find(g.getChildAt(i),name);
                if (found!=null) return found;
            }
        }
        return null;
    }

    static int height(int container, int plate, int dotBottom, int gap) {
        if (plate<=0 || plate>container) return 0;
        return dotBottom>0 && dotBottom<=container
                ? Math.max(plate,Math.min(container,dotBottom+gap)) : plate;
    }

    int height(View background) {
        int bottom=0;
        if (dots!=null && dots.isShown() && dots.getHeight()>0 && dots.getWidth()>0) {
            rect.set(0,0,dots.getWidth(),dots.getHeight());
            root.offsetDescendantRectToMyCoords(dots,rect);
            // The 6 dp dots are vertically centred in a much taller touch target.
            bottom = Math.min(rect.bottom, Math.round(rect.exactCenterY() + 3 * density));
        }
        return height(root.getHeight(),background.getHeight(),bottom,gap);
    }

    // The folder pages scroll under the stationary glass. Their child bounds
    // include the launcher's page spacing. Each page snaps to its own centre.
    boolean betweenPages(ViewGroup pages) {
        if (pages.getParent()!=root || pages.getChildCount()<2 || pages.getLeft()!=0 || pages.getTop()!=0
                || pages.getWidth()!=root.getWidth() || pages.getHeight()!=root.getHeight()
                || pages.getWidth()<=0 || pages.getHeight()<=0) return false;
        int centre = 2 * pages.getScrollX() + pages.getWidth();
        for (int i=0; i<pages.getChildCount(); i++) {
            View page = pages.getChildAt(i);
            if (Math.abs(page.getLeft()+page.getRight()-centre)<=1) return false;
        }
        return true;
    }

    // Mask only the paged children. DST_IN must not see the title, dots,
    // wallpaper or other launcher content already recorded in the parent.
    int beginPages(Canvas canvas, int x, int y) {
        int w = root.getWidth(), h = root.getHeight();
        if (fade==null || fadeWidth!=w) {
            float edge = Math.min(.15f,20*density/w);
            Paint mask = new Paint();
            mask.setBlendMode(BlendMode.DST_IN);
            mask.setShader(new LinearGradient(0,0,w,0,new int[]{0,-1,-1,0},
                    new float[]{0,edge,1-edge,1},Shader.TileMode.CLAMP));
            fade = mask;
            fadeWidth = w;
        }
        int save = canvas.save();
        try {
            canvas.clipRect(x,y,x+w,y+h);
            canvas.saveLayer(x,y,x+w,y+h,null);
            return save;
        } catch (RuntimeException | LinkageError error) {
            canvas.restoreToCount(save);
            throw error;
        }
    }

    void fadePages(Canvas canvas, int x, int y) {
        canvas.translate(x,y);
        canvas.drawRect(0,0,fadeWidth,root.getHeight(),fade);
    }

    // An independently composed surface does not inherit View alpha. Use the
    // native title fade when present and include the container's own fade once.
    float opacity() {
        float value = header!=null && header.isShown() ? header.getAlpha() : 1f;
        for (View v=root;v!=null;v=v.getParent() instanceof View parent ? parent : null) {
            if (v.getScaleX()<=0 || v.getScaleY()<=0 || v.getRotation()!=0
                    || v.getRotationX()!=0 || v.getRotationY()!=0) return 0;
            value *= v.getAlpha();
        }
        return Math.round(Math.clamp(value,0f,1f)*255)/255f;
    }
}
