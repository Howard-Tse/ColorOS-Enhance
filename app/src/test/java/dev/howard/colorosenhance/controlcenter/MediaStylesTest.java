package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaStylesTest {
    static class Action extends FrameLayout {
        final ImageView icon;
        int state = 3;
        Action(Context context) {
            super(context);
            icon = new ImageView(context);
            addView(icon, -1, -1);
        }
    }

    final Context context = RuntimeEnvironment.getApplication();
    // The renderer draws into a bitmap without attaching a window.
    final FrameLayout content = new FrameLayout(context) {
        @Override public boolean isShown() { return getVisibility()==View.VISIBLE; }
    };
    final LinearLayout timeline = new LinearLayout(context);
    final ImageView cover = new ImageView(context);
    final ImageButton output = new ImageButton(context);
    final TextView title = label("Dawn Patrol",48), artist = label("Avery Lane",42);
    final TextView elapsed = label("1:24",32), total = label("3:40",32);
    final Action previous = new Action(context), play = new Action(context), next = new Action(context);
    final SeekBar seek = new SeekBar(context);

    TextView label(String value, int px) {
        var label = new TextView(context);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,px);
        label.setSingleLine(true);
        label.setText(value);
        return label;
    }

    WideMediaCard attach() {
        return attach(null, new WideMediaCard.LaunchAnchors(content));
    }

    WideMediaCard attach(View bg, WideMediaCard.LaunchAnchors anchors) {
        return attach(bg, anchors, null);
    }

    WideMediaCard attach(View bg, WideMediaCard.LaunchAnchors anchors, TextView idle) {
        content.addView(cover,140,140);
        if (idle != null) content.addView(idle,585,66);
        content.addView(output,84,84);
        output.setBackground(null);
        content.addView(title,585,66);
        content.addView(artist,585,57);
        for (Action button : List.of(previous,play,next)) content.addView(button,84,84);
        elapsed.setSingleLine(false);
        total.setSingleLine(false);
        elapsed.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        total.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        timeline.addView(elapsed,128,57);
        timeline.addView(seek,new LinearLayout.LayoutParams(0,119,1));
        timeline.addView(total,157,57);
        content.addView(timeline,881,140);
        seek.setMax(220000);
        seek.setProgress(84000);
        Bitmap image = Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888);
        var brush = new Paint();
        brush.setShader(new LinearGradient(0,0,240,240,0xff194599,0xffd67661,Shader.TileMode.CLAMP));
        new Canvas(image).drawPaint(brush);
        cover.setImageBitmap(image);
        var parts = new WideMediaCard.Parts(content,cover,null,output,title,artist,timeline,seek,elapsed,total,
                previous,play,next,null);
        return new WideMediaCard(parts, () -> {}, e -> { throw new AssertionError(e); }, bg, anchors, idle);
    }

    void layout() {
        content.measure(View.MeasureSpec.makeMeasureSpec(1015,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(483,View.MeasureSpec.EXACTLY));
        content.layout(0,0,1015,483);
    }

    @Test public void noSessionUsesNativeTipInEachStyleAndResumesInPlace() {
        var idle = label("未在播放",48);
        idle.setTextColor(Color.BLACK);
        int original = idle.getCurrentTextColor();
        var card = attach(null, new WideMediaCard.LaunchAnchors(content), idle);
        title.setVisibility(View.INVISIBLE);
        artist.setVisibility(View.INVISIBLE);
        cover.setImageDrawable(null);
        for (int mode : new int[]{GRADIENT, SIDE_ART, FULL_ART}) {
            card.setStyle(mode);
            layout();
            assertEquals(original, idle.getCurrentTextColor());
            assertNull(content.getBackground());
            assertNull(cover.getForeground());
            assertTrue(idle.getLeft() > 0 && idle.getRight() <= output.getLeft());
            assertTrue(play.getWidth() >= 132);
            if (mode == FULL_ART) {
                assertEquals(1015, cover.getWidth());
            } else {
                assertTrue(cover.getRight() < idle.getLeft());
                assertEquals(mode == SIDE_ART, cover.getWidth() > 330);
            }
        }
        card.setStyle(SIDE_ART, true);
        layout();
        assertNull(content.getBackground());
        assertEquals(original, idle.getCurrentTextColor());
        assertTrue(cover.getWidth() > 330);
        idle.setVisibility(View.INVISIBLE);
        title.setVisibility(View.VISIBLE);
        artist.setVisibility(View.VISIBLE);
        card.onPreDraw();
        assertEquals(timeline.getLeft(), title.getLeft());
        assertTrue(artist.getBottom() <= timeline.getTop());
        title.setVisibility(View.INVISIBLE);
        artist.setVisibility(View.INVISIBLE);
        idle.setVisibility(View.VISIBLE);
        timeline.setVisibility(View.GONE);
        cover.setVisibility(View.INVISIBLE);
        card.setStyle(FULL_ART, false);
        layout();
        assertNull(content.getBackground());
        assertNull(cover.getForeground());
        assertTrue(play.getWidth() >= 132);
        assertTrue(idle.getBottom() < play.getTop());
        card.close();
        assertEquals(original, idle.getCurrentTextColor());
    }

    @Test public void pausedCoverSurvivesButIdleImmediatelyReleasesStaleArtAndRestoresTheTheme() {
        var tip = label("未在播放",48);
        tip.setTextColor(Color.BLACK);
        tip.setVisibility(View.GONE);
        title.setTextColor(Color.DKGRAY);
        var bg = new View(context);
        var nativeLayer = new ColorDrawable(Color.CYAN);
        bg.setBackground(new TileBackground());
        bg.setForeground(nativeLayer);
        var originalOutline = bg.getOutlineProvider();
        var coverOutline = cover.getOutlineProvider();
        var card = attach(bg, new WideMediaCard.LaunchAnchors(content), tip);
        for (int mode : new int[]{GRADIENT, SIDE_ART, FULL_ART}) {
            card.setStyle(mode, false);
            layout();
            var surface = mode == FULL_ART ? cover : bg;
            var art = (MediaBackdrop) surface.getForeground();
            assertTrue(art.hasCover());
            play.state = 2;
            card.onPreDraw();
            assertSame(art, surface.getForeground());
            assertEquals(Color.WHITE, title.getCurrentTextColor());
            // The default tip can appear before SystemUI clears the previous bitmap.
            title.setVisibility(View.INVISIBLE);
            tip.setVisibility(View.VISIBLE);
            card.onPreDraw();
            assertFalse(art.hasCover());
            assertSame(nativeLayer, bg.getForeground());
            assertNull(cover.getForeground());
            assertSame(originalOutline, bg.getOutlineProvider());
            assertSame(coverOutline, cover.getOutlineProvider());
            assertEquals(Color.BLACK, tip.getCurrentTextColor());
            assertEquals(Color.DKGRAY, title.getCurrentTextColor());
            tip.setVisibility(View.GONE);
            title.setVisibility(View.VISIBLE);
            play.state = 3;
            card.onPreDraw();
            assertSame(art, surface.getForeground());
            assertTrue(art.hasCover());
        }
        card.close();
    }

    @Test public void missingArtworkReturnsToMaterialAfterRetryAndRecoversWithoutRebinding() {
        try (var host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup()) {
            host.get().setContentView(content);
            var card = attach();
            title.setTextColor(Color.BLACK);
            card.setStyle(FULL_ART);
            layout();
            var art = (MediaBackdrop) cover.getForeground();
            cover.setImageDrawable(null);
            card.onPreDraw();
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(210));
            card.onPreDraw();
            assertSame(art, cover.getForeground());
            assertTrue(art.hasCover());
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(130));
            card.onPreDraw();
            assertNull(cover.getForeground());
            assertNull(content.getBackground());
            assertFalse(art.hasCover());
            assertEquals(Color.BLACK, title.getCurrentTextColor());
            cover.setImageBitmap(Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888));
            card.onPreDraw();
            assertSame(art, cover.getForeground());
            assertTrue(art.hasCover());
            assertEquals(Color.WHITE, title.getCurrentTextColor());
            card.close();
        }
    }

    @Test public void albumBackgroundBlendsTwoActualImagesAndReleasesOnFinish() throws Exception {
        var field = MediaBackdrop.class.getDeclaredField("fade");
        field.setAccessible(true);
        Bitmap red = Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888);
        Bitmap blue = Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888);
        red.eraseColor(Color.RED);
        blue.eraseColor(Color.BLUE);
        Bitmap frame = Bitmap.createBitmap(160,80,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        for (int mode : new int[]{GRADIENT, SIDE_ART, FULL_ART}) {
            var background = new MediaBackdrop();
            background.setBounds(0,0,160,80);
            background.update(red,mode,true);
            assertNull(field.get(background));
            background.draw(canvas);
            int first = frame.getPixel(80,40);
            background.update(blue,mode,true);
            var fade = (android.animation.ValueAnimator) field.get(background);
            assertNotNull(fade);
            fade.setCurrentFraction(0f);
            background.draw(canvas);
            assertEquals(first, frame.getPixel(80,40));
            background.update(blue,mode,true);
            assertSame(fade, field.get(background));
            fade.setCurrentFraction(.32f);
            background.draw(canvas);
            int halfway = frame.getPixel(80,40);
            var replacement = blue.copy(Bitmap.Config.ARGB_8888,false);
            background.update(replacement,mode,true);
            assertSame(fade,field.get(background));
            frame.eraseColor(Color.TRANSPARENT);
            background.draw(canvas);
            assertEquals(halfway,frame.getPixel(80,40));
            background.finish();
            background.draw(canvas);
            int last = frame.getPixel(80,40);
            assertTrue(Color.red(first) > Color.red(halfway) && Color.red(halfway) > Color.red(last));
            assertTrue(Color.blue(first) < Color.blue(halfway) && Color.blue(halfway) < Color.blue(last));
            assertNull(field.get(background));
            background.update(red,mode,true);
            background.update(blue,mode,true);
            background.update(null,mode,false);
            assertNull(field.get(background));
            assertFalse(background.hasCover());
        }
    }

    @Test public void hiddenAlbumRebindAndResizingKeepTheOutgoingArtworkUntilDraw() throws Exception {
        var host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        host.get().setContentView(content);
        var card = attach();
        card.setStyle(FULL_ART);
        layout();
        assertTrue(card.ownsTrack(seek));
        assertFalse(card.ownsTrack(new SeekBar(context)));
        content.draw(new Canvas(Bitmap.createBitmap(1015,483,Bitmap.Config.ARGB_8888)));
        var background = (MediaBackdrop)cover.getForeground();
        var field = MediaBackdrop.class.getDeclaredField("fade");
        field.setAccessible(true);
        content.setVisibility(View.INVISIBLE);
        cover.setImageBitmap(Bitmap.createBitmap(45,45,Bitmap.Config.ARGB_8888));
        card.onLayoutChange(content,0,0,1015,483,0,0,1014,483);
        var fade = field.get(background);
        assertNotNull(fade);
        background.setBounds(0,0,1014,483);
        content.setVisibility(View.VISIBLE);
        card.onPreDraw();
        assertSame(fade,field.get(background));
        card.transition(true);
        assertNull(field.get(background));
        card.close();
        assertFalse(card.ownsTrack(seek));
        host.pause().stop().destroy();
    }

    @Test public void asynchronousArtworkRetryKeepsBackgroundAndSwitchingMaterialCancelsIt() throws Exception {
        var host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        host.get().setContentView(content);
        var card = attach();
        card.setStyle(FULL_ART);
        layout();
        assertTrue(content.isAttachedToWindow());
        content.draw(new Canvas(Bitmap.createBitmap(1015,483,Bitmap.Config.ARGB_8888)));
        var background = (MediaBackdrop) cover.getForeground();
        assertFalse(background.getBounds().isEmpty());
        var field = MediaBackdrop.class.getDeclaredField("fade");
        field.setAccessible(true);
        assertTrue(background.hasCover());
        cover.setImageDrawable(null);
        card.onPreDraw();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(210));
        card.onPreDraw();
        assertTrue(background.hasCover());
        cover.setImageBitmap(Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888));
        card.onPreDraw();
        assertTrue(background.hasCover());
        assertNotNull(field.get(background));
        card.setStyle(FULL_ART, true);
        card.onPreDraw();
        assertNull(field.get(background));
        assertNull(cover.getForeground());
        assertFalse(background.hasCover());
        card.close();
        host.pause().stop().destroy();
    }

    @Test public void resumptionKeepsStyleWithNativeTitleAndNoArtwork() {
        var tip = label("未在播放",48);
        tip.setVisibility(View.GONE);
        var card = attach(null, new WideMediaCard.LaunchAnchors(content), tip);
        cover.setVisibility(View.INVISIBLE);
        cover.setImageDrawable(null);
        card.setStyle(SIDE_ART);
        layout();
        assertNull(content.getBackground());
        assertEquals(timeline.getLeft(), title.getLeft());
        assertTrue(cover.getWidth() > 330 && cover.getRight() < title.getLeft());
        card.setStyle(FULL_ART);
        layout();
        assertNull(content.getBackground());
        assertNull(cover.getForeground());
        assertEquals(timeline.getLeft(), title.getLeft());
        card.close();
    }

    @Test public void switchingWhilePlayingPreservesTargetsAndRestoresStock() {
        int original = artist.getCurrentTextColor();
        var card = attach();
        boolean[] clicked = {false};
        play.setOnClickListener(v -> clicked[0]=true);
        for (int mode : new int[]{GRADIENT, SIDE_ART, FULL_ART, GRADIENT}) {
            card.setStyle(mode);
            layout();
            if (mode==FULL_ART) {
                assertTrue(cover.getForeground() instanceof MediaBackdrop);
                assertEquals(content.getWidth(),cover.getWidth());
                assertEquals(content.getHeight(),cover.getHeight());
            } else assertTrue(content.getBackground() instanceof MediaBackdrop);
            assertEquals(84000,seek.getProgress());
            assertEquals(0,play.icon.getImageAlpha());
            assertEquals(0,output.getImageAlpha());
            assertTrue(play.getWidth()>=132);
            assertTrue(previous.getRight()<=play.getLeft());
            assertTrue(next.getLeft()>=play.getRight());
            assertTrue(play.getBottom()<=483);
            assertTrue(timeline.getBottom()<=play.getTop());
            assertTrue(artist.getBottom()<=timeline.getTop());
            assertTrue(title.getRight()<=output.getLeft());
            assertEquals(mode==FULL_ART ? 0 : 255,cover.getImageAlpha());
            if (mode==SIDE_ART) {
                assertTrue(cover.getWidth()>330);
                assertTrue(cover.getRight()<timeline.getLeft());
                assertTrue(cover.getRight()<previous.getLeft());
                assertEquals(title.getLeft(),timeline.getLeft());
            } else assertEquals(507,play.getLeft()+play.getWidth()/2);
            Bitmap result = Bitmap.createBitmap(1015,483,Bitmap.Config.ARGB_8888);
            content.draw(new Canvas(result));
            assertNotEquals(Color.TRANSPARENT,result.getPixel(505,220));
            assertEquals("−2:16", total.getLayout().getText().toString());
            for (Action action : List.of(previous,play,next)) {
                assertNotNull(action.getForeground());
                int x = action.getLeft()+action.getWidth()/2 - 13;
                int y = action.getTop()+action.getHeight()/2;
                assertEquals(Color.WHITE,result.getPixel(x,y));
            }
        }
        play.performClick();
        assertTrue(clicked[0]);
        card.close();
        layout();
        assertNull(content.getBackground());
        assertEquals(255,output.getImageAlpha());
        assertEquals(255,play.icon.getImageAlpha());
        assertNull(play.getForeground());
        assertEquals(original,artist.getCurrentTextColor());
        assertEquals(84,play.getWidth());
    }

    @Test public void playbackAndArtworkChangesRefreshWithoutRebinding() {
        WideMediaCard card=attach();
        card.setStyle(FULL_ART);
        layout();
        Bitmap result=Bitmap.createBitmap(1015,483,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(result);
        content.draw(canvas);
        int before=result.getPixel(405,215);
        int x=play.getLeft()+play.getWidth()/2, y=play.getTop()+play.getHeight()/2;
        assertNotEquals(Color.WHITE,result.getPixel(x,y));
        play.state=2;
        var replacement=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);
        replacement.eraseColor(Color.GREEN);
        cover.setImageBitmap(replacement);
        card.onPreDraw();
        content.draw(canvas);
        assertEquals(Color.WHITE,result.getPixel(x,y));
        assertNotEquals(before,result.getPixel(405,215));
        assertEquals(0,cover.getImageAlpha());
        card.close();
        assertEquals(255,cover.getImageAlpha());
    }

    @Test public void longTitlesAndTimesStayInTheirColumn() {
        var card=attach();
        title.setText("An exceptionally long track name that should leave the output button visible");
        artist.setText("More than one artist with very long names");
        elapsed.setText("1:00:00");
        seek.setMax(7500000);
        seek.setProgress(3600000);
        total.setText("2:05:00");
        for (int mode : new int[]{SIDE_ART, FULL_ART, GRADIENT}) {
            card.setStyle(mode);
            layout();
            assertTrue(title.getRight()<output.getLeft());
            assertTrue(artist.getRight()<output.getLeft());
            assertTrue(elapsed.getRight()<total.getLeft());
            assertEquals("1:00:00",elapsed.getLayout().getText().toString());
            assertEquals("−1:05:00",total.getLayout().getText().toString());
        }
        card.close();
    }

    private View placeholder() {
        View v = new View(context);
        v.setVisibility(View.INVISIBLE);
        content.addView(v,84,35);
        return v;
    }

    public static final class TileBackground extends ColorDrawable {
        public ViewOutlineProvider getPathProvider() { return ViewOutlineProvider.BOUNDS; }
    }

    @Test public void outlineFollowsSystemTileAndRestoresOnStyleChange() {
        View bg = new View(context);
        bg.setBackground(new TileBackground());
        ViewOutlineProvider original = bg.getOutlineProvider();
        ViewOutlineProvider coverOutline = cover.getOutlineProvider();
        var card = attach(bg, new WideMediaCard.LaunchAnchors(content));
        layout();
        assertSame(ViewOutlineProvider.BOUNDS,bg.getOutlineProvider());
        assertTrue(bg.getClipToOutline());
        card.setStyle(FULL_ART);
        layout();
        assertSame(original,bg.getOutlineProvider());
        assertFalse(bg.getClipToOutline());
        assertSame(ViewOutlineProvider.BOUNDS,cover.getOutlineProvider());
        assertTrue(cover.getClipToOutline());
        card.close();
        assertSame(coverOutline,cover.getOutlineProvider());
        assertFalse(cover.getClipToOutline());
    }

    @Test public void fullArtworkRepairsThumbnailOutlineAfterEachReturn() {
        View bg = new View(context);
        bg.setBackground(new TileBackground());
        var card = attach(bg, new WideMediaCard.LaunchAnchors(content));
        card.setStyle(FULL_ART);
        layout();
        for (int i=0; i<2; i++) {
            card.transition(true);
            cover.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            cover.setClipToOutline(false);
            card.onPreDraw();
            assertSame(ViewOutlineProvider.BACKGROUND,cover.getOutlineProvider());
            card.transition(false);
            assertSame(ViewOutlineProvider.BOUNDS,cover.getOutlineProvider());
            assertTrue(cover.getClipToOutline());
            cover.setOutlineProvider(ViewOutlineProvider.PADDED_BOUNDS);
            card.onPreDraw();
            assertSame(ViewOutlineProvider.BOUNDS,cover.getOutlineProvider());
        }
        card.setStyle(SIDE_ART);
        layout();
        assertSame(ViewOutlineProvider.PADDED_BOUNDS,cover.getOutlineProvider());
        card.close();
    }

    @Test public void systemMaterialKeepsNativeBackgroundColorsAndControlBounds() {
        View bg = new View(context);
        var original = new TileBackground();
        var systemLayer = new ColorDrawable(Color.BLUE);
        bg.setBackground(original);
        bg.setForeground(systemLayer);
        title.setTextColor(Color.BLACK);
        var card = attach(bg, new WideMediaCard.LaunchAnchors(content));
        for (int mode : new int[]{GRADIENT,SIDE_ART,FULL_ART}) {
            card.setStyle(mode,false);
            layout();
            int width = cover.getWidth(), left = title.getLeft(), track = seek.getWidth();
            card.setStyle(mode,true);
            layout();
            assertSame(original,bg.getBackground());
            assertSame(systemLayer,bg.getForeground());
            assertNull(cover.getForeground());
            assertNull(content.getBackground());
            assertEquals(Color.BLACK,title.getCurrentTextColor());
            assertEquals(width,cover.getWidth());
            assertEquals(left,title.getLeft());
            assertEquals(track,seek.getWidth());
            assertNotNull(play.getForeground());
            assertEquals(mode==FULL_ART ? 0 : 255,cover.getImageAlpha());
            card.setStyle(mode,false);
            layout();
            assertTrue((mode==FULL_ART ? cover : bg).getForeground() instanceof MediaBackdrop);
        }
        card.close();
        assertSame(systemLayer,bg.getForeground());
        assertEquals(Color.BLACK,title.getCurrentTextColor());
    }

    @Test public void ghostSourcesSurviveAStockLayoutPassUntilReturn() {
        var anchors = new WideMediaCard.LaunchAnchors(placeholder(),placeholder(),placeholder(),
                placeholder(),placeholder(),placeholder(),placeholder());
        var card = attach(new View(context),anchors);
        card.setStyle(SIDE_ART);
        layout();
        int width = cover.getWidth(), x = play.getLeft(), hit = play.getWidth();
        assertSame(anchors.seek(),card.animationSource(anchors.seek()));
        card.transition(true);
        assertSame(timeline,card.animationSource(anchors.seek()));
        assertSame(anchors.route(),card.animationSource(anchors.route()));
        play.setVisibility(View.INVISIBLE);
        play.setAlpha(.37f);
        content.requestLayout();
        layout();
        assertEquals(width,cover.getWidth());
        assertEquals(x,play.getLeft());
        assertEquals(hit,play.getWidth());
        assertEquals(View.INVISIBLE,play.getVisibility());
        assertEquals(.37f,play.getAlpha(),.001f);
        play.setVisibility(View.VISIBLE);
        card.transition(false);
        assertSame(anchors.seek(),card.animationSource(anchors.seek()));
        card.close();
    }

    @Test public void animationSourcesFollowRealControlsInAllThreeStyles() {
        View bg = new View(context);
        var anchors = new WideMediaCard.LaunchAnchors(placeholder(),placeholder(),placeholder(),
                placeholder(),placeholder(),placeholder(),placeholder());
        var card = attach(bg, anchors);
        for (int mode : new int[]{GRADIENT, SIDE_ART, FULL_ART, GRADIENT}) {
            card.setStyle(mode);
            layout();
            assertTrue((mode==FULL_ART ? cover : bg).getForeground() instanceof MediaBackdrop);
            assertNull((mode==FULL_ART ? bg : cover).getForeground());
            assertEquals(output.getLeft(), anchors.route().getLeft());
            assertEquals(output.getTop(), anchors.route().getTop());
            assertEquals(output.getWidth(), anchors.route().getWidth());
            assertEquals(timeline.getLeft()+seek.getLeft(), anchors.seek().getLeft());
            assertEquals(timeline.getTop()+seek.getTop(), anchors.seek().getTop());
            assertEquals(seek.getWidth(), anchors.seek().getWidth());
            assertEquals(anchors.seek().getTop()+anchors.seek().getHeight()/2,
                    anchors.track().getTop()+anchors.track().getHeight()/2);
            assertEquals(previous.getLeft(), anchors.volume().getLeft());
            assertEquals(next.getRight(), anchors.lyric().getLeft());
            assertEquals(View.INVISIBLE, anchors.route().getVisibility());
            assertFalse(anchors.seek().isClickable());
        }
        card.close();
        assertNull(bg.getForeground());
    }

    @Test public void nativeTransitionCanHideItsSourceAndOwnTheFadeUntilItFinishes() {
        var card=attach();
        layout();
        var source=content.getBackground();
        var symbol=play.getForeground();
        card.transition(true);
        card.transition(true);
        cover.setVisibility(View.INVISIBLE);
        title.setAlpha(.27f);
        card.onPreDraw();
        assertSame(source,content.getBackground());
        assertSame(symbol,play.getForeground());
        assertEquals(.27f,title.getAlpha(),.001f);
        card.setStyle(FULL_ART);
        assertNull(cover.getForeground());
        cover.setVisibility(View.VISIBLE);
        card.transition(false);
        layout();
        assertSame(source,cover.getForeground());
        assertEquals(1f,title.getAlpha(),.001f);
        card.close();
        assertNull(cover.getForeground());
    }

    @Test public void sideArtworkMirrorsAndMissingPlayerRestoresTheHost() {
        var card=attach();
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setStyle(SIDE_ART);
        layout();
        assertTrue(cover.getLeft()>timeline.getRight());
        assertTrue(output.getRight()<=title.getLeft());
        assertTrue(previous.getLeft()>play.getRight());
        cover.setVisibility(View.INVISIBLE);
        content.requestLayout();
        layout();
        assertNull(content.getBackground());
        assertEquals(255,play.icon.getImageAlpha());
        card.close();
    }
}
