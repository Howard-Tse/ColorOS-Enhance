package dev.howard.colorosenhance.dock;

import android.content.res.Resources;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.ViewGroup;

/** The expansion container includes the launcher's empty dismissal area.
 * The content background and visible page dots determine the actual plate. */
final class FolderPanel {
    final ViewGroup root;
    private final View header, dots, pages;
    private final Rect rect = new Rect();
    private final float density;
    private final int gap;
    private int resourceRadius=-1;
    private Paint fade;
    private int fadeWidth;

    FolderPanel(ViewGroup root) {
        this.root = root;
        header = find((ViewGroup)root.getParent(),"folder_header");
        dots = find(root,"folder_page_indicator");
        pages = find(root,"folder_content");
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

    private static float drawableRadius(Drawable drawable) {
        if (drawable instanceof InsetDrawable inset) drawable=inset.getDrawable();
        if (!(drawable instanceof GradientDrawable gradient)) return 0;
        float radius=gradient.getCornerRadius();
        return Float.isFinite(radius) && radius>0 ? radius : 0;
    }

    // Launcher can clear both placeholder drawables after inflating the folder.
    // Resolve the dimension referenced by launcher_folder_content_background.xml
    // from Launcher's own configuration, once per panel, never by a numeric ID.
    @android.annotation.SuppressLint("DiscouragedApi")
    private static int contentRadius(Resources res) {
        try {
            int id=res.getIdentifier("folder_content_background_radius","dimen","com.android.launcher");
            return id==0 ? 0 : Math.max(0,res.getDimensionPixelSize(id));
        } catch (Resources.NotFoundException ignored) {
            return 0;
        }
    }

    float radius(View background, View animation) {
        float current=drawableRadius(background.getBackground());
        if (current>0) return current;
        if (resourceRadius<0) resourceRadius=contentRadius(root.getResources());
        if (resourceRadius>0) return resourceRadius;
        float animated=drawableRadius(animation.getBackground());
        // Both verified launcher builds specify 30 dp in the portrait layout.
        return animated>0 ? animated : Math.round(30*density);
    }

    static int height(int container, int plate, int dotBottom, int gap) {
        if (plate<=0 || plate>container) return 0;
        return dotBottom>0 && dotBottom<=container
                ? Math.max(plate,Math.min(container,dotBottom+gap)) : plate;
    }

    int height(View background, Class<?> gridType) {
        int plate=background.getHeight();
        if (pages instanceof ViewGroup pager && pager.getParent()==root && pager.getChildCount()==1
                && pager.getChildAt(0) instanceof ViewGroup page) {
            // A single page has no dots. The transparent background still has a bottom
            // margin for the footer, even when the grid has only one row.
            int rows=gridHeight(page,gridType);
            if (rows>0) return plate>root.getHeight() ? rows : Math.max(plate,rows);
        }
        int bottom=0;
        if (dots!=null && dots.isShown() && dots.getAlpha()>0 && dots.getHeight()>0 && dots.getWidth()>0) {
            rect.set(0,0,dots.getWidth(),dots.getHeight());
            root.offsetDescendantRectToMyCoords(dots,rect);
            // The 6 dp dots are vertically centred in a much taller touch target.
            bottom = Math.min(rect.bottom, Math.round(rect.exactCenterY() + 3 * density));
        }
        return height(root.getHeight(),plate,bottom,gap);
    }

    private int gridHeight(ViewGroup page, Class<?> gridType) {
        for (int i=0;i<page.getChildCount();i++) {
            View child=page.getChildAt(i);
            if (!gridType.isInstance(child) || !(child instanceof ViewGroup grid) || grid.getHeight()<=0)
                continue;
            int bottom=0;
            for (int j=0;j<grid.getChildCount();j++) {
                View item=grid.getChildAt(j);
                if (item.getVisibility()!=View.GONE && item.getHeight()>0)
                    bottom=Math.max(bottom,item.getBottom());
            }
            if (bottom<=0) return 0;
            rect.set(0,0,grid.getWidth(),bottom);
            root.offsetDescendantRectToMyCoords(grid,rect);
            if (rect.top<0 || rect.bottom>root.getHeight()) return 0;
            // Mirror the top inset below the last row, without including the dismissal area.
            return Math.min(root.getHeight(),rect.bottom+Math.max(gap,rect.top));
        }
        return 0;
    }

    // The folder pages scroll under the stationary glass. Their child bounds
    // include the launcher's page spacing. Each page snaps to its own centre.
    private boolean ownsPages(ViewGroup pager) {
        return pager.getParent()==root && (pages==null || pages==pager)
                && pager.getLeft()==0 && pager.getTop()==0 && pager.getWidth()==root.getWidth()
                && pager.getHeight()==root.getHeight() && pager.getWidth()>0 && pager.getHeight()>0;
    }

    boolean betweenPages(ViewGroup pages) {
        if (!ownsPages(pages) || pages.getChildCount()<2) return false;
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

    float titleAlpha() {
        return header!=null && header.isShown() ? header.getAlpha() : 1f;
    }

    // An independently composed surface does not inherit View alpha. Use the
    // native title fade when present and include the container's own fade once.
    float opacity() {
        float value = titleAlpha();
        for (View v=root;v!=null;v=v.getParent() instanceof View parent ? parent : null) {
            if (v.getScaleX()<=0 || v.getScaleY()<=0 || v.getRotation()!=0
                    || v.getRotationX()!=0 || v.getRotationY()!=0) return 0;
            value *= v.getAlpha();
        }
        return Math.round(Math.clamp(value,0f,1f)*255)/255f;
    }
}
