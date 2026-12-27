package dev.howard.colorosenhance.dock;

import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import dev.howard.colorosenhance.glass.BehindLayer;
import dev.howard.colorosenhance.glass.GlassMaterial;
import java.lang.reflect.Field;
import java.util.ArrayList;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.FOLDER_GLASS;

/** Only siblings that move as a unit may share a RenderThread position marker.
 * The overlay records an empty marker. The compositor stays behind Launcher. */
final class FolderBatch extends Drawable implements AutoCloseable {
    static final class Cell {
        final ImageView image;
        final View icon;
        final Drawable drawable;
        final int x,y;
        final DesktopBlur.Pass blur = new DesktopBlur.Pass();
        FolderBatch owner;
        boolean independent;

        Cell(ImageView image,View icon) {
            this.image=image;
            this.icon=icon;
            drawable=image.getDrawable();
            x=image.getLeft()+icon.getLeft();
            y=image.getTop()+icon.getTop();
        }

        boolean matchesLayout(ViewGroup parent,GlassMaterial.Shape shape) {
            return image.getParent()==icon && icon.getParent()==parent && drawable==image.getDrawable()
                    && image.getWidth()==shape.width() && image.getHeight()==shape.height()
                    && image.getLeft()+icon.getLeft()==x && image.getTop()+icon.getTop()==y;
        }

        boolean stable(ViewGroup parent,GlassMaterial.Shape shape) {
            return matchesLayout(parent,shape) && image.getMatrix().isIdentity() && icon.getMatrix().isIdentity()
                    && icon.getScrollX()==0 && icon.getScrollY()==0;
        }

        boolean draw(Canvas canvas) {
            if (independent || !owner.visible || owner.closed || owner.failed || drawable!=image.getDrawable()
                    || drawable.getAlpha()==0) return false;
            blur.draw(canvas,0,0,owner.material,owner.shape,FOLDER_GLASS);
            return owner.confirmed || blur.drawn();
        }
    }

    final ViewGroup parent;
    final GlassMaterial.Shape shape;
    final ArrayList<Cell> cells=new ArrayList<>();
    private static int sequence;
    private final GlassMaterial material;
    private final float[] slots=new float[GlassMaterial.FOLDER_CAPACITY*4];
    private final Rect visiblePage=new Rect();
    private final BehindLayer layer=BehindLayer.folders("FolderPage"+(++sequence));
    private BehindLayer.Bounds crop;
    private final Runnable check=this::confirm;
    private boolean visible, confirmed, failed, closed;
    private int retries;

    FolderBatch(ViewGroup parent,GlassMaterial.Shape shape) {
        this.parent=parent;
        this.shape=shape;
        float unit=Math.min(parent.getResources().getDisplayMetrics().density,
                Math.min(shape.width(),shape.height())/70f);
        material=DesktopLens.folderMaterial(unit);
    }

    boolean add(Cell cell) {
        if (cells.size()>=GlassMaterial.FOLDER_CAPACITY || !cell.matchesLayout(parent,shape)) return false;
        int w=shape.width(),h=shape.height();
        if (cell.x<0 || cell.y<0 || cell.x+w>parent.getWidth() || cell.y+h>parent.getHeight()) return false;
        for (Cell other:cells) {
            if (Math.abs(cell.x-other.x)<w && Math.abs(cell.y-other.y)<h) return false;
        }
        cells.add(cell);
        return true;
    }

    boolean prepare() {
        if (cells.size()<2) return false;
        Rect rect=new Rect();
        for (Cell cell:cells) rect.union(cell.x,cell.y,cell.x+shape.width(),cell.y+shape.height());
        long area=(long)rect.width()*rect.height();
        // Avoid paying for an almost empty full-screen crop or an oversized buffer.
        if (area>2_500_000 || area>2L*cells.size()*shape.width()*shape.height()) return false;
        setBounds(rect);
        crop=new BehindLayer.Bounds(0,0,rect.width(),rect.height(),1,1,rect.width(),0);
        for (int i=0;i<cells.size();i++) {
            Cell cell=cells.get(i);
            slots[i*4]=cell.x-rect.left;
            slots[i*4+1]=cell.y-rect.top;
            cell.owner=this;
        }
        return true;
    }

    boolean failed() { return failed || layer.trackingFailed(); }
    boolean resident() { return layer.registered(); }
    boolean active() { return visible; }

    void evict() {
        if (visible) return;
        layer.close();
        confirmed=false;
    }

    boolean update(DesktopGlassHost host,Field cover,FolderPreviewGlass budget,boolean layout)
            throws ReflectiveOperationException {
        if (closed || failed() || !parent.isAttachedToWindow()) return false;
        float page=host.coverage(parent);
        if (page<0 || parent.getScrollX()!=0 || parent.getScrollY()!=0) return false;
        if (page>0 && (!parent.getLocalVisibleRect(visiblePage) || !Rect.intersects(getBounds(),visiblePage))) page=0;
        if (page==0 && !visible && !layout) return true;
        boolean dirty=false, any=false;
        for (int i=0;i<cells.size();i++) {
            Cell c=cells.get(i);
            if (c.image.getParent()!=c.icon || c.icon.getParent()!=parent || !c.image.isAttachedToWindow()) return false;
            // Opening a folder can temporarily replace or scale one thumbnail.
            // Do not discard the markers of all its stationary neighbours.
            boolean independent=!c.stable(parent,shape) || cover.getBoolean(c.image);
            if (independent!=c.independent) {
                c.independent=independent;
                c.image.invalidate();
            }
            float local=c.drawable.getAlpha()/255f;
            float a=page>0 && !independent && c.image.getVisibility()==View.VISIBLE && c.icon.getVisibility()==View.VISIBLE
                    ? DesktopLens.folderStrength(page*c.icon.getAlpha()*c.image.getAlpha()*local) : 0;
            any |= a>0;
            if (slots[4*i+2]!=a) {
                if (visible && (a==0 || slots[4*i+2]==0)) c.image.invalidate();
                slots[4*i+2]=a;
                dirty=true;
            }
            if (a>0 ? c.blur.updatePreview(host.blur,c.image,local,confirmed) : c.blur.clear()) c.image.invalidate();
        }
        if (!any) {
            if (visible) {
                visible=false;
                parent.removeCallbacks(check);
                layer.hide();
                invalidateSelf();
            }
            return true;
        }
        if (dirty || !visible) {
            if (!resident() && !budget.reserveSlot()) return false;
            var surface=DockPostEffect.surface(parent);
            Object root=DockBackdrop.viewRoot(parent);
            if (surface==null || root==null || parent.getContext().checkSelfPermission(
                    "android.permission.READ_FRAME_BUFFER")!=PackageManager.PERMISSION_GRANTED) return false;
            layer.show(surface,crop,-1,material.folders(shape,slots),root);
        }
        if (!visible) {
            visible=true;
            if (getCallback()==null) parent.getOverlay().add(this);
            invalidateSelf();
            refresh();
            retries=0;
            parent.postOnAnimation(check);
        }
        return true;
    }

    private void refresh() {
        for (Cell cell:cells) cell.image.invalidate();
    }

    private void confirm() {
        if (!visible || closed) return;
        if (layer.positioned()) {
            if (!confirmed) {
                confirmed=true;
                FOLDER_GLASS.observed();
                refresh();
            }
        } else if (!layer.trackingFailed() && ++retries<12) parent.postOnAnimation(check);
        else {
            failed=true;
            parent.invalidate();
        }
    }

    @Override public void draw(Canvas canvas) {
        if (!visible || closed || !canvas.isHardwareAccelerated()) return;
        try { layer.drawPosition(canvas,getBounds().left,getBounds().top); }
        catch (RuntimeException | LinkageError error) { failed=true; parent.postInvalidateOnAnimation(); }
    }
    @Override public void setAlpha(int value) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    @Override public void close() {
        if (closed) return;
        closed=true;
        parent.removeCallbacks(check);
        try {
            if (getCallback()!=null) parent.getOverlay().remove(this);
        } finally {
            layer.close();
            for (Cell cell:cells) {
                cell.blur.clear();
                cell.image.invalidate();
            }
        }
    }
}
