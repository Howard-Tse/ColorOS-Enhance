package dev.howard.colorosenhance.icons;

import android.content.Intent;
import android.os.BatteryManager;
import com.howard.batterypercentweight.TypographySettings;

/** The colour, accessory artwork and lightning indicator have independent rules. */
public record BatteryState(int level, Charge charge, boolean saver) {
    public enum Charge { UNPLUGGED, CHARGING, FULL, PAUSED }

    static final BatteryState UNKNOWN = new BatteryState(-1, Charge.UNPLUGGED, false);

    static BatteryState read(Intent intent, BatteryState previous, boolean saver) {
        if (!Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction()))
            return new BatteryState(previous.level, previous.charge, saver);
        int value = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (value < 0 || scale <= 0 || !intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true))
            return UNKNOWN;
        int level = Math.min(100, Math.round(value * 100f / scale));
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        // Some vendor broadcasts omit the plug field. Explicit removal wins even over a stale FULL.
        Charge charge = plugged == 0 ? Charge.UNPLUGGED : switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING -> Charge.CHARGING;
            case BatteryManager.BATTERY_STATUS_FULL -> Charge.FULL;
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING -> plugged <= 0 ? Charge.UNPLUGGED
                    : level == 100 ? Charge.FULL : Charge.PAUSED;
            default -> Charge.UNPLUGGED;
        };
        return new BatteryState(level, charge, saver);
    }

    static BatteryState of(int level, boolean charging, boolean saver) {
        return new BatteryState(level, charging ? Charge.CHARGING : Charge.UNPLUGGED, saver);
    }

    public static BatteryState sample(String state, int level, boolean saver) {
        int percent = Math.clamp(level, 0, 100);
        return switch (state) {
            case "low" -> of(Math.min(20, percent), false, false);
            case "lowpower" -> of(percent, false, true);
            case "charging" -> of(percent, true, saver);
            case "full" -> new BatteryState(100, Charge.FULL, saver);
            case "paused" -> new BatteryState(percent, Charge.PAUSED, saver);
            default -> of(Math.max(21, percent), false, false);
        };
    }

    // Keep existing charging artwork even when the fill changes to red or yellow.
    public String artwork() {
        return switch (charge) {
            case CHARGING, FULL -> level == 100 ? "full" : "charging";
            case PAUSED -> "paused";
            case UNPLUGGED -> saver ? "lowpower" : level <= 20 ? "low" : "normal";
        };
    }

    String palette() {
        if (saver) return "lowpower";
        if (level <= 20) return "low";
        if (charge == Charge.PAUSED) return "paused";
        return charge == Charge.UNPLUGGED ? "normal" : "charging";
    }

    static boolean numbered(IconStyles styles, TypographySettings settings) {
        return styles.has(IconStyles.Flag.NUMBER) && !settings.hidesInsideText();
    }

    boolean bolt(boolean numbered) {
        // _UIBatteryView tests 0.995. Android levels have already been rounded to whole percents.
        return charge != Charge.UNPLUGGED && (!numbered || level < 100);
    }
}
