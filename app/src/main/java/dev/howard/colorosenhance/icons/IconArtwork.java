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

    // SystemStatusUI size 13, scaled as one 32 × 15 unit. The terminal is a circular segment.
    private static final float RADIUS = 15f / 3.125f;
    private static final float NUMBER_SCALE = .7f * 13 / 11.5f;
    private static final float PLAIN_SCALE = 15 / 11.5f;
    private static Path batteryTerminal() {
        Path cap = new Path();
        float angle = (float) Math.toDegrees(Math.acos((3 - 1.75f) / 3));
        cap.addArc(26, 4.5f, 32, 10.5f, -angle, 2 * angle);
        cap.close();
        return cap;
    }

    // With no label the bolt has a transparent gutter cut out of the cell.
    private final Path boltMask = androidx.core.graphics.PathParser.createPathFromPathData(
            "M27.83 -2.5H20.17L17.29 .95L2.35 18.93C1.58 19.86 1.19 20.89 1.19 21.99"
            + "C1.19 24.37 3.09 26.24 5.52 26.24H10.38L4.18 42.5H11.83L14.71 39.05L29.65 21.07"
            + "C30.42 20.14 30.81 19.12 30.81 18.02C30.81 15.64 28.91 13.77 26.48 13.77H21.62Z");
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
        preview(context, canvas, styles, settings, x, y, density, color, sample, link,
                BatteryPreview.at(power).state(), null, "", "");
    }

    void preview(Context context, Canvas canvas, IconStyles styles, TypographySettings settings,
                 float x, float y, float density, int color, SignalPreview sample, String link,
                 BatteryState power, BatteryColors.Motion motion, String selected, String state) {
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
            battery(context, canvas, combinationStyles(styles, power), c.rect(), color, power, settings, motion, 255);
        } finally { canvas.restoreToCount(save); }
    }

    static IconStyles combinationStyles(IconStyles styles, BatteryState power) {
        return IconParts.compose(styles, "battery", power.artwork()) ? styles
                : styles.withStyle("battery", styles.style("battery").ios(true)).flag(IconStyles.Flag.NUMBER, true);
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
        return battery(context, canvas, styles, target, color, BatteryState.of(percent, charging, saver), settings,
                colors, percent, colors == null ? 0 : colors.bolt(), detail);
    }

    boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color, BatteryState power,
                    TypographySettings settings, BatteryColors.Motion motion, int detail) {
        return battery(context, canvas, styles, target, color, power, settings,
                motion == null ? null : motion.colors(), motion == null ? power.level() : motion.level(),
                motion == null ? 0 : motion.position(), detail);
    }

    private boolean battery(Context context, Canvas canvas, IconStyles styles, RectF target, int color, BatteryState power,
                            TypographySettings settings, BatteryColors colors, float level, float position, int detail) {
        if (power.level() < 0 || power.level() > 100 || target.isEmpty()) return false;
        BatteryParts parts = batteryParts(styles, power.artwork());
        if (parts == null) return false;
        boolean numbered = BatteryState.numbered(styles, settings);
        if (colors == null) {
            colors = BatteryColors.resolve(power, numbered, color, BatteryColors.inferredDark(color));
            position = colors.bolt();
        }
        // Confine destination-out to this icon. A partially transparent row needs
        // the same isolation on software canvases; RenderNode applies its own alpha.
        int alpha = Color.alpha(color);
        boolean cutout = numbered ? Color.alpha(colors.digits()) < 255 : colors.bolt() > 0 && parts.bolt == null;
        int layer = alpha < 255 ? canvas.saveLayerAlpha(target, alpha) : cutout ? canvas.saveLayer(target, null) : -1;
        try {
            drawBattery(context, canvas, target, color | Color.BLACK, power, settings, numbered, colors, detail,
                    parts, level, position);
        } finally {
            if (layer >= 0) canvas.restoreToCount(layer);
        }
        return true;
    }

    private void drawBattery(Context context, Canvas canvas, RectF target, int ink, BatteryState power,
                             TypographySettings settings, boolean numbered, BatteryColors colors, int detail,
                             BatteryParts parts, float level, float position) {
        int track = level >= 99.5f ? colors.fill() : LockscreenInk.track(colors, detail);
        float boundary = parts.left + (parts.right - parts.left) * level / 100;
        if (parts.fill != null) {
            // Shell and full texture share the 32 x 15 artboard, including the cap.
            // Reveal the visible portion without rescaling the texture.
            int mask = canvas.save();
            try {
                float edge = target.left + target.width() * 29 / 32;
                canvas.clipRect(target.left, target.top, edge, target.bottom);
                if (level < 100 && parts.track != null) parts.track.draw(canvas, target, track);
                if (level > 0) {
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
            if (clip.isEmpty()) clip.addRoundRect(0, 0, 29, 15, RADIUS, RADIUS, Path.Direction.CW);
            if (parts.fill == null && level < 100) canvas.drawPath(clip, body);
            if (parts.fill == null && level > 0) {
                body.setColor(colors.fill());
                int clipped = canvas.save();
                float unit = target.width() / 32;
                float edge = level >= 99.5f ? 29 : Math.max(1, Math.round(boundary * unit) / unit);
                canvas.clipRect(0, 0, edge, 15);
                canvas.drawPath(clip, body);
                canvas.restoreToCount(clipped);
            }
        } finally { canvas.restoreToCount(save); }
        if (parts.shell != null) parts.shell.draw(canvas, target, ink);
        float boltCenter = 14.5f;
        float digitRight = 0;
        if (numbered) {
            save = canvas.save();
            try {
                canvas.translate(target.left, target.top);
                canvas.scale(target.width() / 32, target.height() / 15);
                float height = settings.appliesTextSize() ? settings.textSizeTenthsDp() / 10f : 0;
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
                float pixel = 32 / target.width();
                float shift = power.level() == 100 ? pixel : position * (1.25f + pixel + 16f/9 * NUMBER_SCALE);
                boolean narrow = power.level() == 100 || power.charge() != BatteryState.Charge.UNPLUGGED;
                float width = text.number(context, canvas, Integer.toString(power.level()),
                        blend == BlendMode.DST_OUT ? Color.WHITE : digit, weight,
                        14.5f - shift + dx, 7.5f + dy, height, 24 - 7.25f * position, blend, narrow ? 80 : 100);
                digitRight = 14.5f - shift + width / 2;
                boltCenter += Math.min(8.6f, width / 2 + .7f);
            } finally { canvas.restoreToCount(save); }
        }
        if (colors.bolt() <= 0) return;
        Mark bolt = parts.bolt != null ? parts.bolt : symbol(context, "bolt", "default");
        if (bolt == null) return;
        float scale = (.75f * PLAIN_SCALE + ((numbered ? NUMBER_SCALE : PLAIN_SCALE) - .75f * PLAIN_SCALE)
                * colors.bolt()) / 3;
        float unit = target.width() / 32;
        float halfH = target.height() * 17.8f * scale / 15;
        float halfW = Math.min(halfH * bolt.aspect, unit * (numbered ? 4 : 12));
        if (numbered) {
            // The label recenters before the outgoing bolt has faded. Keep the remaining
            // bolt in the gap to its right, including on a reversal mid-transition.
            float left = digitRight + .35f;
            float fit = Math.min(1f, (28.65f - left) * unit / (2 * halfW));
            halfW *= fit;
            halfH *= fit;
            boltCenter = Math.max(boltCenter, left + halfW / unit);
        }
        float cx = target.left + unit * boltCenter;
        if (!numbered && parts.bolt == null) {
            save = canvas.save();
            try {
                canvas.translate(cx, target.centerY());
                canvas.scale(target.width() / 32 * scale, target.height() / 15 * scale);
                canvas.translate(-16, -20);
                body.setBlendMode(BlendMode.DST_OUT);
                body.setColor(Color.WHITE);
                body.setAlpha(Math.round(colors.bolt() * 255));
                canvas.drawPath(boltMask, body);
            } finally {
                body.setBlendMode(BlendMode.SRC_OVER);
                canvas.restoreToCount(save);
            }
        }
        boltBox.set(cx - halfW, target.centerY() - halfH, cx + halfW, target.centerY() + halfH);
        int opacity = Math.round(Color.alpha(colors.boltInk()) * colors.bolt());
        bolt.draw(canvas, boltBox, (colors.boltInk() & 0xffffff) | (opacity << 24));
    }
}
