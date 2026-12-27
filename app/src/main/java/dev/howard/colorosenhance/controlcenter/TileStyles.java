package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.icons.IconStyles;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** User choices only. Tile inventory and live labels never enter backup or remote preferences. */
public record TileStyles(Map<Key, Style> rules) {
    public static final String ROUTE = "tile_icons", ENABLED = "tile_icons_enabled", KEY = "tile_icon_rules";
    public static final int MAX_LENGTH = 240 * 1024;
    public static final TileStyles EMPTY = new TileStyles(Map.of());
    private static final Pattern ID = Pattern.compile("[a-zA-Z0-9_$.:+-]+|custom\\([a-zA-Z0-9_$.]+/[a-zA-Z0-9_$.]+\\)");
    private static final Pattern COLOR = Pattern.compile("system|ios|original|#[0-9a-fA-F]{6}");

    public TileStyles {
        rules = Collections.unmodifiableMap(new LinkedHashMap<>(rules));
    }

    public static boolean validSpec(String id) {
        return id != null && id.length() <= 384 && ID.matcher(id).matches();
    }

    public record Key(String spec, int span) {
        public Key {
            if (!validSpec(spec) || span != 0 && span != 11 && span != 21 && span != 22)
                throw new IllegalArgumentException("Invalid tile");
        }
    }

    // Empty active artwork inherits idle. Imported artwork uses the app's bounded PNG/SVG format.
    public record Style(String idle, String active, String colorOff, String colorOn, int scale, boolean motion) {
        public static final Style STOCK = new Style("", "", "system", "system", 100, true);

        public Style {
            if (scale < 60 || scale > 140 || !COLOR.matcher(colorOff).matches() || !COLOR.matcher(colorOn).matches())
                throw new IllegalArgumentException("Invalid tile appearance");
            validate(idle);
            validate(active);
        }

        private static void validate(String source) {
            if (source.startsWith("@")) image(source);
            else if (!source.isEmpty()) TileGlyph.valueOf(source);
        }

        public static IconStyles.Image image(String source) {
            return new IconStyles.Image(source.substring(1), true);
        }

        public String source(boolean on) { return on && !active.isEmpty() ? active : idle; }
        public String color(boolean on) { return on ? colorOn : colorOff; }

        public static Style preset(TileGlyph glyph) {
            return new Style(glyph.name(), "", "system", "system", 100, true);
        }
    }

    public Style resolve(String spec, int span) {
        Style specific = rules.get(new Key(spec, span));
        return specific != null ? specific : rules.getOrDefault(new Key(spec, 0), Style.STOCK);
    }

    public boolean configured(String spec) {
        return rules.containsKey(new Key(spec,0)) || rules.containsKey(new Key(spec,11))
                || rules.containsKey(new Key(spec,21)) || rules.containsKey(new Key(spec,22));
    }

    public TileStyles edit(Key key, Style value) {
        var map = new LinkedHashMap<>(rules);
        if (value == null) map.remove(key);
        else map.put(key, value);
        return new TileStyles(map);
    }

    public TileStyles preset(Iterable<String> specs) {
        var map = new LinkedHashMap<>(rules);
        for (String id : specs) {
            var glyph = TileGlyph.match(id);
            if (glyph != null && !configured(id)) map.putIfAbsent(new Key(id, 0), Style.preset(glyph));
        }
        return new TileStyles(map);
    }

    public String encode() {
        StringBuilder out = new StringBuilder("1");
        rules.forEach((k, v) -> out.append('\n').append(k.spec).append('|').append(k.span)
                .append('|').append(v.idle).append('|').append(v.active).append('|').append(v.colorOff)
                .append('|').append(v.colorOn).append('|').append(v.scale).append('|').append(v.motion ? 1 : 0));
        return out.toString();
    }

    public static TileStyles parse(String raw) {
        if (raw == null || raw.length() > MAX_LENGTH) throw new IllegalArgumentException("Invalid tile settings");
        var rows = raw.split("\n", 514);
        if (!rows[0].equals("1") || rows.length > 513) throw new IllegalArgumentException("Unknown tile settings");
        var map = new LinkedHashMap<Key,Style>();
        for (int i = 1; i < rows.length; ++i) {
            var f = rows[i].split("\\|", 9);
            if (f.length != 8 || !("0".equals(f[7]) || "1".equals(f[7]))) throw new IllegalArgumentException("Bad rule");
            var key = new Key(f[0], Integer.parseInt(f[1]));
            var style = new Style(f[2], f[3], f[4], f[5], Integer.parseInt(f[6]), "1".equals(f[7]));
            if (map.put(key, style) != null) throw new IllegalArgumentException("Duplicate rule");
        }
        return new TileStyles(map);
    }

    public static boolean valid(Object value) {
        if (!(value instanceof String raw)) return false;
        try { parse(raw); return true; } catch (IllegalArgumentException e) { return false; }
    }

    public static TileStyles from(Map<String,?> values) {
        if (values.get(KEY) instanceof String raw) try { return parse(raw); }
        catch (IllegalArgumentException ignored) { /* Invalid configuration leaves native icons intact. */ }
        return EMPTY;
    }
}
