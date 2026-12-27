package dev.howard.colorosenhance.controlcenter;

import java.util.Map;
import static dev.howard.colorosenhance.controlcenter.CloudCardTint.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class CloudCardTintTest {
    @Test public void tintPreservesSourceRgbTransparencyAndCache() {
        float[] full=new float[20],adjusted=new float[20];
        full[0]=3;
        full[1]=2;
        for(int i=0;i<4;i++)stop(full,i,0x80112233);
        float[] original=full.clone();
        assertTrue(attenuate(full,adjusted,DEFAULT_TINT));
        assertArrayEquals(original,full,0);
        for(int i=0;i<20;i++)
            assertEquals(i==5 || i==9 ? .15f*128/255 : full[i],adjusted[i],.000001);
        assertEquals(0x11/255f,adjusted[2],0);
        assertEquals(0x22/255f,adjusted[3],0);
        assertEquals(0x33/255f,adjusted[4],0);
        assertFalse(attenuate(full,adjusted,100));
        assertFalse(attenuate(full,full,20));
        full[1]=5;
        assertFalse(attenuate(full,adjusted,20));
        full[1]=1;
        for (Object v:new Object[]{-1,101,"0",0f})
            assertEquals(15,from(Map.of("enabled",true,TINT_ENABLED,true,TINT,v)).tint());
        for(int i=0;i<100;i++){
            for(int a=0;a<256;a++) {
                stop(full,0,(a<<24)|0x123456);
                assertEquals(a>0,attenuate(full,adjusted,i));
                assertEquals(a/255f * (i/100f),adjusted[5],.000001);
                assertEquals(a/255f,full[5],0);
            }
        }
    }
}
