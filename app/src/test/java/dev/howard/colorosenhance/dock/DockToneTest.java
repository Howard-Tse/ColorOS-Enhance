package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RenderNode;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DockToneTest {
    @Test public void sameConfigSwitchesLightingWithoutChangingLens() {
        var c=new DockConfig(Map.of(LIGHT.key,78));
        var glass=new DockGlass();
        glass.configure(c,2,false,0);
        var day=DockCompositor.material(c,2,glass.tone());
        assertEquals(.05f,glass.tone().opacity(c),.001f);
        glass.configure(c,2,true,0);
        var night=DockCompositor.material(c,2,glass.tone());
        assertEquals(.07f,glass.tone().opacity(c),.001f);
        assertEquals(day.lens(),night.lens());
        assertEquals(day.bandWidth(),night.bandWidth(),0);
        assertEquals(day.depth(),night.depth(),0);
        assertEquals(.78f,day.light().strength(),.001f);
        assertEquals(.78f*.82f,night.light().strength(),.001f);
        assertTrue(night.light().reflection()>day.light().reflection());
        assertTrue(night.light().shade()<day.light().shade());
        glass.configure(c,2,false,0);
        assertEquals(day,DockCompositor.material(c,2,glass.tone()));
    }

    @Test public void explicitModeAndWallpaperBeatSystemNight() {
        var c=new DockConfig(Map.of(THEME.key,1));
        assertEquals(DockTone.LIGHT_MODE,DockTone.resolve(c,true,Color.WHITE));
        assertEquals(DockTone.DARK_MODE,DockTone.resolve(c,false,Color.BLACK));
        assertEquals(DockTone.DARK_MODE,DockTone.resolve(c,true,0));
        assertEquals(DockTone.LIGHT_MODE,DockTone.resolve(c,false,0));
        assertEquals(DockTone.LIGHT_MODE,DockTone.resolve(new DockConfig(Map.of(THEME.key,2)),true,Color.BLACK));
        assertEquals(DockTone.DARK_MODE,DockTone.resolve(new DockConfig(Map.of(THEME.key,3)),false,Color.WHITE));
    }

    @Test public void explicitPlateAndDisabledLightsSurviveThemeChanges() {
        var c=new DockConfig(Map.of(LIGHT_ALPHA.key,19,DARK_ALPHA.key,13,
                SHADOW.key,0,LIGHT.key,0,INNER.key,0,REFLECTION.key,0));
        assertEquals(.19f,DockTone.LIGHT_MODE.opacity(c),.001f);
        assertEquals(.13f,DockTone.DARK_MODE.opacity(c),.001f);
        for (var tone:DockTone.values()) {
            assertEquals(0,tone.outer(c),0);
            assertEquals(0,tone.inner(c),0);
            assertEquals(0,tone.highlight(c),0);
            assertEquals(0,tone.reflection(c),0);
        }
    }

    private static Bitmap plate(DockGlass glass,float phase,boolean hardware) throws Exception {
        int w=480,h=260;
        var g=new DockGeometry(30,60+phase,420,140,59,84,90,100,130+phase);
        var b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        var node=new RenderNode("plate");
        node.setPosition(0,0,w,h);
        Canvas canvas=hardware?node.beginRecording(w,h):new Canvas(b);
        canvas.drawColor(Color.rgb(128,128,128));
        glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,null,0,0,w,h,-1,true);
        if (!hardware) return b;
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void fractionalShadowHasNoSolidCasterOrMissingFalloff() throws Exception {
        var glass=new DockGlass();
        for (boolean night:new boolean[]{false,true}) {
            var c=new DockConfig(Map.of(LIGHT_ALPHA.key,0,DARK_ALPHA.key,0));
            glass.configure(c,2,night,0);
            for (boolean hardware:new boolean[]{false,true}) {
                for (float phase:new float[]{0,.25f,.5f,.75f}) {
                    var b=plate(glass,phase,hardware);
                    assertEquals(128,Color.green(b.getPixel(240,130)));
                    assertTrue(Color.green(b.getPixel(240,203))<128);
                    for (int y:new int[]{59,60,61,199,200,201}) {
                        int green=Color.green(b.getPixel(240,y));
                        assertTrue("unexpected shadow at "+y+" offset "+phase+" = "+green,green>=117 && green<=128);
                    }
                }
            }
        }
    }

    @Test public void tintRepaintsAcrossDayNightDayOnTheSamePlate() throws Exception {
        var glass=new DockGlass();
        var c=new DockConfig(Map.of(PRESET.key,2,SHADOW.key,0));
        glass.configure(c,2,false,0);
        var a=plate(glass,.5f,true);
        glass.configure(c,2,true,0);
        var b=plate(glass,.5f,true);
        assertTrue(Color.green(a.getPixel(240,130))>128);
        assertTrue(Color.green(b.getPixel(240,130))<128);
        assertEquals(a.getPixel(1,1),b.getPixel(1,1));
        glass.configure(c,2,false,0);
        assertTrue(a.sameAs(plate(glass,.5f,true)));
    }
}
