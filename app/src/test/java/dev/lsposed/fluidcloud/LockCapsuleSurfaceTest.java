package dev.lsposed.fluidcloud;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.Display;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LockCapsuleSurfaceTest {
    @Test public void screenOffIsNeverAnAodSignalAndWakeDoesNotGrantLockPermission() {
        var ambient = new LockCapsuleOptions(false,true,1,10,70);
        var lock = new LockCapsuleOptions(true,false,1,10,70);
        for (var options : new LockCapsuleOptions[]{ambient,lock}) {
            assertFalse(options.visible(true,true,Display.STATE_OFF,false));
            assertFalse(options.visible(false,true,Display.STATE_ON,false));
            assertFalse(options.visible(false,true,Display.STATE_DOZE,false));
            assertFalse(options.visible(true,false,Display.STATE_DOZE,false));
        }
        assertTrue(ambient.visible(true,true,Display.STATE_DOZE,false));
        assertTrue(ambient.visible(true,true,Display.STATE_DOZE_SUSPEND,false));
        assertFalse(ambient.visible(false,true,Display.STATE_ON,true));
        assertTrue(lock.visible(false,false,Display.STATE_ON,true));
        assertFalse(lock.visible(true,true,Display.STATE_DOZE,false));
    }

    @Test public void sameBarRebindClampsWidthHonorsOpacityAndPaintsOnlyInsideCapsule() {
        var context = RuntimeEnvironment.getApplication();
        var overlay = new LockCapsuleSurface(context);
        var config = CloudConfig.from(Map.of("enabled",true,"capsule_fixed_size_enabled",true,
                "capsule_fixed_width_dp",186,"capsule_fixed_height_dp",28));
        var frame = new LockCapsuleContent("download","下载进度 60%",null,60,1,null,false);
        var camera = new Rect(174,8,186,20);
        assertTrue(overlay.bind(frame,config,true,70,360,36,camera));
        assertTrue(overlay.place(360,36,84,280,0));
        assertEquals(186,overlay.getWidth());
        assertEquals(28,overlay.getHeight());
        assertEquals(.7f,overlay.getAlpha(),.001f);
        assertFalse(overlay.isClickable());
        assertFalse(overlay.isFocusable());
        assertTrue(overlay.place(360,36,120,250,0));
        assertTrue(overlay.getLeft() >= 120);
        assertTrue(overlay.getRight() <= 250);
        assertEquals(camera.centerX(), (overlay.getLeft()+overlay.getRight()) / 2);
        assertTrue(overlay.place(360,36,12,242,0));
        assertEquals(124,overlay.getWidth());
        assertEquals(118,overlay.getLeft());
        assertFalse(overlay.place(360,36,180,188,0));
        assertTrue(overlay.bind(frame,config,false,70,360,36,camera));
        assertEquals(1f,overlay.getAlpha(),0);
        assertTrue(overlay.place(360,36,0,350,0));
        Bitmap output=Bitmap.createBitmap(overlay.getWidth(),overlay.getHeight(),Bitmap.Config.ARGB_8888);
        overlay.draw(new Canvas(output));
        assertEquals(0,output.getPixel(0,0));
        assertNotEquals(0,output.getPixel(overlay.getWidth()/2,12));
        assertEquals(0xff75c8ff,output.getPixel(50,27));
        overlay.clear();
        output.eraseColor(0);
        overlay.draw(new Canvas(output));
        assertEquals(0,output.getPixel(overlay.getWidth()/2,12));
        assertEquals(0,output.getPixel(50,27));
    }

    @Test public void ambientShortCaptionDoesNotRepeatAcrossFixedWidth() {
        var overlay = new LockCapsuleSurface(RuntimeEnvironment.getApplication());
        var config = CloudConfig.from(Map.of("enabled",true,"capsule_fixed_size_enabled",true,
                "capsule_fixed_width_dp",186,"capsule_fixed_height_dp",28));
        var frame = new LockCapsuleContent("music","ABC",null,-1,1,null,true);
        assertTrue(overlay.bind(frame,config,true,70,360,36,new Rect()));
        assertTrue(overlay.place(360,36,0,360,0));
        Bitmap output=Bitmap.createBitmap(overlay.getWidth(),overlay.getHeight(),Bitmap.Config.ARGB_8888);
        overlay.draw(new Canvas(output));
        boolean hasText = false;
        for (int y=0; y<output.getHeight(); y++) {
            for (int x=0; x<output.getWidth(); x++) {
                if ((output.getPixel(x,y) & 0xffffff) == 0) continue;
                hasText = true;
                assertTrue(x < 50);
            }
        }
        assertTrue(hasText);
        overlay.clear();
    }

    @Test public void recordingNeverReparentsOrRemeasuresAnAttachedTemplate() {
        var context = RuntimeEnvironment.getApplication();
        var parent = new FrameLayout(context);
        var view = new View(context);
        parent.addView(view);
        view.layout(10,11,126,37);
        var overlay = new LockCapsuleSurface(context);
        var frame = new LockCapsuleContent("row","",null,-1,1,view,false);
        assertTrue(overlay.bind(frame,CloudConfig.from(Map.of()),true,70,360,36,new Rect()));
        assertTrue(overlay.place(360,36,0,360,0));
        assertSame(parent,view.getParent());
        assertEquals(10,view.getLeft());
        assertEquals(11,view.getTop());
        assertEquals(116,view.getWidth());
        overlay.clear();
    }

    @Test public void mediaUsesOriginalBoundsOnAwakeAndDozeRegardlessOfTitleLength() {
        var context = RuntimeEnvironment.getApplication();
        var overlay = new LockCapsuleSurface(context);
        var template = new LockMediaTemplate(1272,0,464,105,31,91,43,1,null,null);
        assertTrue(template.fits(1272,0,141));
        assertFalse(template.fits(1272,1,141));
        assertFalse(template.fits(1272,0,120));
        var options = CloudConfig.from(Map.of("enabled",true,"realtime_media_wave",true));
        for (boolean ambient : new boolean[]{false,true}) {
            var content = new LockCapsuleContent("music:player",ambient ? "Long".repeat(120) : "A",
                    null,-1,3,null,true);
            assertTrue(overlay.bind(content,options,ambient,70,1272,141,new Rect(597,0,675,141),null,template));
            assertTrue(overlay.place(1272,141,100,1074,0));
            assertEquals(404,overlay.getLeft());
            assertEquals(31,overlay.getTop());
            assertEquals(464,overlay.getWidth());
            assertEquals(105,overlay.getHeight());
            assertFalse(overlay.liveWave());
            assertFalse(overlay.place(1272,141,100,675,0));
            assertTrue(overlay.place(1272,141,100,1074,7));
            assertEquals(411,overlay.getLeft());
            assertTrue(overlay.getBottom() <= 141);
        }
        overlay.clear();
    }

    static final class Container extends FrameLayout {
        String key = "current";
        View view;
        Container(android.content.Context context) { super(context); }
        View slot(String id) { return key.equals(id) ? view : null; }
        NativeCapsuleSelection selection() throws Exception {
            return new NativeCapsuleSelection(this,Reflect.field(Container.class,"key",String.class),
                    Reflect.method(Container.class,"slot",View.class,String.class));
        }
    }

    @Test public void originalCapsuleAlreadyContainsTheCameraGapAndChrome() throws Exception {
        try (var activity = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
        var context = activity.get();
        var parent = new Container(context);
        context.setContentView(parent);
        var nativeView = new View(context);
        parent.addView(nativeView);
        parent.view = nativeView;
        parent.layout(0,0,360,40);
        nativeView.layout(121,6,239,36);
        var content = new LockCapsuleContent("row:current","",null,-1,1,null,false);
        assertSame(content,content.original(null));
        var matched = content.original(parent.selection().selected());
        assertTrue(matched.nativePill());
        var surface = new LockCapsuleSurface(context);
        assertTrue(surface.bind(matched,CloudConfig.from(Map.of()),true,70,360,40,new Rect(170,0,190,40)));
        assertTrue(surface.place(360,40,10,300,0));
        assertEquals(118,surface.getWidth());
        assertEquals(30,surface.getHeight());
        assertSame(parent,nativeView.getParent());
        surface.clear();
        }
    }

    @Test public void nativePixelsAreLiveOnLockAndIsolatedOnAodWithoutDesktopChromeOrSiblings() throws Exception {
        try (var activity = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
            var parent = new Container(activity.get());
            activity.get().setContentView(parent);
            var background = new View(activity.get());
            background.setBackgroundColor(android.graphics.Color.BLUE);
            parent.addView(background);
            var pill = new FrameLayout(activity.get());
            var content = new View(activity.get());
            content.setBackgroundColor(android.graphics.Color.RED);
            pill.addView(content);
            parent.view = pill;
            parent.addView(pill);
            parent.layout(0,0,360,40);
            background.layout(90,0,260,40);
            pill.layout(115,5,245,35);
            content.layout(4,5,35,26);
            var choice = parent.selection().selected();
            assertNotNull(choice);
            var row = new LockCapsuleContent("row:current","ignored",null,100,1,null,false).original(choice);
            var surface = new LockCapsuleSurface(activity.get());
            var config = CloudConfig.from(Map.of());
            var bitmap = Bitmap.createBitmap(130,30,Bitmap.Config.ARGB_8888);
            var canvas = new Canvas(bitmap);
            assertTrue(surface.bind(row,config,false,70,360,40,new Rect()));
            surface.nativePlacement(new Rect(113,7,243,37));
            assertTrue(surface.place(360,40,0,360,0));
            assertEquals(113,surface.getLeft());
            assertEquals(7,surface.getTop());
            surface.draw(canvas);
            assertEquals(android.graphics.Color.RED,bitmap.getPixel(20,14));
            assertEquals(0,bitmap.getPixel(65,15));
            assertEquals(0,bitmap.getPixel(40,29));
            content.setBackgroundColor(android.graphics.Color.GREEN);
            surface.draw(canvas);
            assertEquals(android.graphics.Color.GREEN,bitmap.getPixel(20,14));
            assertTrue(surface.bind(row,config,true,70,360,40,new Rect()));
            assertTrue(surface.place(360,40,0,360,0));
            content.setBackgroundColor(android.graphics.Color.YELLOW);
            bitmap.eraseColor(0);
            surface.draw(canvas);
            assertEquals(android.graphics.Color.GREEN,bitmap.getPixel(20,14));
            parent.key = "changed";
            assertFalse(surface.nativeReady());
            bitmap.eraseColor(0);
            surface.draw(canvas);
            assertEquals(0,bitmap.getPixel(20,14));
            surface.clear();
        }
    }

    @Test public void validatedMediaTaskCanSwipeBackEvenWithoutAWaveformBinding() throws Exception {
        try (var activity = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
            var parent = new Container(activity.get());
            activity.get().setContentView(parent);
            View first = new View(activity.get());
            parent.view = first;
            parent.addView(first);
            parent.layout(0,0,360,40);
            first.layout(110,4,250,34);
            var selected = parent.selection().selected();
            var media = new LockCapsuleContent("music:player","song",null,-1,3,null,true);
            assertFalse(media.switchable(false));
            var fallback = media.mediaFallback(selected);
            assertFalse(fallback.nativePill());
            assertTrue(fallback.switchable(false));
            assertFalse(fallback.switchable(true));
            assertFalse(fallback.sameSource(media.original(selected)));
            var surface = new LockCapsuleSurface(activity.get());
            for (boolean realtime : new boolean[]{false,true}) {
                var config = CloudConfig.from(Map.of("enabled",true,"realtime_media_wave",realtime));
                assertTrue(surface.bind(fallback,config,false,70,360,40,new Rect()));
                assertTrue(surface.place(360,40,0,360,0));
                assertTrue(surface.nativeReady());
                assertFalse(surface.isClickable());
                assertFalse(surface.isLongClickable());
            }
            parent.view = new View(activity.get());
            assertFalse(fallback.switchable(false));
            parent.view = first;
            first.setVisibility(View.INVISIBLE);
            assertFalse(fallback.switchable(false));
            first.setVisibility(View.VISIBLE);
            parent.removeView(first);
            assertFalse(fallback.switchable(false));
            surface.clear();
        }
    }

    @Test public void emptyBackgroundCapsulesAreNotPaintableSources() {
        var parent = new FrameLayout(RuntimeEnvironment.getApplication());
        parent.layout(0,0,400,100);
        assertFalse(LockCapsuleContent.drawable(parent));
        var child = new View(parent.getContext());
        parent.addView(child);
        child.layout(12,12,65,65);
        assertTrue(LockCapsuleContent.drawable(parent));
        child.setVisibility(View.INVISIBLE);
        assertFalse(LockCapsuleContent.drawable(parent));
        child.setVisibility(View.VISIBLE);
        child.setAlpha(0);
        assertFalse(LockCapsuleContent.drawable(parent));
    }

    @Test public void stockWaveSettlesFromItsOwnBarHeightsWithoutSamplingOrReplayingTheDrawable() {
        var style = new MediaWaveStyle(16,20,java.util.List.of(
                new MediaWaveStyle.Bar(4,10,2,2,20,0xffffffff),
                new MediaWaveStyle.Bar(12,10,2,2,20,0xffffffff)));
        var source = new android.graphics.drawable.ColorDrawable(0xffffffff) {
            int draws;
            @Override public void draw(Canvas canvas) {
                draws++;
                var paint = new android.graphics.Paint();
                canvas.drawRect(3,1,5,19,paint);
                canvas.drawRect(11,5,13,15,paint);
            }
        };
        source.setBounds(0,0,16,20);
        var wave = new AmbientVoicePrint(style,source,true);
        var bitmap = Bitmap.createBitmap(16,20,Bitmap.Config.ARGB_8888);
        for (int time : new int[]{0,150,300,5000}) {
            bitmap.eraseColor(0);
            wave.draw(new Canvas(bitmap),source,MediaWaveBars.settleGain(time));
            assertEquals(time == 0,bitmap.getPixel(4,2) != 0);
            assertEquals(time <= 150,bitmap.getPixel(4,6) != 0);
            assertEquals(time == 0,bitmap.getPixel(12,6) != 0);
            assertNotEquals(0,bitmap.getPixel(12,10));
        }
        assertEquals(1,source.draws);
        new AmbientVoicePrint(style,source,false);
        assertEquals(1,source.draws);
    }

    @Test public void transientMediaWidthCannotDisplaceTheCameraOrShrinkTheWave() {
        var look = new MediaWaveOptions.Appearance(10,18,12,true,true,325,83);
        var small = new LockMediaTemplate(1272,0,281,105,31,57,43,1,null,null);
        var complete = new LockMediaTemplate(1272,0,464,105,31,91,43,1,null,null);
        assertFalse(small.accommodates(78,3.5f,look));
        assertTrue(complete.accommodates(78,3.5f,look));
    }
}
