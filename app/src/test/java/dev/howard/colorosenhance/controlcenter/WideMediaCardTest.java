package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36, application=Application.class)
public class WideMediaCardTest {
    final Context context = RuntimeEnvironment.getApplication();
    final FrameLayout content = new FrameLayout(context);
    final LinearLayout row = new LinearLayout(context);
    final SeekBar bar = new SeekBar(context);
    final TextView elapsed = new TextView(context), total = new TextView(context);
    final ImageView cover = new ImageView(context);
    final View output = new View(context), previous = new View(context), play = new View(context), next = new View(context);
    final TextView title = new TextView(context), artist = new TextView(context);

    private WideMediaCard.Parts parts() {
        content.addView(cover,42,42);
        content.addView(output,24,24);
        content.addView(title,230,20);
        content.addView(artist,230,16);
        content.addView(previous,24,24);
        content.addView(play,24,24);
        content.addView(next,24,24);
        row.addView(elapsed,40,14);
        row.addView(bar,new LinearLayout.LayoutParams(0,34,1));
        row.addView(total,46,14);
        content.addView(row,324,40);
        title.setText("Long title");
        artist.setText("Artist");
        elapsed.setText("01:24");
        total.setText("03:40");
        bar.setMax(220000);
        bar.setProgress(84000);
        return new WideMediaCard.Parts(content,cover,null,output,title,artist,row,bar,elapsed,total,
                previous,play,next,null);
    }

    private void layout(int w,int h) {
        content.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        content.layout(0,0,w,h);
    }

    private WideMediaCard attach() {
        return new WideMediaCard(parts(), () -> {}, error -> { throw new AssertionError(error); });
    }

    @Test public void controlsStayInTheirParentsAndUseActualCardWidth() {
        var card = attach();
        boolean[] clicked = {false};
        play.setOnClickListener(v -> clicked[0]=true);
        for (int width : new int[]{352,306,392,352}) {
            layout(width,168);
            assertTrue(title.getLeft()>cover.getRight());
            assertTrue(title.getRight()<output.getLeft());
            assertTrue(artist.getBottom()<=row.getTop());
            assertTrue(row.getBottom()<=play.getTop());
            assertTrue(play.getBottom()<=168);
            assertEquals(width/2,play.getLeft()+play.getWidth()/2);
            assertEquals(width,previous.getLeft()+next.getRight());
            assertEquals(row.getWidth(),bar.getWidth());
            assertTrue(elapsed.getTop()>bar.getTop()+bar.getHeight()/2);
            assertEquals(0,elapsed.getLeft());
            assertEquals(row.getWidth(),total.getRight());
            assertSame(row,bar.getParent());
            assertSame(content,cover.getParent());
        }
        play.performClick();
        assertTrue(clicked[0]);
        card.close();
        layout(352,168);
        assertEquals(0,cover.getLeft());
        assertEquals(0,play.getLeft());
        assertEquals(40,bar.getLeft());
    }

    @Test public void remainingTimeTracksSeekingAndDoesNotReplaceNativeDuration() {
        var card = attach();
        layout(352,168);
        assertEquals("1:24",elapsed.getLayout().getText().toString());
        assertEquals("01:24",elapsed.getText().toString());
        assertEquals("−2:16",total.getLayout().getText().toString());
        assertEquals("03:40",total.getText().toString());
        bar.setProgress(219000);
        elapsed.setText("03:39");
        layout(352,168);
        assertEquals("−0:01",total.getLayout().getText().toString());
        bar.setMax(0);
        total.setText("--:--");
        layout(352,168);
        assertEquals("--:--",total.getLayout().getText().toString());
        card.close();
        assertNull(total.getTransformationMethod());
        assertNull(elapsed.getTransformationMethod());
    }

    @Test public void noPlaybackAndTransientSquareSizesLeaveNativePlacement() {
        var card = attach();
        layout(168,168);
        assertEquals(0,cover.getLeft());
        assertEquals(40,bar.getLeft());
        cover.setVisibility(View.INVISIBLE);
        layout(352,168);
        assertEquals(0,play.getLeft());
        assertEquals(View.INVISIBLE,cover.getVisibility());
        card.close();
    }

    @Test public void unknownHierarchyIsNeverPartlyModified() {
        var parts = parts();
        row.addView(new View(context));
        assertThrows(IllegalStateException.class, () -> new WideMediaCard(parts, () -> {}, e -> fail()));
        assertNull(total.getTransformationMethod());
        assertEquals(4,row.getChildCount());
    }
}
