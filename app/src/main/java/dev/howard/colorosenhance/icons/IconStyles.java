package dev.howard.colorosenhance.icons;

import java.nio.ByteBuffer;
import java.util.*;

/** One revision for the preset, the slot geometry and all per-state overrides. */
public record IconStyles(Set<Flag> flags, Map<String, Style> slots, Map<String, Image> images, Lettering lettering,
                         int gapQuarters, Bluetooth bluetooth, SpeedStyle speed) {
    public static final int DEFAULT_GAP = 24; // 6 dp, stored in quarter-dp steps.
    public static final String KEY = "status_icon_styles";
    public static final int MAX_LENGTH = 320 * 1024;
    public static final IconStyles STOCK = new IconStyles(Set.of(), Map.of(), Map.of(), Lettering.DEFAULT, DEFAULT_GAP, Bluetooth.DEFAULT, SpeedStyle.DEFAULT);
    // Unique nonempty prefix + suffix pairs from ColorOS OplusNetworkTypeText.
    // Put common labels in the first two rows of the collapsed editor.
    public static final List<String> TYPES = List.of("5G", "5GA", "5G+", "4G", "4G+", "LTE", "LTE+", "5.5G",
            "5G++", "5GE", "5GUC", "5GUW", "4.5G", "4.5G+", "3G", "3G+", "H", "H+", "2G", "E", "G", "1x");
    // Keep old image bytes round-trippable without activating the network renderer.
    private static final Set<String> LEGACY_IMAGES = Set.of("network/5GSA", "network/LTE-A",
            "network/EDGE", "network/GPRS", "network/SAT");
    private static final Set<String> BUILTIN = Set.of("airplane", "alarm_clock", "bluetooth", "location", "zen",
            "rotate", "tty", "vpn", "cast", "call_forward", "mute", "volume", "wifi", "mobile", "stacked_mobile",
            "network", "battery", "nosim_all", "nosim_one", "nosim_two", DynamicStatusEvents.VOICE,
            "scenario_assistant", "privacy_call", "secure_pay", "stealth_mode");
    public enum Flag { MERGE, STACK, NO_TYPE, NO_MOBILE_DATA, NO_WIFI_VERSION, NO_WIFI_DATA, NUMBER }

    public record Bluetooth(boolean headphones, boolean arrows, boolean battery, boolean lowRed,
                            boolean animate, int size, int gapQuarters, boolean airPods) {
        public static final Bluetooth DEFAULT = new Bluetooth(true, true, true, true, true, 100, 6, false);
        public Bluetooth {
            if (size < 60 || size > 150 || gapQuarters < 0 || gapQuarters > 20)
                throw new IllegalArgumentException("Invalid Bluetooth geometry");
        }
    }

    /** Width 0 adds widthAdjustment to each label's width axis. Spacing and offset are quarter-dp units. */
    public record Lettering(int size, int weight, int width, int spacing, int suffixSize, int suffixOffset,
                            int widthAdjustment) {
        public static final int MIN_WIDTH = 60, MAX_WIDTH = 150;
        public static final int MIN_ADJUSTMENT = -20, MAX_ADJUSTMENT = 30;
        public static final Lettering DEFAULT = new Lettering(100, 590, 0, 0, 100, 0);
        public Lettering(int size, int weight, int width, int spacing, int suffixSize, int suffixOffset) {
            this(size, weight, width, spacing, suffixSize, suffixOffset, 0);
        }
        public Lettering {
            if (size < 60 || size > 150 || weight < 100 || weight > 1000
                    || width != 0 && (width < MIN_WIDTH || width > MAX_WIDTH)
                    || widthAdjustment < MIN_ADJUSTMENT || widthAdjustment > MAX_ADJUSTMENT
                    || spacing < -4 || spacing > 12
                    || suffixSize < 50 || suffixSize > 150 || Math.abs((long) suffixOffset) > 16)
                throw new IllegalArgumentException("Invalid network lettering");
        }
    }
    public record Style(boolean ios, int size, float left, float right, float offset) {
        public static final Style STOCK = new Style(false, 100, 0, 0, 0);
        private static final Style IOS = new Style(true, 100, 0, 0, 0);
        public Style {
            if (size < 50 || size > 200 || left < -8 || left > 16 || right < -8 || right > 16
                    || offset < -8 || offset > 8 || left % .25f != 0 || right % .25f != 0 || offset % .25f != 0)
                throw new IllegalArgumentException("Invalid icon geometry");
        }
        public Style ios(boolean on) { return new Style(on, size, left, right, offset); }
    }

    public record Image(String encoded, boolean tint) {
        public Image {
            if (encoded.length() > 96 * 1024 + (encoded.startsWith(SvgIcon.PREFIX) ? SvgIcon.PREFIX.length() : 0))
                throw new IllegalArgumentException("Icon too large");
            if (encoded.startsWith(SvgIcon.PREFIX)) {
                SvgIcon.validate(encoded);
            } else {
                ByteBuffer bytes = ByteBuffer.wrap(Base64.getDecoder().decode(encoded));
                if (bytes.remaining() < 45 || bytes.getLong() != 0x89504E470D0A1A0AL || bytes.getInt() != 13
                    || bytes.getInt() != 0x49484452 || !dimension(bytes.getInt()) || !dimension(bytes.getInt()))
                    throw new IllegalArgumentException("Invalid PNG header");
            }
        }
        public boolean svg() { return encoded.startsWith(SvgIcon.PREFIX); }
        public Image withTint(boolean on) { return new Image(encoded, on); }
        private static boolean dimension(int value) { return value > 0 && value <= 128; }
    }

    public IconStyles {
        flags = Set.copyOf(flags);
        slots = Map.copyOf(slots);
        images = Map.copyOf(images);
        Objects.requireNonNull(lettering);
        Objects.requireNonNull(bluetooth);
        Objects.requireNonNull(speed);
        if (gapQuarters < 0 || gapQuarters > 48) throw new IllegalArgumentException("Invalid network gap");
    }
    public IconStyles withLettering(Lettering next) { return new IconStyles(flags, slots, images, next, gapQuarters, bluetooth, speed); }
    public IconStyles withGap(int value) { return new IconStyles(flags, slots, images, lettering, value, bluetooth, speed); }
    public IconStyles withBluetooth(Bluetooth next) { return new IconStyles(flags, slots, images, lettering, gapQuarters, next, speed); }
    public IconStyles withSpeed(SpeedStyle next) { return new IconStyles(flags, slots, images, lettering, gapQuarters, bluetooth, next); }
    float halfGap() { return gapQuarters / 8f; }
    public boolean hasLettering() { return !Lettering.DEFAULT.equals(lettering); }

    public static boolean builtin(String slot) { return BUILTIN.contains(slot); }
    public boolean has(Flag flag) { return flags.contains(flag); }
    public static boolean noSim(String slot) {
        return "nosim_all".equals(slot) || "nosim_one".equals(slot) || "nosim_two".equals(slot);
    }
    // Existing presets predate the dedicated no-SIM slots. Inherit only the selected
    // artwork, never copy the signal's spacing or override an explicit stock choice.
    public Style style(String slot) {
        Style configured = slots.get(slot);
        if (configured != null) return configured;
        if (DynamicStatusEvents.keys().contains(slot)) return slots.getOrDefault(DynamicStatusEvents.GROUP, Style.STOCK);
        return noSim(slot) && slots.getOrDefault("mobile", Style.STOCK).ios ? Style.IOS : Style.STOCK;
    }
    public Image image(String slot, String state) { return images.get(slot + "/" + state); }
    public boolean changed(String slot) {
        if (!style(slot).equals(Style.STOCK)) return true;
        if (SpeedStyle.slot(slot)) return speed.enabled();
        if (images.isEmpty()) return false;
        String prefix = slot + "/";
        for (String key : images.keySet()) if (key.startsWith(prefix) && !LEGACY_IMAGES.contains(key)) return true;
        return false;
    }
    public static List<String> states(String slot) {
        return switch (slot) {
            case "network" -> TYPES;
            case "wifi" -> List.of("0", "1", "2", "3", "warning");
            case "bluetooth" -> List.of("idle", "connected", "device_power", "headphones", "headphones_power",
                    "transfer");
            case "mobile" -> List.of("0", "1", "2", "3", "4", "sos");
            case "stacked_mobile" -> {
                List<String> pairs = new ArrayList<>();
                for (int i = 0; i <= 4; i++) for (int j = 0; j <= 4; j++) pairs.add(i + "-" + j);
                for (int i = 0; i <= 4; i++) {
                    pairs.add("sos-" + i);
                    pairs.add(i + "-sos");
                }
                pairs.add("sos-sos");
                yield List.copyOf(pairs);
            }
            case "volume" -> List.of("mute", "vibrate");
            case "battery" -> List.of("normal", "low", "charging", "lowpower", "full", "paused");
            default -> List.of("default");
        };
    }
    public IconStyles flag(Flag flag, boolean on) {
        if (flag == Flag.STACK) return withStyle("stacked_mobile", style("stacked_mobile").ios(on));
        return withFlag(flag, on);
    }
    private IconStyles withFlag(Flag flag, boolean on) {
        var copy = EnumSet.noneOf(Flag.class);
        copy.addAll(flags);
        if (on) copy.add(flag); else copy.remove(flag);
        return new IconStyles(copy, slots, images, lettering, gapQuarters, bluetooth, speed);
    }
    public IconStyles withStyle(String slot, Style style) {
        var copy = new HashMap<>(slots);
        if (style.equals(Style.STOCK) && !(noSim(slot) && style("mobile").ios)) copy.remove(slot);
        else copy.put(slot, style);
        IconStyles updated = new IconStyles(flags, copy, images, lettering, gapQuarters, bluetooth, speed);
        return slot.equals("stacked_mobile") ? updated.withFlag(Flag.STACK, style.ios) : updated;
    }
    public IconStyles withImage(String slot, String state, Image image) {
        var copy = new HashMap<>(images);
        if (image != null && !IconParts.accepts(slot, state) && !LEGACY_IMAGES.contains(slot + "/" + state))
            throw new IllegalArgumentException("Unsupported icon or part");
        String key = slot + "/" + state;
        if (image == null) copy.remove(key); else copy.put(key, image);
        return new IconStyles(flags, slots, copy, lettering, gapQuarters, bluetooth, speed);
    }
    public IconStyles reset(String slot) {
        var copy = new HashMap<>(images);
        copy.keySet().removeIf(k -> k.startsWith(slot + "/"));
        var updated = withStyle(slot, Style.STOCK);
        return new IconStyles(updated.flags, updated.slots, copy, slot.equals("network") ? Lettering.DEFAULT : lettering,
                gapQuarters, slot.equals("bluetooth") ? Bluetooth.DEFAULT : bluetooth,
                SpeedStyle.slot(slot) ? SpeedStyle.DEFAULT : speed);
    }
    public IconStyles preset(boolean ios) {
        var copy = new HashMap<>(slots);
        for (var slot : BUILTIN) {
            Style next = style(slot).ios(ios);
            if (next.equals(Style.STOCK)) copy.remove(slot); else copy.put(slot, next);
        }
        return new IconStyles(ios ? EnumSet.allOf(Flag.class) : Set.of(), copy, images, lettering, gapQuarters, bluetooth, speed);
    }

    // Slot identifiers never contain ',' or '|'. Base64 keeps image data in the same
    // atomic preference update, without sharing temporary paths or document grants.
    public String encode() {
        boolean gap = gapQuarters != DEFAULT_GAP;
        boolean extended = gap || hasLettering() || slots.values().stream().anyMatch(s ->
                s.left % 1 != 0 || s.right % 1 != 0 || s.offset % 1 != 0);
        int unit = extended ? 4 : 1;
        StringBuilder out = new StringBuilder(gap ? "v3" : extended ? "v2" : "v1");
        for (Flag flag : Flag.values()) if (has(flag)) out.append(',').append(flag.name());
        if (extended) {
            out.append("|@text,").append(lettering.size).append(',').append(lettering.weight)
                    .append(',').append(lettering.width).append(',').append(lettering.spacing)
                    .append(',').append(lettering.suffixSize).append(',').append(lettering.suffixOffset);
            if (lettering.widthAdjustment != 0) out.append(',').append(lettering.widthAdjustment);
        }
        if (gap) out.append("|@gap,").append(gapQuarters);
        if (!bluetooth.equals(Bluetooth.DEFAULT)) {
            out.append("|@bt,").append(bluetooth.headphones ? 1 : 0).append(',').append(bluetooth.arrows ? 1 : 0)
                    .append(',').append(bluetooth.battery ? 1 : 0).append(',').append(bluetooth.lowRed ? 1 : 0)
                    .append(',').append(bluetooth.animate ? 1 : 0).append(',').append(bluetooth.size)
                    .append(',').append(bluetooth.gapQuarters);
            if (bluetooth.airPods) out.append(",1");
        }
        if (!speed.equals(SpeedStyle.DEFAULT)) out.append('|').append(speed.encode());
        new TreeMap<>(slots).forEach((slot, s) -> out.append('|').append(slot).append(',').append(s.ios ? 1 : 0)
                .append(',').append(s.size).append(',').append((int)(s.left * unit)).append(',')
                .append((int)(s.right * unit)).append(',').append((int)(s.offset * unit)));
        new TreeMap<>(images).forEach((key, image) -> out.append('|').append(key)
                .append(',').append(image.tint ? 1 : 0).append(',').append(image.encoded));
        return out.toString();
    }
    private static boolean bit(String text) {
        if (text.equals("0")) return false;
        if (text.equals("1")) return true;
        throw new IllegalArgumentException("Invalid icon flag");
    }
    private static boolean validSlot(String slot) {
        return StatusIconConfig.validSlot(slot) && !slot.equals(IconOrder.NOTIFICATIONS) && !slot.equals("clock");
    }
    static IconStyles decode(String raw) {
        if (raw.length() > MAX_LENGTH) throw new IllegalArgumentException("Too much icon data");
        var flags = EnumSet.noneOf(Flag.class);
        var styles = new HashMap<String, Style>();
        var images = new HashMap<String, Image>();
        String[] parts = raw.split("\\|", -1);
        String[] head = parts[0].split(",", -1);
        boolean gap = "v3".equals(head[0]);
        boolean extended = gap || "v2".equals(head[0]);
        if ((!extended && !"v1".equals(head[0])) || parts.length > 517)
            throw new IllegalArgumentException("Invalid icon settings");
        Lettering text = Lettering.DEFAULT;
        if (extended) {
            if (parts.length < 2) throw new IllegalArgumentException("Missing text settings");
            var v = parts[1].split(",", -1);
            if ((v.length != 7 && v.length != 8) || !v[0].equals("@text"))
                throw new IllegalArgumentException("Invalid text settings");
            text = new Lettering(Integer.parseInt(v[1]), Integer.parseInt(v[2]), Integer.parseInt(v[3]),
                    Integer.parseInt(v[4]), Integer.parseInt(v[5]), Integer.parseInt(v[6]),
                    v.length == 8 ? Integer.parseInt(v[7]) : 0);
        }
        int spacing = DEFAULT_GAP;
        if (gap) {
            if (parts.length < 3 || !parts[2].startsWith("@gap,"))
                throw new IllegalArgumentException("Missing network gap");
            spacing = Integer.parseInt(parts[2].substring(5));
        }
        float unit = extended ? 4 : 1;
        for (int i = 1; i < head.length; i++) flags.add(Flag.valueOf(head[i]));
        int first = gap ? 3 : extended ? 2 : 1;
        Bluetooth bt = Bluetooth.DEFAULT;
        if (first < parts.length && parts[first].startsWith("@bt,")) {
            String[] v = parts[first++].split(",", -1);
            if (v.length != 8 && v.length != 9) throw new IllegalArgumentException("Invalid Bluetooth options");
            bt = new Bluetooth(bit(v[1]), bit(v[2]), bit(v[3]), bit(v[4]), bit(v[5]),
                    Integer.parseInt(v[6]), Integer.parseInt(v[7]), v.length == 9 && bit(v[8]));
        }
        SpeedStyle speed = SpeedStyle.DEFAULT;
        if (first < parts.length && parts[first].startsWith("@speed,")) speed = SpeedStyle.decode(parts[first++]);
        if (parts.length - first > 512) throw new IllegalArgumentException("Too many icons");
        for (int i = first; i < parts.length; i++) {
            var values = parts[i].split(",", -1);
            String key = values[0];
            if (values.length == 6 && validSlot(key) && !styles.containsKey(key)) {
                styles.put(key, new Style(bit(values[1]), Integer.parseInt(values[2]), Integer.parseInt(values[3]) / unit,
                        Integer.parseInt(values[4]) / unit, Integer.parseInt(values[5]) / unit));
            } else if (values.length == 3 && key.contains("/") && !images.containsKey(key)) {
                String[] target = key.split("/", 2);
                // Ignore obsolete whole-image overrides without losing unrelated settings.
                if (IconParts.obsolete(target[0], target[1])) continue;
                if (!validSlot(target[0]) || !(IconParts.accepts(target[0], target[1]) || LEGACY_IMAGES.contains(key)))
                    throw new IllegalArgumentException("Invalid image state");
                images.put(key, new Image(values[2], bit(values[1])));
            } else throw new IllegalArgumentException("Invalid icon setting");
        }
        return new IconStyles(flags, styles, images, text, spacing, bt, speed);
    }
    public static boolean valid(Object value) {
        if (!(value instanceof String raw)) return false;
        try { decode(raw); return true; } catch (IllegalArgumentException invalid) { return false; }
    }
    public static IconStyles from(Map<String, ?> prefs) {
        if (!(prefs.get(KEY) instanceof String raw)) return STOCK;
        try { return decode(raw); } catch (IllegalArgumentException invalid) { return STOCK; }
    }
}
