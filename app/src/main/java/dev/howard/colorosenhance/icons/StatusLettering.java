package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.util.LruCache;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Runs are shaped once at a large em size, measured by ink and drawn as text at the final scale. */
final class StatusLettering {
    private final IconArtwork art;
    // Network letters have flat terminals even at heavy weights. Keep rounded
    // digits on a separate face so equal variation axes cannot alias in cache.
    private final Family network = new Family("SFUI-Network.ttf");
    private final Family battery = new Family("SFProRoundedStatusBar.ttf");
    private final LruCache<Key, Line> lines = new LruCache<>(48);
    private final LruCache<String, Run> numbers = new LruCache<>(16);

    StatusLettering(IconArtwork art) { this.art = art; }

    private final class Family {
        private final String asset;
        private ByteBuffer source;
        private boolean attempted;
        private final LruCache<Integer, Typeface> faces = new LruCache<>(12);

        Family(String asset) { this.asset = asset; }

        Typeface get(Context context, int weight, int width) {
            int key = weight * 128 + width;
            Typeface face = faces.get(key);
            if (face != null) return face;
            try {
                if (!attempted) {
                    attempted = true;
                    try (var in = art.open(context, asset)) {
                        if (in != null) {
                            byte[] bytes = in.readAllBytes();
                            source = ByteBuffer.allocateDirect(bytes.length);
                            source.put(bytes).flip();
                        }
                    }
                }
                if (source != null) {
                    Font font = new Font.Builder(source.duplicate())
                            .setFontVariationSettings("'wght' " + weight + ", 'wdth' " + width).build();
                    face = new Typeface.CustomFallbackBuilder(new FontFamily.Builder(font).build())
                            .setStyle(font.getStyle()).build();
                }
            } catch (IOException | RuntimeException | LinkageError unavailable) { /* Use a system face. */ }
            if (face == null) face = Typeface.create(Typeface.DEFAULT, weight, false);
            faces.put(key, face);
            return face;
        }
    }

    Typeface font(Context context, int weight, int width) {
        return network.get(context, weight, width);
    }

    private static final class Run {
        final String text;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        final Rect ink = new Rect();
        Run(String text, Typeface font, float tracking, boolean smallCaps) {
            this.text = text;
            paint.setTypeface(font);
            paint.setTextSize(160);
            paint.setLetterSpacing(tracking);
            if (smallCaps) paint.setFontFeatureSettings("'c2sc' 1");
            paint.getTextBounds(text, 0, text.length(), ink);
            if (ink.isEmpty()) ink.set(0, -120, Math.max(1, Math.round(paint.measureText(text))), 0);
        }
        float width(float h) { return h * ink.width() / ink.height(); }
        void draw(Canvas canvas, int color, float x, float y, float w, float h) {
            int save = canvas.save();
            canvas.translate(x, y);
            canvas.scale(w / ink.width(), h / ink.height());
            paint.setColor(color);
            canvas.drawText(text, -ink.left, -ink.top, paint);
            canvas.restoreToCount(save);
        }
    }

    private record Key(String text, IconStyles.Lettering style) { }
    record Line(Run main, Run suffix, float height, float secondX, float secondY, float secondHeight, float width) {
        void draw(Canvas canvas, RectF box, int color) {
            int saved = canvas.save();
            canvas.translate(box.left, box.top);
            canvas.scale(box.width() / width, box.height() / height);
            main.draw(canvas, color, 0, 0, main.width(height), height);
            if (suffix != null) suffix.draw(canvas, color, secondX, secondY, suffix.width(secondHeight), secondHeight);
            canvas.restoreToCount(saved);
        }
    }
    private static int autoWidth(String label) {
        return switch (label) {
            case "5GA" -> 82;
            case "5G+", "5GE", "5GUC", "5GUW", "4G+", "3G+" -> 86;
            case "1x" -> 90;
            default -> label.length() >= 4 ? 76 : 100;
        };
    }
    Line line(Context context, String label, IconStyles.Lettering style) {
        Key key = new Key(label, style);
        Line line = lines.get(key);
        if (line != null) return line;
        int width = style.width() == 0 ? autoWidth(label) + style.widthAdjustment() : style.width();
        Typeface font = font(context, style.weight(), width);
        String suffix = switch (label) {
            case "5GA", "5GE" -> label.substring(2);
            case "5GUC", "5GUW" -> label.substring(2);
            default -> label.endsWith("++") ? "++" : label.endsWith("+") ? "+" : "";
        };
        String primary = label.substring(0, label.length() - suffix.length());
        float height = 9.5f * style.size() / 100f;
        float tracking = style.spacing() * .25f;
        Run main = new Run(primary, font, tracking * .74f / height, false);
        float x = main.width(height), h = 0, y = 0;
        Run second = null;
        if (!suffix.isEmpty()) {
            boolean plus = suffix.startsWith("+");
            boolean stacked = suffix.equals("UW") || suffix.equals("UC");
            String glyph = stacked ? (suffix.equals("UW") ? "\uf799" : "\uf798") : suffix;
            if (stacked && !main.paint.hasGlyph(glyph)) glyph = suffix;
            second = new Run(glyph, font, 0, suffix.equals("A") || suffix.equals("E"));
            h = height * (stacked ? .95f : plus ? .62f : .70f) * style.suffixSize() / 100f;
            x += Math.max(.15f, height * .055f + tracking);
            y = (height - h) * (plus || stacked ? .5f : 1f) + style.suffixOffset() * .25f;
        }
        line = new Line(main, second, height, x, y, h, x + (second == null ? 0 : second.width(h)));
        lines.put(key, line);
        return line;
    }

    void number(Context context, Canvas canvas, String digits, int color, int weight,
                float centerX, float centerY, float height, float maxWidth) {
        number(context, canvas, digits, color, weight, centerX, centerY, height, maxWidth, BlendMode.SRC_OVER, 93);
    }

    float number(Context context, Canvas canvas, String digits, int color, int weight,
                 float centerX, float centerY, float height, float maxWidth, BlendMode mode, int widthAxis) {
        String key = digits + "/" + weight + "/" + widthAxis;
        Run run = numbers.get(key);
        if (run == null) {
            run = new Run(digits, battery.get(context, weight, widthAxis), 0, false);
            numbers.put(key, run);
        }
        // UIKit's 13-point label is an em size. Explicit user heights are ink heights.
        if (height == 0) height = 13f * run.ink.height() / run.paint.getTextSize();
        float width = Math.min(maxWidth, run.width(height));
        run.paint.setBlendMode(mode);
        run.draw(canvas, color, centerX - width / 2, centerY - height / 2, width, height);
        return width;
    }
}
