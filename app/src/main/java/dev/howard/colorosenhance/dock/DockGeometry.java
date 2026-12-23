package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

/** The first profile is measured in screenshot pixels. The others use SpringBoardHome
 * 24B156 points. All results are in pixels relative to the supplied viewport. */
public record DockGeometry(float x, float y, float width, float height, float radius,
                           float icon, float first, float centerY, float spacing) {
    private record Profile(int width, float edge, float height, float radius, float icon, float grid) {}
    private static final Profile REFERENCE=new Profile(927,34,239,111,173,67);
    // Four smaller, labelled home-screen glyphs have a 64 px pitch on a 294 px reference.
    private static final float FOUR_ICON_PITCH=64f/294;
    private static final float PREVIEW_ICON=45f/294;
    private static final Profile[] PROFILES = {
            new Profile(390,12,96,35.3333f,64,28),
            new Profile(393,12,109.3333f,41,64,28.3333f),
            new Profile(402,17,103.3333f,39,64,30.3333f),
            new Profile(430,14,106,41,68,33),
            new Profile(440,17,117.3333f,39,68,35)
    };

    public static DockGeometry fit(DockConfig c, float w, float h, float density, int count) {
        return fit(c,w,h,density,count,0);
    }

    static DockGeometry preview(DockConfig c,float w,float h,float density,float screenRadius) {
        // Outside Launcher there is no hotseat to measure. Use the same small-icon
        // reference for the preview while keeping the device profiles independent.
        int sample=c.get(PROFILE)==0 ? Math.round(w*PREVIEW_ICON) : 0;
        return fit(c,w,h,density,4,screenRadius,sample);
    }

    static DockGeometry fit(DockConfig c,float w,float h,float density,int count,float screenRadius) {
        return fit(c,w,h,density,count,screenRadius,0);
    }

    static DockGeometry fit(DockConfig c,float w,float h,float density,int count,float screenRadius,int systemIcon) {
        return fit(c,w,h,density,count,screenRadius,systemIcon,false);
    }

    static DockGeometry fit(DockConfig c,float w,float h,float density,int count,float screenRadius,int systemIcon,
                            boolean adaptiveLayout) {
        if (!(w>0 && h>0 && density>0) || count<0) throw new IllegalArgumentException("Dock bounds");
        int n=Math.max(1,count);
        boolean free=c.on(FREE);
        int type=c.get(PROFILE);
        float basis=type==0 && w<=600*density?w:Math.min(w,480*density);
        Profile p=type==0 ? REFERENCE : PROFILES[type<=PROFILES.length?type-1:0];
        if (type>PROFILES.length) for (Profile candidate : PROFILES)
            if (Math.abs(candidate.width-basis/density)<Math.abs(p.width-basis/density)) p=candidate;
        float u=basis/p.width;
        float bottom=c.on(BOTTOM_CUSTOM) ? c.dp(BOTTOM)*density : p.edge*u;
        boolean stock=c.get(ICON_LAYOUT)==1;
        // Size glyphs independently of pitch to keep horizontal centers stable.
        float size=systemIcon>0 ? Math.max(1,Math.round(systemIcon*c.ratio(SIZE))) : p.icon*u*c.ratio(SIZE);
        float height=c.on(HEIGHT_CUSTOM)?c.dp(HEIGHT)*density:p.height*u;
        if (type==0 && systemIcon>0 && !stock && c.get(LABEL)==0 && !c.on(HEIGHT_CUSTOM)) {
            // Keep the reference insets around smaller native glyphs. Anchor
            // the bottom edge and keep the plate stable as slots come and go.
            float insets=(p.height-p.icon)*u;
            height=Math.min(height,Math.max(44*density,Math.max(systemIcon,size)+insets));
        }
        if (!free) height=Math.min(height,c.on(HEIGHT_CUSTOM)?h:Math.min(h,Math.max(p.icon*u*1.18f,h-bottom)));
        boolean manualGap=!stock && c.on(GAP_CUSTOM);
        boolean manualPad=!stock && c.on(PAD_CUSTOM) &&
                (!manualGap || c.get(ICON_LAYOUT)!=0 || c.get(WIDTH_MODE)==1);
        float sidePad=manualPad ? c.dp(PAD)*density : (p.grid-p.edge)*u;
        float gap=manualGap ? c.dp(GAP)*density : (p.width-2*p.grid-4*p.icon)*u/3;
        if (systemIcon>0 && !manualGap && c.get(WIDTH_MODE)!=1) {
            boolean centeredFour=count==4 && type==0 && c.get(WIDTH_MODE)==0 &&
                    c.get(ICON_LAYOUT)==0 && !manualPad;
            float pitch=centeredFour ? basis*FOUR_ICON_PITCH : gap+p.icon*u;
            gap=Math.max(0,pitch-size);
        }
        gap=Math.max(free?1-size:0,gap);
        float width=switch(c.get(WIDTH_MODE)) {
            case 1 -> size*n+gap*(n-1)+2*sidePad;
            case 2 -> w*c.ratio(WIDTH);
            case 3 -> w-2*c.dp(SIDE)*density;
            default -> w-2*p.edge*u;
        };
        boolean autoSize=c.get(SIZE)==100 && !manualGap && !manualPad;
        boolean adaptive=adaptiveLayout && !stock && n>1;
        if (adaptive) {
            // The adaptive width includes the requested gap, which can outgrow the display
            // even after Launcher has reduced its glyphs. Keep the normal screen insets.
            float available=w-2*p.edge*u;
            if (c.get(WIDTH_MODE)==1) width=Math.min(width,available);
            // HotseatResizeHelper's dense grid has 8 units of glyph, 10 of pitch and
            // 12 of height. Limit a tall plate without changing the user's saved values.
            if (c.get(LABEL)==0) height=Math.min(height,1.2f*available/n);
        }
        if (autoSize && c.get(WIDTH_MODE)==1) width=Math.min(w,width);
        width=free ? Math.max(1,width) : Math.clamp(width,Math.min(w,n*44f*density),w);
        float x=(w-width)/2+c.dp(X)*density;
        float y=h-height-bottom+c.dp(Y)*density;
        if (!free) {
            x=Math.clamp(x,0f,w-width);
            y=Math.clamp(y,0f,h-height);
        }
        float maxR=Math.min(width,height)*.5f;
        float radius=p.radius*u;
        if (type==0 && c.on(CONCENTRIC) && screenRadius>0) {
            // Match the two contours at 45 degrees. Continuous corners use a longer tangent.
            float inset=(w-width)/2;
            if (screenRadius>inset) radius=(screenRadius-inset)/(c.get(SHAPE)==0?.8f:1);
        }
        float r=c.get(SHAPE)==2?maxR:Math.min(maxR,c.on(RADIUS_CUSTOM)?c.dp(RADIUS)*density:radius);
        if (!manualPad && n>4) sidePad=r*.28f;
        if (adaptive) sidePad=Math.min(sidePad,width/(n+2));
        if (!free) sidePad=Math.min(sidePad,Math.max(0,(width-n*44*density)/2));
        float room=Math.max(1,width-2*sidePad);
        if (adaptive) {
            // Prefer the measured native size. Only shrink it when even the minimum
            // gaps do not fit, e.g. before the post-rotation rebind.
            float minGap=Math.min(5*density,room/n*.12f);
            size=Math.min(size,Math.max(1,(float)Math.floor((room-minGap*(n-1))/n)));
        } else if (!free || autoSize && n>4) {
            float minGap=Math.min(5*density,room/n*.12f);
            if (systemIcon<=0 || c.get(SIZE)!=100)
                size=Math.min(Math.min(size,height*.94f),(room-minGap*(n-1))/n);
        }
        float step=n==1 ? 0 : size+gap;
        if (n>1 && !manualGap && manualPad && c.get(ICON_LAYOUT)==0 && c.get(WIDTH_MODE)!=1)
            step=Math.max(free?1:size,(room-size)/(n-1));
        else if (n>1 && (!free || !manualGap && !manualPad))
            step=Math.max(size,Math.min(step,(room-size)/(n-1)));
        if (adaptive) step=Math.min(step,(room-size)/(n-1));
        float start=switch (c.get(ICON_LAYOUT)) {
            case 2 -> x+sidePad+size/2;
            case 3 -> x+width-sidePad-size/2-step*(n-1);
            default -> x+(width-step*(n-1))/2;
        };
        float center=y+height/2+c.dp(ICON_Y)*density;
        if (!free) center=Math.clamp(center,size/2,h-size/2);
        return new DockGeometry(x,y,width,height,r,size,start,center,step);
    }

    DockGeometry offset(float dx,float dy) {
        return new DockGeometry(x+dx,y+dy,width,height,radius,icon,first+dx,centerY+dy,spacing);
    }

    static int screenRadius(android.view.View root) {
        android.view.WindowInsets insets=root.getRootWindowInsets();
        if (insets==null) return 0;
        var left=insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT);
        var right=insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT);
        if (left==null) return right==null?0:right.getRadius();
        return right==null?left.getRadius():Math.min(left.getRadius(),right.getRadius());
    }
}
