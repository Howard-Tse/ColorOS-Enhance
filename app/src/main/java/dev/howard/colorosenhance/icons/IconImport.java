package dev.howard.colorosenhance.icons;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.Set;

/** Read once from the system document picker and keep only a bounded, static PNG. */
public final class IconImport {
    private static final int LIMIT = 16 * 1024 * 1024;
    private IconImport() { }

    public static IconStyles.Image read(InputStream stream, boolean tint) throws IOException {
        byte[] data = stream.readNBytes(LIMIT + 1);
        if (data.length > LIMIT) throw new IOException("请选择不超过 16 MiB 的图片。");
        var options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int width = options.outWidth, height = options.outHeight;
        if (width < 1 || height < 1 || width > 16384 || height > 16384 || options.outMimeType == null
                || !Set.of("image/png", "image/webp", "image/jpeg").contains(options.outMimeType))
            throw new IOException("请选择有效的 PNG、WebP 或 JPEG 图片。");
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(width, height) / options.inSampleSize > 256) options.inSampleSize *= 2;
        Bitmap original = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (original == null) throw new IOException("图片解码失败。");
        float scale = Math.min(1, 128f / Math.max(original.getWidth(), original.getHeight()));
        Bitmap icon = Bitmap.createScaledBitmap(original, Math.max(1, Math.round(original.getWidth() * scale)),
                Math.max(1, Math.round(original.getHeight() * scale)), true);
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            if (!icon.compress(Bitmap.CompressFormat.PNG, 100, buffer)) throw new IOException("无法保存图片。");
            return new IconStyles.Image(Base64.getEncoder().encodeToString(buffer.toByteArray()), tint);
        } finally {
            if (icon != original) icon.recycle();
            original.recycle();
        }
    }
}
