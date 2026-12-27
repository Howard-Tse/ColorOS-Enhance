package dev.howard.colorosenhance.controlcenter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Portable projection only. IDs are the ROM's opaque unsigned 64-bit IDs in hex.
 * v2 adds spans. In v3 a native tile has either a cell or a slot, never both.
 * A slot is 3 * group number + row. Its span describes the standalone tile. */
public final class FreeTileSnapshot {
    public static final String KEY = "free_layout";
    public static final String EMPTY = "v1";
    public static final String RESET_TITLE = "对齐到原厂布局";
    public static final String RESET_MESSAGE = "将解散组合卡，恢复纵向亮度和音量，并按当前系统排列重置磁贴位置和尺寸。保留自由编辑开关和其他设置。建议先备份当前布局。";
    static final String GROUP = "group_", SLOT = "slot_", HORIZONTAL = "horizontal_";
    static final int GROUPS = FreeTileLayout.MAX_ROWS / 2 * 2;
    private static final int LIMIT = 576;
    private static final int CELLS = FreeTileLayout.MAX_ROWS * FreeTileLayout.COLUMNS;
    private static final Pattern ID = Pattern.compile("[0-9a-f]{1,16}");
    private static final Pattern ENTRY = Pattern.compile("([msgrh]?)(0|[1-9a-f][0-9a-f]{0,15})=(0|[1-9][0-9]{0,2})");
    private static final Map<String,String> PREFIX = Map.of(FreeTileGrid.WIDTH,"m",FreeTileSizes.SPAN,"s",
            GROUP,"g",SLOT,"r",HORIZONTAL,"h");

    private FreeTileSnapshot() {}

    static String group(int number) { return GROUP + Integer.toHexString(number); }

    static String encode(Map<String, ?> positions) {
        if (FreeTileProfiles.extended(positions)) return FreeTileProfiles.encode(positions);
        return encodeSingle(positions);
    }

    static String encodeSingle(Map<String, ?> positions) {
        var sorted = new TreeMap<String, Integer>();
        boolean cards = false;
        for (var entry : positions.entrySet()) {
            if (!(entry.getValue() instanceof Integer n)) return null;
            String key = entry.getKey();
            if (key == null) return null;
            String tag = "";
            for (var prefix : PREFIX.entrySet()) if (key.startsWith(prefix.getKey())) {
                tag = prefix.getValue();
                key = key.substring(prefix.getKey().length());
                break;
            }
            if (!ID.matcher(key).matches()) return null;
            if (tag.equals("g") || tag.equals("h")) cards = true;
            sorted.put(tag + key, n);
        }
        var text = new StringBuilder(cards ? "v3" :
                sorted.keySet().stream().anyMatch(k -> k.startsWith("s")) ? "v2" : EMPTY);
        sorted.forEach((key, value) -> text.append('|').append(key).append('=').append(value));
        String value = text.toString();
        return decodeSingle(value)!=null ? value : null;
    }

    public static boolean valid(Object value) {
        return value instanceof String text && decode(text) != null;
    }

    static Map<String, Integer> decode(String text) {
        return text!=null && text.startsWith("v4|") ? FreeTileProfiles.decode(text) : decodeSingle(text);
    }

    static Map<String, Integer> decodeSingle(String text) {
        if (text == null || text.length() > 26000) return null;
        if (EMPTY.equals(text)) return Map.of();
        boolean v2 = text.startsWith("v2|");
        boolean v3 = text.startsWith("v3|");
        if (!v3 && !v2 && !text.startsWith(EMPTY + "|")) return null;
        var result = new HashMap<String,Integer>();
        var occupied = new HashSet<Integer>();
        String media = null;
        var shapes = new HashMap<String,Integer>();
        var slots = new HashSet<Integer>();
        String horizontal = null;
        int groups = 0;
        for (String part : text.substring(3).split("\\|", -1)) {
            var match = ENTRY.matcher(part);
            if (!match.matches()) return null;
            String id = match.group(2);
            int value = Integer.parseInt(match.group(3));
            switch (match.group(1)) {
                case "" -> {
                    if (value >= CELLS || !occupied.add(value)) return null;
                }
                case "s" -> {
                    if (!(v2 || v3) || !FreeTileSizes.supported(value) || shapes.put(id,value) != null) return null;
                    id = FreeTileSizes.SPAN + id;
                }
                case "m" -> {
                    if (media != null || value != 2 && value != 4) return null;
                    media = id;
                    if (shapes.put(id,value*10+2) != null) return null;
                    id = FreeTileGrid.WIDTH + id;
                }
                case "g" -> {
                    if (!v3 || id.length() > 2 || Integer.parseInt(id,16) >= GROUPS ||
                            value >= CELLS || !occupied.add(value)) return null;
                    id = GROUP + id;
                    groups++;
                    shapes.put(id,22);
                }
                case "r" -> {
                    if (!v3 || value >= GROUPS*3 || !slots.add(value)) return null;
                    id = SLOT + id;
                }
                case "h" -> {
                    if (!v3 || horizontal != null || value != 1 || shapes.put(id,22) != null) return null;
                    horizontal = id;
                    id = HORIZONTAL + id;
                }
                default -> { return null; }
            }
            if (result.put(id, value) != null) return null;
        }
        if (v2 && shapes.size() == (media == null ? 0 : 1)) return null;
        if (v3 && groups == 0 && horizontal == null) return null;
        if (occupied.size() - groups + slots.size() > LIMIT) return null;
        for (var entry : result.entrySet()) if (entry.getKey().startsWith(SLOT)) {
            String member = entry.getKey().substring(SLOT.length());
            Integer span = result.get(FreeTileSizes.SPAN + member);
            if (!result.containsKey(group(entry.getValue()/3)) || result.containsKey(member) ||
                    span == null || (span != 11 && span != 21 && span != 22)) return null;
            shapes.remove(member);
        }
        for (var shape : shapes.entrySet()) {
            Integer cell = result.get(shape.getKey());
            int width = shape.getValue()/10, height = shape.getValue()%10;
            if (cell == null || cell % 4 + width > 4 || cell + width + (height-1)*4 > CELLS) return null;
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                if (x+y != 0 && !occupied.add(cell + 4*y + x)) return null;
            }
        }
        return Map.copyOf(result);
    }
}
