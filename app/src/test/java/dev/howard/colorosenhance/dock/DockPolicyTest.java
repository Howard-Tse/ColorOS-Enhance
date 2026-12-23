package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public class DockPolicyTest {
    private final DockConfig defaults=new DockConfig(Map.of("enabled",true));

    @Test public void denseTabletKeepsOuterIconsOnScreenAndReducesHeight() {
        var compact=new DockConfig(Map.of(WIDTH_MODE.key,1,GAP_CUSTOM.key,true,GAP.key,150,
                HEIGHT_CUSTOM.key,true,HEIGHT.key,1024));
        for (var c:new DockConfig[]{compact,defaults}) {
            var wide=DockGeometry.fit(c,3000,2120,2.5f,10,0,144,true);
            var tall=DockGeometry.fit(c,2120,3000,2.5f,14,0,110,true);
            assertEquals(110,tall.icon(),0);
            assertTrue(tall.height()<wide.height());
            assertTrue(tall.y()>2718);
            assertEquals(3000-tall.y()-tall.height(),2120-wide.y()-wide.height(),.01f);
            assertTrue(tall.x()>0 && tall.x()+tall.width()<2120);
            assertTrue(tall.first()-tall.icon()/2>tall.x());
            assertTrue(tall.first()+13*tall.spacing()+tall.icon()/2<tall.x()+tall.width());
            assertTrue(tall.spacing()>tall.icon());
            assertEquals(1060,tall.first()+6.5f*tall.spacing(),.01);
            assertEquals(wide,DockGeometry.fit(c,3000,2120,2.5f,10,0,144));
        }
        // Launcher can still report the old landscape size during rotation.
        var pending=DockGeometry.fit(compact,2120,3000,2.5f,14,0,144,true);
        assertTrue(pending.icon()<144);
        assertTrue(pending.spacing()>pending.icon());
        assertTrue(pending.first()+13*pending.spacing()+pending.icon()/2<2120);
        assertEquals(DockGeometry.fit(compact,2120,3000,2.5f,14,0,144),
                DockGeometry.fit(compact,2120,3000,2.5f,14,0,144,false));
    }

    @Test public void glassFollowsTheLessVisibleNativeLayerInBothDirections() {
        assertEquals(1,DockMotion.material(0,0,1),0);
        assertEquals(0,DockMotion.material(1,0,1),0);
        assertEquals(0,DockMotion.material(0,1,1),0);
        assertEquals(.25f,DockMotion.material(.5f,.25f,.5f),.001f);
        assertEquals(1,DockMotion.material(-1,Float.NaN,1),0);
        assertEquals(0,DockMotion.material(0,0,0),0);
        for(int i=0;i<100;i++) {
            float t=i/100f;
            float a=DockMotion.material(t,0,1);
            assertEquals(a,DockMotion.material(0,t,1),0);
            assertTrue(a>=DockMotion.material(t+.01f,0,1));
        }
    }

    @Test public void optInAndInvalidPreferencesFailBackToReferenceValues() {
        assertFalse(new DockConfig(Map.of()).enabled);
        assertFalse(new DockConfig(Map.of("enabled",true,PRESET.key,3)).enabled);
        var c=new DockConfig(Map.of("enabled",true,PROFILE.key,999,LOCK.key,"2",GESTURE.key,0,
                "dock_light_color","xyz","dock_dark_color","123abc"));
        assertTrue(c.enabled);
        assertEquals(0,c.get(PROFILE));
        assertEquals(0,c.get(LOCK));
        assertTrue(c.on(GESTURE));
        assertEquals(defaults.light,c.light);
        assertEquals(0xff123abc,c.dark);
        assertEquals(5f,c.dp(MASS),0);
        assertEquals(600,c.get(STIFFNESS));
        assertEquals(700,c.get(DAMPING));
        assertFalse(UNLOCK_MS.visible(Map.of()));
        assertTrue(UNLOCK_MS.visible(Map.of(GESTURE.key,false)));
        assertTrue(LOCK_Y.visible(Map.of(LOCK.key,2)));
        assertFalse(LOCK_Y.visible(Map.of(LOCK.key,3)));
    }

    @Test public void systemSizeReplacesOnlyTheReferenceGlyphAndKeepsTheDefaultGrid() {
        var nativeSize=DockGeometry.fit(defaults,1272,2772,3,4,0,196);
        var larger=DockGeometry.fit(new DockConfig(Map.of(SIZE.key,115)),1272,2772,3,4,0,196);
        assertEquals(196,nativeSize.icon(),0);
        assertEquals(225,larger.icon(),0);
        assertEquals(nativeSize.first(),larger.first(),.01);
        assertEquals(nativeSize.spacing(),larger.spacing(),.01);
        assertEquals(196,DockGeometry.fit(defaults,1272,2772,3,6,0,196).icon(),0);
        var manual=new DockConfig(Map.of(GAP_CUSTOM.key,true,GAP.key,100));
        assertEquals(226,DockGeometry.fit(manual,1272,2772,3,4,0,196).spacing(),.01);
    }

    @Test public void smallSystemGlyphsKeepReferenceInsetsAndBottomThroughReorder() {
        var ref=DockGeometry.fit(defaults,1272,2772,3.5f,4);
        for (int count:new int[]{0,1,3,4,5}) {
            var row=DockGeometry.fit(defaults,1272,2772,3.5f,count,160,196);
            assertEquals(196,row.icon(),0);
            assertEquals(286.56,row.height(),.02);
            assertEquals(ref.height()-ref.icon(),row.height()-row.icon(),.01);
            assertEquals(ref.y()+ref.height(),row.y()+row.height(),.01);
            assertEquals(row.centerY(),row.y()+row.height()/2,.01);
            assertEquals(ref.width(),row.width(),0);
            assertTrue(row.radius()<=row.height()/2);
        }
        var preview=DockGeometry.preview(defaults,294,640,1,0);
        assertEquals(45+66*294f/927,preview.height(),.01);
        var explicit=new DockConfig(Map.of(HEIGHT_CUSTOM.key,true,HEIGHT.key,1050));
        assertEquals(367.5,DockGeometry.fit(explicit,1272,2772,3.5f,4,0,196).height(),.01);
        for (DockOption o:new DockOption[]{PROFILE,ICON_LAYOUT,LABEL}) {
            var c=new DockConfig(Map.of(o.key,1));
            assertEquals(DockGeometry.fit(c,1272,2772,3.5f,4).height(),
                    DockGeometry.fit(c,1272,2772,3.5f,4,0,196).height(),0);
        }
        assertEquals(ref.height(),DockGeometry.fit(defaults,1272,2772,3.5f,4,0,240).height(),0);
    }

    @Test public void fourSystemIconsUseTheSmallIconPitchWithoutChangingSavedSpacing() {
        var row=DockGeometry.fit(defaults,1272,2772,3.5f,4,0,196);
        assertEquals(196,row.icon(),0);
        assertEquals(80.9,row.spacing()-row.icon(),.1);
        assertEquals(76,row.first()-row.icon()/2-row.x(),.2);
        assertEquals(636,row.first()+1.5*row.spacing(),.01);
        var saved=new DockConfig(Map.of(GAP_CUSTOM.key,true,GAP.key,146));
        var manual=DockGeometry.fit(saved,1272,2772,3.5f,4,0,196);
        assertEquals(247.1,manual.spacing(),.01);
        assertEquals(row.width(),manual.width(),0);
        assertEquals(row.centerY(),manual.centerY(),0);
        var preview=DockGeometry.preview(defaults,294,640,1,0);
        assertEquals(45,preview.icon(),0);
        assertEquals(64,preview.spacing(),.01);
        assertEquals(51,preview.first(),.01);
        var other=DockGeometry.fit(defaults,1272,2772,3.5f,3,0,196);
        assertEquals(DockGeometry.fit(defaults,1272,2772,3.5f,3).spacing(),other.spacing(),.01);
    }

    @Test public void profilesUseLogicalScreenWidthRatherThanPhysicalPixels() {
        var match=new DockConfig(Map.of(PROFILE.key,6));
        DockGeometry phone=DockGeometry.fit(match,402,150,1,4);
        assertEquals(17,phone.x(),.001);
        assertEquals(368,phone.width(),.001);
        assertEquals(103.3333,phone.height(),.001);
        assertEquals(39,phone.radius(),.001);
        assertEquals(64,phone.icon(),.001);
        assertEquals(62.3333,phone.first(),.001);
        DockGeometry plus=DockGeometry.fit(match,1290,420,3,4);
        assertEquals(14*3,plus.x(),.001);
        assertEquals(402*3,plus.width(),.001);
        assertEquals(106*3,plus.height(),.001);
        assertEquals(41*3,plus.radius(),.001);
        assertEquals(68*3,plus.icon(),.001);
        assertEquals(420-(106+14)*3,plus.y(),.001);
    }

    @Test public void screenshotInsetsAndScreenCornerAreIndependentOfLogicalDensity() {
        for(float density:new float[]{2,2.5f,3}) {
            DockGeometry g=DockGeometry.fit(defaults,927,2014,density,4);
            assertEquals(34,g.x(),.001);
            assertEquals(1741,g.y(),.001);
            assertEquals(239,g.height(),.001);
            assertEquals(173,g.icon(),.001);
            assertEquals(67,g.first()-g.icon()/2,.001);
            assertEquals(927-67,g.first()+3*g.spacing()+g.icon()/2,.001);
            assertEquals(34,2014-g.y()-g.height(),.001);
            assertEquals(100,DockGeometry.fit(defaults,927,2014,density,4,114).radius(),.001);
        }
    }

    @Test public void freeControlsKeepRequestedDistancesEvenWhenTheyExceedTheStockRow() {
        var options=new HashMap<String,Object>();
        options.put(HEIGHT_CUSTOM.key,true);
        options.put(HEIGHT.key,1610);
        options.put(GAP_CUSTOM.key,true);
        options.put(GAP.key,770);
        options.put(SIZE.key,160);
        options.put(ICON_Y.key,410);
        options.put(X.key,540);
        for(int offset=-2000;offset<=1400;offset+=10) {
            options.put(Y.key,offset);
            var g=DockGeometry.fit(new DockConfig(options),927,240,3,4);
            assertEquals(483,g.height(),.001);
            assertEquals(34+162,g.x(),.001);
            assertEquals(240-34+offset*.3f,g.y()+g.height(),.001);
            assertEquals(g.y()+g.height()/2+123,g.centerY(),.001);
            assertEquals(173*1.6f,g.icon(),.001);
            assertEquals(g.icon()+231,g.spacing(),.001);
        }
        for(int pad:new int[]{10,140,250}) {
            var c=new DockConfig(Map.of(PAD_CUSTOM.key,true,PAD.key,pad));
            var g=DockGeometry.fit(c,927,2014,2,4);
            assertEquals(pad*.2f,g.first()-g.icon()/2-g.x(),.001);
        }
    }

    @Test public void autoWidthGrowsAndCapsAtAvailableSpace() {
        var c=new DockConfig(Map.of(WIDTH_MODE.key,1,SHAPE.key,2,FREE.key,false));
        float last=0;
        for(int n=1;n<=6;n++) {
            DockGeometry g=DockGeometry.fit(c,402,150,1,n);
            assertTrue(g.width()>=last);
            assertEquals(Math.min(g.width(),g.height())/2,g.radius(),.001);
            assertEquals(201,g.first()+g.spacing()*(n-1)/2,.001);
            last=g.width();
        }
        assertEquals(402,last,0);
    }

    @Test public void constrainedExtremeInputsStayWithinHostAndIconsNeverOverlap() {
        Random random=new Random(27);
        for (int i=0;i<1200;i++) {
            var v=new HashMap<String,Object>();
            for (var o:values()) {
                if (o.flag) v.put(o.key,random.nextBoolean());
                else v.put(o.key,random.nextInt(o.max-o.min+1)+o.min);
            }
            v.put(FREE.key,false);
            int n=i%7;
            float dp=1+random.nextFloat()*3, w=(280+random.nextInt(490))*dp, h=(56+random.nextInt(140))*dp;
            var g=DockGeometry.fit(new DockConfig(v),w,h,dp,n);
            assertTrue(g.x()>=0 && g.y()>=0 && g.x()+g.width()<=w+.01 && g.y()+g.height()<=h+.01);
            assertTrue(g.icon()>0 && (n<2 || g.spacing()+.01>=g.icon()));
            assertTrue(g.first()-g.icon()/2>=g.x()-.01);
            assertTrue(g.first()+g.spacing()*(n-1)+g.icon()/2<=g.x()+g.width()+.01);
            assertTrue(g.centerY()>=g.icon()/2 && g.centerY()+g.icon()/2<=h+.01);
        }
    }

    @Test public void drawerOpacityReversesWithTheDragRatherThanTheStateCallback() {
        assertEquals(1,DockMotion.drawer(1,true,false),0);
        assertEquals(0,DockMotion.drawer(0,true,false),0);
        assertEquals(.5f,DockMotion.drawer(.5f,true,false),0);
        assertEquals(1,DockMotion.drawer(.2f,true,true),.001f);
        assertEquals(0,DockMotion.drawer(.7f,false,false),0);
        float previous=0;
        for (int i=1;i<=100;i++) {
            float p=i/100f;
            float opacity=DockMotion.drawer(p,true,false);
            assertTrue(opacity>previous && opacity-previous<.016f);
            assertEquals(opacity,DockMotion.drawer(1-p,false,true),.0001f);
            previous=opacity;
        }
    }

    @Test public void followsStockTravelWithoutDoublingPositionOrAlpha() {
        for (int i=0;i<=100;i++) {
            float alpha=i/100f, y=250*(1-alpha);
            var frame=DockMotion.follow(defaults,250,y,alpha,alpha);
            assertEquals(0,frame.dy(),.001);
            assertEquals(alpha,frame.alpha()*alpha,.001);
            assertEquals(alpha,frame.blur(),.001);
        }
        assertEquals(DockMotion.Frame.IDLE,DockMotion.lock(defaults,250,1,DockMotion.Frame.IDLE));
        var custom=new DockConfig(Map.of(TRAVEL.key,150));
        assertEquals(50,DockMotion.unlock(custom,200,.5f,100,1,true).dy(),.001);
    }

    @Test public void delayedFirstSpringSampleCannotRestartTheFade() {
        var custom=new DockConfig(Map.of(TRAVEL.key,120,SCALE.key,85));
        float last=0;
        int i=0;
        for(float y:new float[]{250,250,250,249,195,110,30,0,-3,0,0}) {
            var frame=DockMotion.follow(custom,250,y,1,i++/10f);
            assertTrue(frame.alpha()>=last);
            assertEquals(.2f*Math.max(0,y),frame.dy(),.001);
            last=frame.alpha();
        }
        assertEquals(1,last,0);
    }

    @Test public void renderThreadHoldingStartValueCannotKeepGlassInvisible() {
        for (float start:new float[]{0,250}) {
            var frame=DockMotion.follow(defaults,start,start,1,.75f);
            assertEquals(.75f,frame.alpha(),.001);
            assertEquals(.75f,frame.blur(),.001);
            assertEquals(0,frame.dy(),.001);
            assertEquals(DockMotion.Frame.IDLE,DockMotion.follow(defaults,start,start,1,1));
        }
    }

    @Test public void customTransitionsUseFiniteEndpointsAndCanReverseMidFlight() {
        for (int i=0;i<4;i++) {
            var c=new DockConfig(Map.of(CURVE.key,i,LOCK.key,2,LOCK_Y.key,80,UNLOCK.key,3,SCALE_ONLY.key,100));
            float last=0;
            for (int j=0;j<=100;j++) {
                float t=DockMotion.progress(c,j/100f);
                assertTrue(t>=last && t<=1);
                last=t;
            }
            assertEquals(1,last,0);
            var entry=DockMotion.unlock(c,125,.45f,0,1,false);
            assertEquals(1,entry.scale(),0);
            assertEquals(entry,DockMotion.lock(c,125,0,entry));
            var locked=DockMotion.lock(c,125,1,entry);
            assertEquals(100,locked.dy(),.001);
            assertEquals(0,locked.alpha(),0);
            assertEquals(DockMotion.Frame.IDLE,DockMotion.unlock(c,125,1,0,1,false));
        }
    }
}
