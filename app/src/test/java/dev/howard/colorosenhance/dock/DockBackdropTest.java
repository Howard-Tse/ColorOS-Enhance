package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DockBackdropTest {
    public static class Surface extends ColorDrawable {
        public Surface() { super(Color.WHITE); }
        int pixels, radiusChanges, draws, hides;
        @Override public boolean setVisible(boolean visible,boolean restart) {
            if (!visible && isVisible()) hides++;
            return super.setVisible(visible,restart);
        }
        float corner;
        public void setBlurRadius(int value) { pixels=value; radiusChanges++; }
        public void setCornerRadius(float value) { corner=value; }
        @Override public void draw(Canvas canvas) { draws++; }
    }
    public static class Owner {
        final Surface surface=new Surface();
        public Surface createBackgroundBlurDrawable() { return surface; }
    }
    public static class Incompatible {
        public ColorDrawable createBackgroundBlurDrawable() {
            throw new AssertionError("Factory must not run without the corner and blur setters");
        }
    }

    @Test public void resolvesCapabilitiesBeforeCreatingARegion() {
        assertThrows(NoSuchMethodException.class,()->DockBackdrop.Region.create(new Incompatible()));
    }

    @Test public void liveWallpaperModesUseOneRoundedRegionAndReleaseIt() throws Exception {
        var owner=new Owner();
        Surface surface=owner.surface;
        var blur=new DockBackdrop(new View(RuntimeEnvironment.getApplication()));
        var glass=new DockGlass(blur);
        var options=new DockConfig(Map.of("enabled",true));
        var g=DockGeometry.fit(options,402,150,1,4);
        glass.configure(options,1,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var node=new RenderNode("DockBackdrop");
        var canvas=node.beginRecording(402,150);
        try {
            for(int i=0;i<2;i++) {
                assertEquals(DockGlass.Source.WINDOW,glass.draw(canvas,g,g.width(),.5f,DockMotion.Frame.IDLE,
                        null,null,0,0,402,150));
            }
            assertFalse(glass.details(DockGlass.Source.WINDOW),glass.degraded(DockGlass.Source.WINDOW));
            assertEquals(1,surface.radiusChanges);
            assertEquals(2,surface.draws);
            assertEquals(new Rect(15,32,387,135),surface.getBounds());
            assertEquals(128,surface.getAlpha());
            assertEquals(g.radius()*.80f,surface.corner,.001);
            int liquidRadius=surface.pixels;
            assertTrue(liquidRadius>0);
            glass.hide();
            assertFalse(surface.isVisible());
            glass.configure(new DockConfig(Map.of(RENDER.key,1)),1,false,0);
            assertEquals(DockGlass.Source.WINDOW,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    null,null,0,0,402,150));
            assertTrue(surface.pixels>liquidRadius);
            assertTrue(surface.isVisible());
            glass.configure(new DockConfig(Map.of(RENDER.key,2)),1,false,0);
            assertEquals(DockGlass.Source.LIGHT,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    null,null,0,0,402,150));
            assertFalse(surface.isVisible());
            assertEquals(3,surface.draws);
            glass.configure(options,1,false,0);
            glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,null,0,0,402,150);
            assertTrue(surface.isVisible());
        } finally {
            node.endRecording();
            glass.release();
        }
        assertFalse(surface.isVisible());
    }

    @Test public void windowRegionSurvivesLiveFramesExpiryAndResumptionWithoutReregistration() throws Exception {
        var view=new View(RuntimeEnvironment.getApplication());
        var owner=new Owner();
        var blur=new DockBackdrop(view);
        var glass=new DockGlass(blur);
        var stream=new DockLiveWallpaper(view,null,glass);
        var config=new DockConfig(Map.of("enabled",true));
        var g=DockGeometry.fit(config,402,150,1,4);
        glass.configure(config,1,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var frame=Bitmap.createBitmap(201,437,Bitmap.Config.ARGB_8888);
        var node=new RenderNode("wallpaper");
        try {
            int index=0;
            for (long now:new long[]{0,33,66,406,466,510,555}) {
                if (now!=466 && now!=406) stream.accept(frame,null,0,402,874,now);
                Bitmap image=stream.current(g,0,724,now);
                var canvas=node.beginRecording(402,150);
                var source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,
                        image,0,724,402,874,stream.weight(now));
                node.endRecording();
                boolean live=now==33 || now==66 || now==406 || now==555;
                assertEquals(now==406?.5f:live?1f:0f,stream.weight(now),.001f);
                assertEquals(live?DockGlass.Source.LIVE:DockGlass.Source.WINDOW,source);
                assertTrue("lost the blur region at "+now,owner.surface.isVisible());
                assertEquals(0,owner.surface.hides);
                assertEquals(++index,owner.surface.draws);
                assertEquals(1,owner.surface.radiusChanges);
            }
        } finally {
            stream.stop();
            glass.release();
        }
        assertEquals(1,owner.surface.hides);
        assertFalse(frame.isRecycled());
    }

    @Test public void classicReturningTextureFadesOverTheSameBackgroundWithAMoreTransparentCenter() throws Exception {
        var owner=new Owner();
        var blur=new DockBackdrop(new View(RuntimeEnvironment.getApplication()));
        var glass=new DockGlass(blur);
        var config=new DockConfig(Map.of(LIGHT.key,0,PROFILE.key,3,INNER.key,0,LIGHT_ALPHA.key,0,
                SATURATION.key,100,SHADOW.key,0,BLUR.key,65,LENS.key,1,BAND.key,145,LIVE_CENTER.key,18));
        var g=DockGeometry.fit(config,402,150,1,4);
        glass.configure(config,1,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        Bitmap paper=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.RED);
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        try {
            for(float mix:new float[]{0,.5f,1}) {
                var node=new RenderNode("live-reveal");
                node.setPosition(0,0,402,150);
                var canvas=node.beginRecording(402,150);
                canvas.drawColor(Color.BLUE);
                var source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,paper,0,0,402,150,mix);
                node.endRecording();
                assertEquals(glass.details(source),DockGlass.Source.LIVE,source);
                var hardware=(Bitmap)render.invoke(null,node,402,150);
                var image=hardware.copy(Bitmap.Config.ARGB_8888,false);
                int center=image.getPixel(201,80);
                assertEquals(255*config.ratio(LIVE_CENTER)*mix,Color.red(center),2);
                assertEquals(255,Color.red(center)+Color.blue(center),2);
                // Full strength is confined to the outer ray. No opaque inner band
                // or second highlight between the contour and the clear center.
                assertEquals(255*mix,Color.red(image.getPixel(201,30)),20);
                assertEquals(190*mix,Color.red(image.getPixel(201,31)),8);
                assertEquals(67*mix,Color.red(image.getPixel(201,35)),8);
                for(int y=31;y<=47;y++)
                    assertTrue(Color.red(image.getPixel(201,y))<=Color.red(image.getPixel(201,y-1))+1);
                assertEquals(DockConfig.liveRadius(1,config.blur()),owner.surface.pixels);
                assertEquals(1,owner.surface.radiusChanges);
                assertEquals(0,owner.surface.hides);
            }
        } finally {glass.release();}
    }

    @Test public void classicCompositorUpdatesCenterWithoutANewWallpaperBuffer() throws Exception {
        var owner=new Owner();
        var blur=new DockBackdrop(new View(RuntimeEnvironment.getApplication()));
        var glass=new DockGlass(blur);
        var config=new DockConfig(Map.of(LIGHT.key,0,STROKE.key,0,INNER.key,0,LIGHT_ALPHA.key,0,
                SATURATION.key,100,SHADOW.key,0,LENS.key,1,BAND.key,145));
        var g=DockGeometry.fit(config,927,320,2.25f,4);
        glass.configure(config,2.25f,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var held=Bitmap.createBitmap(927,320,Bitmap.Config.ARGB_8888);
        held.eraseColor(Color.RED);
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        try {
            for (int current:new int[]{Color.BLUE,Color.GREEN}) {
                var node=new RenderNode("new underlay, same edge");
                node.setPosition(0,0,927,320);
                var canvas=node.beginRecording(927,320);
                canvas.drawColor(current);
                glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,held,0,0,927,320,1);
                node.endRecording();
                Bitmap result=((Bitmap)render.invoke(null,node,927,320)).copy(Bitmap.Config.ARGB_8888,false);
                assertTrue(Color.red(result.getPixel(463,48))>160);
                assertEquals(current,result.getPixel(463,168));
                assertEquals(current,result.getPixel(463,85));
            }
        } finally { glass.release(); }
    }

    @Test public void nativeGestureWithdrawsRegionEvenWithoutADrawAndResumesAfterReversal() throws Exception {
        var owner=new Owner();
        var blur=new DockBackdrop(new View(RuntimeEnvironment.getApplication()));
        var glass=new DockGlass(blur);
        var config=new DockConfig(Map.of());
        var g=DockGeometry.fit(config,402,150,1,4);
        glass.configure(config,1,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var node=new RenderNode("pause");
        var canvas=node.beginRecording(402,150);
        var original=new ColorDrawable(Color.RED);
        original.setBounds(0,0,402,150);
        try {
            assertEquals(DockGlass.Source.WINDOW,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    original,null,0,0,402,150));
            glass.pauseRegion(true);
            assertEquals(0,owner.surface.getAlpha());
            assertFalse(owner.surface.isVisible());
            // Even a misaligned live frame must not re-enable the blur drawable or stock plate.
            assertEquals(DockGlass.Source.TRANSITION,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    original,null,0,0,402,150));
            Bitmap frame=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
            assertEquals(DockGlass.Source.TRANSITION,glass.draw(canvas,g,g.width(),.5f,DockMotion.Frame.IDLE,
                    original,frame,0,0,402,150,1));
            assertEquals(1,owner.surface.draws);
            assertEquals(1,owner.surface.hides);
            glass.pauseRegion(false);
            assertEquals(DockGlass.Source.LIVE,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    original,frame,0,0,402,150,1));
            assertEquals(2,owner.surface.draws);
            assertEquals(255,owner.surface.getAlpha());
            assertTrue(owner.surface.isVisible());
        } finally {node.endRecording();glass.release();}
    }

    private static Bitmap drawTransition(DockGlass glass,DockGeometry g,Bitmap frame,float mix) throws Exception {
        var node=new RenderNode("transition");
        node.setPosition(0,0,402,150);
        var canvas=node.beginRecording(402,150);
        canvas.drawColor(Color.BLUE);
        var source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,frame,0,0,402,150,mix);
        node.endRecording();
        assertEquals(frame==null ? DockGlass.Source.TRANSITION : DockGlass.Source.LIVE,source);
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,402,150)).copy(Bitmap.Config.ARGB_8888,false);
    }

    private static Bitmap lens(Bitmap input,Map<String,?> values) throws Exception {
        var options=new java.util.HashMap<String,Object>(Map.of(LIGHT.key,0,INNER.key,0,
                LIGHT_ALPHA.key,0,SATURATION.key,100,SHADOW.key,0,BLUR.key,0,DISPERSION.key,0,
                MAGNIFY.key,0,REFRACT.key,100));
        options.putAll(values);
        var glass=new DockGlass(new DockBackdrop(new View(RuntimeEnvironment.getApplication())));
        try {
            glass.configure(new DockConfig(options),1,false,0);
            var bounds=new DockGeometry(20,20,362,110,40,64,51,75,86);
            var image=drawTransition(glass,bounds,input,1);
            String info=glass.details(DockGlass.Source.LIVE);
            assertFalse(info,glass.degraded(DockGlass.Source.LIVE));
            assertEquals(info,new DockConfig(options).adaptive(),info.contains("lit=true"));
            return image;
        } finally { glass.release(); }
    }

    @Test public void edgeReadsLightAcrossTheRimWithoutTintingTheCenter() throws Exception {
        Bitmap scene=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        scene.eraseColor(Color.GRAY);
        var lighting=Map.of(LIGHT.key,100,REFLECTION.key,100,RESPONSE.key,0);
        var outer=new Canvas(scene);
        outer.clipRect(0,0,402,20);
        outer.drawColor(Color.RED);
        var warm=lens(scene,lighting);
        outer.drawColor(Color.BLUE);
        var cool=lens(scene,lighting);
        assertTrue(Color.red(warm.getPixel(201,20))>Color.red(cool.getPixel(201,20))+10);
        assertTrue(Color.blue(cool.getPixel(201,20))>Color.blue(warm.getPixel(201,20))+10);
        assertEquals(warm.getPixel(201,75),cool.getPixel(201,75));
    }

    @Test public void adaptiveRimMaintainsContrastOnBothHalvesOfOneWallpaper() throws Exception {
        Bitmap scene=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        scene.eraseColor(Color.BLACK);
        var right=new Canvas(scene);
        right.clipRect(201,0,402,150);
        right.drawColor(Color.WHITE);
        var image=lens(scene,Map.of(LIGHT.key,80,INNER.key,32,RESPONSE.key,100));
        var fixed=lens(scene,Map.of(LIGHT.key,80,INNER.key,32,ADAPTIVE.key,false));
        assertTrue(Color.red(image.getPixel(100,20))>Color.red(image.getPixel(100,75)));
        assertTrue(Color.red(image.getPixel(300,20))<Color.red(fixed.getPixel(300,20)));
        assertEquals(image.getPixel(300,75),fixed.getPixel(300,75));
    }

    @Test public void nativeTransitionShowsOnlyTheCompositedWallpaperAcrossCenterAndBevel() throws Exception {
        var glass=new DockGlass(new DockBackdrop(new View(RuntimeEnvironment.getApplication())));
        var g=new DockGeometry(20,20,362,110,40,64,51,75,86);
        var paper=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.RED);
        try {
            glass.configure(new DockConfig(Map.of(LIGHT.key,0,INNER.key,0,LIGHT_ALPHA.key,0,
                    SATURATION.key,100,SHADOW.key,0,BLUR.key,0)),1,false,0);
            var start=drawTransition(glass,g,paper,1);
            glass.pauseRegion(true);
            var moving=drawTransition(glass,g,null,-1);
            glass.pauseRegion(false);
            var end=drawTransition(glass,g,paper,1);
            assertEquals(255,Color.red(start.getPixel(201,75)));
            assertEquals(Color.BLUE,moving.getPixel(201,75));
            assertEquals(Color.BLUE,moving.getPixel(201,20));
            assertEquals(start.getPixel(201,75),end.getPixel(201,75));
        } finally { glass.release(); }
    }

    @Test public void curvedEdgesBendInwardOnBothSidesAndLeaveTheCenterRegistered() throws Exception {
        Bitmap rows=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for (int y=0;y<150;y++)
            for (int x=0;x<402;x++) rows.setPixel(x,y,Color.rgb(y,x/2,0));
        var bent=lens(rows,Map.of());
        int top=Color.red(bent.getPixel(201,20)),bottom=Color.red(bent.getPixel(201,129));
        // Full strength projects a grazing ray through 24 dp at index 1.5
        // with a 40 dp cap. Saved 14 dp limits must still bound the same ray.
        assertTrue("top "+top,top>=56 && top<=60);
        var limited=lens(rows,Map.of(MAX_BEND.key,140));
        int limitedTop=Color.red(limited.getPixel(201,20));
        assertTrue("limited "+limitedTop,limitedTop>28 && limitedTop<=34);
        assertEquals(149-limitedTop,Color.red(limited.getPixel(201,129)),1);
        assertEquals(149-top,bottom,1);
        assertTrue(Color.green(bent.getPixel(20,75))>14);
        assertTrue(Color.green(bent.getPixel(381,75))<187);
        for(int y=40;y<110;y++) assertEquals(y,Color.red(bent.getPixel(201,y)),1);
        assertEquals(Color.BLUE,bent.getPixel(19,75));
        assertEquals(Color.BLUE,bent.getPixel(20,20));
        var mild=lens(rows,Map.of(REFRACT.key,50));
        assertEquals((top-20)*.5+20,Color.red(mild.getPixel(201,20)),1);
        var shallow=lens(rows,Map.of(CURVE_DEPTH.key,0));
        assertTrue(Color.red(shallow.getPixel(201,28))>Color.red(bent.getPixel(201,28)));
        for(var off:java.util.List.of(Map.of(BAND.key,0),Map.of(IOR.key,100),
                Map.of(MAX_BEND.key,0),Map.of(THICKNESS.key,0),Map.of(REFRACT.key,0))) {
            var flat=lens(rows,off);
            assertEquals(20,Color.red(flat.getPixel(201,20)),1);
        }
    }

    @Test public void centerMagnificationAndCoverageAreIndependentOfEdgeBending() throws Exception {
        Bitmap cols=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for (int y=0;y<150;y++)
            for (int x=0;x<402;x++) cols.setPixel(x,y,Color.rgb(x/2,0,0));
        var enlarged=lens(cols,Map.of(MAGNIFY.key,100,REFRACT.key,0));
        assertEquals(50,Color.red(enlarged.getPixel(90,75)),1);
        assertEquals(150,Color.red(enlarged.getPixel(311,75)),1);
        var clear=lens(cols,Map.of(LENS_FILL.key,0));
        assertEquals(Color.BLUE,clear.getPixel(201,75));
        assertTrue(Color.red(clear.getPixel(201,20))>80);
        var partial=lens(cols,Map.of(LENS_FILL.key,50));
        assertEquals(50,Color.red(partial.getPixel(201,75)),1);
    }

    @Test public void independentScatteringCanSoftenCenterWithoutSofteningTheBevel() throws Exception {
        Bitmap stripes=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for (int y=0;y<150;y++) stripes.setPixel(201,y,Color.WHITE);
        var body=lens(stripes,Map.of(BLUR.key,50,BODY_SCATTER.key,30,EDGE_SCATTER.key,0));
        var edge=lens(stripes,Map.of(BLUR.key,50,BODY_SCATTER.key,0,EDGE_SCATTER.key,30));
        assertTrue(Color.red(body.getPixel(201,75))<165);
        assertEquals(255,Color.red(edge.getPixel(201,75)),1);
        assertTrue(Color.red(body.getPixel(201,20))>220);
        assertTrue(Color.red(edge.getPixel(201,20))<165);
    }

    @Test public void outgoingLensIsDiscardedBeforeTheReturningWallpaperFadesIn() throws Exception {
        var seat=new View(RuntimeEnvironment.getApplication());
        var owner=new Owner();
        var blur=new DockBackdrop(seat);
        var glass=new DockGlass(blur);
        var config=new DockConfig(Map.of(LIGHT.key,0,STROKE.key,0,INNER.key,0,LIGHT_ALPHA.key,0,
                SATURATION.key,100,SHADOW.key,0));
        var g=DockGeometry.fit(config,402,150,1,4);
        glass.configure(config,1,false,0);
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var stream=new DockLiveWallpaper(seat,null,glass);
        var factory=new DockPostEffect(DockPostEffectTest.Helper.class,null,null,3,(b,a,r)->{});
        ReflectionHelpers.setField(stream,"factory",factory);
        ReflectionHelpers.setField(stream,"hold",true);
        ReflectionHelpers.setField(stream,"live",true);
        var producer=DockPostEffectTest.Fake.last;
        var old=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        old.eraseColor(Color.RED);
        producer.c=new DockPostEffectTest.Content(old);
        stream.accept(old,new Rect(0,724,402,874),0,402,874,1);
        assertTrue(stream.holdSingleFrame());
        Bitmap before=drawTransition(glass,g,old,1);
        stream.stop();
        stream.stop();
        assertEquals(1,producer.releases);
        assertFalse(stream.isLive());
        assertTrue(stream.area.isEmpty());
        old.recycle();
        glass.pauseRegion(true);
        Bitmap paused=drawTransition(glass,g,null,-1);
        glass.pauseRegion(false);
        var next=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        next.eraseColor(Color.GREEN);
        assertEquals(0,stream.reveal(110,200),0);
        Bitmap start=drawTransition(glass,g,next,0);
        Bitmap middle=drawTransition(glass,g,next,stream.reveal(210,200));
        Bitmap end=drawTransition(glass,g,next,stream.reveal(310,200));
        for (int y:new int[]{33,34,40,80,133}) {
            int a=before.getPixel(201,y),b=middle.getPixel(201,y),c=end.getPixel(201,y);
            assertTrue(Color.red(a)>0);
            assertEquals(Color.BLUE,paused.getPixel(201,y));
            assertEquals(Color.BLUE,start.getPixel(201,y));
            assertEquals(0,Color.red(b));
            assertEquals(Color.green(c)*.5f,Color.green(b),2);
            assertEquals(255,Color.blue(b)+Color.green(b),2);
        }
        assertEquals(1,owner.surface.hides);
        stream.stop();
        glass.release();
    }

    @Test public void stoppingTheSessionReleasesBorrowedFramesWithoutRecycling() throws Exception {
        var seat=new View(RuntimeEnvironment.getApplication());
        var config=new DockConfig(Map.of());
        var g=DockGeometry.fit(config,402,150,1,4);
        for (int missing=0;missing<4;missing++) {
            var glass=new DockGlass();
            glass.configure(config,1,false,0);
            var stream=new DockLiveWallpaper(seat,null,glass);
            stream.screenOffRegistered=missing!=0;
            if (missing==3) stream.configure(config);
            var factory=new DockPostEffect(DockPostEffectTest.Helper.class,null,null,3,(b,a,r)->{});
            ReflectionHelpers.setField(stream,"factory",factory);
            ReflectionHelpers.setField(stream,"hold",missing!=1);
            ReflectionHelpers.setField(stream,"live",true);
            var owner=DockPostEffectTest.Fake.last;
            var frame=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
            owner.c=new DockPostEffectTest.Content(frame);
            for(int t=1;t<=2;t++) stream.accept(frame,new Rect(0,724,402,874),0,402,874,t);
            drawTransition(glass,g,frame,1);
            owner.c.b=missing==2;
            stream.stop();
            assertEquals(1,owner.releases);
            assertNull(ReflectionHelpers.getField(glass,"paper"));
            assertFalse(stream.isLive());
            assertFalse(frame.isRecycled());
        }
    }

    private static Bitmap draw(int mode,Bitmap wallpaper) throws Exception {
        var glass=new DockGlass();
        var config=new DockConfig(Map.of(RENDER.key,mode,PROFILE.key,3));
        glass.configure(config,1,false,0);
        var g=DockGeometry.fit(config,402,150,1,4);
        RenderNode node=new RenderNode("sample");
        node.setPosition(0,0,402,150);
        var canvas=node.beginRecording(402,150);
        canvas.drawBitmap(wallpaper,0,0,null);
        DockGlass.Source source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                null,wallpaper,0,0,402,150);
        node.endRecording();
        assertEquals(glass.details(source),mode==2?DockGlass.Source.LIGHT:DockGlass.Source.WALLPAPER,source);
        assertFalse(glass.details(source),glass.degraded(source));
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        Bitmap out=(Bitmap)render.invoke(null,node,402,150);
        glass.release();
        return out.copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void threeModesProduceDifferentPixelsOnSameInput() throws Exception {
        Bitmap paper=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for (int y=0;y<150;y++) for (int x=0;x<402;x++)
            paper.setPixel(x,y,Color.rgb(x*255/402,y*255/150,(x%32)<16?30:220));
        Bitmap liquid=draw(0,paper), frosted=draw(1,paper), light=draw(2,paper);
        assertNotEquals(light.getPixel(200,60),frosted.getPixel(200,60));
        assertNotEquals(liquid.getPixel(200,31),frosted.getPixel(200,31));
        assertNotEquals(liquid.getPixel(200,31),light.getPixel(200,31));
        assertEquals(paper.getPixel(0,0),liquid.getPixel(0,0));
        int contrast=Math.abs(Color.blue(frosted.getPixel(191,60))-Color.blue(frosted.getPixel(192,60)));
        assertTrue(contrast<Math.abs(Color.blue(light.getPixel(191,60))-Color.blue(light.getPixel(192,60))));
    }

    @Test public void softwareSnapshotCanUseCacheWithoutPoisoningHardwarePass() {
        var glass=new DockGlass();
        var config=new DockConfig(Map.of("enabled",true));
        var g=DockGeometry.fit(config,402,150,1,4);
        glass.configure(config,1,false,0);
        Bitmap paper=Bitmap.createBitmap(40,15,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.BLUE);
        Bitmap out=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        assertEquals(DockGlass.Source.WALLPAPER,glass.draw(new Canvas(out),g,g.width(),1,
                DockMotion.Frame.IDLE,null,paper,0,0,402,150));
        assertTrue(Color.blue(out.getPixel(200,80))>200);
        var node=new RenderNode("second pass");
        var canvas=node.beginRecording(402,150);
        try {
            var source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,paper,0,0,402,150);
            assertEquals(DockGlass.Source.WALLPAPER,source);
            assertFalse(glass.details(source),glass.degraded(source));
        } finally {
            node.endRecording();
            glass.release();
        }
    }
}
