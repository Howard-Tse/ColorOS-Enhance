package dev.howard.colorosenhance.controlcenter;

import static dev.howard.colorosenhance.controlcenter.GlassOptics.Shape;

/** Compact and expanded drawables may share one native blur throughout the animation. */
enum GlassSurface {
    ROUND, TILE, CARD, GROUP, MEDIA, DEVICE, SLIDER, DETAIL, SHEET, DETAIL_SLIDER;

    record Grid(int side,int small) {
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
            case SLIDER -> height>grid.small ? Shape.TRACK : Shape.PILL;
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
