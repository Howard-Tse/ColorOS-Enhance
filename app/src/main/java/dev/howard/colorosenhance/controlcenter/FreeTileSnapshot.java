package dev.howard.colorosenhance.controlcenter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Portable projection only. IDs are the ROM's opaque unsigned 64-bit IDs in hex.
 * Positions are four-column cells. Spans other than the media override come from the live grid. */
public final class FreeTileSnapshot {
    public static final String KEY = "free_layout";
    public static final String EMPTY = "v1";
    public static final String RESET_TITLE = "对齐到原厂布局";
    public static final String RESET_MESSAGE = "将清除自由编辑保存的位置和媒体卡尺寸，按当前系统磁贴排列重新开始。保留自由编辑开关和其他设置。建议先备份当前布局。";
    private static final int LIMIT = 576;
    private static final Pattern ID = Pattern.compile("[0-9a-f]{1,16}");
    private static final Pattern ENTRY = Pattern.compile("(m?)(0|[1-9a-f][0-9a-f]{0,15})=(0|[1-9][0-9]{0,2})");

    private FreeTileSnapshot() {}

    static String encode(Map<String, ?> positions) {
        var sorted = new TreeMap<String, Integer>();
        for (var entry : positions.entrySet()) {
            if (!(entry.getValue() instanceof Integer n)) return null;
            String key = entry.getKey();
            if (key == null) return null;
            boolean width = key.startsWith(FreeTileGrid.WIDTH);
            if (width) key = key.substring(FreeTileGrid.WIDTH.length());
            if (!ID.matcher(key).matches()) return null;
            if (width) key = "m" + key;
            sorted.put(key, n);
        }
        var text = new StringBuilder(EMPTY);
        sorted.forEach((key, value) -> text.append('|').append(key).append('=').append(value));
        String value = text.toString();
        return valid(value) ? value : null;
    }

    public static boolean valid(Object value) {
        return value instanceof String text && decode(text) != null;
    }

    static Map<String, Integer> decode(String text) {
        if (text == null || text.length() > 13000) return null;
        if (EMPTY.equals(text)) return Map.of();
        if (!text.startsWith(EMPTY + "|")) return null;
        var result = new HashMap<String,Integer>();
        var occupied = new HashSet<Integer>();
        String media = null;
        for (String part : text.substring(3).split("\\|", -1)) {
            var match = ENTRY.matcher(part);
            if (!match.matches()) return null;
            String id = match.group(2);
            int value = Integer.parseInt(match.group(3));
            if (match.group(1).isEmpty()) {
                if (value >= 644 || !occupied.add(value) || occupied.size() > LIMIT) return null;
            } else {
                if (media != null || value != 2 && value != 4) return null;
                media = id;
                id = FreeTileGrid.WIDTH + id;
            }
            if (result.put(id, value) != null) return null;
        }
        if (media != null) {
            Integer cell = result.get(media);
            int width = result.get(FreeTileGrid.WIDTH + media);
            if (cell == null || cell % 4 + width > 4 || cell + width + 4 > 644) return null;
            for (int i = 0; i < width; i++) {
                if (i != 0 && occupied.contains(cell + i) || occupied.contains(cell + 4 + i)) return null;
            }
        }
        return Map.copyOf(result);
    }
}
