package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import androidx.core.graphics.PathParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Each row holds a slot and its independent even-odd path layers in top-left coordinates. */
final class StatusVectors {
    private record Shape(RectF bounds, Path[] paths) { }
    private final Map<String, Shape> shapes = new HashMap<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SymbolMask masks = new SymbolMask();
    private final RectF sosBox = new RectF();
    private boolean loaded;

    private void load(Context context, IconArtwork art) {
        if (loaded) return;
        loaded = true;
        try (var input = art.open(context, "symbols.paths")) {
            if (input == null) return;
            var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII));
            for (String row; (row = reader.readLine()) != null;) {
                var fields = row.split("\\|");
                var paths = new Path[fields.length - 1];
                RectF bounds = new RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
                for (int i = 1; i < fields.length; i++) {
                    Path p = PathParser.createPathFromPathData(fields[i]);
                    if (fields[0].equals("bt_arrows")) {
                        Paint stroke = new Paint();
                        stroke.setStyle(Paint.Style.STROKE);
                        stroke.setStrokeWidth(1);
                        stroke.setStrokeCap(Paint.Cap.ROUND);
                        stroke.setStrokeJoin(Paint.Join.ROUND);
                        Path outline = new Path();
                        stroke.getFillPath(p, outline);
                        // The rounded joins overlap the strokes. Even-odd fill would punch a hole at each tip.
                        p = outline;
                    } else {
                        p.setFillType(Path.FillType.EVEN_ODD);
                    }
                    paths[i - 1] = p;
                    float[] points = p.approximate(.025f);
                    for (int j = 0; j < points.length; j += 3) bounds.union(points[j+1], points[j+2]);
                }
                // Keep the subpixel margins around all three arcs of the 50 x 36 master.
                if (fields[0].equals("wifi") && !bounds.isEmpty()) bounds.set(0, 0, 50, 36);
                if (!bounds.isEmpty()) shapes.put(fields[0], new Shape(bounds, paths));
            }
        } catch (IOException | RuntimeException | LinkageError unavailable) { /* Leave unavailable slots native. */ }
    }

    // CoreGlyphs wifi.exclamationmark has independent curves and a taller ink box.
    // Centre it in the usual Wi-Fi slot without stretching it or shifting neighbours.
    private Shape warningArcs, warningInk;
    private IconArtwork.Mark warning(Shape wifi) {
        float aspect = wifi.bounds.width() / wifi.bounds.height();
        if (warningInk == null) {
            Shape warning = shapes.get("wifi_warning");
            if (warning == null || warning.paths.length != 2) return null;
            RectF view = new RectF(warning.bounds);
            view.inset((view.width() - view.height() * aspect) / 2, 0);
            warningArcs = new Shape(view, new Path[]{warning.paths[0]});
            warningInk = new Shape(view, new Path[]{warning.paths[1]});
        }
        return new IconArtwork.Mark(aspect, 12, (canvas, box, tint) -> {
            int dim = (tint & 0xffffff) | (Math.round(Color.alpha(tint) * .30f) << 24);
            drawPaths(canvas, box, dim, warningArcs, 1, true);
            drawPaths(canvas, box, tint, warningInk, 1, true);
        });
    }

    // V0 @3x cellularbars / cellularbars.short.cellularbars, in a 56 x 39 grid.
    // Centre-line coverage is slightly shorter than the ideal rounded bar.
    private static final float[] SINGLE = {14.65f, 21.55f, 29.45f, 38.15f};
    private static final float[] UPPER = {11.8f, 15.3f, 19.8f, 23.65f};
    private static final float PITCH = 15.29f, BAR = 10;
    private static final int ABSENT = -1, SOS = -2;
    private static int row(String value) {
        return value.equals("sos") ? SOS : value.length() == 1 && value.charAt(0) >= '0'
                && value.charAt(0) <= '4' ? value.charAt(0) - '0' : ABSENT;
    }
    private void sos(Canvas canvas, RectF target, int color, Shape shape, float center, float height) {
        float halfW = height * shape.bounds.width() / shape.bounds.height() * target.width() / 112;
        float halfH = height * target.height() / 78;
        float cy = target.top + center * target.height() / 39;
        sosBox.set(target.centerX() - halfW, cy - halfH, target.centerX() + halfW, cy + halfH);
        drawPaths(canvas, sosBox, color, shape, shape.paths.length, false);
    }
    private void signals(Canvas canvas, RectF target, int color, int upper, int lower, Shape emergency) {
        boolean dual = lower != ABSENT;
        boolean onlySos = upper == SOS && (!dual || lower == SOS);
        if (upper == SOS) sos(canvas, target, color, emergency, onlySos ? 19.5f : 12.25f, onlySos ? 23.5f : 24);
        // Keep the data SIM on top even when the other SIM needs a legible wordmark.
        if (lower == SOS && !onlySos) sos(canvas, target, color, emergency, 31, 15);
        int save = canvas.save();
        canvas.translate(target.left, target.top);
        canvas.scale(target.width() / 56, target.height() / 39);
        paint.setColor(color);
        int lit = Color.alpha(color), dark = Math.round(lit * 64f / 255);
        for (int i = 0; i < 4; i++) {
            float x = .01f + i * PITCH;
            if (upper >= 0) {
                float bottom = lower == SOS ? 20 : dual ? 24.5f : 39;
                float height = lower == SOS ? UPPER[i] * 19.5f / UPPER[3] : (dual ? UPPER : SINGLE)[i];
                paint.setAlpha(i < upper ? lit : dark);
                canvas.drawRoundRect(x, bottom - height, x + BAR, bottom, 5, 5, paint);
            }
            if (lower >= 0) {
                paint.setAlpha(i < lower ? lit : dark);
                canvas.drawCircle(x + BAR / 2, 34, BAR / 2, paint);
            }
        }
        canvas.restoreToCount(save);
    }

    private static void align(Canvas canvas, RectF box, RectF bounds) {
        canvas.translate(box.left, box.top);
        canvas.scale(box.width() / bounds.width(), box.height() / bounds.height());
        canvas.translate(-bounds.left, -bounds.top);
    }

    private void drawPaths(Canvas canvas, RectF box, int tint, Shape shape, int lit, boolean wireless) {
        if (box.isEmpty() || Color.alpha(tint) == 0) return;
        if (masks.draw(canvas, box, tint, shape.bounds, shape.paths, lit, wireless)) return;
        // Oversized previews keep vector precision without allocating large coverage buffers.
        // Use the same layer origin at every opacity, with room for fractional path edges.
        int saved = canvas.saveLayerAlpha(box.left - 1, box.top - 1, box.right + 1,
                box.bottom + 1, Color.alpha(tint));
        try {
            align(canvas, box, shape.bounds);
            paint.setColor(tint | Color.BLACK);
            for (int i = 0; i < shape.paths.length; i++) {
                paint.setAlpha(i < shape.paths.length - lit ? 64 : 255);
                canvas.drawPath(shape.paths[i], paint);
            }
        } finally { canvas.restoreToCount(saved); }
    }

    IconArtwork.Mark mark(Context context, IconArtwork art, String slot, String state) {
        if (IconStyles.noSim(slot))
            return new IconArtwork.Mark(56f / 39, 12, (c, b, tint) -> signals(c, b, tint, ABSENT, 0, null));
        if (slot.equals("mobile") || slot.equals("stacked_mobile")) {
            int split = state.indexOf('-');
            if ((split >= 0) != slot.equals("stacked_mobile")) return null;
            int top = row(split < 0 ? state : state.substring(0, split));
            int bottom = split < 0 ? ABSENT : row(state.substring(split + 1));
            if (top == ABSENT || split >= 0 && bottom == ABSENT) return null;
            boolean needsSos = top == SOS || bottom == SOS;
            if (needsSos) load(context, art);
            boolean mixed = bottom != ABSENT && top != bottom;
            Shape emergency = needsSos ? shapes.get(mixed ? "dual_sos" : "cellular_sos") : null;
            if (needsSos && emergency == null) return null;
            return new IconArtwork.Mark(56f / 39, 12, (c, b, tint) -> signals(c, b, tint, top, bottom, emergency));
        }
        if (slot.equals("volume") && !state.equals("mute") || slot.equals("wifi") && state.isEmpty()) return null;
        load(context, art);
        Shape shape = shapes.get(slot.equals("volume") ? "mute" : slot);
        if (shape == null) return null;
        float height = switch (slot) {
            case "vpn", "alarm_clock", "zen" -> 11;
            case "location", "rotate", "mute", "volume" -> 11.5f;
            default -> 12;
        };
        RectF b = shape.bounds;
        boolean wireless = slot.equals("wifi");
        if (wireless && state.equals("warning")) return warning(shape);
        int lit = wireless ? state.charAt(0) - '0' : shape.paths.length;
        return new IconArtwork.Mark(b.width() / b.height(), height, (canvas, box, tint) -> {
            drawPaths(canvas, box, tint, shape, lit, wireless);
            if (!slot.equals("vpn")) return;
            int saved = canvas.save();
            try {
                align(canvas, box, b);
                art.text.number(context, canvas, "VPN", tint, 680, 30, 14, 15.5f, 47);
            } finally { canvas.restoreToCount(saved); }
        });
    }
}
