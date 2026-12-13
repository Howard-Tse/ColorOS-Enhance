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
    private final LruCache<IconStyles.Image, Mark> importedVectors = new LruCache<>(16);
    private final StatusVectors vectors = new StatusVectors();
    final StatusLettering text = new StatusLettering(this);
    private final LruCache<String, Mark> symbols = new LruCache<>(64);
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boltBox = new RectF();
    public interface Layer { void draw(Canvas canvas, RectF bounds, int tint); }
    // Only built-in, multi-level symbols expose a separately adjustable dim layer.
    interface LevelLayer extends Layer {
        void draw(Canvas canvas, RectF bounds, int tint, int detail);
        @Override default void draw(Canvas canvas, RectF bounds, int tint) {
            draw(canvas, bounds, tint, 255);
        }
    }
    public record Mark(float aspect, float height, Layer layer) {
        public void draw(Canvas canvas, RectF bounds, int tint) { layer.draw(canvas, bounds, tint); }
        void draw(Canvas canvas, RectF bounds, int tint, int detail) {
            if (layer instanceof LevelLayer levels) levels.draw(canvas, bounds, tint, detail);
            else layer.draw(canvas, bounds, tint);
        }
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final RectF bitmapBox = new RectF();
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
        if (custom == null || custom.svg()) return null;
        Bitmap cached = bitmaps.get(custom);
        if (cached != null) return cached;
        try {
            byte[] data = Base64.getDecoder().decode(custom.encoded());
            cached = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (cached != null) bitmaps.put(custom, cached);
            return cached;
        } catch (RuntimeException unavailable) { return null; }
    }

    private Mark imported(IconStyles.Image custom) {
        if (custom == null) return null;
        if (custom.svg()) {
            Mark result = importedVectors.get(custom);
            if (result == null) {
                try {
                    result = SvgIcon.compile(custom);
                    importedVectors.put(custom, result);
                } catch (RuntimeException | LinkageError invalid) { return null; }
            }
            return result;
        }
        Bitmap image = bitmap(custom);
        return image == null ? null : new Mark(Math.min(3f, (float) image.getWidth() / image.getHeight()),
                12, (c, box, color) -> draw(c, image, box, color, custom));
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
        if (slot.equals("dynamic_info") || slot.equals("battery")) return null;
        if (slot.equals("bluetooth"))
            return forceIos || IconParts.compose(styles, slot, state) ? bluetooth(context, styles, state, percent, dimTransfer) : null;
        Mark imported = imported(styles.image(slot, state));
        if (imported != null) return imported;
        if (!forceIos && !styles.style(slot).ios()) return null;
        if (slot.equals("network")) {
            var line = text.line(context, state, styles.lettering());
            return new Mark(line.width() / line.height(), line.height(), line::draw);
        }
        return symbol(context, slot, state);
    }

    private Mark btPart(Context context, IconStyles styles, String state, String part, String fallback) {
        Mark custom = imported(IconParts.resolve(styles, "bluetooth", state, part));
        return custom != null || fallback == null ? custom : symbol(context, fallback, "default");
    }

    private Mark bluetooth(Context context, IconStyles styles, String state, int percent, boolean dim) {
        var options = styles.bluetooth();
        boolean headset = IconParts.headset(styles, state);
        boolean battery = options.battery() && percent >= 0 && percent <= 100
                && (state.equals("device_power") || state.equals("headphones_power"));
        boolean arrows = !battery && !headset && options.arrows() && !state.equals("idle") && !state.equals("default");
        String headphones = options.airPods() ? "bt_airpods" : "bt_head";
        Mark main = btPart(context, styles, state, "main", headset ? headphones : "bluetooth");
        if (main == null) return null;
        float mainH = headset ? 10 : 12;
        if (!battery && !arrows) return new Mark(main.aspect, mainH, main.layer);
        Mark extra = battery ? btPart(context, styles, state, "shell", "bt_shell")
                : btPart(context, styles, state, "arrows", "bt_arrows");
        Mark fill = battery ? btPart(context, styles, state, "fill", null) : null;
        if (extra == null) return null;
        float mainW = mainH * main.aspect;
        float sideH = battery ? options.size() / 10f : 4.8f;
        float sideW = sideH * (battery ? 11f / 30 : extra.aspect);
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
            int fillColor = options.lowRed() && percent <= 20 ? (alpha << 24) | 0xff453a : color;
            float top = box.bottom - (3 + 21*percent/100f)*sy;
            box.set(box.left + 3*sx, box.top + 6*sy, box.right - 3*sx, box.bottom - 3*sy);
            if (fill == null) {
                body.setColor(fillColor);
                canvas.drawRoundRect(box.left, top, box.right, box.bottom, sx, sy, body);
            } else {
                int save = canvas.save();
                try {
                    canvas.clipRect(box.left, top, box.right, box.bottom);
                    fill.draw(canvas, box, fillColor);
                } finally { canvas.restoreToCount(save); }
            }
        });
    }

    public void draw(Canvas canvas, Bitmap bitmap, RectF target, int color, IconStyles.Image custom) {
        float scale = Math.min(target.width() / bitmap.getWidth(), target.height() / bitmap.getHeight());
        float w = bitmap.getWidth() * scale / 2, h = bitmap.getHeight() * scale / 2;
        bitmapBox.set(target.centerX() - w, target.centerY() - h, target.centerX() + w, target.centerY() + h);
        if (color != lastTint || tint == null) {
            lastTint = color;
            tint = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
        paint.setColorFilter(custom == null || custom.tint() ? tint : null);
        paint.setColor(Color.WHITE);
        if (custom != null && !custom.tint()) paint.setAlpha(Color.alpha(color));
        canvas.drawBitmap(bitmap, null, bitmapBox, paint);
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
            int level = switch (power) { case 1 -> 15; case 2 -> 86; case 3 -> 42; case 4 -> 100; default -> 68; };
            var config = IconParts.compose(styles, "battery", IconStyles.powerState(level, power == 2 || power == 4, power == 3))
                    ? styles : styles.withStyle("battery", styles.style("battery").ios(true)).flag(IconStyles.Flag.NUMBER, true);
            battery(context, canvas, config, c.rect(), color, level, power == 2 || power == 4, power == 3, settings);
        } finally { canvas.restoreToCount(save); }
    }

    // The lock screen and shade may redraw on each frame of a tint transition.
    // Resolve and decode assets only when a style or power state changes.
    private record BatteryParts(Mark shell, Mark fill, Mark track, Mark bolt, float left, float right) {}
    private final LruCache<IconStyles.Image, RectF> cellExtents = new LruCache<>(8);

    // A shell often needs transparent margins around the texture. Include those
    // margins in placement, never in the percentage. Only measure on a cache miss.
    private RectF cellExtent(IconStyles.Image key, Mark texture) {
        RectF cached = cellExtents.get(key);
        if (cached != null) return cached;
        int scale = 8, width = 32 * scale, height = 15 * scale;
        Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            texture.draw(new Canvas(mask), new RectF(0,0,width,height), Color.WHITE);
            int limit = 29 * scale, left = limit, right = 0;
            int[] row = new int[limit];
            for (int y = 0; y < height; y++) {
                mask.getPixels(row,0,limit,0,y,limit,1);
                for (int x = 0; x < limit; x++) {
                    if (Color.alpha(row[x]) == 0) continue;
                    left = Math.min(left, x);
                    right = Math.max(right, x + 1);
                }
            }
            RectF result = left < right ? new RectF((float)left/scale,0,(float)right/scale,15) : new RectF();
            cellExtents.put(key, result);
            return result;
        } finally { mask.recycle(); }
    }
    private IconStyles batteryStyle;
    private String batteryState;
    private BatteryParts layers;
    private BatteryParts batteryParts(IconStyles styles, String state) {
        if (batteryStyle != styles || !state.equals(batteryState)) {
            if (!IconParts.compose(styles, "battery", state)) return null;
            var fill = IconParts.resolve(styles, "battery", state, "fill");
            Mark paint = imported(fill);
            RectF visible = paint == null ? null : cellExtent(fill, paint);
            if (visible != null && visible.isEmpty()) paint = null;
            // A full-colour texture must not colour the empty part of the battery.
            Mark track = fill != null && !fill.tint() ? imported(fill.withTint(true)) : paint;
            layers = new BatteryParts(imported(IconParts.resolve(styles, "battery", state, "shell")),
                    paint, track, imported(styles.image("battery", "bolt")),
                    paint == null ? 0 : visible.left, paint == null ? 29 : visible.right);
            batteryStyle = styles;
            batteryState = state;
        }
        return layers;
    }

    public boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color,
                           int percent, boolean charging, boolean saver, TypographySettings settings) {
        return battery(context, canvas, styles, target, color, percent, charging, saver, settings, null);
    }

    boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color,
                    int percent, boolean charging, boolean saver, TypographySettings settings, BatteryColors colors) {
        return battery(context, canvas, styles, target, color, percent, charging, saver, settings, colors, 255);
    }

    boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color,
                    int percent, boolean charging, boolean saver, TypographySettings settings, BatteryColors colors,
                    int detail) {
        if (percent < 0 || percent > 100) return false;
        String state = IconStyles.powerState(percent, charging, saver);
        BatteryParts parts = batteryParts(styles, state);
        if (parts == null) return false;
        boolean numbered = styles.has(IconStyles.Flag.NUMBER) && !settings.hidesInsideText();
        if (colors == null) colors = BatteryColors.resolve(state, color, BatteryColors.inferredDark(color));
        // Confine destination-out to this icon. A partially transparent row needs
        // the same isolation on software canvases; RenderNode applies its own alpha.
        int alpha = Color.alpha(color);
        int layer = alpha < 255 ? canvas.saveLayerAlpha(target, alpha)
                : numbered && Color.alpha(colors.digits()) < 255 ? canvas.saveLayer(target, null) : -1;
        try {
            drawBattery(context, canvas, target, color | Color.BLACK, percent, settings, numbered, colors, detail, parts);
        } finally {
            if (layer >= 0) canvas.restoreToCount(layer);
        }
        return true;
    }

    private void drawBattery(Context context, Canvas canvas, RectF target, int ink, int percent,
                             TypographySettings settings, boolean numbered, BatteryColors colors, int detail, BatteryParts parts) {
        int track = percent == 100 ? colors.fill() : LockscreenInk.track(colors, detail);
        float boundary = parts.left + (parts.right - parts.left) * percent / 100;
        if (parts.fill != null) {
            // Shell and full texture share the 32 x 15 artboard, including the cap.
            // Reveal the visible portion without rescaling the texture.
            int mask = canvas.save();
            try {
                float edge = target.left + target.width() * 29 / 32;
                canvas.clipRect(target.left, target.top, edge, target.bottom);
                if (percent < 100 && parts.track != null) parts.track.draw(canvas, target, track);
                if (percent > 0) {
                    canvas.clipRect(target.left, target.top, target.left + target.width()*boundary/32, target.bottom);
                    parts.fill.draw(canvas, target, colors.fill());
                }
            } finally { canvas.restoreToCount(mask); }
        }
        int save = canvas.save();
        try {
            canvas.translate(target.left, target.top);
            canvas.scale(target.width() / 32, target.height() / 15);
            body.setColor(track);
            if (parts.shell == null) canvas.drawPath(terminal, body);
            if (clip.isEmpty()) clip.addRoundRect(0, 0, 29, 15, 5.65f, 5.65f, Path.Direction.CW);
            if (parts.fill == null && percent < 100) {
                canvas.drawPath(clip, body);
            }
            if (parts.fill == null && percent > 0) {
                body.setColor(colors.fill());
                int clipped = canvas.save();
                canvas.clipRect(0, 0, boundary, 15);
                canvas.drawPath(clip, body);
                canvas.restoreToCount(clipped);
            }
        } finally { canvas.restoreToCount(save); }
        if (parts.shell != null) parts.shell.draw(canvas, target, ink);
        if (numbered) {
            save = canvas.save();
            try {
                canvas.translate(target.left, target.top);
                canvas.scale(target.width() / 32, target.height() / 15);
                float height = settings.appliesTextSize() ? settings.textSizeTenthsDp() / 10f : 10;
                float dx = settings.appliesHorizontalOffset() ? settings.horizontalOffsetTenthsDp() / 8f : 0;
                float dy = settings.appliesVerticalOffset() ? settings.verticalOffsetTenthsDp() / 8f : 0;
                int weight = settings.appliesWeight() ? settings.weight() : 790;
                canvas.clipPath(clip);
                // During a dissolve replace the glyph's coverage with partially
                // opaque ink. A source-over fade would leave the fill behind it.
                int digit = colors.digits();
                BlendMode blend = switch (Color.alpha(digit)) {
                    case 0 -> BlendMode.DST_OUT;
                    case 255 -> BlendMode.SRC_OVER;
                    default -> BlendMode.SRC;
                };
                text.number(context, canvas, Integer.toString(percent),
                        blend == BlendMode.DST_OUT ? Color.WHITE : digit, weight,
                        14.5f - 3.7f * colors.bolt() + dx, 7.5f + dy, height,
                        24 - 7.25f * colors.bolt(), blend);
            } finally { canvas.restoreToCount(save); }
        }
        if (colors.bolt() > 0) {
            Mark bolt = parts.bolt != null ? parts.bolt : symbol(context, "bolt", "default");
            if (bolt != null) {
                // Resolve the symbol at screen size outside the battery's 32 x 15 design grid.
                float x = numbered ? 23.3f : 14.5f;
                // The iOS 27 reference leaves about 2.75 units above and below the bolt.
                float cx = target.left + target.width() * x / 32;
                float halfH = target.height() * 4.75f / 15;
                float halfW = Math.min(halfH * bolt.aspect, target.width() * (numbered ? 4 : 12) / 32);
                boltBox.set(cx - halfW, target.centerY() - halfH, cx + halfW, target.centerY() + halfH);
                int boltInk = numbered ? Color.WHITE : ink;
                bolt.draw(canvas, boltBox, (boltInk & 0xffffff) | (Math.round(255 * colors.bolt()) << 24));
            }
        }
    }
}
