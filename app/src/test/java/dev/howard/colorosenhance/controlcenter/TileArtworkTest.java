package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.service.quicksettings.Tile;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TileArtworkTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private static final int ON = 0xff5845fd;

    private TileArtwork load(TileGlyph glyph) throws Exception {
        File apk = folder.newFile();
        String entry = "assets/tiles/" + glyph.name() + ".png";
        try (var zip = new ZipOutputStream(Files.newOutputStream(apk.toPath()))) {
            zip.putNextEntry(new ZipEntry(entry));
            Files.copy(Path.of("src/main",entry),zip);
            zip.closeEntry();
        }
        return TileArtwork.load(apk.getPath(),glyph.name());
    }

    private static Drawable cloneOf(TileArtwork.Frames frames, int color) {
        Drawable icon = frames.newDrawable().getConstantState().newDrawable();
        icon.setBounds(0,0,112,112);
        icon.setTintList(ColorStateList.valueOf(color));
        return icon;
    }

    private static Bitmap draw(Drawable icon) {
        Bitmap b = Bitmap.createBitmap(112,112,Bitmap.Config.ARGB_8888);
        icon.draw(new Canvas(b));
        return b;
    }

    private static int ink(Bitmap bitmap) {
        for (int y=0;y<112;y++) for (int x=0;x<112;x++) {
            int c = bitmap.getPixel(x,y);
            if (Color.alpha(c)==255) return c;
        }
        throw new AssertionError("Missing opaque glyph");
    }

    @Test public void hostRetintDoesNotEraseTheLastPaintedColorOrDelayMotion() throws Exception {
        var art = load(TileGlyph.Appearance);
        var style = TileStyles.Style.preset(TileGlyph.Appearance);
        var on = TileArtwork.Frames.bind(art.face("flashlight",style,true,true),null,true);
        var first = cloneOf(on,ON);
        assertEquals(ON,ink(draw(first)));
        first.setTintList(ColorStateList.valueOf(Color.WHITE));
        var off = TileArtwork.Frames.bind(art.face("flashlight",style,false,true),on,false);
        var next = cloneOf(off,Color.WHITE);
        var start = draw(next);
        assertEquals(ON,ink(start));
        SystemClock.sleep(83);
        var moving = draw(next);
        assertEquals(ON,ink(moving));
        assertFalse(start.sameAs(moving));
        SystemClock.sleep(92);
        int middle = ink(draw(cloneOf(off,Color.WHITE)));
        assertTrue(Color.red(middle)>Color.red(ON) && Color.red(middle)<255);
        SystemClock.sleep(80);
        assertEquals(Color.WHITE,ink(draw(next)));
        assertFalse(draw(next).sameAs(draw(cloneOf(TileArtwork.Frames.bind(off.face,null,false),Color.WHITE))));
    }

    @Test public void firstBindNoMotionAndReactivationNeverInheritTheHold() throws Exception {
        var art = load(TileGlyph.Appearance);
        var style = TileStyles.Style.preset(TileGlyph.Appearance);
        var offFace = art.face("flashlight",style,false,true);
        var onFace = art.face("flashlight",style,true,true);
        var initial = TileArtwork.Frames.bind(offFace,null,false);
        assertEquals(Color.WHITE,ink(draw(cloneOf(initial,Color.WHITE))));
        var on = TileArtwork.Frames.bind(onFace,initial,true);
        assertEquals(ON,ink(draw(cloneOf(on,ON))));
        var off = TileArtwork.Frames.bind(offFace,on,false);
        assertEquals(ON,ink(draw(cloneOf(off,Color.WHITE))));
        var interrupted = TileArtwork.Frames.bind(onFace,off,true);
        assertEquals(Color.BLUE,ink(draw(cloneOf(interrupted,Color.BLUE))));
        assertEquals(Color.WHITE,ink(draw(cloneOf(TileArtwork.Frames.bind(offFace,null,false),Color.WHITE))));
    }

    @Test public void staticAndCrossfadedGlyphsAlsoKeepTheirTint() throws Exception {
        for (var glyph : new TileGlyph[]{TileGlyph.Calculator,TileGlyph.Flashlight}) {
            var art = load(glyph);
            var style = TileStyles.Style.preset(glyph);
            var on = TileArtwork.Frames.bind(art.face("flashlight",style,true,false),null,true);
            draw(cloneOf(on,ON));
            var off = TileArtwork.Frames.bind(art.face("flashlight",style,false,false),on,false);
            var icon = cloneOf(off,Color.WHITE);
            assertEquals(ON,ink(draw(icon)));
            SystemClock.sleep(260);
            assertEquals(Color.WHITE,ink(draw(icon)));
        }
    }

    @Test public void unavailableCellKeepsItsBarsAndUsesHostTintImmediately() throws Exception {
        var art = load(TileGlyph.CellularData);
        var style = new TileStyles.Style("CellularData","","#2255FF","#339944",100,true);
        var on = art.tileFace("cell",style,Tile.STATE_ACTIVE,true);
        var off = art.tileFace("cell",style,Tile.STATE_INACTIVE,true);
        var unavailable = art.tileFace("cell",style,Tile.STATE_UNAVAILABLE,true);
        var current = TileArtwork.Frames.update(on,null,true);
        assertEquals(0xff339944,ink(draw(cloneOf(current,Color.WHITE))));
        var turningOff = TileArtwork.Frames.update(off,current,true);
        var disabled = TileArtwork.Frames.update(unavailable,turningOff,true);
        assertEquals(0,disabled.duration);
        var preset = TileStyles.Style.preset(TileGlyph.CellularData);
        var bars = art.face("cell",preset,false,true);
        var expected = draw(cloneOf(TileArtwork.Frames.update(bars,null,false),Color.GRAY));
        assertTrue(expected.sameAs(draw(cloneOf(disabled,Color.GRAY))));
        assertEquals(Color.GRAY,ink(expected));
        var restored = TileArtwork.Frames.update(off,disabled,true);
        assertEquals(0,restored.duration);
        assertEquals(0xff2255ff,ink(draw(cloneOf(restored,Color.WHITE))));
    }

    @Test public void hotspotSettlementKeepsOneRunningTransition() throws Exception {
        var art = load(TileGlyph.Hotspot);
        var style = TileStyles.Style.preset(TileGlyph.Hotspot);
        var off = art.tileFace("hotspot",style,Tile.STATE_INACTIVE,true);
        var idle = TileArtwork.Frames.update(off,null,false);
        var enabling = art.tileFace("hotspot",style,Tile.STATE_ACTIVE,true);
        var first = TileArtwork.Frames.update(enabling,idle,true);
        assertSame(idle.face,first.previous);
        var icon = cloneOf(first,Color.GREEN);
        var start = draw(icon);
        SystemClock.sleep(110);
        var settled = art.tileFace("hotspot",style,Tile.STATE_ACTIVE,true);
        assertSame(first,TileArtwork.Frames.update(settled,first,false));
        var middle = draw(icon);
        assertFalse(start.sameAs(middle));
        SystemClock.sleep(160);
        assertFalse(middle.sameAs(draw(icon)));
        assertTrue(draw(icon).sameAs(draw(cloneOf(TileArtwork.Frames.update(settled,null,false),Color.GREEN))));
        var closing = TileArtwork.Frames.update(off,first,true);
        assertSame(closing,TileArtwork.Frames.update(off,closing,true));
        assertEquals(Color.GREEN,ink(draw(cloneOf(closing,Color.WHITE))));
    }

    @Test public void reopenOnlyPulsesWithConfirmedActiveRecorder() throws Exception {
        var art=load(TileGlyph.ReplayKit);
        var style=TileStyles.Style.preset(TileGlyph.ReplayKit);
        var on=art.tileFace("screenrecord",style,Tile.STATE_ACTIVE,true,-1,true);
        var frames=TileArtwork.Frames.update(on,null,false);
        assertEquals(2,frames.pulseFrame(0));
        assertEquals(2,frames.pulseFrame(1000));
        assertEquals(31,frames.pulseFrame(998));
        var first=draw(cloneOf(frames,Color.RED));
        SystemClock.sleep(230);
        assertFalse(first.sameAs(draw(cloneOf(frames,Color.RED))));
        frames.stop();
        assertEquals(-1,frames.pulseFrame(400));
        assertNotSame(frames,TileArtwork.Frames.update(on,frames,false));
        for(int state:new int[]{Tile.STATE_INACTIVE,Tile.STATE_UNAVAILABLE})
            assertFalse(art.tileFace("screenrecord",style,state,true,-1,true).pulse());
        assertFalse(art.tileFace("screenrecord",style,Tile.STATE_ACTIVE,true,-1,false).pulse());
        assertFalse(art.tileFace("unrelated",style,Tile.STATE_ACTIVE,true,-1,true).pulse());
        var still = new TileStyles.Style("ReplayKit","","system","system",100,false);
        assertFalse(art.tileFace("screenrecord",still,Tile.STATE_ACTIVE,true,-1,true).pulse());
    }

    @Test public void levelUpdateOnConstantStateCloneRetargetsAndHonorsStop() throws Exception {
        for (var glyph : new TileGlyph[]{TileGlyph.WiFi,TileGlyph.CellularData}) {
            var art = load(glyph);
            var style = TileStyles.Style.preset(glyph);
            int max = glyph.signalFrames();
            var weak = art.tileFace(glyph.spec,style,2,false,1,true);
            var full = art.tileFace(glyph.spec,style,2,false,max,true);
            var unknown = art.tileFace(glyph.spec,style,2,false,-1,true);
            var initial = TileArtwork.Frames.update(weak,null,true);
            assertNull(initial.signal);
            assertNull(TileArtwork.Frames.update(weak,TileArtwork.Frames.update(unknown,null,true),true).signal);
            assertNull(TileArtwork.Frames.update(full,initial,false).signal);
            var up = TileArtwork.Frames.update(full,initial,true);
            assertNotNull(up.signal);
            assertSame(up,TileArtwork.Frames.update(full,up,false));
            var first = draw(cloneOf(initial,ON));
            var icon = cloneOf(up,ON);
            assertTrue(first.sameAs(draw(icon)));
            SystemClock.sleep(100);
            var midway = draw(icon);
            assertFalse(first.sameAs(midway));
            var reverse = TileArtwork.Frames.update(weak,up,true);
            assertTrue(midway.sameAs(draw(cloneOf(reverse,ON))));
            SystemClock.sleep(300);
            assertTrue(first.sameAs(draw(cloneOf(reverse,ON))));
            reverse.stop();
            assertNull(TileArtwork.Frames.update(full,reverse,true).signal);
            assertNull(TileArtwork.Frames.update(unknown,up,true).signal);
        }
    }

    @Test public void inactiveCellularSignalChangesKeepTheOffTintClock() throws Exception {
        var art = load(TileGlyph.CellularData);
        var style = TileStyles.Style.preset(TileGlyph.CellularData);
        var on = TileArtwork.Frames.update(art.tileFace("cell",style,2,false,4,true),null,true);
        draw(cloneOf(on,ON));
        var off = TileArtwork.Frames.update(art.tileFace("cell",style,1,false,4,true),on,true);
        SystemClock.sleep(60);
        var level = TileArtwork.Frames.update(art.tileFace("cell",style,1,false,1,true),off,true);
        assertEquals(ON,ink(draw(cloneOf(level,Color.WHITE))));
        SystemClock.sleep(220);
        assertEquals(Color.WHITE,ink(draw(cloneOf(level,Color.WHITE))));
        assertEquals(off.start,level.start);
        // The 250 ms tint clock is done. The three-band fade began 60 ms later.
        assertTrue(level.signal.running(SystemClock.uptimeMillis()));
        SystemClock.sleep(22);
        assertFalse(level.signal.running(SystemClock.uptimeMillis()));
    }

    @Test public void wifiAndCellHaveMonotoneStrengthIndependentOfTileSwitch() throws Exception {
        for(var glyph:new TileGlyph[]{TileGlyph.WiFi,TileGlyph.CellularData}) {
            var art=load(glyph);
            var style=TileStyles.Style.preset(glyph);
            int previous=0;
            for(int level=0;level<=glyph.signalFrames();level++) {
                var face=art.tileFace(glyph.spec,style,Tile.STATE_ACTIVE,true,level,true);
                Bitmap b=draw(cloneOf(TileArtwork.Frames.update(face,null,false),Color.WHITE));
                int total=0;
                for(int y=0;y<112;y++) for(int x=0;x<112;x++)total+=Color.alpha(b.getPixel(x,y));
                assertTrue(glyph.name()+" "+level,total>previous);
                previous=total;
            }
            assertEquals(-1,art.tileFace(glyph.spec,style,Tile.STATE_UNAVAILABLE,true,1,true).level());
            assertEquals(-1,art.tileFace(glyph.spec,style,Tile.STATE_ACTIVE,true,-1,true).level());
            assertEquals(-1,art.tileFace("other",style,Tile.STATE_ACTIVE,true,1,true).level());
            assertEquals(glyph==TileGlyph.WiFi?-1:1,art.tileFace(glyph.spec,style,Tile.STATE_INACTIVE,true,1,true).level());
        }
    }

}
