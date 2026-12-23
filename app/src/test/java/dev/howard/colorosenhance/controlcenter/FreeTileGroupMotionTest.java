package dev.howard.colorosenhance.controlcenter;

import android.app.Activity;
import android.app.Application;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class FreeTileGroupMotionTest {
    private static class Box extends FrameLayout {
        int measures,layouts;
        Box() { super(RuntimeEnvironment.getApplication()); }
        @Override protected void onMeasure(int w,int h) {
            measures++;
            super.onMeasure(w,h);
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            layouts++;
            super.onLayout(changed,l,t,r,b);
        }
    }
    private static class OplusQSResizeableTileViewTwoXOne extends Box {}
    private static class qs_tile_bg extends Box {}
    private static class left_view extends Box {}
    private static class qs_tile_icon_view extends Box {}
    private static class label_container extends Box {}
    private static class tile_label extends android.widget.TextSwitcher {
        tile_label() { super(RuntimeEnvironment.getApplication()); }
    }
    private static class tile_label_desc extends tile_label {}
    private final Box host=new Box(),top=new Box(),bottom=new Box();
    private final Box[] rows={new Box(),new Box(),new Box()};
    private final FreeTileGroups groups=new FreeTileGroups(host,host);
    private FreeTileGrid grid;
    private static final String GROUP="group_0";

    @Before public void setUp() {
        host.addView(top);host.addView(bottom);
        host.layout(0,0,400,1200);
        top.layout(0,0,400,200);bottom.layout(0,200,400,1200);
        var items=new ArrayList<FreeTileGrid.Item>();
        for (int i=0;i<3;i++) {
            var owner=i<2?top:bottom;
            var tile=new OplusQSResizeableTileViewTwoXOne();
            var left=new left_view();
            left.addView(new qs_tile_icon_view());
            tile.addView(new qs_tile_bg());
            tile.addView(left);
            tile.addView(new label_container());
            rows[i].addView(tile);
            owner.addView(rows[i]);
            items.add(new FreeTileGrid.Item(rows[i],owner,new Rect(0,0,i<2?200:100,100)));
        }
        var binding=new FreeTileSizes.Binding(List.of(11,21),n->{});
        var base=new FreeTileGrid(items,List.of(new Tile("a",0,2,1),new Tile("b",4,2,1),
                new Tile("c",8,1,1)),2,2,3,Map.of(),null,Map.of(0,binding,1,binding,2,binding));
        var board=base.board.create(base.layout,12).place(base.layout,"a",0)
                .place(base.layout,"b",1).place(base.layout,"c",2);
        grid=base.withPositions(base.capture(board));
        grid.apply(grid.saved);
        groups.show(grid,true,-1);
    }

    private float[] global(View view,float x,float y) {
        var m=new Matrix();
        view.transformMatrixToGlobal(m);
        var point=new float[]{x,y};
        m.mapPoints(point);
        return point;
    }

    @Test public void allSlotsAndNeighbourShareOneSpringAcrossPagersUntilReleased() {
        int topOfCard=grid.upperStart+grid.owner(0).cell()/4*grid.lowerHeight;
        for (var row:rows) {
            row.setTranslationY(35);
            assertEquals(topOfCard,ControlCenterRegions.tileTop(row,host));
        }
        var neighbour=new Box();
        bottom.addView(neighbour);
        int y=topOfCard-bottom.getTop();
        neighbour.layout(200,y,300,y+100);
        assertEquals(topOfCard,ControlCenterRegions.tileTop(neighbour,host));
        FreeTileRow.release(rows[0]);
        assertEquals(rows[0].getTop()+top.getTop(),ControlCenterRegions.tileTop(rows[0],host));
        assertEquals(topOfCard,ControlCenterRegions.tileTop(rows[2],host));
        FreeTileRow.apply(rows[2],0,y,grid.cell,7,grid.innerSide,2,true,GROUP);
        assertEquals(topOfCard,ControlCenterRegions.tileTop(rows[2],host));
    }

    @Test public void overscrollLocksRowsAcrossPagersAndReturnsToRest() {
        var surface=FreeTileRow.surface(rows[0]);
        assertNotNull(surface);
        assertEquals(new Rect(0,0,grid.innerSide,grid.innerSide),groups.face(GROUP).getBounds());
        for (float fraction:new float[]{0,.3f,.8f,1,.6f,.1f,0}) {
            top.setTranslationY(fraction*62);
            bottom.setTranslationY(fraction*107);
            rows[0].setScaleX(1-fraction*.13f);
            rows[0].setScaleY(1-fraction*.13f);
            rows[0].setTranslationY(fraction*70);
            rows[1].setTranslationY(fraction*91);
            rows[2].setTranslationY(fraction*150);
            groups.prepare(true,false,true);
            groups.prepare(true,false,true);
            for (int i=1;i<3;i++) {
                float[] wanted=global(rows[0],0,FreeTileRow.offset(grid.innerSide,i)-FreeTileRow.offset(grid.innerSide,0));
                assertArrayEquals(wanted,global(rows[i].getChildAt(0),0,0),.51f);
            }
        }
        assertEquals(0f,rows[2].getTranslationY(),.02f);
        assertEquals(0,rows[2].getChildAt(0).getTop());
    }

    @Test public void nativeSpringReappliedAfterPredrawCannotSeparateTheThreeRows() {
        for (int pull:new int[]{0,6,100,173,221,52,0}) {
            rows[0].setTranslationY(pull);
            for (int i=1;i<=2;i++) rows[i].setTranslationY(pull*(8+i)/8);
            groups.prepare(true,false,true);
            // The ROM independently reapplies its last translation at draw time.
            for (int i=1;i<=2;i++) {
                rows[i].setTranslationY(pull*(8+i)/8);
                int distance=FreeTileRow.offset(grid.innerSide,i)-FreeTileRow.offset(grid.innerSide,0);
                assertArrayEquals(global(rows[0],0,distance),global(rows[i].getChildAt(0),0,0),.01f);
            }
        }
        rows[2].setTranslationY(35);
        groups.prepare(true,false,true);
        var child=rows[2].getChildAt(0);
        assertEquals(-35,child.getTop());
        FreeTileRow.release(rows[2]);
        assertEquals(0,child.getTop());
        assertEquals(35f,rows[2].getTranslationY(),0f);
    }

    @Test public void dragShadowTracksSubCellDeltasAndCancelReleasesAllHolders() {
        var lift=new FreeTileLift(host);
        rows[2].setAlpha(.75f);
        lift.begin(grid,GROUP,groups.face(GROUP));
        assertTrue(lift.bound(grid));
        var initial=new Rect(lift.getBounds());
        lift.move(13,17);
        initial.offset(13,17);
        assertEquals(initial,lift.getBounds());
        lift.move(14,13);
        initial.offset(1,-4);
        assertEquals(initial,lift.getBounds());
        for (var row:rows) assertEquals(0f,row.getAlpha(),0f);
        lift.clear();
        assertEquals(1f,rows[0].getAlpha(),0f);
        assertEquals(.75f,rows[2].getAlpha(),0f);
        assertFalse(lift.active());
    }

    @Test public void decorationsAreBoundToTheMaterialAndReleasedWithTheCard() {
        var face=groups.face(GROUP);
        assertNotNull(face.getCallback());
        var attachment=face.getCallback();
        rows[0].setTranslationY(68f);
        groups.show(grid,false,-1);
        assertSame(attachment,face.getCallback());
        assertEquals(0,face.getBounds().top);
        groups.clear();
        assertNull(face.getCallback());
    }

    @Test public void incomingShadeTransformDoesNotAddAnotherSpringToFollowers() {
        host.setTranslationX(62);
        host.setTranslationY(114);
        host.setScaleY(1.3f);
        host.scrollTo(0,27);
        top.scrollTo(0,18);
        bottom.scrollTo(0,38);
        top.setScaleY(.96f);
        bottom.setScaleY(.92f);
        top.setTranslationY(63);
        bottom.setTranslationY(142);
        rows[0].setTranslationY(107f);
        rows[0].setScaleY(.93f);
        for (int frame=0;frame<5;frame++) {
            rows[1].setTranslationY(128f+frame);
            rows[2].setTranslationY(209f+frame);
            groups.prepare(true,false,true);
            assertEquals(107f,rows[0].getTranslationY(),0f);
            for (int row=1;row<3;row++) {
                int distance=FreeTileRow.offset(grid.innerSide,row)-FreeTileRow.offset(grid.innerSide,0);
                assertArrayEquals("row "+row+" local "+rows[row].getY()+" leader "+rows[0].getY()
                        +" owner "+top.getMatrix()+" bottom "+bottom.getMatrix()+" root "+host.getMatrix()
                        +" from "+rows[0].getMatrix()+" to "+rows[row].getMatrix(),
                        global(rows[0],0,distance),global(rows[row].getChildAt(0),0,0),.62f);
            }
        }
    }

    @Test public void eachDetailStartsAndEndsAtTheSameMaterialIncludingAfterReorder() {
        for (int pass=0;pass<2;pass++) {
            var surface=FreeTileRow.surface(rows[0]);
            var start=global(surface,0,0);
            var end=global(surface,surface.getWidth(),surface.getHeight());
            for (var frame:rows) {
                View tile=frame.getChildAt(0);
                var bounds=FreeTileRow.boundsForDetail(tile);
                assertNotNull(bounds);
                assertArrayEquals(start,global(tile,bounds.left,bounds.top),.01f);
                assertArrayEquals(end,global(tile,tile.getWidth()+bounds.right,tile.getHeight()+bounds.bottom),.01f);
                assertNull(FreeTileRow.boundsForDetail(frame));
            }
            grid=grid.withPositions(grid.capture(grid.board.place(grid.layout,"a",2)));
            grid.apply(grid.saved);
        }
        var outer=grid.withPositions(grid.capture(grid.board.release(grid.layout,"a",8)));
        outer.apply(outer.saved);
        assertNull(FreeTileRow.boundsForDetail(rows[0].getChildAt(0)));
    }

    @Test public void pressingAnyRowScalesTheThreeContentsAndBackingAboutOneCentre() {
        try (var activity=Robolectric.buildActivity(Activity.class).setup()) {
            activity.get().setContentView(host);
            grid.apply(grid.saved);
            groups.show(grid,false,-1);
            int[] location=new int[2];
            for (var frame:rows) {
                var driver=frame.getChildAt(0);
                driver.getLocationOnScreen(location);
                groups.press(location[0]+10,location[1]+10);
                for (float scale:new float[]{1f,.995f,.93f,.98f,1.01f,1f}) {
                    driver.setPivotY(driver.getHeight()*.5f);
                    driver.setScaleX(scale);
                    driver.setScaleY(scale);
                    groups.prepare(true,false,true);
                    for (int i=0;i<3;i++) {
                        var tile=rows[i].getChildAt(0);
                        assertEquals(scale,tile.getScaleX(),.001f);
                        assertEquals(scale,tile.getScaleY(),.001f);
                        var backing=FreeTileRow.surface(rows[0]);
                        assertArrayEquals(global(backing,grid.innerSide*.5f,grid.innerSide*.5f),
                                global(tile,tile.getWidth()*.5f,grid.innerSide*.5f-FreeTileRow.offset(grid.innerSide,i)),.51f);
                        if (scale!=1) assertEquals(grid.innerSide*.5f-FreeTileRow.offset(grid.innerSide,i),
                                tile.getPivotY(),.001f);
                    }
                }
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void allRowsAppearInsideEveryNativeTransitionAndReleaseOnTheFirstNormalFrame() {
        try (var activity=Robolectric.buildActivity(Activity.class).setup()) {
            activity.get().setContentView(host);
            grid.apply(grid.saved);
            groups.show(grid,false,-1);
            int side=grid.innerSide;
            var bitmap=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
            int[] colors={0xff990000,0xff009900,0xff000099};
            for (int i=0;i<3;i++) {
                var label=FreeTileRow.find(rows[i],"label_container");
                label.layout(0,0,40,28);
                label.setBackgroundColor(colors[i]);
            }
            for (int r=0;r<3;r++) {
                var source=rows[r].getChildAt(0);
                int inset=(side-source.getWidth())/2;
                var canvas=new android.graphics.Canvas(bitmap);
                canvas.translate(inset,FreeTileRow.offset(side,r));
                source.setVisibility(View.INVISIBLE);
                groups.prepare(true,false,true);
                // The transition records the source, briefly making it visible.
                source.setVisibility(View.VISIBLE);
                bitmap.eraseColor(0);
                source.draw(canvas);
                for (int i=0;i<3;i++) assertEquals("origin "+r+" row "+i,colors[i],
                        bitmap.getPixel(inset+10,FreeTileRow.offset(side,i)+14));
                groups.prepare(true,false,true);
                bitmap.eraseColor(0);
                source.draw(canvas);
                for (int i=0;i<3;i++) {
                    assertEquals(i==r?colors[i]:0,bitmap.getPixel(inset+10,FreeTileRow.offset(side,i)+14));
                    assertEquals(1f,FreeTileRow.find(rows[i],"label_container").getAlpha(),0f);
                }
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void transitionDrawsCurrentTitleAndSubtitleWhenNativeLabelContainerIsTransparent() {
        try (var activity=Robolectric.buildActivity(Activity.class).setup()) {
            activity.get().setContentView(host);
            FreeTileRow.release(rows[2]);
            var labels=(label_container)FreeTileRow.find(rows[2],"label_container");
            var name=new tile_label();
            var status=new tile_label_desc();
            labels.addView(name,110,24);
            labels.addView(status,110,24);
            for (var switcher:List.of(name,status)) {
                for (int n=0;n<2;n++) {
                    var child=new android.widget.TextView(host.getContext());
                    child.setText("Test");
                    child.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,16);
                    child.setTextColor(n==0?0xff00ff00:switcher==name?0xffff0000:0xff0000ff);
                    switcher.addView(child);
                }
                switcher.setDisplayedChild(1);
            }
            grid.apply(grid.saved);
            groups.show(grid,false,-1);
            labels.layout(44,0,166,54);
            labels.setAlpha(0);
            status.offsetTopAndBottom(24);
            var source=rows[0].getChildAt(0);
            source.setVisibility(View.INVISIBLE);
            groups.prepare(true,true,true);
            var image=android.graphics.Bitmap.createBitmap(200,200,android.graphics.Bitmap.Config.ARGB_8888);
            var canvas=new android.graphics.Canvas(image);
            canvas.translate(4,FreeTileRow.offset(grid.innerSide,0));
            source.draw(canvas);
            int red=0,blue=0,green=0;
            for (int y=FreeTileRow.offset(grid.innerSide,2);y<grid.innerSide;y++) for (int x=48;x<160;x++) {
                int pixel=image.getPixel(x,y);
                if ((pixel>>>24)<100) continue;
                if ((pixel&0xffffff)==0xff0000) red++;
                if ((pixel&0xffffff)==0xff) blue++;
                if ((pixel&0xffffff)==0xff00) green++;
            }
            assertTrue("title pixels "+red,red>10);
            assertTrue("status pixels "+blue,blue>10);
            assertEquals("previous labels",0,green);
            assertEquals(0f,labels.getAlpha(),0);
        }
    }

    @Test public void interruptedReturnLeavesNativeAlphaAndDragOwnershipIntact() {
        groups.show(grid,false,-1);
        var label=FreeTileRow.find(rows[1],"label_container");
        label.setAlpha(.65f);
        for (var frame:rows) {
            var source=frame.getChildAt(0);
            source.setVisibility(View.INVISIBLE);
            groups.prepare(true,false,true);
            assertEquals(.65f,label.getAlpha(),0f);
            source.setVisibility(View.VISIBLE);
        }
        groups.show(grid,true,-1);
        FreeTileRow.lift(rows[1],true);
        groups.prepare(false,false,true);
        assertEquals(0f,label.getAlpha(),0f);
        FreeTileRow.lift(rows[1],false);
        assertEquals(.65f,label.getAlpha(),0f);
        FreeTileRow.release(rows[0]);
        groups.clear();
        assertEquals(.65f,label.getAlpha(),0f);
    }

    @Test public void stableFramesDoNotRemeasureTheCardAndAnAdapterResetRepairsOnlyOneSlot() {
        groups.show(grid,false,-1);
        groups.prepare(true,true,true);
        for (var row:rows) row.measures=row.layouts=0;
        for (int frame=0;frame<120;frame++) {
            rows[2].setTranslationY(frame%16);
            if (frame%8==0) grid.apply(grid.saved);
            assertFalse(grid.repair());
            groups.prepare(true,false,true);
        }
        for (var row:rows) assertEquals(0,row.measures+row.layouts);
        int w=rows[1].getWidth(),h=rows[1].getHeight();
        rows[1].measure(View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100,View.MeasureSpec.EXACTLY));
        rows[1].layout(0,0,200,100);
        rows[1].measures=rows[1].layouts=0;
        assertTrue(grid.repair());
        assertEquals(w,rows[1].getWidth());
        assertEquals(h,rows[1].getHeight());
        assertEquals(1,rows[1].layouts);
        assertFalse(grid.repair());
        assertEquals(0,rows[0].measures+rows[0].layouts+rows[2].measures+rows[2].layouts);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void closingTheShadeCancelsTheTitleTimerAndReopeningResumesOnce() {
        try (var activity=Robolectric.buildActivity(Activity.class).setup()) {
            var parent=new Box() {
                final java.util.Set<Runnable> timers=new java.util.HashSet<>();
                @Override public boolean postDelayed(Runnable task,long delay) {
                    return timers.add(task);
                }
                @Override public boolean removeCallbacks(Runnable task) {
                    return timers.remove(task);
                }
            };
            var label=new android.widget.TextView(activity.get()) {
                @Override public boolean hasWindowFocus() { return true; }
            };
            activity.get().setContentView(parent);
            parent.addView(label);
            label.setText("A very long device name which does not fit");
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,16);
            label.layout(0,0,90,32);
            var marquee=new FreeTileMarquee(label);
            int initial=parent.timers.size();
            for (int i=0;i<2;i++) {
                marquee.sync(true,false);
                marquee.sync(true,false);
                assertEquals(initial+1,parent.timers.size());
                assertEquals(0f,label.getAlpha(),0f);
                marquee.pause();
                marquee.pause();
                assertEquals(initial,parent.timers.size());
                assertEquals(1f,label.getAlpha(),0f);
            }
        }
    }

    @Test public void offscreenCardSkipsAlignmentAndReturnsOnTheFirstVisibleFrame() {
        groups.show(grid,false,-1);
        groups.prepare(true,true,true);
        host.scrollTo(0,1100);
        rows[2].setTranslationY(35);
        groups.prepare(true,false,true);
        groups.prepare(true,false,true);
        assertEquals(0,rows[2].getChildAt(0).getTop());
        host.scrollTo(0,0);
        groups.prepare(true,false,true);
        assertEquals(-35,rows[2].getChildAt(0).getTop());
    }

    @Test public void browsingRepairsOnlyRelocatedOrRecycledRowsAndKeepsSpringTransforms() {
        assertFalse(grid.repair());
        var stable=FreeTileRow.get(rows[0]);
        rows[1].setTranslationY(37);
        groups.prepare(true,false,true);
        assertFalse(grid.repair());
        int top=rows[2].getTop();
        rows[2].offsetTopAndBottom(1);
        assertTrue(grid.repair());
        assertEquals(top,rows[2].getTop());
        assertFalse(grid.repair());
        FreeTileRow.release(rows[1]);
        assertTrue(grid.repair());
        assertNotNull(FreeTileRow.get(rows[1]));
        assertSame(stable,FreeTileRow.get(rows[0]));
        assertEquals(37f,rows[1].getTranslationY(),0f);
    }

    @Test public void layoutCacheRejectsNewModelsEvenWithUnchangedAdapterAndChildCount() {
        var data=new ArrayList<>(List.of(new Object(),new Object()));
        var locs=new ArrayList<>(List.of(new Object(),new Object()));
        var area=new FreeTileGrid.Area(top,new Object(),new Object(),data,locs,2,2,100);
        var page=new FreeTileGrid.Page(area);
        assertTrue(page.matches(area));
        var model=data.set(0,new Object());
        assertFalse(page.matches(area));
        data.set(0,model);
        var location=locs.set(1,new Object());
        assertFalse(page.matches(area));
        locs.set(1,location);
        assertTrue(page.matches(area));
        top.offsetTopAndBottom(5);
        assertFalse(page.matches(area));
        top.offsetTopAndBottom(-5);
        assertTrue(page.matches(area));
        top.bringChildToFront(rows[0]);
        assertFalse(page.matches(area));
    }

    @Test public void draggingTheBackgroundRowLeavesTheMaterialUntilItIsReassigned() {
        var lift=new FreeTileLift(host);
        lift.beginMember(grid,"a",50,325);
        assertTrue(lift.active());
        assertNotNull(FreeTileRow.surface(rows[0]));
        assertEquals(1f,rows[0].getAlpha(),0f);
        assertEquals(0f,FreeTileRow.find(rows[0],"left_view").getAlpha(),0f);
        lift.clear();
        assertEquals(1f,FreeTileRow.find(rows[0],"left_view").getAlpha(),0f);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void spotlightFillsOneRowBetweenSeparatorsAndOnlyRoundsTheOuterCorners() {
        int side=grid.innerSide;
        var clip=new android.graphics.Region(0,0,side,side);
        var path=new android.graphics.Path();
        var part=new android.graphics.Region();
        for (int row=0;row<3;row++) {
            View tile=rows[row].getChildAt(0);
            assertTrue(FreeTileRow.spotlight(tile,path));
            path.offset((side-tile.getWidth())*.5f,FreeTileRow.offset(side,row));
            part.setPath(path,clip);
            for (int i=0;i<3;i++) assertEquals(i==row,part.contains(1,(int)(side*FreeTileRow.center(i))));
            assertFalse(part.contains(0,0));
            assertFalse(part.contains(side-1,side-1));
            int top=Math.round(FreeTileRow.edge(row)*side);
            int bottom=Math.round(FreeTileRow.edge(row+1)*side);
            assertTrue(part.contains(side/2,top+1));
            assertTrue(part.contains(side/2,bottom-2));
            if (row>0) assertTrue(part.contains(1,top+1));
            if (row<2) assertTrue(part.contains(side-2,bottom-2));
        }
        FreeTileRow.release(rows[1]);
        assertFalse(FreeTileRow.spotlight(rows[1].getChildAt(0),path));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void missingDragBaseDoesNotCoverAnExistingBackground() {
        var glyph=android.graphics.Bitmap.createBitmap(72,72,android.graphics.Bitmap.Config.ARGB_8888);
        glyph.setPixel(36,36,0xff00b83a);
        assertEquals(0xffffffff,FreeTileLift.missingBase(glyph));
        glyph.setPixel(36,36,0xffeeeeee);
        assertEquals(0xf035353a,FreeTileLift.missingBase(glyph));
        glyph.eraseColor(0xffeeeeee);
        assertEquals(0,FreeTileLift.missingBase(glyph));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void isolatedIconStillDrawsAfterTheNativeRowHasBeenRebound() {
        var original=new Box();
        View glyph=new View(host.getContext());
        glyph.setBackgroundColor(0xff2288ff);
        original.addView(glyph);
        original.layout(0,0,80,80);
        glyph.layout(8,8,72,72);
        var snapshot=FreeTileLift.freezeIcon(original,96);
        assertNotNull(snapshot);
        glyph.setVisibility(View.INVISIBLE);
        original.removeAllViews();
        assertEquals(0xff2288ff,snapshot.getPixel(48,48));
        assertEquals(0,snapshot.getPixel(0,0));
    }

    @Test public void ejectedIconFollowsFingerWithoutStretchingItsHandleOrLosingTheSource() {
        var lift=new FreeTileLift(host);
        lift.beginMember(grid,"c",46,442);
        assertTrue(lift.active());
        Rect initial=new Rect(lift.getBounds());
        assertEquals(initial.width(),initial.height());
        lift.move(16,83);
        initial.offset(16,83);
        assertEquals(initial,lift.getBounds());
        var next=grid.withPositions(grid.capture(grid.board.release(grid.layout,"c",20)));
        var motion=new FreeTileReflow();
        motion.move(next,next.saved,lift.memberIndex(next));
        lift.concealMember();
        assertTrue(lift.bound(next));
        assertEquals(0f,rows[2].getAlpha(),0f);
        assertEquals(rows[2].getScaleX(),rows[2].getScaleY(),.001f);
        motion.move(grid,grid.saved,lift.memberIndex(grid));
        lift.concealMember();
        lift.clear();
        assertEquals(1f,rows[2].getAlpha(),0f);
        assertEquals(1f,FreeTileRow.find(rows[2],"left_view").getAlpha(),0f);
        assertNotNull(FreeTileRow.boundsForDetail(rows[2].getChildAt(0)));
    }
}
