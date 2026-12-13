package dev.howard.colorosenhance.icons;

import android.graphics.*;
import android.view.View;
import android.widget.TextView;

import static dev.howard.colorosenhance.icons.IconReflection.read;

/** Draw the OEM reading, without a second traffic sampler or any writes to the OEM TextViews. */
final class SpeedText {
    private SpeedText() {}
    static IconArtwork.Mark preview(SpeedStyle style, int sample) {
        var reading = switch (sample) {
            case 0 -> style.format(0, "0.00", "KB/S");
            case 1 -> style.format(875 * 1024L, "875", "KB/S");
            case 3 -> style.format(125L * 1024 * 1024, "125", "MB/S");
            default -> style.format(1310720, "1.25", "MB/S");
        };
        return mark(style, reading, Typeface.DEFAULT);
    }

    static IconArtwork.Mark live(View host, SpeedStyle style) {
        Object value = read(host, "mSpeed");
        if (!(value instanceof Number speed) || speed.longValue() < 0
                || !(read(host, "mSpeedNumber") instanceof TextView number)
                || !(read(host, "mSpeedUnit") instanceof TextView unit)) return null;
        if (style.units() == SpeedStyle.Units.SYSTEM && number.getText().length() == 0) return null;
        return mark(style, style.format(speed.longValue(), number.getText().toString(), unit.getText().toString()),
                number.getTypeface());
    }

    static int tint(View host, int fallback) {
        return read(host, "mSpeedNumber") instanceof TextView label ? label.getCurrentTextColor() : fallback;
    }

    // NetworkSpeedView normally applies both transforms inside dispatchDraw.
    static boolean transform(View host, Canvas canvas) {
        float appear = read(host,"getAppearAmount") instanceof Number n ? n.floatValue() : 1;
        if (appear <= 0) return false;
        if (appear != 1) canvas.scale(appear, appear, host.getWidth()/2f, host.getHeight()/2f);
        if (read(host,"getTransXForCoord") instanceof Number x) canvas.translate(x.floatValue(), 0);
        return true;
    }

    private static final float EM = 8;
    private static final class Line {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        final String text;
        final float width, top, bottom;
        Line(String text, Typeface family, int weight, int size, boolean number) {
            this.text = text;
            paint.setTypeface(Typeface.create(family, weight, false));
            paint.setTextSize(EM * size / 2f);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFontFeatureSettings("'tnum'");
            Rect ink = new Rect();
            paint.getTextBounds(number ? "0123456789" : text, 0, number ? 10 : text.length(), ink);
            top = ink.top;
            bottom = ink.bottom;
            width = Math.max(paint.measureText(text), number ? paint.measureText("0.00") : 0);
        }
        void draw(Canvas canvas, int color, float center, float baseline) {
            paint.setColor(color);
            canvas.drawText(text, center, baseline, paint);
        }
    }

    static IconArtwork.Mark mark(SpeedStyle style, SpeedStyle.Reading reading, Typeface nativeFace) {
        Typeface family = switch (style.font()) {
            case SYSTEM -> nativeFace == null ? Typeface.DEFAULT : nativeFace;
            case CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.NORMAL);
            case MONO -> Typeface.MONOSPACE;
        };
        var value = new Line(reading.number(), family, style.numberWeight(), style.enabled() ? style.numberSize() : 18, true);
        var unit = reading.unit().isEmpty() ? null :
                new Line(reading.unit(), family, style.unitWeight(), style.enabled() ? style.unitSize() : 12, false);
        boolean single = unit != null && style.layout() == SpeedStyle.Layout.SINGLE;
        float gap = style.gap() * EM / 4;
        float w = unit == null ? value.width : single ? value.width + gap + unit.width : Math.max(value.width, unit.width);
        float top = single ? Math.min(value.top, unit.top) : value.top;
        float baseline = unit == null || single ? 0 : value.bottom + gap - unit.top;
        float bottom = unit == null ? value.bottom : Math.max(value.bottom, baseline + unit.bottom);
        float h = Math.max(EM, bottom - top);
        return new IconArtwork.Mark(w / h, h / EM, (canvas, box, color) -> {
            int save = canvas.save();
            try {
                canvas.translate(box.left, box.top);
                canvas.scale(box.width()/w, box.height()/h);
                value.draw(canvas, color, single ? value.width / 2 : w / 2, -top);
                if (unit != null) unit.draw(canvas, color, single ? w - unit.width / 2 : w / 2, baseline - top);
            } finally { canvas.restoreToCount(save); }
        });
    }
}
