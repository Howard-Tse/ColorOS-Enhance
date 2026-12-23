package dev.howard.colorosenhance.dock;

import android.graphics.Color;
import dev.howard.colorosenhance.glass.GlassMaterial;
import java.util.List;
import java.util.Map;

import static dev.howard.colorosenhance.dock.DockOption.*;

/** Search and the page dots share one lens. Its optical lengths scale with the actual capsule height. */
public record SearchGlass(boolean enabled, int preset, int refraction, int softness, int tint) {
    public static final String GROUP = "desktop_glass";
    public static final String STYLE = "search_glass_style";
    public static final String REFRACTION = "search_glass_refraction";
    public static final String SOFTNESS = "search_glass_softness";
    public static final String TINT = "search_glass_tint";
    public static final List<String> STYLES = List.of("跟随 Dock", "轻盈", "标准", "浓厚");
    public static final SearchGlass DEFAULT = new SearchGlass(false, 0, 100, 45, 20);

    public static SearchGlass read(Map<String, ?> values) {
        return new SearchGlass(Boolean.TRUE.equals(values.get("enabled")),
                number(values, STYLE, DEFAULT.preset, STYLES.size() - 1),
                number(values, REFRACTION, DEFAULT.refraction, 150),
                number(values, SOFTNESS, DEFAULT.softness, 100),
                number(values, TINT, DEFAULT.tint, 100));
    }

    private static int number(Map<String, ?> values, String key, int fallback, int max) {
        return values.get(key) instanceof Integer n && n >= 0 && n <= max ? n : fallback;
    }

    record Finish(GlassMaterial optics, int color) {}

    Finish finish(DockConfig dock, boolean night, int height) {
        DockConfig style = preset == 0 && dock.curved() ? dock : new DockConfig(Map.of());
        DockTone tone = DockTone.resolve(style, night, 0);
        // The thin capsule has less room for the curved rim than the full Dock.
        float unit = height / 70f;
        var base = DockCompositor.material(style, unit, tone);
        var lens = base.lens();
        float weight = switch (preset) {
            case 1 -> .70f;
            case 3 -> 1.25f;
            default -> 1f;
        };
        float path = Math.min(height * .52f, lens.path() * .68f * weight * refraction / 100f);
        float diffusion = height * .10f * softness / 100f;
        var glass = new GlassMaterial.Lens(path, lens.index(), 1f + (lens.magnification() - 1f) * .25f,
                .9f, .25f, lens.detail(), lens.fill(), lens.dispersion(), diffusion,
                lens.brightness(), lens.saturation(), lens.outerBend(), lens.bendOverflow());
        var optics = new GlassMaterial(Math.min(base.bandWidth(), height * .24f),
                base.depth(), glass, base.light());
        int alpha = Math.min(255, Math.round(255 * tint / 100f * weight));
        int color = Color.argb(alpha, 44, 54, 73);
        return new Finish(optics, color);
    }
}
