package dev.howard.colorosenhance.controlcenter;

import android.content.res.Configuration;

import static dev.howard.colorosenhance.controlcenter.GlassOptics.Shape;

/** Compact and expanded drawables may share one native blur throughout the animation. */
enum GlassSurface {
    ROUND, TILE, CARD, GROUP, MEDIA, DEVICE, SLIDER, DETAIL, SHEET, DETAIL_SLIDER;

    record Grid(int side,int small) {
        // FreeTilePanel only hands off a validated, non-editing free layout.
        // Both banks share the same local pitch, including tiles moved across the split.
        static boolean accepts(FreeTileGrid g,int orientation) {
            if (!g.wide) return orientation==Configuration.ORIENTATION_PORTRAIT;
            return orientation==Configuration.ORIENTATION_LANDSCAPE && g.rows.split>0 && g.right>g.left;
        }

        // Keep detail-transition sources on the same panel, but never reuse another
        // orientation's drawables, button centres or small-tile state.
        static boolean sharesPanel(FreeTileGrid a,FreeTileGrid b) {
            if (a.wide!=b.wide) return false;
            return !a.wide || a.cell==b.cell && a.innerSide==b.innerSide
                    && a.items.get(0).owner()==b.items.get(0).owner()
                    && a.items.get(a.topCount).owner()==b.items.get(b.topCount).owner();
        }

        // The two-column square includes exactly one extra column pitch.
        static Grid from(int side,int pitch) {
            return pitch>0 && side>pitch && side<=2*pitch ? new Grid(side,side-pitch) : null;
        }
    }

    Shape shape(Grid grid,int height,boolean output) {
        return switch(this) {
            case ROUND -> Shape.CIRCLE;
            case CARD -> Shape.CARD;
            case GROUP, MEDIA -> height!=grid.side ? Shape.MORPH :
                    this==MEDIA && output ? Shape.MEDIA : Shape.CARD;
            case TILE -> height>grid.small ? Shape.MORPH : Shape.PILL;
            case SLIDER -> height>grid.small ? Shape.TRACK : Shape.SLIDER_PILL;
            case DEVICE -> Shape.PILL;
            case DETAIL_SLIDER -> Shape.TRACK;
            case DETAIL -> Shape.MORPH;
            case SHEET -> Shape.SHEET;
        };
    }

    static boolean validCurve(float[] values,int width,int height) {
        return values!=null && values.length==8 && values[4]*2==width && values[5]*2==height
                && values[6]>=1 && values[6]<=Math.min(values[4],values[5])
                && values[7]>=1 && values[7]<=4;
    }

    static boolean validMatrix(float[] m) {
        return m[0]>0 && m[4]>0 && Float.isFinite(m[0]) && Float.isFinite(m[4])
                && Float.isFinite(m[2]) && Float.isFinite(m[5]) && Math.abs(m[1])+Math.abs(m[3])<.001f
                && m[6]==0 && m[7]==0 && m[8]==1;
    }
}
