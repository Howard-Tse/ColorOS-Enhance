package dev.howard.colorosenhance.dock;

import android.graphics.Color;

import static dev.howard.colorosenhance.dock.DockOption.*;

/** Resolve the plate and lighting together, independently of the lens geometry. */
enum DockTone {
    LIGHT_MODE(1f,.85f,.90f,1f),
    DARK_MODE(.82f,.65f,.70f,1.10f);

    private final float highlight,inner,outer,reflection;

    DockTone(float highlight,float inner,float outer,float reflection) {
        this.highlight=highlight;
        this.inner=inner;
        this.outer=outer;
        this.reflection=reflection;
    }

    static DockTone resolve(DockConfig c,boolean night,int wallpaperColor) {
        boolean dark=switch (c.get(THEME)) {
            case 1 -> wallpaperColor==0 ? night : Color.luminance(wallpaperColor)<.4f;
            case 2 -> false;
            case 3 -> true;
            default -> night;
        };
        return dark?DARK_MODE:LIGHT_MODE;
    }

    int tint(DockConfig c) { return this==DARK_MODE?c.dark:c.light; }
    float opacity(DockConfig c) {
        return c.ratio(this==DARK_MODE?DARK_ALPHA:LIGHT_ALPHA)*(.2f+1.6f*c.density());
    }
    float highlight(DockConfig c) { return c.ratio(LIGHT)*(c.curved()?highlight:1); }
    float inner(DockConfig c) { return c.ratio(INNER)*(c.curved()?inner:1); }
    float outer(DockConfig c) { return c.ratio(SHADOW)*(c.curved()?outer:1); }
    float reflection(DockConfig c) { return Math.min(1,c.ratio(REFLECTION)*reflection); }
}
