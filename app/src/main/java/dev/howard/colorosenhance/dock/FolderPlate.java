package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.glass.GlassMaterial;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.OPEN_FOLDER_GLASS;

/** In-window light for the open folder. The empty content frame is stationary
 * and paints before every child, including the pager and its indicator. */
final class FolderPlate extends Drawable implements AutoCloseable, View.OnAttachStateChangeListener {
    private final View root;
    private final GlassMaterial material;
    private final GlassMaterial.Shape shape;
    private final DesktopBlur.Pass pass = new DesktopBlur.Pass();
    private DesktopLens surface;
    private boolean closed;

    static FolderPlate open(View root,float radius,int height) {
        var shape=new GlassMaterial.Shape(root.getWidth(),height,radius,2.6f);
        var plate=new FolderPlate(root,DesktopLens.folderMaterial(DesktopLens.unit(root,height)),shape);
        if (!plate.attach())
            DiagnosticReporter.detail(OPEN_FOLDER_GLASS,DiagnosticPoint.State.PARTIAL,"panel=occupied-background");
        root.addOnAttachStateChangeListener(plate);
        return plate;
    }

    boolean matches(View target,float radius,int height) {
        return !closed && root==target && shape.width()==target.getWidth()
                && shape.height()==height && shape.radius()==radius;
    }

    boolean ready() {
        return !closed && (pass.drawn() || (surface!=null && surface.ready()));
    }

    FolderPlate(View root, GlassMaterial material, GlassMaterial.Shape shape) {
        this.root=root;
        this.material=material;
        this.shape=shape;
    }

    boolean attach() {
        if (root.getBackground()!=null) return false;
        root.setBackground(this);
        return root.getBackground()==this;
    }

    void update(DesktopBlur source, float titleAlpha) {
        if (root.getBackground()!=this) {
            pass.clear();
            return;
        }
        if (pass.updatePanel(source,root,titleAlpha)) invalidateSelf();
    }

    // Exactly one source refracts the wallpaper. On a live wallpaper without
    // a texture, the local pass paints only the bevel over the compositor.
    void sync(DesktopBlur source,float titleAlpha,float opacity) throws ReflectiveOperationException {
        if (closed) return;
        update(source,titleAlpha);
        // On live wallpaper start with the first visible frame. A temporary
        // blur bitmap during opening must not tear down the position marker.
        if (surface!=null) {
            surface.opacity(opacity*(1-pass.paperCoverage()));
        } else if (!pass.hasPaper()) {
            surface=new DesktopLens(root,shape.radius(),OPEN_FOLDER_GLASS,shape.height(),opacity);
            root.getOverlay().add(surface);
        }
    }

    private void releaseSurface() {
        if (surface!=null) surface.close();
        surface=null;
    }

    @Override public void draw(Canvas canvas) {
        // Android sizes the background to the full dismissal area. Keep the
        // shader and the surface marker at the independently measured height.
        if (root.getBackground()==this && root.getWidth()==shape.width() && root.getHeight()>=shape.height())
            pass.draw(canvas,0,0,material,shape,OPEN_FOLDER_GLASS);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }

    @Override public void close() {
        if (closed) return;
        closed=true;
        root.removeOnAttachStateChangeListener(this);
        releaseSurface();
        pass.clear();
        if (root.getBackground()==this) root.setBackground(null);
    }
}
