package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.graphics.*;
import android.util.LruCache;
import com.howard.batterypercentweight.TypographySettings;
import dev.howard.colorosenhance.BuildConfig;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.zip.ZipFile;

/** Shared renderer for the editor preview and SystemUI. Never installs module resource IDs in SystemUI. */
public final class IconArtwork {
    private final String apk;
    private AssetManager assets;
    private ZipFile archive;
    private final LruCache<IconStyles.Image, Bitmap> bitmaps = new LruCache<>(24);
    private final StatusVectors vectors = new StatusVectors();
    final StatusLettering text = new StatusLettering(this);
    private final LruCache<String, Mark> symbols = new LruCache<>(64);
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boltBox = new RectF();
    public interface Layer { void draw(Canvas canvas, RectF bounds, int tint); }
    public record Mark(float aspect, float height, Layer layer) {
        public void draw(Canvas canvas, RectF bounds, int tint) { layer.draw(canvas, bounds, tint); }
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Path clip = new Path();
    private final Path terminal = batteryTerminal();

    // The inner edge is nearly flat. The outer edge follows a half ellipse.
    private static Path batteryTerminal() {
        Path cap = new Path();
        cap.moveTo(30, 5.35f);
        cap.quadTo(30, 5, 30.32f, 5.07f);
        cap.cubicTo(31.31f, 5.29f, 32, 6.28f, 32, 7.5f);
        cap.cubicTo(32, 8.72f, 31.31f, 9.71f, 30.32f, 9.93f);
        cap.quadTo(30, 10, 30, 9.65f);
        cap.close();
        return cap;
    }
    private int lastTint;
    private ColorFilter tint;

    public IconArtwork(String apk) { this.apk = apk; }

    InputStream open(Context context, String name) throws IOException {
        if (assets == null && archive == null) {
            try {
                assets = context.getPackageName().equals(BuildConfig.APPLICATION_ID) ? context.getAssets()
                        : context.createPackageContext(BuildConfig.APPLICATION_ID, 0).getAssets();
            } catch (PackageManager.NameNotFoundException | SecurityException missing) {
                if (apk == null) return null;
                archive = new ZipFile(apk);
            }
        }
        String path = "statusbar/" + name;
        if (assets != null) return assets.open(path);
        var entry = archive.getEntry("assets/" + path);
        return entry == null ? null : archive.getInputStream(entry);
    }

    Bitmap bitmap(IconStyles.Image custom) {
        if (custom == null) return null;
        Bitmap cached = bitmaps.get(custom);
        if (cached != null) return cached;
        try {
            byte[] data = Base64.getDecoder().decode(custom.png());
            cached = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (cached != null) bitmaps.put(custom, cached);
            return cached;
        } catch (RuntimeException unavailable) { return null; }
    }

    private Mark symbol(Context context, String slot, String state) {
        String key = slot + "/" + state;
        Mark result = symbols.get(key);
        if (result == null) {
            result = vectors.mark(context, this, slot, state);
            if (result != null) symbols.put(key, result);
        }
        return result;
    }

    public Mark mark(Context context, IconStyles styles, String slot, String state, boolean forceIos) {
        return mark(context, styles, slot, state, forceIos, 72, false);
    }

    public Mark mark(Context context, IconStyles styles, String slot, String state, boolean forceIos,
                     int percent, boolean dimTransfer) {
        IconStyles.Image custom = styles.image(slot, state);
        if (custom == null && slot.equals("bluetooth")) custom = styles.image(slot, "default");
        IconStyles.Image selected = custom;
        Bitmap image = bitmap(custom);
        if (image != null) return new Mark(Math.min(3f, (float) image.getWidth() / image.getHeight()),
                12, (c, box, color) -> draw(c, image, box, color, selected));
        if (!forceIos && !styles.style(slot).ios()) return null;
        if (slot.equals("bluetooth")) return bluetooth(context, styles.bluetooth(), state, percent, dimTransfer);
        if (slot.equals("network")) {
            var line = text.line(context, state, styles.lettering());
            return new Mark(line.width() / line.height(), line.height(), line::draw);
        }
        return symbol(context, slot, state);
    }

    private Mark bluetooth(Context context, IconStyles.Bluetooth options, String state, int percent, boolean dim) {
        boolean headset = options.headphones() && (state.equals("headphones") || state.equals("headphones_power"));
        boolean battery = options.battery() && percent >= 0 && percent <= 100
                && (state.equals("device_power") || state.equals("headphones_power"));
        boolean arrows = !battery && !headset && options.arrows() && !state.equals("idle") && !state.equals("default");
        String headphones = options.airPods() ? "bt_airpods" : "bt_head";
        Mark main = symbol(context, headset ? headphones : "bluetooth", "default");
        if (main == null) return null;
        float mainH = headset ? 10 : 12;
        if (!battery && !arrows) return new Mark(main.aspect, mainH, main.layer);
        Mark extra = symbol(context, battery ? "bt_shell" : "bt_arrows", "default");
        if (extra == null) return null;
        float mainW = mainH * main.aspect;
        float sideH = battery ? options.size() / 10f : 4.8f;
        float sideW = sideH * extra.aspect;
        float width = mainW + options.gapQuarters() / 4f + sideW;
        float height = Math.max(mainH, sideH);
        boolean pulse = arrows && state.equals("transfer") && options.animate() && dim;
        return new Mark(width / height, height, (canvas, target, color) -> {
            float scale = target.width() / width;
            float mid = target.centerY(), halfH = scale * mainH / 2;
            box.set(target.left, mid - halfH, target.left + mainW * scale, mid + halfH);
            main.draw(canvas, box, color);
            halfH = scale * sideH / 2;
            box.set(target.right - sideW * scale, mid - halfH, target.right, mid + halfH);
            int alpha = Color.alpha(color);
            float opacity = battery ? .56f : pulse ? .3f : 1;
            extra.draw(canvas, box, (color & 0xffffff) | (Math.round(alpha * opacity) << 24));
            if (!battery || percent == 0) return;
            // The 11 x 30 headset battery has a 5 x 21 interior at (3, 6).
            float sx = box.width() / 11, sy = box.height() / 30;
            body.setColor(options.lowRed() && percent <= 20 ? (alpha << 24) | 0xff453a : color);
            canvas.drawRoundRect(box.left + 3*sx, box.bottom - (3 + 21*percent/100f)*sy,
                    box.right - 3*sx, box.bottom - 3*sy, sx, sy, body);
        });
    }

    public void draw(Canvas canvas, Bitmap bitmap, RectF target, int color, IconStyles.Image custom) {
        float scale = Math.min(target.width() / bitmap.getWidth(), target.height() / bitmap.getHeight());
        float w = bitmap.getWidth() * scale / 2, h = bitmap.getHeight() * scale / 2;
        box.set(target.centerX() - w, target.centerY() - h, target.centerX() + w, target.centerY() + h);
        if (color != lastTint || tint == null) {
            lastTint = color;
            tint = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
        paint.setColorFilter(custom == null || custom.tint() ? tint : null);
        paint.setColor(Color.WHITE);
        if (custom != null && !custom.tint()) paint.setAlpha(Color.alpha(color));
        canvas.drawBitmap(bitmap, null, box, paint);
        paint.setColorFilter(null);
    }

    public enum SignalPreview {
        SINGLE("单卡", "mobile", "4", true),
        DUAL("双卡", "stacked_mobile", "4-3", true),
        ZERO("单卡 · 0 格", "mobile", "0", true),
        LOST("单卡 · 无服务或正在搜索", "mobile", "0", false),
        EMPTY("无 SIM 卡", "nosim_all", "default", false),
        EMERGENCY("单卡 · 仅限紧急呼叫", "mobile", "sos", false),
        DATA_LOST("双卡 · 数据卡无服务", "stacked_mobile", "0-3", false),
        OTHER_LOST("双卡 · 另一张卡无服务", "stacked_mobile", "4-0", true),
        BOTH_LOST("双卡 · 均无服务", "stacked_mobile", "0-0", false),
        DATA_SOS("双卡 · 数据卡仅限紧急呼叫", "stacked_mobile", "sos-3", false),
        OTHER_SOS("双卡 · 另一张卡仅限紧急呼叫", "stacked_mobile", "4-sos", true),
        AIRPLANE("飞行模式", "airplane", "default", false);

        public final String title;
        final String slot, state;
        final boolean showType;
        SignalPreview(String title, String slot, String state, boolean showType) {
            this.title = title;
            this.slot = slot;
            this.state = state;
            this.showType = showType;
        }
    }
    public void preview(Context context, Canvas canvas, IconStyles styles, TypographySettings settings,
                        float x, float y, float density, int color, SignalPreview sample, String link, int power) {
        preview(context, canvas, styles, settings, x, y, density, color, sample, link, power, "", "");
    }

    void preview(Context context, Canvas canvas, IconStyles styles, TypographySettings settings,
                 float x, float y, float density, int color, SignalPreview sample, String link, int power,
                 String selected, String state) {
        String signal = sample.slot;
        boolean wifi = link.startsWith("Wi-Fi");
        String network = wifi ? "wifi" : "network";
        String bars = signal.equals(selected) ? state : sample.state;
        String key = network.equals(selected) ? state : wifi ? (link.equals("Wi-Fi") ? "3" : "warning") : link;
        Mark first = mark(context, styles, signal, bars, true);
        Mark second = wifi || sample.showType && !bars.startsWith("sos") ? mark(context, styles, network, key, true) : null;
        if (first == null) return;
        var a = StatusIconPainter.padded(first.height * density * first.aspect, first.height * density,
                0, density, styles.style(signal), 0, 4, styles.halfGap());
        var b = second == null ? null : StatusIconPainter.padded(second.height * density * second.aspect, second.height * density,
                0, density, styles.style(network), a.extent(), styles.halfGap(), styles.halfGap());
        int start = a.extent() + (b == null ? 0 : b.extent());
        var c = StatusIconPainter.padded(25.6f * density, 12 * density, 0, density, styles.style("battery"),
                start, styles.halfGap(), 0);
        int save = canvas.save();
        try {
            int width = start + c.extent();
            float fit = Math.min(1f, (2 * x - density * 2) / width);
            canvas.translate(x - width * fit / 2, y);
            canvas.scale(fit, fit);
            first.draw(canvas, a.rect(), color);
            if (second != null) second.draw(canvas, b.rect(), color);
            var config = styles.style("battery").ios() ? styles :
                    styles.withStyle("battery", styles.style("battery").ios(true)).flag(IconStyles.Flag.NUMBER, true);
            int level = switch (power) { case 1 -> 15; case 2 -> 86; case 3 -> 42; case 4 -> 100; default -> 68; };
            battery(context, canvas, config, c.rect(), color, level, power == 2 || power == 4, power == 3, settings);
        } finally { canvas.restoreToCount(save); }
    }

    public boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color,
                           int percent, boolean charging, boolean saver, TypographySettings settings) {
        if (percent < 0 || percent > 100) return false;
        String state = IconStyles.powerState(percent, charging, saver);
        var custom = styles.image("battery", state);
        Bitmap bitmap = bitmap(custom);
        if (bitmap != null) {
            draw(canvas, bitmap, target, color, custom);
            return true;
        }
        if (!styles.style("battery").ios()) return false;
        // Composite overlapping layers once, including fixed charging colors and
        // the digits. The hardware path normally delegates this to its RenderNode.
        if (Color.alpha(color) != 255) {
            int layer = canvas.saveLayerAlpha(target, Color.alpha(color));
            try {
                return battery(context, canvas, styles, target, color | Color.BLACK, percent, charging, saver, settings);
            } finally { canvas.restoreToCount(layer); }
        }
        boolean numbered = styles.has(IconStyles.Flag.NUMBER) && !settings.hidesInsideText();
        boolean light = Color.luminance(color | Color.BLACK) > .5f;
        int fill = switch (state) {
            case "charging" -> 0xff30d158;
            case "lowpower" -> 0xffffcc00;
            case "low" -> 0xffff453a;
            default -> color;
        };
        int digit = light || saver && !charging ? 0xff080808 : Color.WHITE;
        int save = canvas.save();
        try {
            canvas.translate(target.left, target.top);
            canvas.scale(target.width() / 32, target.height() / 15);
            // Match the numbered track, including when the fill reaches 100%.
            // The caller already applies the status bar's opacity to the whole icon.
            int track = light ? 0xff909092 : 0xff858588;
            body.setColor(numbered ? track : (color & 0xffffff) | 0x8c000000);
            canvas.drawPath(terminal, body);
            // Both modes use the same borderless silhouette and charge scale.
            // Keep enough contrast for digits on the unfilled part.
            float radius = 5.65f;
            clip.rewind();
            clip.addRoundRect(0, 0, 29, 15, radius, radius, Path.Direction.CW);
            if (percent < 100) {
                body.setColor(numbered ? track : (color & 0xffffff) | 0x55000000);
                canvas.drawPath(clip, body);
            }
            if (percent > 0) {
                body.setColor(fill);
                int clipped = canvas.save();
                canvas.clipRect(0, 0, 29f * percent / 100, 15);
                canvas.drawPath(clip, body);
                canvas.restoreToCount(clipped);
            }
            if (numbered) {
                float height = settings.appliesTextSize() ? settings.textSizeTenthsDp() / 10f : 10;
                float dx = settings.appliesHorizontalOffset() ? settings.horizontalOffsetTenthsDp() / 8f : 0;
                float dy = settings.appliesVerticalOffset() ? settings.verticalOffsetTenthsDp() / 8f : 0;
                int weight = settings.appliesWeight() ? settings.weight() : 790;
                int inner = canvas.save();
                canvas.clipPath(clip);
                text.number(context, canvas, Integer.toString(percent), digit, weight, (charging ? 10.8f : 14.5f) + dx,
                        7.5f + dy, height, charging ? 16.75f : 24);
                canvas.restoreToCount(inner);
            }
        } finally { canvas.restoreToCount(save); }
        if (charging) {
            Mark bolt = symbol(context, "bolt", "default");
            if (bolt != null) {
                // Resolve the symbol at screen size outside the battery's 32 x 15 design grid.
                float x = numbered ? 23.3f : 14.5f;
                // The iOS 27 reference leaves about 2.75 units above and below the bolt.
                float cx = target.left + target.width() * x / 32;
                float halfH = target.height() * 4.75f / 15;
                float halfW = halfH * bolt.aspect;
                boltBox.set(cx - halfW, target.centerY() - halfH, cx + halfW, target.centerY() + halfH);
                bolt.draw(canvas, boltBox, numbered ? digit : color);
            }
        }
        return true;
    }
}
