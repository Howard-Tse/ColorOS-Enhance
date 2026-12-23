package dev.howard.colorosenhance.dock;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="560dpi")
public class FolderPanelTest {
    private static final int HOME=1, HEADER=2, PAGES=3;

    private static class NamedView extends View {
        private final Resources ids;
        @SuppressWarnings("deprecation")
        NamedView(Context context, int id) {
            super(context);
            setId(id);
            Resources base=context.getResources();
            ids=new Resources(base.getAssets(),base.getDisplayMetrics(),base.getConfiguration()) {
                @Override public String getResourceEntryName(int value) {
                    return switch(value) {
                        case HOME -> "page_indicator";
                        case PAGES -> "folder_page_indicator";
                        case HEADER -> "folder_header";
                        default -> throw new NotFoundException();
                    };
                }
            };
        }
        @Override public Resources getResources() { return ids==null ? super.getResources() : ids; }
    }

    @Test public void onlyHomeOwnsTheSearchSession() {
        Context c=RuntimeEnvironment.getApplication();
        assertTrue(SearchGlassHooks.isWorkspaceIndicator(new NamedView(c,HOME)));
        assertFalse(SearchGlassHooks.isWorkspaceIndicator(new NamedView(c,PAGES)));
        assertFalse(SearchGlassHooks.isWorkspaceIndicator(new NamedView(c,9)));
        assertFalse(SearchGlassHooks.isWorkspaceIndicator(new View(c)));
    }

    @Test public void plateStopsAfterVisibleDotsAndFollowsTitleAndContainerOpacity() {
        try (var scenario=Robolectric.buildActivity(Activity.class).setup()) {
            var a=scenario.get();
            var folder=new FrameLayout(a);
            var root=new FrameLayout(a);
            var header=new NamedView(a,HEADER);
            var dots=new NamedView(a,PAGES);
            var bg=new View(a);
            folder.addView(header);
            folder.addView(root);
            root.addView(bg);
            root.addView(dots);
            a.setContentView(folder);
            folder.layout(0,0,1132,2300);
            root.layout(0,200,1132,2148);
            bg.layout(0,0,1132,1563);
            header.layout(0,0,1132,200);
            dots.layout(490,1563,642,1668);
            var panel=new FolderPanel(root);
            assertEquals(1668,panel.height(bg));
            dots.layout(490,1605,642,1626);
            assertEquals(1668,panel.height(bg));
            dots.setVisibility(View.GONE);
            assertEquals(1563,panel.height(bg));
            for(float factor:new float[]{0,.1f,.5f,.9f,1,.6f,.25f,0}) {
                header.setAlpha(factor);
                assertEquals(factor,panel.opacity(),.003);
            }
            header.setAlpha(.5f);
            root.setScaleX(.8f);
            root.setScaleY(.8f);
            root.setAlpha(.6f);
            assertEquals(.3f,panel.opacity(),.003);
            root.setScaleX(0);
            assertEquals(0,panel.opacity(),0);
        }
    }

    @Test public void ordinaryAndClippedLayoutsDoNotGrowTheBackgroundPastTheirBounds() {
        assertEquals(1563,FolderPanel.height(1948,1563,1490,21));
        assertEquals(1948,FolderPanel.height(1948,1563,1945,21));
        assertEquals(1563,FolderPanel.height(1948,1563,2200,21));
        assertEquals(0,FolderPanel.height(1948,0,1668,21));
        assertEquals(0,FolderPanel.height(1948,2100,1650,21));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void scrollingPagesFadeIntoTheParentOnBothSidesAndSkipRestingFrames() {
        Context c=RuntimeEnvironment.getApplication();
        var folder=new FrameLayout(c);
        var root=new FrameLayout(c);
        var pages=new FrameLayout(c);
        folder.addView(root);
        root.addView(pages);
        root.layout(0,0,1132,80);
        pages.layout(0,0,1132,80);
        var panel=new FolderPanel(root);
        var first=new View(c);
        pages.addView(first);
        first.layout(28,0,1104,80);
        pages.scrollTo(300,0);
        assertFalse(panel.betweenPages(pages));
        var second=new View(c);
        pages.addView(second);
        second.layout(1195,0,2271,80);
        assertFalse(panel.betweenPages(new FrameLayout(c)));
        for (int x:new int[]{0,1167,790,42,1167,0}) {
            pages.scrollTo(x,0);
            assertEquals(x!=0 && x!=1167,panel.betweenPages(pages));
            if (!panel.betweenPages(pages)) continue;
            var pixels=Bitmap.createBitmap(1212,80,Bitmap.Config.ARGB_8888);
            pixels.eraseColor(Color.RED);
            var canvas=new Canvas(pixels);
            canvas.translate(40-x,0);
            int count=canvas.getSaveCount();
            int save=panel.beginPages(canvas,x,0);
            try {
                var paint=new Paint();
                paint.setColor(Color.BLUE);
                canvas.drawRect(x-30,0,x+1162,80,paint);
                panel.fadePages(canvas,x,0);
            } finally { canvas.restoreToCount(save); }
            assertEquals(count,canvas.getSaveCount());
            for (int dir:new int[]{1,-1}) {
                int edge=dir==1?40:1171;
                assertEquals(Color.RED,pixels.getPixel(edge-dir,40));
                assertTrue(Color.blue(pixels.getPixel(edge,40))<8);
                int mid=Color.blue(pixels.getPixel(edge+35*dir,40));
                assertTrue(mid>110 && mid<145);
                assertEquals(Color.BLUE,pixels.getPixel(edge+73*dir,40));
            }
            assertEquals(Color.BLUE,pixels.getPixel(600,40));
            pixels.recycle();
        }
    }
}
