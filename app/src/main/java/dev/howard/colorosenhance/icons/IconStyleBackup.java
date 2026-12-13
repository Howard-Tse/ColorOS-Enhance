package dev.howard.colorosenhance.icons;

import java.io.IOException;
import java.util.*;

/** Recovery is confined to backup I/O. The live settings codec only accepts complete snapshots. */
public final class IconStyleBackup {
    private IconStyleBackup() {}
    private static final String TEXT = "|@text,100,590,0,0,100,0";

    public static String checked(String raw, Set<String> skipped) {
        if (raw.length() > IconStyles.MAX_LENGTH) throw new IllegalArgumentException();
        var entries = raw.split("\\|", 518);
        if (entries.length > 517) throw new IllegalArgumentException();
        String version = entries[0].split(",", 2)[0];
        boolean gap = version.equals("v3"), quarter = gap || version.equals("v2");
        var head = IconStyles.decode(entries[0] + (quarter ? TEXT : "") + (gap ? "|@gap,24" : ""));
        var slots = new HashMap<String, IconStyles.Style>();
        var images = new HashMap<String, IconStyles.Image>();
        var text = head.lettering();
        var bt = head.bluetooth();
        var speed = head.speed();
        int spacing = head.gapQuarters();
        var seen = new HashSet<String>();
        for (int i = 1; i < entries.length; i++) {
            String entry = entries[i];
            String key = entry.split(",", 2)[0];
            if (!seen.add(key)) {
                skipped.add(safeKey(key));
                continue;
            }
            try {
                switch (key) {
                    case "@text" -> text = IconStyles.decode("v2|" + entry).lettering();
                    case "@gap" -> spacing = IconStyles.decode("v3" + TEXT + "|" + entry).gapQuarters();
                    case "@speed" -> speed = SpeedStyle.decode(entry);
                    case "@bt" -> bt = IconStyles.decode("v1|" + entry).bluetooth();
                    default -> {
                        // Decode independently with the original coordinate unit.
                        var part = IconStyles.decode((quarter ? "v2" + TEXT : "v1") + "|" + entry);
                        var image = part.images().get(key);
                        if (image != null) {
                            IconImport.checkArtwork(image);
                            images.put(key, image);
                        } else slots.putAll(part.slots());
                    }
                }
            } catch (IOException | RuntimeException | LinkageError invalid) {
                skipped.add(safeKey(key));
            }
        }
        if (quarter && !seen.contains("@text")) skipped.add("@text");
        if (gap && !seen.contains("@gap")) skipped.add("@gap");
        return encode(new IconStyles(head.flags(), slots, images, text, spacing, bt, speed));
    }

    public static String safeKey(String key) {
        return key.matches("[A-Za-z0-9_@./:+-]{1,144}") ? key : "(unknown)";
    }

    /** Retain just the rejected parts of the local snapshot, including parts rejected on export. */
    public static String restore(String raw, Map<String, ?> current, Set<String> skipped) {
        var next = IconStyles.decode(raw);
        var local = IconStyles.from(current);
        var slots = new HashMap<>(next.slots());
        var images = new HashMap<>(next.images());
        for (var key : skipped) {
            if (local.slots().containsKey(key)) slots.put(key, local.slots().get(key));
            if (local.images().containsKey(key)) images.put(key, local.images().get(key));
        }
        return encode(new IconStyles(next.flags(), slots, images,
                skipped.contains("@text") ? local.lettering() : next.lettering(),
                skipped.contains("@gap") ? local.gapQuarters() : next.gapQuarters(),
                skipped.contains("@bt") ? local.bluetooth() : next.bluetooth(),
                skipped.contains("@speed") ? local.speed() : next.speed()));
    }

    private static String encode(IconStyles value) {
        String result = value.encode();
        if (result.length() > IconStyles.MAX_LENGTH || value.images().size() + value.slots().size() > 512)
            throw new IllegalArgumentException("Icon settings too large");
        return result;
    }
}
