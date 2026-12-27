package dev.howard.colorosenhance.notifications;

import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.util.TypedValue;
import androidx.core.graphics.PathParser;
import dev.howard.colorosenhance.notifications.NotificationFolders.Folder;
import java.util.Base64;

/** Shared by the settings preview and the two shade rails. Resolve artwork only when binding. */
public final class FolderIconPainter {
    private static final LruCache<String, Bitmap> thumbnails = new LruCache<>(NotificationFolders.MAX_FOLDERS);
    private static final String HOME = "M2.5 13L5.7 5H18.3L21.5 13V17Q21.5 20 18.5 20H5.5Q2.5 20 2.5 17Z"
            + " M3 13H8C9 17 15 17 16 13H21";
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final float textSize;
    private Path path;
    private Bitmap bitmap;
    private String label;

    public FolderIconPainter(Context context, int color) {
        stroke.setColor(color);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setTextAlign(Paint.Align.CENTER);
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,16,context.getResources().getDisplayMetrics());
    }

    public void bind(Context context, Folder folder) {
        path = null;
        bitmap = null;
        label = null;
        stroke.setColorFilter(null);
        FolderIcon icon = folder == null ? null : folder.displayIcon();
        if (folder == null) path = PathParser.createPathFromPathData(HOME);
        else if (icon instanceof FolderIcon.Symbol symbol) path = PathParser.createPathFromPathData(symbol.path);
        else {
            if (icon instanceof FolderIcon.Picture picture) {
                bitmap = thumbnail(picture.image().encoded());
                if (bitmap != null && picture.image().tint())
                    stroke.setColorFilter(new PorterDuffColorFilter(stroke.getColor(), PorterDuff.Mode.SRC_IN));
            }
            if (bitmap == null) {
                label = folder.displayGlyph(context);
                if (label.isBlank()) {
                    String name = folder.name().trim();
                    label = name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0,1));
                }
            }
        }
    }

    private static Bitmap thumbnail(String encoded) {
        Bitmap cached = thumbnails.get(encoded);
        if (cached != null) return cached;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            Bitmap result = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (result != null) thumbnails.put(encoded, result);
            return result;
        } catch (RuntimeException unavailable) { return null; }
    }

    public void draw(Canvas canvas, float width, float height, float size, boolean selected) {
        float cx = width * .5f, cy = height * .5f;
        if (bitmap != null) {
            float scale = size / Math.max(bitmap.getWidth(), bitmap.getHeight());
            float w = bitmap.getWidth()*scale*.5f, h = bitmap.getHeight()*scale*.5f;
            box.set(cx-w, cy-h, cx+w, cy+h);
            canvas.drawBitmap(bitmap, null, box, stroke);
        } else if (label != null) {
            stroke.setStyle(Paint.Style.FILL);
            stroke.setFakeBoldText(selected);
            stroke.setTextSize(Math.min(textSize, height*.52f));
            float measured = stroke.measureText(label), available = width*.72f;
            if (measured > available) stroke.setTextSize(stroke.getTextSize()*available/measured);
            canvas.drawText(label, cx, cy-(stroke.ascent()+stroke.descent())*.5f, stroke);
        } else if (path != null) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(selected ? 2f : 1.75f);
            int save = canvas.save();
            canvas.translate(cx-size*.5f,cy-size*.5f);
            canvas.scale(size/24f,size/24f);
            canvas.drawPath(path,stroke);
            canvas.restoreToCount(save);
        }
    }
}
