package dev.howard.colorosenhance.icons;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Set;
import java.util.zip.CRC32;

/** Read once from the document picker. Store bounded PNGs or static vector source. */
public final class IconImport {
    private static final int LIMIT = 16 * 1024 * 1024;
    private IconImport() { }

    public static IconStyles.Image read(InputStream stream, boolean tint) throws IOException {
        byte[] data = stream.readNBytes(LIMIT + 1);
        if (data.length > LIMIT) throw new IOException("请选择不超过 16 MiB 的图片。");
        int start = data.length >= 3 && data[0] == (byte)0xef && data[1] == (byte)0xbb
                && data[2] == (byte)0xbf ? 3 : 0;
        while (start < data.length && Character.isWhitespace(data[start])) start++;
        if (start < data.length && data[start] == '<') return vector(data, tint);
        var options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int width = options.outWidth, height = options.outHeight;
        if (width < 1 || height < 1 || width > 16384 || height > 16384 || options.outMimeType == null
                || !Set.of("image/png", "image/webp", "image/jpeg").contains(options.outMimeType))
            throw new IOException("请选择有效的 SVG、PNG、WebP 或 JPEG 图片。");
        if ("image/png".equals(options.outMimeType)) checkPng(data);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(width, height) / options.inSampleSize > 256) options.inSampleSize *= 2;
        Bitmap original = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (original == null) throw new IOException("图片解码失败。");
        float scale = Math.min(1, 128f / Math.max(original.getWidth(), original.getHeight()));
        Bitmap icon = Bitmap.createScaledBitmap(original, Math.max(1, Math.round(original.getWidth() * scale)),
                Math.max(1, Math.round(original.getHeight() * scale)), true);
        try {
            checkVisible(icon);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            if (!icon.compress(Bitmap.CompressFormat.PNG, 100, buffer)) throw new IOException("无法保存图片。");
            return new IconStyles.Image(Base64.getEncoder().encodeToString(buffer.toByteArray()), tint);
        } finally {
            if (icon != original) icon.recycle();
            original.recycle();
        }
    }

    /** Flatten picked artwork once, so the notification shade never has to parse user SVG. */
    public static IconStyles.Image thumbnail(InputStream stream, int maxChars) throws IOException {
        var source = read(stream, false);
        Bitmap bitmap;
        if (source.svg()) {
            bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            SvgIcon.compile(source).draw(new Canvas(bitmap), new RectF(0,0,96,96), Color.WHITE);
        } else {
            byte[] data = Base64.getDecoder().decode(source.encoded());
            bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bitmap == null) throw new IOException("Invalid icon");
        }
        try {
            for (int side = 96; side >= 32; side -= 16) {
                float scale = Math.min(1f, (float) side / Math.max(bitmap.getWidth(), bitmap.getHeight()));
                Bitmap thumb = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                        Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
                try {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    if (!thumb.compress(Bitmap.CompressFormat.PNG, 100, bytes)) throw new IOException("Invalid icon");
                    String png = Base64.getEncoder().encodeToString(bytes.toByteArray());
                    if (png.length() <= maxChars) {
                        checkVisible(thumb);
                        return new IconStyles.Image(png, false);
                    }
                } finally { if (thumb != bitmap) thumb.recycle(); }
            }
            throw new IOException("Icon too large");
        } finally { bitmap.recycle(); }
    }

    // Backup input bypasses the document picker. Only run this probe on its I/O worker.
    public static void checkArtwork(IconStyles.Image image) throws IOException {
        if (image.svg()) {
            checkVector(image);
            return;
        }
        byte[] data = Base64.getDecoder().decode(image.encoded());
        checkPng(data); // Image already enforces the 128px IHDR limit.
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bitmap == null) throw new IOException("无法读取 PNG");
        try { checkVisible(bitmap); } finally { bitmap.recycle(); }
    }

    // Android's decoder can recover a partial bitmap even when the file ends inside IDAT.
    private static void checkPng(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data);
        if (b.remaining() < 8 || b.getLong() != 0x89504E470D0A1A0AL) throw new IOException("PNG 文件头无效");
        CRC32 crc = new CRC32();
        boolean pixels = false;
        while (b.remaining() >= 12) {
            int n = b.getInt();
            if (n < 0 || n > b.remaining() - 8) break;
            crc.reset();
            crc.update(data, b.position(), n + 4);
            int type = b.getInt();
            b.position(b.position() + n);
            if (b.getInt() != (int) crc.getValue()) break;
            if (type == 0x49444154 && n > 0) pixels = true;
            if (type == 0x49454e44 && n == 0 && pixels) return;
        }
        throw new IOException("PNG 数据损坏或不完整");
    }

    private static void checkVisible(Bitmap bitmap) throws IOException {
        int[] row = new int[bitmap.getWidth()];
        for (int y = 0; y < bitmap.getHeight(); y++) {
            bitmap.getPixels(row, 0, row.length, 0, y, row.length, 1);
            for (int color : row) if (Color.alpha(color) > 0) return;
        }
        throw new IOException("图片没有可见图形，请检查画布和路径。");
    }

    private static IconStyles.Image vector(byte[] data, boolean tint) throws IOException {
        if (data.length > 72 * 1024) throw new IOException("SVG 超出单图限制，请精简到 72 KiB 以内。");
        try {
            var image = new IconStyles.Image(SvgIcon.PREFIX + Base64.getEncoder().encodeToString(data), tint);
            checkVector(image);
            return image;
        } catch (RuntimeException | LinkageError invalid) {
            throw new IOException("请使用含画布尺寸的静态 SVG。文字请转为路径，并展开引用、移除外部资源。", invalid);
        }
    }

    private static void checkVector(IconStyles.Image image) throws IOException {
        Bitmap probe = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        try {
            SvgIcon.compile(image).draw(new Canvas(probe), new RectF(0,0,96,96), Color.WHITE);
            checkVisible(probe);
        } finally { probe.recycle(); }
    }
}
