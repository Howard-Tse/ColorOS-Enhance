package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaWaveformTest {
    @Test public void sparsePlayerUpdatesMoveOnEveryFrameAtPlaybackSpeed() {
        for (int fps : new int[]{60,90,120}) for (int poll : new int[]{500,1000})
            for (int duration : new int[]{4000,10000,30000,210000}) {
                var wave=new MediaWaveform();
                float last=0;
                for (int i=0;i<=fps*4;i++) {
                    int t=Math.round(i*1000f/fps);
                    float sample=(float)(t/poll*poll)/duration;
                    float value=wave.playhead(t,sample,2,false,duration);
                    assertEquals(t,value*duration,.1f);
                    if (i>0) assertTrue(value>last);
                    last=value;
                }
            }
    }

    @Test public void aDelayedPollDoesNotReverseAndAStalledPlayerCannotRunAway() {
        var wave=new MediaWaveform();
        float previous=0;
        for (int t=0;t<3000;t+=10) {
            int nativeMs=t<550 ? 1000 : t<1010 ? 1500 : 2000;
            float position=wave.playhead(t,nativeMs/10000f,1,false,10000);
            assertTrue(position>=previous && position>=nativeMs/10000f);
            if (t>0) assertTrue(position-previous<.0012f);
            if (t>2120) assertEquals(previous,position,0);
            previous=position;
        }
        assertTrue(previous<.32f);
        // Reopening the shade, a different duration, an external seek and a
        // drag must all be able to replace the estimate immediately.
        assertEquals(.2f,wave.playhead(5000,.2f,1,false,10000),0);
        assertEquals(.2f,wave.playhead(5016,.2f,1,false,15000),0);
        assertEquals(.8f,wave.playhead(5032,.8f,1,false,15000),0);
        assertEquals(.45f,wave.playhead(5048,.45f,1,false,15000),0);
        wave.forgetPosition();
        assertEquals(.01f,wave.playhead(5064,.01f,1,false,15000),0);
        assertFalse(wave.rewinding());
    }

    @Test public void cardAndDetailsShareClockAndStopAtTheNativeThumbOrPause() {
        var card=new MediaWaveform();
        for (int t=0;t<=300;t+=10) card.playhead(t,.4f,1,false,5000);
        var detail=new MediaWaveform();
        detail.follow(card);
        for (int t=310;t<=800;t+=10) {
            float value=card.playhead(t,.4f,1,false,5000);
            assertEquals(value,detail.playhead(t,.4f,1,false,5000),0);
            assertEquals(.4f+t/5000f,value,.00001f);
        }
        assertEquals(.56f,detail.playhead(810,.56f,1,false,0),0);
        assertEquals(.56f,detail.playhead(900,.56f,1,false,0),0);
        assertEquals(.56f,detail.playhead(950,.56f,1,true,0),0);
        assertEquals(.56f,detail.playhead(980,.56f,1,false,5000),0);
        assertEquals(.58f,detail.playhead(1080,.56f,1,false,5000),.0001f);
        assertEquals(.56f,detail.playhead(1090,.56f,0,false,5000),0);
    }

    @Test public void clockLearnsPlaybackSpeedAndResetsForTheNextSong() {
        var wave=new MediaWaveform();
        for (int t=0;t<=1250;t+=10) {
            float sample=(t/500*1000)/10000f;
            float position=wave.playhead(t,sample,1,false,10000);
            if (t>=1000) assertEquals(t*2,position*10000,.1f);
        }
        assertEquals(.25f,wave.playhead(1260,0,1,false,4000),.0001f);
        assertTrue(wave.rewinding());
        for (int t=1270;t<1650;t+=10) wave.playhead(t,0,1,false,4000);
        assertEquals(.1f,wave.playhead(1660,0,1,false,4000),.0001f);
        assertFalse(wave.rewinding());
        wave.reset();
        for (int t=0;t<=500;t+=10) wave.playhead(t,.97f,1,false,4000);
        assertEquals(1f,wave.playhead(510,.97f,1,false,4000),0);
    }

    @Test public void frequentHalfSpeedSamplesDoNotAccumulateDrift() {
        var wave=new MediaWaveform();
        float previous=0;
        for (int t=0;t<=6000;t+=10) {
            float raw=(t/100*50)/10000f;
            float value=wave.playhead(t,raw,1,false,10000);
            assertTrue(value>=previous);
            if (t>=2500) assertEquals(t*.5f,value*10000,65f);
            previous=value;
        }
    }

    @Test public void advancingOneWavelengthPerCycleDoesNotFreezeTheCrests() {
        var track=new RectF(10,33,484,47); // 460 px in 8 s, 69 px per 1.2 s cycle
        var wave=new MediaWaveform();
        var frame=Bitmap.createBitmap(494,80,Bitmap.Config.ARGB_8888);
        var canvas=new Canvas(frame);
        Bitmap start=null;
        for (int t=0;t<=300;t+=10) {
            frame.eraseColor(Color.TRANSPARENT);
            float position=wave.playhead(t,.5f,1,false,8000);
            wave.draw(canvas,track,position,0,3,Color.WHITE,false,t,1,1);
            if (t==0) start=frame.copy(Bitmap.Config.ARGB_8888,false);
        }
        assertEquals(0,Color.alpha(start.getPixel(260,40)));
        assertTrue(Color.alpha(frame.getPixel(260,40))>0);
        float motion=0;
        for (int x=80;x<=190;x+=4) motion=Math.max(motion,Math.abs(center(frame,x)-center(start,x)));
        assertTrue(motion>6);
    }

    @Test public void straightPlaybackMatchesWaveTimingAndSleepsWhenIdleOrStale() {
        var straight=new MediaWaveform();
        var wave=new MediaWaveform();
        for (int frame=0;frame<3000;frame+=10) {
            float sample=(frame/1000)*.1f;
            float position=straight.playhead(frame,sample,1,true,10000);
            assertEquals(wave.playhead(frame,sample,1,false,10000),position,0);
            assertEquals(frame/10000f,position,.0001f);
            assertTrue(straight.straightDelay(frame,480)<16);
        }
        straight.playhead(3100,.2f,1,true,10000);
        assertEquals(-1,straight.straightDelay(3100,480));
        straight.playhead(3200,.32f,1,true,10000);
        assertTrue(straight.straightDelay(3200,480)>=0);
        straight.playhead(3210,.32f,1,true,0);
        assertEquals(-1,straight.straightDelay(3210,480));
        straight.playhead(3220,.32f,1,true,210000);
        assertTrue(straight.straightDelay(3220,480)>=16);
        straight.forgetPosition();
        assertEquals(-1,straight.straightDelay(3230,480));
        straight.playhead(3240,1,1,true,10000);
        assertEquals(-1,straight.straightDelay(3240,480));
    }

    @Test public void straightExtensionKeepsNativeOpacityAndUnplayedPixelsInBothDirections() {
        for (boolean rtl : new boolean[]{false,true}) {
            var bar=new MediaWaveform();
            var bitmap=Bitmap.createBitmap(420,52,Bitmap.Config.ARGB_8888);
            var canvas=new Canvas(bitmap);
            var track=new RectF(10,20,410,32);
            var paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            canvas.drawColor(Color.DKGRAY);
            paint.setColor(Color.GRAY);
            canvas.drawRoundRect(track,6,6,paint);
            int ink=0x99ffffff;
            paint.setColor(ink);
            canvas.drawRoundRect(rtl?204:10,20,rtl?410:216,32,6,6,paint);
            int active=bitmap.getPixel(rtl?320:100,26);
            float position=0;
            for (int t=0;t<=800;t+=10) position=bar.playhead(t,.5f,1,true,10000);
            bar.drawStraight(canvas,track,position,ink,rtl);
            assertEquals(active,bitmap.getPixel(rtl?320:100,26));
            assertEquals(active,bitmap.getPixel(rtl?192:228,26));
            assertEquals(Color.GRAY,bitmap.getPixel(rtl?152:268,26));
            assertEquals(Color.DKGRAY,bitmap.getPixel(rtl?192:228,17));
        }
    }

    @Test public void fractionalNativeCapDoesNotLeaveADarkSeam() {
        var bar=new MediaWaveform();
        var image=Bitmap.createBitmap(920,32,Bitmap.Config.ARGB_8888);
        var canvas=new Canvas(image);
        canvas.drawColor(Color.DKGRAY);
        var paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        var track=new RectF(0,9,896,23);
        canvas.drawRoundRect(0,9,14+882*.4f,23,7,7,paint);
        float position=0;
        for (int t=0;t<=900;t+=10) position=bar.playhead(t,.4f,1,true,10000);
        bar.drawStraight(canvas,track,position,Color.WHITE,false);
        for (int y=10;y<22;y++) for (int x=348;x<370;x++)
            assertTrue(Color.red(image.getPixel(x,y))>=248);
    }

    @Test public void straightBarRetractsAfterNativePollWithoutPaintingAtRestOrOverTheBuffer() {
        for (boolean rtl : new boolean[]{false,true}) {
            var wave = new MediaWaveform();
            var bitmap = Bitmap.createBitmap(420,52,Bitmap.Config.ARGB_8888);
            var canvas = new Canvas(bitmap);
            var track = new RectF(10,20,410,32);
            canvas.drawColor(Color.GRAY);
            float start = wave.playhead(5,1,1,true,0);
            wave.drawStraight(canvas,track,start,Color.WHITE,rtl);
            assertFalse(wave.rewinding());
            assertEquals(Color.GRAY,bitmap.getPixel(210,26));
            assertEquals(1,wave.playhead(518,0,1,true,0),0);
            wave.playhead(610,0,1,true,0);
            float half = wave.playhead(688,0,1,true,0);
            assertEquals(.5f,half,.001f);
            wave.drawStraight(canvas,track,half,Color.WHITE,rtl);
            assertEquals(Color.WHITE,bitmap.getPixel(rtl?315:105,26));
            assertEquals(Color.GRAY,bitmap.getPixel(rtl?105:315,26));
            assertEquals(Color.GRAY,bitmap.getPixel(rtl?315:105,18));
            wave.playhead(755,.001f,1,true,0);
            assertEquals(.002f,wave.playhead(861,.002f,1,true,0),0);
            assertFalse(wave.rewinding());
        }
    }

    @Test public void manualAndAutomaticResetsRetractAcrossFramesAndRejoinLiveProgress() {
        for (float start : new float[]{.18f,.69f,1f}) {
            var wave = new MediaWaveform();
            assertEquals(start,wave.playhead(80,start,1,false,0),0);
            assertEquals(start,wave.playhead(90,0,1,false,0),0);
            float previous = start;
            for (int i=1;i<=12;i++) {
                float next = wave.playhead(90+16*i,.0001f*i,1,false,0);
                assertTrue(next>0 && next<previous);
                assertTrue(previous-next<.13f*start);
                previous = next;
            }
            var detail = new MediaWaveform();
            detail.follow(wave);
            assertEquals(wave.playhead(320,.002f,1,false,0),detail.playhead(320,.002f,1,false,0),0);
            assertEquals(.003f,detail.playhead(438,.003f,1,false,0),0);
            assertEquals(.004f,detail.playhead(450,.004f,1,false,0),0);
        }
    }

    @Test public void noRewindAfterDraggingHidingOrDisablingAnimation() {
        var wave = new MediaWaveform();
        wave.playhead(20,.9f,1,false,0);
        wave.forgetPosition();
        assertEquals(0,wave.playhead(30,0,1,false,0),0);
        wave.playhead(90,.8f,1,false,0);
        assertEquals(.002f,wave.playhead(500,.002f,1,false,0),0);
        wave.playhead(510,.5f,1,false,0);
        assertEquals(0,wave.playhead(520,0,0,false,0),0);
        wave.playhead(530,.6f,1,false,0);
        assertEquals(.23f,wave.playhead(540,.23f,1,false,0),0);
        assertEquals(.23f,wave.playhead(550,0,1,false,0),0);
        assertEquals(.84f,wave.playhead(560,.84f,1,false,0),0);
        wave.reset();
        assertEquals(0,wave.playhead(570,0,1,false,0),0);
    }

    @Test public void bothScaledParentsShowOneWaveThroughoutTheCrossfade() {
        RectF detail = new RectF(49,35,1020,49);
        var to = MediaWaveform.Span.measure(detail,0,0,1069,140);
        assertNull(MediaWaveform.Span.measure(new RectF(),0,0,1069,140));
        assertNull(MediaWaveform.Span.measure(detail,0,0,0,140));
        for (int width : new int[]{881,530}) {
            RectF card = new RectF(3.5f,52,width-3.5f,66);
            var from = MediaWaveform.Span.measure(card,0,0,width,140);
            for (float mix : new float[]{0,.24f,.5f,.78f,1}) {
                int display = Math.round(width+(1069-width)*mix);
                Bitmap first = ghost(card,from,to,width,display,mix);
                Bitmap second = ghost(detail,to,from,1069,display,1-mix);
                int compared = 0;
                for (int x=65;x<display*.68f;x+=3) {
                    float a = center(first,x), b = center(second,x);
                    assertEquals("width="+width+" mix="+mix+" x="+x,a,b,.6f);
                    if (a>0) compared++;
                }
                assertTrue(compared>80);
            }
        }
    }

    private static Bitmap ghost(RectF rect, MediaWaveform.Span own, MediaWaveform.Span other,
                                int width, int display, float amount) {
        var bitmap = Bitmap.createBitmap(display,140,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        canvas.scale((float)display/width,1);
        float scale = own.align(canvas,other,amount,0,width,140);
        new MediaWaveform().draw(canvas,rect,.8f,0,3,Color.WHITE,false,356,1,scale);
        return bitmap;
    }

    private static float center(Bitmap bitmap, int x) {
        int weight=0,total=0;
        for (int y=0;y<bitmap.getHeight();y++) {
            int alpha = Color.alpha(bitmap.getPixel(x,y));
            weight+=alpha;
            total+=alpha*y;
        }
        return weight==0 ? -1 : (float)total/weight;
    }

    @Test public void pauseAndDragRetractAndReverseWithoutRestartingDuringExpansion() {
        var card = new MediaWaveform();
        assertEquals(1,card.advance(100,true),0);
        assertEquals(1,card.advance(215,false),0);
        assertEquals(.5f,card.advance(292,false),.01);
        var detail = new MediaWaveform();
        detail.follow(card);
        assertEquals(card.advance(300,true),detail.advance(300,true),0);
        assertEquals(1,detail.advance(440,true),0);
        detail.advance(450,false);
        float paused = detail.advance(510,false);
        assertTrue(paused>0 && paused<1);
        assertEquals(paused,detail.advance(525,true),0);
        assertTrue(detail.advance(566,true)>paused);
        detail.advance(575,false);
        assertEquals(0,detail.advance(755,false),0);
        card.follow(detail);
        assertEquals(0,card.advance(5000,true),0);
        assertEquals(1,card.advance(5240,true),0);
        card.reset();
        assertEquals(1,card.advance(5400,true),0);
    }

    @Test public void theClearanceInTheOriginalLightFollowsTheWave() {
        var bitmap = Bitmap.createBitmap(420,82,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        canvas.drawColor(Color.CYAN);
        var wave = new MediaWaveform();
        wave.draw(canvas,new RectF(10,34,410,48),.9f,0,3,Color.WHITE,false,200,1,1);
        int min = 82, max = 0;
        for (int x=80;x<266;x++) {
            int first=0;
            while (first<82 && bitmap.getPixel(x,first)==Color.CYAN) first++;
            min=Math.min(min,first);
            max=Math.max(max,first);
            for (int y=35;y<47;y++) assertNotEquals(Color.CYAN,bitmap.getPixel(x,y));
        }
        assertTrue(max-min>8);
        assertEquals(Color.CYAN,bitmap.getPixel(400,41));
    }

    @Test public void phaseIsSharedAtThePlayheadAcrossWidthsAndClockWrap() {
        for (long t : new long[]{100,1199,1200,1201,9876543210L}) {
            assertEquals(0,MediaWaveform.offset(0,350,72,t),0);
            assertEquals(0,MediaWaveform.offset(350,350,72,t),0);
            assertEquals(MediaWaveform.offset(25,320,72,t),MediaWaveform.offset(25,870,72,t),0);
            assertEquals(MediaWaveform.offset(125,320,72,t),MediaWaveform.offset(125,870,72,t+1200),.0001);
        }
    }

    @Test public void onlyPlayedPixelsChangeAndNativeThumbAndBufferSurviveInBothDirections() {
        var wave = new MediaWaveform();
        for (boolean rtl : new boolean[]{false,true}) {
            var bitmap = Bitmap.createBitmap(420,52,Bitmap.Config.ARGB_8888);
            var canvas = new Canvas(bitmap);
            canvas.drawColor(Color.MAGENTA);
            int layer = canvas.saveLayer(0,0,420,52,null);
            var paint = new Paint();
            var track = new RectF(10,20,410,32);
            paint.setColor(Color.DKGRAY);
            canvas.drawRect(track,paint);
            paint.setColor(Color.GRAY);
            canvas.drawRect(rtl?90:210,20,rtl?210:330,32,paint);
            paint.setColor(Color.WHITE);
            canvas.drawRect(rtl?210:10,20,rtl?410:210,32,paint);
            paint.setColor(Color.RED);
            canvas.drawCircle(210,26,12,paint);
            wave.draw(canvas,track,.5f,12,3,Color.WHITE,rtl,200,1,1);
            canvas.restoreToCount(layer);
            assertEquals(Color.RED,bitmap.getPixel(210,26));
            assertEquals(Color.GRAY,bitmap.getPixel(rtl?142:278,26));
            assertEquals(Color.DKGRAY,bitmap.getPixel(rtl?38:382,26));
            int cleared=0,raised=0;
            for (int x=40;x<175;x++) {
                int at = rtl ? 420-x : x;
                if (bitmap.getPixel(at,26)==Color.MAGENTA) cleared++;
                if (bitmap.getPixel(at,18)==Color.WHITE) raised++;
            }
            assertTrue(cleared>5);
            assertTrue(raised>5);
        }
    }
}
