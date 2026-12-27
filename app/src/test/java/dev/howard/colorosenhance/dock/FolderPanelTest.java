package dev.howard.colorosenhance.dock;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
    private static final int HOME=1, HEADER=2, PAGES=3, CONTENT=4;

    private static class NamedView extends FrameLayout {
        private final Resources ids;
        int radiusPx, radiusLookups;
        @SuppressWarnings("deprecation")
        NamedView(Context context, int id) {
            super(context);
            setId(id);
            Resources base=context.getResources();
            ids=new Resources(base.getAssets(),base.getDisplayMetrics(),base.getConfiguration()) {
                @Override public int getIdentifier(String name, String type, String pkg) {
                    if ("folder_content_background_radius".equals(name) && "dimen".equals(type)
                            && "com.android.launcher".equals(pkg)) {
                        radiusLookups++;
                        return radiusPx==0 ? 0 : 100;
                    }
                    return super.getIdentifier(name,type,pkg);
                }
                @Override public int getDimensionPixelSize(int id) {
                    if (id!=100) return super.getDimensionPixelSize(id);
                    if (radiusPx<0) throw new NotFoundException();
                    return radiusPx;
                }
                @Override public String getResourceEntryName(int value) {
                    return switch(value) {
                        case HOME -> "page_indicator";
                        case PAGES -> "folder_page_indicator";
                        case CONTENT -> "folder_content";
                        case HEADER -> "folder_header";
                        default -> throw new NotFoundException();
                    };
                }
            };
        }
        @Override public Resources getResources() { return ids==null ? super.getResources() : ids; }
    }

    @Test public void reportedPanelWithNoDrawableRadiusUsesLauncherDimensionOnce() {
        Context c=RuntimeEnvironment.getApplication();
        var root=new NamedView(c,View.NO_ID);
        root.radiusPx=87;
        new FrameLayout(c).addView(root);
        root.layout(0,0,960,1716);
        var bg=new ImageView(c);
        var animation=new ImageView(c);
        bg.setBackground(new InsetDrawable(new GradientDrawable(),0));
        bg.layout(0,0,960,1350);
        var panel=new FolderPanel(root);
        assertFalse(DesktopLens.valid(960,1350,0));
        for (int i=0;i<3;i++) {
            float r=panel.radius(bg,animation);
            assertEquals(87,r,0);
            assertTrue(DesktopLens.valid(root.getWidth(),panel.height(bg,FrameLayout.class),r));
        }
        assertEquals(1,root.radiusLookups);
        var nativeShape=new GradientDrawable();
        nativeShape.setCornerRadius(101);
        bg.setBackground(new InsetDrawable(nativeShape,0));
        assertEquals(101,panel.radius(bg,animation),0);
        bg.setBackground(new ColorDrawable(Color.TRANSPARENT));
        assertEquals(87,panel.radius(bg,animation),0);
        assertEquals(1,root.radiusLookups);
    }

    @Test @Config(qualifiers="480dpi")
    public void absentResourcesRetainAnimationRadiusOrVerifiedPortraitDefault() {
        Context c=RuntimeEnvironment.getApplication();
        for (int missing:new int[]{0,-1}) {
            var root=new NamedView(c,View.NO_ID);
            root.radiusPx=missing;
            new FrameLayout(c).addView(root);
            var panel=new FolderPanel(root);
            var bg=new ImageView(c);
            var animation=new ImageView(c);
            assertEquals(90,panel.radius(bg,animation),0);
            var shape=new GradientDrawable();
            shape.setCornerRadius(77);
            animation.setBackground(shape);
            assertEquals(77,panel.radius(bg,animation),0);
            assertEquals(1,root.radiusLookups);
        }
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
            assertEquals(1668,panel.height(bg,FrameLayout.class));
            dots.layout(490,1605,642,1626);
            assertEquals(1668,panel.height(bg,FrameLayout.class));
            dots.setAlpha(0);
            assertEquals(1563,panel.height(bg,FrameLayout.class));
            dots.setAlpha(1);
            dots.setVisibility(View.GONE);
            assertEquals(1563,panel.height(bg,FrameLayout.class));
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

    private static class Folder extends FrameLayout {
        final FrameLayout mFolderContentRoot;
        ImageView mContentBackground, mContentAnimationBackground;

        Folder(Context context) {
            super(context);
            mFolderContentRoot=new FrameLayout(context);
            addView(mFolderContentRoot);
        }
    }

    @Test public void drawnPagerCanIdentifyOnlyTheCurrentOrdinaryFolderInThisWindow() throws Exception {
        Context c=RuntimeEnvironment.getApplication();
        var api=new DesktopGlassHost.OpenFolder(Folder.class);
        var window=new FrameLayout(c);
        var folder=new Folder(c);
        window.addView(folder);
        var pager=new NamedView(c,CONTENT);
        folder.mFolderContentRoot.addView(pager);
        assertSame(folder.mFolderContentRoot,api.contentForPages(pager,window));
        assertNull(api.contentForPages(pager,new FrameLayout(c)));
        var other=new FrameLayout(c);
        folder.addView(other);
        folder.mFolderContentRoot.removeView(pager);
        other.addView(pager);
        assertNull(api.contentForPages(pager,window));
        var hidden=new Folder(c) {};
        window.addView(hidden);
        other.removeView(pager);
        hidden.mFolderContentRoot.addView(pager);
        assertNull(api.contentForPages(pager,window));
    }

    @Test public void singlePageUsesPopulatedRowsWhenTheNativePlateIsTooShort() {
        Context c=RuntimeEnvironment.getApplication();
        var root=new Folder(c).mFolderContentRoot;
        var bg=new ImageView(c);
        var pager=new NamedView(c,CONTENT);
        var page=new FrameLayout(c);
        var grid=new FrameLayout(c);
        root.addView(bg);
        root.addView(pager);
        pager.addView(page);
        page.addView(grid);
        root.layout(0,0,768,1300);
        pager.layout(0,0,768,1300);
        page.layout(0,24,768,1280);
        grid.layout(0,48,768,1170);
        for (int i=0;i<3;i++) {
            var icon=new View(c);
            grid.addView(icon);
            icon.layout(i*240,0,i*240+144,196);
        }
        var panel=new FolderPanel(root);
        for (int height:new int[]{0,70,210,1301}) {
            bg.layout(0,0,768,height);
            assertEquals(340,panel.height(bg,FrameLayout.class));
            assertTrue(DesktopLens.valid(768,panel.height(bg,FrameLayout.class),105));
        }
        bg.layout(0,0,768,400);
        assertEquals(400,panel.height(bg,FrameLayout.class));
        var more=new View(c);
        grid.addView(more);
        more.layout(0,250,144,446);
        assertEquals(590,panel.height(bg,FrameLayout.class));
        more.setVisibility(View.GONE);
        assertEquals(400,panel.height(bg,FrameLayout.class));
        bg.layout(0,0,768,0);
        assertEquals(0,panel.height(bg,ImageView.class));
        pager.addView(new FrameLayout(c));
        assertEquals(0,panel.height(bg,FrameLayout.class));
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
