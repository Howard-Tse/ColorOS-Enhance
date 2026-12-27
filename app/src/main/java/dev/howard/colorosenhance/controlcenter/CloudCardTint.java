package dev.howard.colorosenhance.controlcenter;

import java.util.Map;

/** Applied only when the Fluid Cloud master and the card tint override are both on. */
public record CloudCardTint(int tint) {
    public static final String TINT_ENABLED = "notification_card_tint_enabled";
    public static final String TINT = "notification_glass_tint";
    public static final int DEFAULT_TINT = 15;

    public static CloudCardTint from(Map<String, ?> values) {
        boolean on = Boolean.TRUE.equals(values.get("enabled")) && Boolean.TRUE.equals(values.get(TINT_ENABLED));
        int amount = values.get(TINT) instanceof Integer n && n >= 0 && n <= 100 ? n : DEFAULT_TINT;
        return new CloudCardTint(on ? amount : 100);
    }

    public boolean active() { return tint >= 0 && tint < 100; }

    static void stop(float[] data,int index,int color) {
        int offset=2+4*index;
        data[offset]=(color>>>16&255)/255f;
        data[offset+1]=(color>>>8&255)/255f;
        data[offset+2]=(color&255)/255f;
        data[offset+3]=(color>>>24)/255f;
    }

    static boolean attenuate(float[] source,float[] dest,int percent) {
        if(percent<0 || percent>=100 || source==dest || source.length!=20 || dest.length!=20)return false;
        int count=(int)source[1];
        if(count<1 || count>4 || count!=source[1])return false;
        System.arraycopy(source,0,dest,0,20);
        boolean visible=false;
        for(int i=0;i<count;i++){
            int alpha=5+4*i;
            visible|=dest[alpha]>0f;
            dest[alpha]*=percent/100f;
        }
        return visible;
    }
}
