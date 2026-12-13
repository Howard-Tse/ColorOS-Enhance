package dev.howard.colorosenhance.icons;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/** Values come from ColorOS, in bytes per second. Sizes are half dp, spacing is quarter dp. */
public record SpeedStyle(Layout layout, Units units, Suffix suffix, String custom, int decimals, Font font,
                         int numberSize, int unitSize, int numberWeight, int unitWeight, int gap) {
    public enum Layout { STOCK, DOUBLE, SINGLE }
    public enum Units { SYSTEM, AUTO_BYTES, AUTO_BITS, KB, MB, MBPS }
    public enum Suffix { FULL, SHORT, PREFIX, HIDDEN, CUSTOM }
    public enum Font { SYSTEM, CONDENSED, MONO }
    public static final SpeedStyle DEFAULT = new SpeedStyle(Layout.STOCK, Units.SYSTEM, Suffix.FULL,
            "", -1, Font.SYSTEM, 21, 16, 550, 500, 4);
    public static boolean slot(String slot) { return "network_speed".equals(slot) || "networkspeed".equals(slot); }
    public boolean enabled() { return layout != Layout.STOCK; }
    public SpeedStyle {
        Objects.requireNonNull(layout);
        Objects.requireNonNull(units);
        Objects.requireNonNull(suffix);
        Objects.requireNonNull(font);
        if (!validText(custom) || decimals < -1 || decimals > 2
                || numberSize < 12 || numberSize > 40 || unitSize < 10 || unitSize > 36
                || numberWeight < 100 || numberWeight > 900 || unitWeight < 100 || unitWeight > 900
                || gap < 0 || gap > 24) throw new IllegalArgumentException("Invalid speed settings");
    }
    public static boolean validText(String text) {
        return text != null && text.codePointCount(0,text.length()) <= 16 && text.codePoints().noneMatch(c ->
                Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || Character.getType(c) == Character.SURROGATE || c == 0x2028 || c == 0x2029);
    }

    String encode() {
        return String.join(",", "@speed", layout.name(), units.name(), suffix.name(),
                Base64.getEncoder().encodeToString(custom.getBytes(StandardCharsets.UTF_8)),
                Integer.toString(decimals), font.name(), Integer.toString(numberSize), Integer.toString(unitSize),
                Integer.toString(numberWeight), Integer.toString(unitWeight), Integer.toString(gap));
    }
    static SpeedStyle decode(String line) {
        String[] p = line.split(",", -1);
        if (p.length != 12 || p[4].length() > 88) throw new IllegalArgumentException("Invalid speed fields");
        String label = new String(Base64.getDecoder().decode(p[4]), StandardCharsets.UTF_8);
        if (!Base64.getEncoder().encodeToString(label.getBytes(StandardCharsets.UTF_8)).equals(p[4]))
            throw new IllegalArgumentException("Invalid speed label");
        return new SpeedStyle(Layout.valueOf(p[1]), Units.valueOf(p[2]), Suffix.valueOf(p[3]), label,
                Integer.parseInt(p[5]), Font.valueOf(p[6]), Integer.parseInt(p[7]), Integer.parseInt(p[8]),
                Integer.parseInt(p[9]), Integer.parseInt(p[10]), Integer.parseInt(p[11]));
    }

    public record Reading(String number, String unit) {}
    private static final String[] BYTES = {"B/s", "KB/s", "MB/s", "GB/s", "TB/s", "PB/s"};
    private static final String[] BITS = {"bps", "Kbps", "Mbps", "Gbps", "Tbps", "Pbps"};
    public Reading format(long bytes, String systemNumber, String systemUnit) {
        if (!enabled()) return new Reading(systemNumber, systemUnit);
        if (units == Units.SYSTEM) return new Reading(systemNumber, label(systemUnit));
        if (bytes < 0) throw new IllegalArgumentException("Negative speed");
        boolean bits = units == Units.AUTO_BITS || units == Units.MBPS;
        boolean auto = units == Units.AUTO_BYTES || units == Units.AUTO_BITS;
        String[] names = bits ? BITS : BYTES;
        int step = bits ? 1000 : 1024;
        int index = auto ? 0 : units == Units.KB ? 1 : 2;
        BigDecimal value = BigDecimal.valueOf(bytes);
        if (bits) value = value.multiply(BigDecimal.valueOf(8));
        BigDecimal divisor = BigDecimal.valueOf(step);
        if (!auto) value = value.divide(divisor.pow(index));
        while (true) {
            int places = decimals >= 0 ? decimals : value.compareTo(BigDecimal.TEN) < 0 ? 2
                    : value.compareTo(BigDecimal.valueOf(100)) < 0 ? 1 : 0;
            BigDecimal rounded = value.setScale(places, RoundingMode.HALF_UP);
            if (!auto || index == names.length - 1 || rounded.compareTo(divisor) < 0)
                return new Reading((decimals < 0 ? rounded.stripTrailingZeros() : rounded).toPlainString(), label(names[index]));
            // Promote after rounding so a boundary never reads "1024 KB/s".
            value = value.divide(divisor);
            index++;
        }
    }
    private String label(String full) {
        if (suffix == Suffix.FULL || suffix == Suffix.HIDDEN) return suffix == Suffix.FULL ? full : "";
        String shortUnit = full.replaceFirst("(?i)(/s|ps)$", "");
        String prefix = shortUnit.replaceFirst("(?i)b$", "");
        if (prefix.isEmpty()) prefix = shortUnit;
        if (suffix == Suffix.SHORT) return shortUnit;
        if (suffix == Suffix.PREFIX) return prefix;
        return custom.isBlank() ? full : custom.replace("{unit}", shortUnit).replace("{prefix}", prefix);
    }
}
