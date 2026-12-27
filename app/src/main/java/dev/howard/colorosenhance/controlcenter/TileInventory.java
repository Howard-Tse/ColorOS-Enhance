package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Per-user cache in the settings app. Never serialize State.label or secondaryLabel. */
public final class TileInventory {
    public static final String METHOD = "tile_inventory", LIST = "current";

    private TileInventory() {}

    public static SharedPreferences storage(Context context) {
        return context.getSharedPreferences(METHOD, Context.MODE_PRIVATE);
    }

    public static int bit(int span) {
        return switch (span) { case 11 -> 1; case 21 -> 2; case 22 -> 4; default -> 0; };
    }

    // Personal GridData merges two columns per cell. getAllValidSize and the
    // bound tile view already use physical columns and must not be doubled.
    static int gridSpan(int columns, int rows, boolean personal) {
        return FreeTileSizes.code(personal ? columns * 2 : columns, rows);
    }

    public record Entry(String spec, int span, int sizes, boolean personal) {
        public Entry {
            if (!TileStyles.validSpec(spec) || sizes < 1 || sizes > 7 || (bit(span) & sizes) == 0)
                throw new IllegalArgumentException("Invalid tile profile");
        }
        Entry withRenderedSpan(int actual) {
            if (actual == span || bit(actual) == 0) return this;
            return new Entry(spec, actual, sizes | bit(actual), personal);
        }
        public String encode() { return spec + "|" + span + "|" + sizes + "|" + (personal ? 1 : 0); }
    }

    public static List<Entry> read(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 48000) return List.of();
        var rows = raw.split("\n", 129);
        if (rows.length > 128) return List.of();
        var seen = new HashSet<String>();
        var entries = new ArrayList<Entry>();
        try {
            for (var row : rows) {
                String[] f = row.split("\\|", 5);
                if (f.length != 4 || !seen.add(f[0]) || !("0".equals(f[3]) || "1".equals(f[3]))) return List.of();
                entries.add(new Entry(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), f[3].equals("1")));
            }
        } catch (IllegalArgumentException invalid) { return List.of(); }
        return List.copyOf(entries);
    }
}
