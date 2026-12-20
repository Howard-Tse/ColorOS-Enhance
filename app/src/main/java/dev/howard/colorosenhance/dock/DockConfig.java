package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.navigation.NavigationAppearance.ColorOption;
import java.util.List;
import java.util.Map;

public final class DockConfig {
    public static final List<ColorOption> COLORS = List.of(
            new ColorOption("dock_light_color","浅色底板颜色"), new ColorOption("dock_dark_color","深色底板颜色"),
            new ColorOption("dock_glint_color","高光颜色"), new ColorOption("dock_line_color","描边颜色"),
            new ColorOption("dock_shadow_color","阴影颜色"));
    public static boolean isColor(String key) { return COLORS.stream().anyMatch(c -> c.key().equals(key)); }
    public static String defaultColor(String key) {
        return switch (key) {
            case "dock_light_color" -> "#F5FAFF";
            case "dock_dark_color" -> "#293046";
            case "dock_glint_color", "dock_line_color" -> "#FFFFFF";
            case "dock_shadow_color" -> "#0A1733";
            default -> "";
        };
    }
    public static String colorLabel(String key,String color) {
        return color.isEmpty() && isColor(key) ? "默认 "+defaultColor(key) : NavigationAppearance.colorLabel(color);
    }

    public final boolean enabled;
    final int light, dark, glint, line, shadow;
    private final int[] values;
    public DockConfig(Map<String,?> prefs) {
        DockOption[] options = DockOption.values();
        values = new int[options.length];
        for (DockOption o : options) values[o.ordinal()] = o.read(prefs);
        enabled = Boolean.TRUE.equals(prefs.get("enabled")) && get(PRESET)!=3;
        light=color(prefs,"dock_light_color");
        dark=color(prefs,"dock_dark_color");
        glint=color(prefs,"dock_glint_color");
        line=color(prefs,"dock_line_color");
        shadow=color(prefs,"dock_shadow_color");
    }
    private static int color(Map<String,?> prefs, String key) {
        String text = NavigationAppearance.storedColor(prefs,key);
        if (text.isEmpty()) text=defaultColor(key);
        return 0xff000000 | Integer.parseInt(text.substring(1),16);
    }
    public int get(DockOption o) { return values[o.ordinal()]; }
    public boolean on(DockOption o) { return get(o)!=0; }
    public float ratio(DockOption o) { return get(o)/100f; }
    public float dp(DockOption o) { return (float)get(o)/o.divisor; }
    boolean curved() { return get(RENDER)==0 && get(LENS)==0; }
    boolean adaptive() { return curved() && on(ADAPTIVE); }
    float magnification() { return curved()?1f+get(MAGNIFY)/1000f:1f; }
    // The shader projects the deflected ray onto a plane. At grazing
    // incidence tan(i-r) = sqrt(n*n-1). Bound the optical path before
    // applying strength, so the last part of the slider stays responsive.
    private float pathLimit() {
        if (!curved() || !on(BAND) || get(IOR)==100) return 0;
        float index=ratio(IOR);
        return dp(MAX_BEND)/(float)Math.sqrt(index*index-1);
    }
    float opticalPath() {
        return ratio(REFRACT)*Math.min(ratio(IOR)*dp(THICKNESS),pathLimit());
    }
    // Beyond the displacement limit there is still room to move the inner rays.
    float bendOverflow() {
        float limit=pathLimit(), path=ratio(IOR)*dp(THICKNESS);
        return limit>0 && path>limit ? (path-limit)/path : 0;
    }
    // Frosted glass should diffuse detail even near the clear glass preset's low default.
    float blur() {return get(RENDER)==1 ? (float)Math.sqrt(ratio(BLUR)) : ratio(BLUR);}
    static int liveRadius(float dp,float blur) {
        return Math.clamp(Math.round(dp*blur*(4+7*blur)),1,160);
    }
    float density() {
        return Math.clamp(ratio(DENSITY) + switch(get(PRESET)) {
            case 1 -> -.35f; case 2 -> .4f; default -> 0f;
        },0f,1f);
    }
}
