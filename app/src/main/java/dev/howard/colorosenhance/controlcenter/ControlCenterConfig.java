package dev.howard.colorosenhance.controlcenter;

import java.util.Map;

public record ControlCenterConfig(boolean enabled,boolean portrait,boolean landscape,boolean fadeLandscape,boolean edgeHaptics,
                                  boolean disableBackgroundZoom,boolean keepThemeInDarkMode,boolean mediaResize,int mediaStyle,
                                  boolean mediaSystemBackground,boolean mediaWave,boolean freeEdit,boolean iosShadeBackground,
                                  boolean tileGlass) {
    public static final String GROUP="control_center";
    public static final String DISABLE_BACKGROUND_ZOOM = "disable_background_zoom";
    public static final String IOS_SHADE_BACKGROUND = "ios_shade_background";
    public static final String KEEP_THEME_IN_DARK_MODE = "keep_theme_in_dark_mode";
    public static final String MEDIA_RESIZE = "media_resize";
    public static final String MEDIA_STYLE = "media_style";
    public static final String MEDIA_SYSTEM_BACKGROUND = "media_system_background";
    public static final String MEDIA_WAVE = "media_wave";
    public static final String FREE_EDIT = "free_edit";
    public static final String TILE_GLASS = "tile_glass";
    public static final int GRADIENT = 0, SIDE_ART = 1, FULL_ART = 2;
    public static ControlCenterConfig from(Map<String,?> values) {
        return new ControlCenterConfig(on(values,"enabled"),on(values,"vertical_portrait"),
                on(values,"vertical_landscape"),on(values,"fade_landscape"),on(values,"edge_haptics"),
                on(values,DISABLE_BACKGROUND_ZOOM),on(values,KEEP_THEME_IN_DARK_MODE),
                on(values,MEDIA_RESIZE),
                values.get(MEDIA_STYLE) instanceof Integer style && style >= GRADIENT && style <= FULL_ART
                        ? style : GRADIENT, on(values,MEDIA_SYSTEM_BACKGROUND), on(values,MEDIA_WAVE), on(values,FREE_EDIT),
                on(values,IOS_SHADE_BACKGROUND),on(values,TILE_GLASS));
    }
    private static boolean on(Map<String,?> values,String key){return Boolean.TRUE.equals(values.get(key));}
    public boolean vertical(boolean wide){return enabled && (wide?landscape:portrait || freeEdit);}
    public boolean fade(boolean wide){return enabled && wide && fadeLandscape && !vertical(true);}
    public boolean feedback(boolean wide){return vertical(wide) && edgeHaptics;}
    public boolean wideMedia(){return enabled && mediaResize;}
    public boolean waveEnabled(){return wideMedia() && mediaWave;}
    public boolean freeTiles(boolean wide){return enabled && freeEdit && !wide;}
    public boolean glassEnabled(){return freeTiles(false) && tileGlass;}
}
