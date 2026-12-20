package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

/** Only the delta from Launcher is applied. Its own transform, window and animation remain authoritative. */
final class DockMotion {
    record Frame(float dy, float scale, float alpha, float blur, float rim) {
        static final Frame IDLE = new Frame(0,1,1,1,1);
        Frame blend(Frame target, float t) {
            if (t<=0) return this;
            if (t>=1) return target;
            return new Frame(dy+(target.dy-dy)*t,scale+(target.scale-scale)*t,
                    alpha+(target.alpha-alpha)*t,blur+(target.blur-blur)*t,rim+(target.rim-rim)*t);
        }
    }

    static float progress(DockConfig c, float fraction) {
        float t=Math.clamp(fraction,0f,1f);
        if (t==0 || t==1) return t;
        double curve=switch (c.get(CURVE)) {
            case 1 -> 1-Math.pow(1-t,3);
            case 2 -> t*t*(3-2*t);
            case 3 -> t;
            default -> {
                // Normalize the spring to a finite duration. Apple and Android use different damping units.
                double speed=Math.sqrt(c.get(STIFFNESS)/(120*c.dp(MASS)));
                double decay=Math.clamp(7*speed*700/c.get(DAMPING),.5,24);
                yield (1-(1+decay*t)*Math.exp(-decay*t))/(1-(1+decay)*Math.exp(-decay));
            }
        };
        return (float)Math.max(0,curve + c.ratio(BOUNCE)*.15*Math.sin(Math.PI*t)*Math.sin((t-.36)*2*Math.PI));
    }

    // ColorOS animates wallpaper and icons independently. Use the less visible
    // of the two and preserve the view hierarchy's own alpha multiplication.
    static float material(float wallpaperBlur,float iconBlur,float rowAlpha) {
        float blur=Math.max(progressValue(wallpaperBlur),progressValue(iconBlur));
        float t=1-blur;
        return Math.clamp(rowAlpha,0f,1f)*t*t*(3-2*t);
    }

    static float progressValue(float value) {
        return Float.isFinite(value) && value>=0 && value<=1 ? value : 0;
    }

    // Launcher reports 1 at home and 0 in the app drawer. A cancelled drag
    // traverses the same curve in reverse, independently of state callbacks.
    static float drawer(float progress,boolean home,boolean apps) {
        float p=Math.clamp(progress,0f,1f);
        float t=p*p*(3-2*p);
        return (home?t:0)+(apps?1-t:0);
    }

    static Frame recents(DockConfig c,float height,float hidden) {
        float t=Math.clamp(hidden,0f,1f);
        if (t==0) return Frame.IDLE;
        float alpha=1-t*t*(3-2*t);
        return new Frame(height*c.ratio(RECENTS_Y)*t,1-(1-c.ratio(RECENTS_SCALE))*t,
                alpha,1,1-t);
    }

    static Frame lock(DockConfig c, float distance, float elapsed, Frame start) {
        int style=c.get(LOCK);
        if (style==0) return Frame.IDLE;
        Frame end=new Frame(style==2?distance*c.ratio(LOCK_Y):0,style==3?c.ratio(LOCK_SCALE):1,0,0,0);
        return start.blend(end,Math.clamp(progress(c,elapsed),0,1));
    }

    static Frame unlock(DockConfig c, float distance, float elapsed, float nativeY, float nativeAlpha,
                        boolean following) {
        int style=c.get(UNLOCK);
        if (style==1) return Frame.IDLE;
        if (elapsed>=1 && nativeY==0) return Frame.IDLE;
        float t=following ? elapsed : progress(c,elapsed);
        float visible=Math.clamp(t,0,1);
        float rest=1-t;
        float shift=style==0 || style==2 ? distance*c.ratio(TRAVEL)*rest-nativeY : -nativeY;
        float scale=style==3 ? c.ratio(SCALE_ONLY) : style==0?c.ratio(SCALE):1;
        float alpha=c.ratio(ALPHA)+(1-c.ratio(ALPHA))*visible;
        // Applying a second copy of the parent alpha makes the dock appear too late.
        if (nativeAlpha>0) alpha=Math.min(1,alpha/nativeAlpha);
        return new Frame(shift,1+(scale-1)*rest,alpha,c.on(GLASS_FADE)?visible:1,c.on(LIGHT_FADE)?visible:1);
    }

    static Frame follow(DockConfig c,float startY,float currentY,float alpha,float time) {
        // The native spring has a start delay. Use one continuous clock for
        // custom opacity/scale and only the observed displacement for travel.
        Frame timed=unlock(c,0,time,0,alpha,true);
        if (startY<=1 || currentY<=0 || time>=1) return timed;
        int style=c.get(UNLOCK);
        float delta=style==0 || style==2 ? c.ratio(TRAVEL)-1 : -1;
        return new Frame(currentY*delta,timed.scale,timed.alpha,timed.blur,timed.rim);
    }
}
