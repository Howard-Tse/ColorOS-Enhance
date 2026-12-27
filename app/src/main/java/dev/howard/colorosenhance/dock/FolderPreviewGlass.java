package dev.howard.colorosenhance.dock;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import dev.howard.colorosenhance.glass.GlassMaterial;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Only the card behind a closed folder's thumbnails is replaced. */
final class FolderPreviewGlass {
    private static final int MAX_LENSES = 8;
    private static final String BLUR = "com.android.launcher3.uioverrides.states.blurdrawable.";
    final Method draw;
    private final Method radius, info, spanX, spanY;
    private final MiddleRadius middleRadius;
    private final Field cover;
    private final Class<?> icon, workspace;
    private final IdentityHashMap<ImageView, Preview> previews = new IdentityHashMap<>();
    private final ArrayList<FolderBatch> batches = new ArrayList<>();
    private boolean individualOnly;

    FolderPreviewGlass(ClassLoader loader) throws ReflectiveOperationException {
        String base = "com.android.launcher3.";
        Class<?> image = Class.forName(base + "folder.FolderRoundImageView", false, loader);
        icon = Class.forName(base + "folder.FlexibleFolderIcon", false, loader);
        workspace = Class.forName(base + "Workspace", false, loader);
        Class<?> item = Class.forName(base + "model.data.ItemInfo", false, loader);
        draw = image.getDeclaredMethod("onDraw", Canvas.class);
        radius = image.getDeclaredMethod("getMRadius");
        middleRadius = new MiddleRadius(icon);
        cover = image.getDeclaredField("mDrawCoverDrawable");
        cover.setAccessible(true);
        info = icon.getMethod("getInfo");
        spanX = item.getMethod("getSpanX");
        spanY = item.getMethod("getSpanY");
        if (!ImageView.class.isAssignableFrom(image) || draw.getReturnType() != void.class
                || radius.getReturnType() != float.class || cover.getType() != boolean.class
                || !item.isAssignableFrom(info.getReturnType()) || spanX.getReturnType() != int.class
                || spanY.getReturnType() != int.class) throw new NoSuchMethodException("Folder preview");
    }

    private static boolean middle(int x, int y) {
        return (x == 1 && y == 2) || (x == 2 && y == 1);
    }

    static boolean supported(int x, int y, String drawable) {
        if (x < 1 || x > 2 || y < 1 || y > 2) return false;
        if ((BLUR + "RenderEffectDrawable").equals(drawable)) return true;
        // OplusPreviewBackground can supply a stock shape, a FOLDER_2X1 /
        // FOLDER_1X2 GlassDrawable or the non-UniRender blur in the same image.
        // Keep theme artwork and arbitrary drawable subclasses on the native path.
        return middle(x,y) && ((BLUR + "LayerBlurDrawable").equals(drawable)
                || "com.android.launcher3.drawable.GlassDrawable".equals(drawable)
                || "android.graphics.drawable.GradientDrawable".equals(drawable));
    }

    static final class MiddleRadius {
        private final Method itemRadius;
        private int fallback, densityDpi;

        MiddleRadius(Class<?> icon) {
            Method getter = null;
            try {
                Method m = icon.getMethod("getItemRadius");
                if (m.getReturnType() == float.class && !Modifier.isStatic(m.getModifiers())) getter = m;
            } catch (NoSuchMethodException | SecurityException ignored) {}
            itemRadius = getter;
        }

        // The image keeps its constructor radius across resizes. FolderIcon reads
        // the live OplusPreviewBackground radius used for the native clip path.
        float resolve(ImageView image, float initial) {
            float r = 0;
            if (itemRadius != null && itemRadius.getDeclaringClass().isInstance(image.getParent())) {
                try { r = (float) itemRadius.invoke(image.getParent()); }
                catch (ReflectiveOperationException | RuntimeException ignored) {}
            }
            if (!positive(r) && image.getDrawable() instanceof GradientDrawable shape) {
                r = shape.getCornerRadius();
            }
            if (!positive(r)) r = initial;
            if (!positive(r)) r = defaultRadius(image.getResources());
            return Math.min(r, Math.min(image.getWidth(), image.getHeight()) / 2f);
        }

        private static boolean positive(float value) {
            return Float.isFinite(value) && value > 0;
        }

        @android.annotation.SuppressLint("DiscouragedApi")
        private int defaultRadius(Resources res) {
            var metrics = res.getDisplayMetrics();
            if (fallback > 0 && densityDpi == metrics.densityDpi) return fallback;
            densityDpi = metrics.densityDpi;
            fallback = 0;
            try {
                int id = res.getIdentifier("middle_folder_bg_radius","dimen","com.android.launcher");
                if (id != 0) fallback = res.getDimensionPixelSize(id);
            } catch (Resources.NotFoundException ignored) {}
            // Both supported launchers define middle_folder_bg_radius as 20 dp.
            if (fallback <= 0) fallback = Math.round(20 * metrics.density);
            return fallback;
        }
    }

    private static final class Preview {
        boolean visible, confirmed, waiting;
        DesktopLens lens;
        FolderBatch.Cell cell;
        private int lastSpanX;
        private String lastReason;

        // The shared status may already be active because a square folder rendered.
        // Record rectangular previews separately, only on a change of outcome.
        void detail(int x, int y, String reason, ImageView image, float radius) {
            if (!middle(x,y) || (lastSpanX==x && reason.equals(lastReason))) return;
            lastSpanX=x;
            lastReason=reason;
            Drawable drawable = image.getDrawable();
            String type = drawable == null ? "none" : drawable.getClass().getSimpleName();
            var state = "positioned".equals(reason) ? DiagnosticPoint.State.ACTIVE : DiagnosticPoint.State.WAITING;
            DiagnosticReporter.detail(DiagnosticPoint.FOLDER_GLASS,state,"span="+x+"x"+y+" preview="+reason+
                    " size="+image.getWidth()+"x"+image.getHeight()+" radius="+radius+" drawable="+type);
        }

        void release() {
            if (lens != null) lens.close();
            lens = null;
            confirmed = false;
        }

        void hide(float alpha) {
            waiting = false;
            if (alpha == 0 && lens != null && lens.ready()) {
                confirmed = true;
                lens.park();
            } else release();
        }
    }

    private boolean belongs(ImageView view) {
        if (!icon.isInstance(view.getParent())) return false;
        for (var parent = view.getParent(); parent != null; parent = parent.getParent())
            if (workspace.isInstance(parent)) return true;
        return false;
    }

    // A new host may inherit a cached native display list. Existing previews
    // are invalidated by the view itself or by visibility/blur changes.
    void discover(ImageView image) {
        if (draw.getDeclaringClass().isInstance(image) && !previews.containsKey(image)) {
            previews.put(image,new Preview());
            image.invalidate();
        }
    }

    boolean draw(ImageView view, Canvas canvas, DesktopGlassHost host) throws ReflectiveOperationException {
        if (!belongs(view) || !canvas.isHardwareAccelerated() || !view.isAttachedToWindow()) return false;
        Preview preview = previews.computeIfAbsent(view, ignored -> new Preview());
        preview.waiting = false;
        if (preview.cell!=null && !preview.cell.independent)
            return !cover.getBoolean(view) && preview.cell.draw(canvas);
        float alpha = host.coverage(view);
        preview.visible = alpha > 0;
        if (!preview.visible) {
            preview.hide(alpha);
            return false;
        }
        Drawable drawable = view.getDrawable();
        boolean covered = cover.getBoolean(view);
        if (covered || drawable == null || drawable.getAlpha() <= 0) {
            // getInfo() requires a bound folder. Empty and covered images may
            // already have lost that binding during a launcher transition.
            Object tag = ((View) view.getParent()).getTag();
            if (info.getReturnType().isInstance(tag)) {
                preview.detail((int)spanX.invoke(tag),(int)spanY.invoke(tag),
                        covered ? "cover" : drawable==null ? "missing" : "transparent",view,0);
            }
            preview.release();
            return false;
        }
        Object folder = info.invoke(view.getParent());
        if (folder == null) {
            preview.release();
            return false;
        }
        int x=(int)spanX.invoke(folder), y=(int)spanY.invoke(folder);
        if (!supported(x,y,drawable.getClass().getName())) {
            preview.detail(x,y,"native-drawable",view,0);
            preview.release();
            return false;
        }
        float r = (float) radius.invoke(view);
        if (middle(x,y)) r = middleRadius.resolve(view,r);
        if (!DesktopLens.valid(view.getWidth(), view.getHeight(), r)) {
            preview.detail(x,y,r>0 ? "bounds" : "radius",view,r);
            preview.release();
            return false;
        }
        if (preview.lens != null && !preview.lens.matches(view, r)) preview.release();
        float opacity = alpha * (drawable.getAlpha() / 255f);
        if (preview.lens == null) {
            if (!reserveSlot()) {
                preview.waiting = true;
                preview.detail(x,y,"capacity",view,r);
                return false;
            }
            preview.lens = new DesktopLens(view, r, DiagnosticPoint.FOLDER_GLASS, view.getHeight(), opacity);
            preview.detail(x,y,"tracking",view,r);
        } else preview.lens.opacity(opacity);
        // Only a verified lens on this same image can take over immediately.
        // Its new marker and the thumbnails arrive in the same frame.
        if (preview.lens.paint(canvas)) {
            preview.confirmed = true;
            preview.detail(x,y,"positioned",view,r);
        } else if (preview.lens.failed()) {
            preview.detail(x,y,"tracking-failed",view,r);
        }
        if (preview.lens.failed()) return false;
        preview.lens.updateBlur(host.blur,drawable.getAlpha()/255f,preview.confirmed);
        return preview.lens.drawBlur(canvas) || preview.confirmed;
    }

    boolean reserveSlot() {
        int count = 0;
        FolderBatch idle = null;
        for (var batch:batches) {
            if (!batch.resident()) continue;
            count++;
            if (!batch.active()) idle=batch;
        }
        Preview parked = null;
        for (Preview p : previews.values()) {
            if (p.lens == null) continue;
            count++;
            if (!p.visible || p.lens.failed()) parked = p;
        }
        if (count < MAX_LENSES) return true;
        if (parked != null) parked.release();
        else if (idle != null) idle.evict();
        else return false;
        return true;
    }

    // Group only ordinary siblings on layout. A moving icon, a theme or
    // an unsupported compositor keeps its original independent path.
    private void group(Class<?> container) {
        if (individualOnly || previews.size()<2) return;
        var candidates = new ArrayList<FolderBatch>();
        for (var entry:previews.entrySet()) {
            var p=entry.getValue();
            ImageView image=entry.getKey();
            if (p.cell!=null || p.lens!=null || !image.isAttachedToWindow() || !belongs(image)
                    || !(image.getParent() instanceof View v) || !(v.getParent() instanceof ViewGroup row)
                    || !container.isInstance(row)) continue;
            Drawable background=image.getDrawable();
            if (background==null) continue;
            try {
                Object item=v.getTag();
                if (!info.getReturnType().isInstance(item) || cover.getBoolean(image)) continue;
                int x=(int)spanX.invoke(item),y=(int)spanY.invoke(item);
                if (!supported(x,y,background.getClass().getName())) continue;
                float r=(float)radius.invoke(image);
                if (middle(x,y)) r=middleRadius.resolve(image,r);
                if (!DesktopLens.valid(image.getWidth(),image.getHeight(),r)) continue;
                var shape=new GlassMaterial.Shape(image.getWidth(),image.getHeight(),r,2.6f);
                var cell=new FolderBatch.Cell(image,v);
                boolean added=false;
                for (var batch:candidates) {
                    if (batch.parent==row && batch.shape.equals(shape) && batch.add(cell)) {
                        added=true;
                        break;
                    }
                }
                if (!added) {
                    var batch=new FolderBatch(row,shape);
                    if (batch.add(cell)) candidates.add(batch);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        }
        for (var batch:candidates) {
            if (!batch.prepare()) continue;
            for (var cell:batch.cells) {
                var p=previews.get(cell.image);
                p.cell=cell;
                p.waiting=false;
                cell.image.invalidate();
            }
            batches.add(batch);
        }
    }

    private void retire(int index) {
        var batch=batches.remove(index);
        for (var cell:batch.cells) {
            var p=previews.get(cell.image);
            if (p!=null && p.cell==cell) p.cell=null;
        }
        batch.close();
    }

    void update(DesktopGlassHost host,boolean layout,Class<?> container) {
        if (layout) group(container);
        for (int i=batches.size()-1;i>=0;i--) {
            var batch=batches.get(i);
            try {
                if (belongs(batch.cells.get(0).image) && batch.update(host,cover,this,layout)) continue;
                individualOnly |= batch.failed();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                individualOnly=true;
            }
            retire(i);
        }
        int busy = 0;
        for (int i=0;i<batches.size();i++) if (batches.get(i).active()) busy++;
        boolean waiting = false;
        for (var it = previews.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            ImageView image = entry.getKey();
            Preview preview = entry.getValue();
            if (preview.cell!=null && !preview.cell.independent) {
                if (preview.lens!=null) preview.release();
                preview.waiting=false;
                preview.visible=false;
                continue;
            }
            boolean attached = image.isAttachedToWindow() && belongs(image);
            float alpha = attached ? host.coverage(image) : -1;
            boolean visible = alpha > 0;
            if (!attached) {
                it.remove();
                preview.release();
                continue;
            }
            if (!visible) preview.hide(alpha);
            else if (preview.visible && preview.lens != null && image.getDrawable() != null) {
                // An ancestor can animate without re-recording the image.
                try {
                    float localAlpha = image.getDrawable().getAlpha() / 255f;
                    preview.lens.opacity(alpha * localAlpha);
                    if (preview.lens.updateBlur(host.blur,localAlpha,preview.confirmed)) image.invalidate();
                }
                catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    preview.release();
                    image.invalidate();
                }
            }
            if (visible != preview.visible) image.invalidate();
            preview.visible = visible;
            if (visible && preview.lens != null && !preview.lens.failed()) busy++;
            waiting |= preview.waiting;
        }
        // When two pages overlap, a native display list can outlive the frame
        // in which the budget was full. Retry only once a slot becomes available.
        if (waiting && busy < MAX_LENSES) {
            for (var entry : previews.entrySet()) {
                Preview preview = entry.getValue();
                if (!preview.waiting) continue;
                preview.waiting = false;
                entry.getKey().invalidate();
            }
        }
    }

    void clear() {
        while (!batches.isEmpty()) retire(batches.size()-1);
        previews.forEach((v,p) -> { p.release(); v.invalidate(); });
        previews.clear();
    }
}
