package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static dev.howard.colorosenhance.dock.DockLiveWallpaper.Status.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderNode;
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
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DockLiveWallpaperTest {
    private final DockGlass glass=new DockGlass();
    // The pixel probes below use the 402 pt firmware profile's exact rim coordinates.
    private final DockGeometry g=DockGeometry.fit(new DockConfig(Map.of(PROFILE.key,3)),402,150,1,4);
    private final Rect crop=new Rect(0,724,402,874);

    private DockLiveWallpaper stream() {
        return new DockLiveWallpaper(new View(RuntimeEnvironment.getApplication()),null,glass);
    }

    @Test public void oneShotStaleRotatedMisalignedOrRecycledImagesCannotReplaceWindowBlur() {
        var stream=stream();
        Bitmap paper=Bitmap.createBitmap(201,437,Bitmap.Config.ARGB_8888);
        stream.accept(paper,null,0,402,874,0);
        assertNull(stream.current(g,0,724,2));
        stream.accept(paper,new Rect(),0,402,874,40);
        assertSame(paper,stream.current(g,0,724,41));
        assertNull(stream.current(g,0,724,440));
        stream.accept(paper,null,0,402,874,450);
        assertNull(stream.current(g,0,724,451));
        stream.accept(paper,null,0,402,874,470);
        assertEquals(STREAMING,stream.status());
        stream.accept(paper,null,1,402,874,490);
        assertEquals(BAD_FRAME,stream.status());
        assertNull(stream.current(g,0,724,491));
        stream.accept(paper,crop,0,402,874,510);
        assertEquals(BAD_FRAME,stream.status());
        stream.accept(paper,null,0,402,874,540);
        stream.accept(paper,null,0,402,874,560);
        paper.recycle();
        assertNull(stream.current(g,0,724,561));
        stream.stop();
        assertEquals(OFF,stream.status());
    }

    @Test @Config(qualifiers="sw640dp-w706dp-h640dp-notlong-land-mdpi")
    public void foldOnlyAcceptsMatchingInnerFramesAndDropsTheCropOnClose() {
        var ctx=RuntimeEnvironment.getApplication();
        var display=ctx.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0);
        var seat=new View(ctx) {
            @Override public android.view.Display getDisplay() {return display;}
        };
        seat.layout(0,0,1412,1280);
        var live=new DockLiveWallpaper(seat,null,glass,DockDevice.FOLD);
        var config=new DockConfig(Map.of(INDEPENDENT.key,true));
        var bar=DockGeometry.fit(config,1412,1280,2,12);
        live.configure(config);
        live.region(bar,0,0,1,1,2);
        assertNotNull(ReflectionHelpers.getField(live,"requested"));
        var paper=Bitmap.createBitmap(706,640,Bitmap.Config.ARGB_8888);
        live.accept(paper,null,0,1412,1280,0);
        live.accept(paper,null,0,1412,1280,20);
        assertSame(paper,live.current(bar,0,0,21));
        var stale=Bitmap.createBitmap(640,706,Bitmap.Config.ARGB_8888);
        live.accept(stale,null,0,1412,1280,30);
        assertEquals(BAD_FRAME,live.status());
        seat.layout(0,0,910,402);
        live.stop();
        assertNull(ReflectionHelpers.getField(live,"requested"));
        live.accept(Bitmap.createBitmap(455,201,Bitmap.Config.ARGB_8888),null,0,910,402,40);
        assertEquals(BAD_FRAME,live.status());
        live.stop();
    }

    @Test public void landscapeOnlyUsesWindowAlignedFramesOnTablets() {
        var tablet=new DockLiveWallpaper(new View(RuntimeEnvironment.getApplication()),null,glass,DockDevice.TABLET);
        var phone=stream();
        Bitmap paper=Bitmap.createBitmap(640,452,Bitmap.Config.ARGB_8888);
        Bitmap old=Bitmap.createBitmap(452,640,Bitmap.Config.ARGB_8888);
        var bar=DockGeometry.fit(new DockConfig(Map.of()),1280,905,1,10);
        for (var live:new DockLiveWallpaper[]{tablet,phone}) {
            live.accept(paper,null,0,1280,905,0);
            live.accept(paper,null,0,1280,905,20);
        }
        assertEquals(BAD_FRAME,phone.status());
        assertSame(paper,tablet.current(bar,0,0,21));
        tablet.accept(old,null,0,1280,905,40);
        assertEquals(BAD_FRAME,tablet.status());
        assertNull(tablet.current(bar,0,0,41));
        tablet.stop();
        phone.stop();
        assertFalse(paper.isRecycled());
        assertFalse(old.isRecycled());
    }

    @Test public void idleFrameRequiresActiveOwnerAndResumesOnFirstNewDelivery() throws Exception {
        var stream=stream();
        var factory=new DockPostEffect(DockPostEffectTest.Helper.class,null,null,2,(b,a,r)->{});
        ReflectionHelpers.setField(stream,"factory",factory);
        ReflectionHelpers.setField(stream,"hold",true);
        var owner=DockPostEffectTest.Fake.last;
        Bitmap first=stripes(0), next=stripes(12);
        owner.c=new DockPostEffectTest.Content(first);
        stream.accept(first,crop,0,402,874,0);
        assertNull(stream.current(g,0,724,10));
        stream.accept(first,crop,0,402,874,30);
        assertEquals(1,stream.weight(380),0);
        assertSame(first,stream.current(g,0,724,15_000));
        assertEquals(1,stream.weight(15_000),0);
        assertNull(stream.current(g,0,600,15_000));
        owner.c=new DockPostEffectTest.Content(next);
        stream.accept(next,crop,0,402,874,16_000);
        assertSame(next,stream.current(g,0,724,16_001));
        assertEquals(STREAMING,stream.status());
        assertSame(next,stream.current(g,0,724,17_000));
        owner.c.b=true;
        assertNull(stream.current(g,0,724,17_001));
        assertEquals(STALE,stream.status());
        stream.stop();
        assertEquals(1,owner.releases);
        assertFalse(first.isRecycled());
        assertFalse(next.isRecycled());
    }

    @Test public void singleDeliveryMayBeHeldOnlyWhileTheSameFactoryOwnsIt() throws Exception {
        for(boolean enabled:new boolean[]{true,false}) {
            var stream=stream();
            var factory=new DockPostEffect(DockPostEffectTest.Helper.class,null,null,3,(b,a,r)->{});
            ReflectionHelpers.setField(stream,"factory",factory);
            ReflectionHelpers.setField(stream,"hold",enabled);
            var owner=DockPostEffectTest.Fake.last;
            Bitmap frame=stripes(0);
            stream.accept(frame,crop,0,402,874,10);
            assertEquals(WAITING,stream.status());
            assertNull(stream.current(g,0,724,40));
            owner.c=new DockPostEffectTest.Content(stripes(10));
            assertFalse(stream.holdSingleFrame());
            owner.c=new DockPostEffectTest.Content(frame);
            assertEquals(enabled,stream.holdSingleFrame());
            if (enabled) {
                assertEquals(HELD,stream.status());
                assertSame(frame,stream.current(g,0,724,800));
                var next=stripes(30);
                owner.c=new DockPostEffectTest.Content(next);
                stream.accept(next,crop,0,402,874,910);
                assertEquals(STREAMING,stream.status());
                assertSame(next,stream.current(g,0,724,911));
            } else assertNull(stream.current(g,0,724,800));
            stream.stop();
            assertFalse(stream.holdSingleFrame());
            assertFalse(frame.isRecycled());
        }
    }

    @Test public void revealStartsOnAlignmentAndNeverRestartsBetweenLiveFrames() {
        var stream=stream();
        Bitmap frame=stripes(0);
        stream.accept(frame,crop,0,402,874,0);
        stream.accept(frame,crop,0,402,874,22);
        assertEquals(0,stream.reveal(30,200),0);
        assertTrue(stream.reveal(70,200)>0);
        assertEquals(.5f,stream.reveal(130,200),.001f);
        stream.accept(frame,crop,0,402,874,180);
        assertEquals(1,stream.reveal(230,200),0);
        assertNull(stream.current(g,0,600,301));
        assertSame(frame,stream.current(g,0,724,302));
        assertEquals(0,stream.reveal(302,200),0);
        assertEquals(1,stream.reveal(310,0),0);
        stream.stop();
        assertEquals(0,stream.reveal(400,200),0);
    }

    @Test public void focusLossReleasesEvenAnOwnedFrameAndRestartsTheFade() throws Exception {
        var stream=stream();
        var factory=new DockPostEffect(DockPostEffectTest.Helper.class,null,null,3,(b,a,r)->{});
        ReflectionHelpers.setField(stream,"factory",factory);
        ReflectionHelpers.setField(stream,"hold",true);
        var frame=stripes(0);
        DockPostEffectTest.Fake.last.c=new DockPostEffectTest.Content(frame);
        stream.accept(frame,crop,0,402,874,10);
        assertTrue(stream.holdSingleFrame());
        assertSame(frame,stream.current(g,0,724,110));
        assertEquals(0,stream.reveal(110,200),0);
        assertEquals(.5f,stream.reveal(210,200),.001f);
        stream.request(false,3,true);
        assertEquals(OFF,stream.status());
        assertNull(stream.current(g,0,724,211));
        assertEquals(0,stream.reveal(260,200),0);
        assertEquals(1,DockPostEffectTest.Fake.last.releases);
    }

    @Test public void returnTracksScaledSeatAndNewFramesWithoutRestartingReveal() {
        var stream=stream();
        var first=stripes(0);
        var next=stripes(12);
        stream.accept(first,crop,0,402,874,10);
        stream.accept(first,crop,0,402,874,30);
        assertNull(stream.current(g,40,681,60,1,1));
        // A deliberately off-screen tail needs no texture outside the display.
        assertSame(first,stream.current(g,40,740,65,1,1));
        assertSame(first,stream.current(g,40,740,70,.8f,.8f));
        assertEquals(0,stream.reveal(70,200),0);
        stream.accept(next,crop,0,402,874,100);
        assertSame(next,stream.current(g,20,731,110,.9f,.9f));
        assertEquals(.5f,stream.reveal(170,200),.001f);
        assertNull(stream.current(g,0,724,111,0,1));
        stream.stop();
        assertEquals(OFF,stream.status());
    }

    private static Bitmap stripes(int scroll) {
        Bitmap out=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        int[] data=new int[402*150];
        for (int y=0;y<150;y++) for (int x=0;x<402;x++) {
            int band=(x+y+scroll)%64;
            data[402*y+x]=Color.rgb(Math.clamp(y*2-22,0,255),band<32?35:220,band<32?220:30);
        }
        out.setPixels(data,0,402,0,0,402,150);
        return out;
    }

    private Bitmap render(Bitmap paper,int bend) throws Exception {
        // Isolate displacement from the independent zoom and scatter controls.
        return render(paper,bend,Map.of());
    }

    private Bitmap render(Bitmap paper,int bend,Map<String,Integer> options) throws Exception {
        var prefs=new java.util.HashMap<>(Map.of(REFRACT.key,bend,LIGHT.key,0,STROKE.key,0,INNER.key,0,
                LIGHT_ALPHA.key,0,SATURATION.key,100,SHADOW.key,0,LIVE_CENTER.key,100,
                MAGNIFY.key,0,BLUR.key,0));
        prefs.putAll(options);
        var config=new DockConfig(prefs);
        glass.configure(config,1,false,0);
        RenderNode node=new RenderNode("live");
        node.setPosition(0,0,402,150);
        Canvas canvas=node.beginRecording(402,150);
        canvas.drawBitmap(paper,0,0,null);
        var source=glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,null,paper,0,0,402,150,1);
        node.endRecording();
        assertEquals(glass.details(source),DockGlass.Source.LIVE,source);
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        Bitmap result=(Bitmap)render.invoke(null,node,402,150);
        return result.copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void zeroBlurKeepsLensAndDisablingAnyOpticalDistanceRestoresStraightRays() throws Exception {
        Bitmap input=stripes(0);
        Bitmap straight=render(input,0), bent=render(input,62,Map.of(BLUR.key,0));
        assertEquals(straight.getPixel(201,80),bent.getPixel(201,80));
        assertTrue(Color.red(bent.getPixel(201,31))>Color.red(straight.getPixel(201,31))+8);
        for (var option:new DockOption[]{IOR,THICKNESS,BAND}) {
            Bitmap flat=render(input,62,Map.of(BLUR.key,0,option.key,option.min));
            assertTrue(option.name(),straight.sameAs(flat));
        }
        Bitmap whiteLight=render(input,62,Map.of(DISPERSION.key,0));
        assertFalse(whiteLight.sameAs(bent));
        assertEquals(whiteLight.getPixel(201,80),bent.getPixel(201,80));
    }

    @Test public void classicBevelMustNotFoldOrRepeatTheSameWallpaperStrip() throws Exception {
        Bitmap ramp=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for(int y=0;y<150;y++) for(int x=0;x<402;x++) {
            int intensity=Math.clamp((y-29)*8,0,255);
            ramp.setPixel(x,y,Color.rgb(intensity,intensity,intensity));
        }
        for(int strength:new int[]{62,100}) {
            Bitmap result=render(ramp,strength,strength==62?
                    Map.of(LENS.key,1,BAND.key,145,THICKNESS.key,210,DISPERSION.key,9):
                    Map.of(LENS.key,1,BAND.key,145,THICKNESS.key,500,IOR.key,200,DISPERSION.key,100));
            for(int y=31;y<=46;y++) {
                int a=result.getPixel(201,y-1), b=result.getPixel(201,y);
                assertTrue("reversed or stretched at "+y+" strength "+strength,
                        Color.red(b)>Color.red(a) && Color.green(b)>Color.green(a) && Color.blue(b)>Color.blue(a));
            }
        }
    }

    @Test public void curvedBevelHasASingleTurnThenRejoinsTheStraightRays() throws Exception {
        Bitmap ramp=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        for(int y=0;y<150;y++) for(int x=0;x<402;x++)
            ramp.setPixel(x,y,Color.rgb(Math.clamp((y-29)*8,0,255),0,0));
        Bitmap result=render(ramp,100,Map.of(DISPERSION.key,0));
        int first=(int)Math.ceil(g.y());
        int start=Color.red(result.getPixel(201,first));
        int minimum=start;
        boolean rising=false;
        for(int y=first+1;y<=52;y++) {
            int a=Color.red(result.getPixel(201,y-1)),b=Color.red(result.getPixel(201,y));
            if (b>a) rising=true;
            if (rising) assertTrue("second turn at "+y,b>=a);
            minimum=Math.min(minimum,b);
        }
        assertTrue("outer ray "+start+", minimum "+minimum,minimum<start-5);
        assertEquals(ramp.getPixel(201,52),result.getPixel(201,52));
    }

    @Test public void nativeBitmapInputAndTheSameReusedBufferAreResampled() throws Exception {
        var stream=stream();
        var node=new RenderNode("wallpaper");
        node.setPosition(0,0,402,150);
        node.beginRecording(402,150).drawBitmap(stripes(0),0,0,null);
        node.endRecording();
        var create=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",
                RenderNode.class,int.class,int.class);
        Bitmap nativeFrame=(Bitmap)create.invoke(null,node,402,150);
        stream.accept(nativeFrame,crop,0,402,874,0);
        stream.accept(nativeFrame,crop,0,402,874,20);
        Bitmap first=render(stream.current(g,0,724,22),42);
        Bitmap reused=stripes(0);
        stream.accept(reused,crop,0,402,874,40);
        Bitmap next=render(stream.current(g,0,724,41),42);
        assertEquals(first.getPixel(201,31),next.getPixel(201,31));
        reused.eraseColor(Color.RED);
        stream.accept(reused,crop,0,402,874,60);
        Bitmap changed=render(stream.current(g,0,724,61),42);
        assertEquals(Color.RED,changed.getPixel(201,31));
        stream.stop();
        assertFalse(nativeFrame.isRecycled());
    }

    @Test public void movingContentBendsInwardAtTheRimAndTracksTheNextBuffer() throws Exception {
        var stream=stream();
        Bitmap first=stripes(0), second=stripes(32);
        stream.accept(first,crop,0,402,874,0);
        stream.accept(first,crop,0,402,874,33);
        assertNull(stream.current(g,0,600,34));
        assertEquals(crop,stream.area);
        Bitmap input=stream.current(g,0,724,35);
        Bitmap straight=render(input,0), bent=render(input,42);
        assertEquals(straight.getPixel(201,80),bent.getPixel(201,80));
        // The already filtered live input must not acquire secondary edges from a second blur.
        for (int x=170;x<=190;x++) assertEquals(input.getPixel(x,80),bent.getPixel(x,80));
        assertTrue(Color.red(bent.getPixel(201,31))>Color.red(straight.getPixel(201,31))+5);
        assertTrue(Color.red(bent.getPixel(201,131))<Color.red(straight.getPixel(201,131))-5);
        stream.accept(second,crop,0,402,874,66);
        Bitmap next=render(stream.current(g,0,724,67),42);
        assertTrue(Math.abs(Color.blue(next.getPixel(201,31))-Color.blue(bent.getPixel(201,31)))>100);
        assertEquals(second.getPixel(0,0),next.getPixel(0,0));
        stream.stop();
        assertNull(stream.current(g,0,724,68));
        assertFalse(second.isRecycled());
    }

    @Test public void softwareRecordingCannotReportALiveTexture() {
        var config=new DockConfig(Map.of());
        assertTrue(config.on(LIVE));
        assertFalse(LIVE.visible(Map.of(RENDER.key,1)));
        assertTrue(LIVE.visible(Map.of(BLUR.key,0)));
        assertTrue(config.on(HOLD));
        assertFalse(HOLD.visible(Map.of(LIVE.key,false)));
        glass.configure(config,1,false,0);
        Canvas capture=new Canvas(Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888));
        assertEquals(DockGlass.Source.LIGHT,glass.draw(capture,g,g.width(),1,DockMotion.Frame.IDLE,
                null,stripes(0),0,0,402,150,1));
    }
}
