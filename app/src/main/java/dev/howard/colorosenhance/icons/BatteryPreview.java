package dev.howard.colorosenhance.icons;

import android.graphics.Color;
import com.howard.batterypercentweight.TypographySettings;
import java.util.List;

/** Preview-only inputs. Nothing here is written to the preferences or the Android battery service. */
public record BatteryPreview(String title, BatteryState state) {
    public static final List<BatteryPreview> SAMPLES = List.of(
            new BatteryPreview("68% · 普通", BatteryState.of(68, false, false)),
            new BatteryPreview("15% · 低电量", BatteryState.of(15, false, false)),
            new BatteryPreview("86% · 充电", BatteryState.of(86, true, false)),
            new BatteryPreview("42% · 省电", BatteryState.of(42, false, true)),
            new BatteryPreview("99% · 充电", BatteryState.of(99, true, false)),
            new BatteryPreview("100% · 仍在充电", BatteryState.of(100, true, false)),
            new BatteryPreview("100% · 已充满，仍接电", BatteryState.sample("full", 100, false)),
            new BatteryPreview("100% · 已拔电", BatteryState.of(100, false, false)),
            new BatteryPreview("80% · 暂停充电", BatteryState.sample("paused", 80, false)),
            new BatteryPreview("15% · 低电量充电", BatteryState.of(15, true, false)),
            new BatteryPreview("42% · 省电模式充电", BatteryState.of(42, true, true)));

    public static BatteryPreview at(int index) {
        return SAMPLES.get(index >= 0 && index < SAMPLES.size() ? index : 0);
    }

    /** The two backgrounds share a frame time, never each other's ink or transition. */
    public static final class Transition {
        private final BatteryColors.Motion dark = new BatteryColors.Motion();
        private final BatteryColors.Motion light = new BatteryColors.Motion();
        private final TypographySettings settings;
        private IconStyles source;
        private boolean combination;
        BatteryState state;
        IconStyles styles;

        Transition(TypographySettings settings) { this.settings = settings; }

        public boolean advance(BatteryState next, IconStyles config, boolean combo, long now, float scale) {
            if (config != source || combo != combination || !next.equals(state)) {
                source = config;
                combination = combo;
                state = next;
                styles = combo ? IconArtwork.combinationStyles(config, next) : config;
            }
            boolean numbered = BatteryState.numbered(styles, settings);
            dark.update(next, numbered, Color.BLACK, 1, now, scale);
            light.update(next, numbered, Color.WHITE, 0, now, scale);
            return dark.moving() || light.moving();
        }

        BatteryColors.Motion motion(int color) {
            return color == Color.BLACK ? dark : light;
        }
    }
}
