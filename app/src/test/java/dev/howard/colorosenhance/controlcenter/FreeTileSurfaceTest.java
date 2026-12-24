package dev.howard.colorosenhance.controlcenter;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class FreeTileSurfaceTest {
    private static class Box extends FrameLayout {
        int measures,layouts;
        Box() { super(RuntimeEnvironment.getApplication()); }
        @Override protected void onMeasure(int w,int h) { measures++;super.onMeasure(w,h); }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            layouts++;
            super.onLayout(changed,l,t,r,b);
        }
    }
    private static class qs_tile_bg extends Box {}
    private static class left_view extends Box {}
    private static class qs_tile_icon_view extends Box {}
    private static class label_container extends Box {}
    private static class OplusQSResizeableTileViewTwoXOne extends Box {
        OplusQSResizeableTileViewTwoXOne() {
            addView(new qs_tile_bg());
            Box left=new left_view();
            left.addView(new qs_tile_icon_view());
            addView(left);
            addView(new label_container());
        }
    }
    private static class PooledRow extends Box {
        final View icon=new Box(),label=new Box();
        boolean editing,available=true;
        final List<String> actions=new ArrayList<>();

        void init(boolean dual) {
            icon.setOnClickListener(v->actions.add("primary"));
            label.setOnClickListener(v->actions.add(dual?"detail":"primary"));
            refresh();
        }
        void setEditMode(boolean value) {
            editing=value;
            refresh();
        }
        void refresh() {
            icon.setClickable(!editing && available);
            label.setClickable(!editing && available);
        }
    }

    @Test public void recycledRowRestoresNativeTargetsOnEveryLease() throws Exception {
        var binding=new FreeTileCardApi.RowBinding(PooledRow.class,boolean.class);
        var row=new PooledRow();
        for (boolean dual:new boolean[]{false,true,false}) {
            row.setEditMode(true);
            binding.bind(row,dual);
            assertTrue(row.label.isClickable());
            assertTrue(row.icon.isClickable());
            row.label.performClick();
            row.icon.performClick();
        }
        assertEquals(List.of("primary","primary","detail","primary","primary","primary"),row.actions);
        row.setEditMode(true);
        row.available=false;
        binding.bind(row,false);
        assertFalse(row.label.isClickable());
        assertFalse(row.icon.isClickable());
    }

    @Test public void editorBlocksRestoredTargetsUntilBrowsingResumes() throws Exception {
        var rows=new FreeTileRows(activity.get(),"card",()->fail("Bad card"));
        var row=new PooledRow();
        row.setEditMode(true);
        new FreeTileCardApi.RowBinding(PooledRow.class,boolean.class).bind(row,false);
        rows.frame(1).addView(row.label);
        rows.frame(1).layout(0,100,300,200);
        row.label.layout(0,0,300,100);
        var down=MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,150,150,0);
        try {
            rows.editing(true);
            assertFalse(rows.dispatchTouchEvent(down));
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,rows.getImportantForAccessibility());
            rows.editing(false);
            assertTrue(rows.dispatchTouchEvent(down));
            down.setAction(MotionEvent.ACTION_CANCEL);
            rows.dispatchTouchEvent(down);
        } finally { down.recycle(); }
        assertTrue(row.actions.isEmpty());
    }

    private final Box root=new Box(),panel=new Box(),top=new Box(),bottom=new Box();
    private final Object[] states={new Object(),new Object(),new Object(),new Object(),new Object(),new Object()};
    private final FreeTileGroups groups=new FreeTileGroups(panel,root);
    private int obtained,recycled,failAt=-1;
    private final FreeTileCards.Factory factory=new FreeTileCards.Factory() {
        public FrameLayout outer(Context context) { return new Box(); }
        public FreeTileCards.Source source(FreeTileGrid g,int i) {
            return new FreeTileCards.Source(g.items.get(i).view(),states[i],21);
        }
        public ViewGroup obtain(FreeTileCards.Source source) {
            if (obtained==failAt) throw new IllegalStateException("No native shape");
            obtained++;
            return new OplusQSResizeableTileViewTwoXOne();
        }
        public void release(FreeTileCards.Source source,ViewGroup tile,Runnable detach) {
            detach.run();
            assertNull(tile.getParent());
            recycled++;
        }
    };
    private final FreeTileCards cards=new FreeTileCards(panel,factory,()->fail("Bad card"));
    private FreeTileGrid grid;
    private ActivityController<Activity> activity;

    @Before public void setup() {
        activity=Robolectric.buildActivity(Activity.class).setup();
        activity.get().setContentView(root);
        root.addView(panel);
        panel.addView(top);panel.addView(bottom);
        root.layout(0,0,400,1200);panel.layout(0,40,400,1200);
        top.layout(0,0,400,200);bottom.layout(0,200,400,1200);
        var items=new ArrayList<FreeTileGrid.Item>();
        var tiles=new ArrayList<Tile>();
        var sizes=new HashMap<Integer,FreeTileSizes.Binding>();
        for (int i=0;i<6;i++) {
            var pager=i<2?top:bottom;
            var item=new Box();
            item.addView(new Box());
            pager.addView(item);
            int w=i<2?2:1;
            items.add(new FreeTileGrid.Item(item,pager,new Rect(0,0,w*100,100)));
            tiles.add(new Tile("a"+i,i<2?i*4:i+6,w,1));
            sizes.put(i,new FreeTileSizes.Binding(List.of(11,21),size->{}));
        }
        var base=new FreeTileGrid(items,tiles,2,2,4,Map.of(),null,sizes);
        var plan=base.board.create(base.layout,12);
        for (int i=0;i<3;i++) plan=plan.place(base.layout,"a"+i,i);
        grid=base.withPositions(base.capture(plan));
    }

    private void show(FreeTileGrid next,boolean edit) {
        grid=next;
        cards.bind(grid,edit);
        grid.apply(grid.saved);
        cards.prepare(true);
        groups.show(grid,edit,-1);
        groups.prepare(!edit,true,true);
    }

    private FreeTileGrid preview(FreeTileBoard board) {
        return grid.withPositions(grid.capture(board));
    }

    @After public void cleanup() {
        groups.clear();
        cards.clear();
        assertEquals(obtained,recycled);
        activity.pause().stop().destroy();
    }

    @Test public void oneOuterAndOneMaterialKeepTheSavedRowAcrossModesAndScroll() {
        var saved=grid.capture(grid.saved);
        show(grid,false);
        var surface=grid.surfaces.get("group_0");
        assertEquals(2,root.getChildCount());
        assertEquals(3,obtained);
        int materials=0;
        for (int i=0;i<3;i++) {
            View frame=grid.memberFrame(i);
            assertSame(surface.content,frame.getParent());
            assertEquals(FreeTileRow.offset(grid.innerSide,i),frame.getTop());
            if (FreeTileRow.surface(frame)!=null) materials++;
            var item=grid.items.get(i);
            assertSame(item.owner(),item.view().getParent());
            assertEquals(View.INVISIBLE,item.view().getVisibility());
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,item.view().getImportantForAccessibility());
        }
        assertEquals(1,materials);
        var neighbour=grid.items.get(3).view();
        int top=neighbour.getTop(),y=surface.target.getTop();
        show(grid.withPositions(saved),true);
        assertSame(surface,grid.surfaces.get("group_0"));
        assertEquals(saved,grid.capture(grid.saved));
        assertEquals(top,neighbour.getTop());
        assertEquals(y,surface.target.getTop());
        panel.scrollTo(0,82);
        cards.prepare(false);
        assertEquals(y-82,surface.target.getTop());
        panel.scrollTo(0,0);
        show(grid.withPositions(saved),false);
        assertEquals(y,surface.target.getTop());
        assertEquals(3,obtained);
    }

    @Test public void editFollowsLivePagerBoundsBothWaysWithoutOwningTheSpring() {
        show(grid,false);
        var outer=(Box)grid.surfaces.get("group_0").target;
        int y=outer.getTop();
        top.offsetTopAndBottom(-80);
        show(preview(grid.board),true);
        assertEquals(y,outer.getTop());
        int measures=outer.measures,layouts=outer.layouts;
        outer.setTranslationY(21);
        for (int dy:new int[]{-7,-40,-69,-80}) {
            top.offsetTopAndBottom(dy-top.getTop());
            cards.prepare(false);
            assertEquals(y+dy,outer.getTop());
            assertEquals(21,outer.getTranslationY(),0);
        }
        assertEquals(measures,outer.measures);
        assertEquals(layouts,outer.layouts);
        top.offsetTopAndBottom(80);
        show(preview(grid.board),false);
        assertEquals(y-80,outer.getTop());
        top.offsetTopAndBottom(-38);
        cards.prepare(false);
        assertEquals(y-38,outer.getTop());
        top.offsetTopAndBottom(38);
        cards.prepare(false);
        assertEquals(y,outer.getTop());
        assertEquals(3,obtained);
    }

    @Test public void interruptedEditStartsFromVisiblePositionAndSettlesWithoutAnotherSpring() {
        show(grid,false);
        var outer=grid.surfaces.get("group_0").target;
        int y=outer.getTop();
        top.offsetTopAndBottom(-90);
        show(preview(grid.board),true);
        top.offsetTopAndBottom(30);
        panel.scrollTo(0,17);
        cards.prepare(false);
        assertEquals(y-60-17,outer.getTop());
        panel.scrollTo(0,0);
        top.offsetTopAndBottom(60);
        show(preview(grid.board),false);
        assertEquals(y-60,outer.getTop());
        cards.prepare(false);
        assertEquals(y,outer.getTop());
    }

    @Test public void cardSharesOneSpringRowAtBothEditorEdgesAndWhenBrowsing() {
        show(grid,true);
        var outer=grid.surfaces.get("group_0").target;
        var peer=new Box();
        panel.addView(peer);
        int y=outer.getTop()-panel.getTop()-grid.innerTop;
        peer.layout(200,y,400,y+200);
        for (var viewport:List.of(panel,root)) for (int scroll:new int[]{0,267,0}) {
            panel.scrollTo(0,scroll);
            cards.prepare(false);
            var regions=ControlCenterRegions.collect(viewport,panel);
            assertEquals(1,regions.stream().filter(row->row.contains(outer)).count());
            assertTrue(regions.stream().anyMatch(row->row.contains(outer) && row.contains(peer)));
        }
        outer.setVisibility(View.INVISIBLE);
        assertFalse(ControlCenterRegions.collect(panel,panel).stream().anyMatch(row->row.contains(outer)));
    }

    @Test public void nativeRelayoutDoesNotRemeasureIndependentRowsOrSplitTheSpring() {
        show(grid,false);
        var surface=grid.surfaces.get("group_0");
        Box target=(Box)surface.target;
        var third=(Box)FreeTileRow.get(grid.memberFrame(2)).tile;
        int measures=target.measures,layouts=third.layouts;
        var motion=new FreeTileMotion();
        for (int j=0;j<120;j++) {
            for (int i=0;i<3;i++) {
                var v=grid.items.get(i).view();
                v.layout(0,0,100,100);
                v.setTranslationY(j+i);
                v.setScaleX(.75f);
                v.setTransitionAlpha(.42f);
            }
            motion.sample(grid,bottom,0,true);
            assertFalse(grid.repair());
            cards.prepare(true);
            motion.draw(grid);
            groups.prepare(true,false,true);
            assertEquals(j+2,target.getTranslationY(),.01);
            assertEquals(.805,target.getScaleX(),.001);
            assertEquals(.42,target.getTransitionAlpha(),.001);
            assertEquals(0,third.getTranslationY(),0);
            assertEquals(0,third.getTop());
        }
        assertEquals(measures,target.measures);
        assertEquals(layouts,third.layouts);
        show(grid,true);
        assertEquals(1,target.getScaleX(),0);
        assertEquals(0,target.getTranslationY(),0);
    }

    @Test public void pullStartsWithThePagerBeforeTheFirstRowCallback() {
        show(grid,false);
        var card=grid.surfaces.get("group_0").target;
        var motion=new FreeTileMotion();
        var pager=bottom;
        pager.setPivotY(0);
        pager.setScaleX(.9f);
        pager.setScaleY(.9f);
        pager.setTranslationY(-123);
        for (var item:grid.items) item.view().setTransitionAlpha(0);
        motion.draw(grid);
        assertEquals(0,card.getTransitionAlpha(),0);
        assertEquals(.9f,card.getScaleY(),.001);
        assertEquals(-123-.1f*(card.getTop()-panel.getTop()-pager.getTop()),card.getTranslationY(),.01);
    }

    @Test public void pullUsesTheDisplayedNeighbourEvenWhenItCameFromTheOtherPager() {
        var plan=new HashMap<>(grid.capture(grid.saved));
        plan.put("group_0",0);
        plan.put("a3",2);
        show(grid.withPositions(plan),false);
        var ref=grid.items.get(3).view();
        var target=grid.surfaces.get("group_0").target;
        assertSame(bottom,ref.getParent());
        assertEquals(target.getTop(),panel.getTop()+bottom.getTop()+ref.getTop());
        bottom.setPivotY(0);
        bottom.setScaleX(.9f);
        bottom.setScaleY(.9f);
        bottom.setTranslationY(-123);
        ref.setScaleX(.75f);
        ref.setTranslationY(-60);
        ref.setTransitionAlpha(0);
        var motion=new FreeTileMotion();
        motion.draw(grid);
        assertEquals(0,target.getTransitionAlpha(),0);
        assertEquals(.675,target.getScaleY(),.001);
        assertEquals(-123+.9f*(-60)-.1f*ref.getTop(),target.getTranslationY(),.01);
        bottom.setScaleX(1);
        bottom.setScaleY(1);
        bottom.setTranslationY(0);
        ref.setScaleX(1);
        ref.setTranslationY(0);
        ref.setTransitionAlpha(1);
        motion.draw(grid);
        assertEquals(0,target.getTranslationY(),0);
        assertEquals(1,target.getScaleY(),0);
        assertEquals(1,target.getTransitionAlpha(),0);
        target.setTranslationY(36);
        motion.draw(grid);
        assertEquals(36,target.getTranslationY(),0);
    }

    @Test public void pullComposesTheRowInsideThePagerAndReversesWithoutDrift() {
        show(grid,false);
        var target=(Box)grid.surfaces.get("group_0").target;
        var pager=bottom;
        var motion=new FreeTileMotion();
        int measures=target.measures,layouts=target.layouts;
        target.setTranslationX(17);
        pager.setPivotY(12);
        float y=target.getTop()-panel.getTop()-pager.getTop()-12;
        for (float scale:new float[]{.90f,.96f,1,.94f,.95f,1}) {
            pager.setScaleX(scale);
            pager.setScaleY(scale);
            pager.setTranslationY((scale-1)*270);
            var source=grid.items.get(2).view();
            source.setTranslationY(-12);
            source.setScaleX(.75f);
            source.setTransitionAlpha(.42f);
            motion.sample(grid,bottom,0,true);
            motion.draw(grid);
            assertEquals(-12+(scale-1)*(y-12)+pager.getTranslationY(),target.getTranslationY(),.01);
            assertEquals(.805f*scale,target.getScaleY(),.001);
            assertEquals(.42f,target.getTransitionAlpha(),.001);
            assertEquals(17,target.getTranslationX(),0);
            motion.draw(grid);
            assertEquals(-12+(scale-1)*(y-12)+pager.getTranslationY(),target.getTranslationY(),.01);
        }
        assertEquals(measures,target.measures);
        assertEquals(layouts,target.layouts);
    }

    @Test public void bothKindsOfDetailOriginsResolveOnlyForTheirOwnLiveCard() {
        show(grid,false);
        var outer=grid.surfaces.get("group_0").target;
        for (int i=0;i<3;i++) {
            var from=((Box)grid.items.get(i).view()).getChildAt(0);
            assertSame(outer,cards.origin(from));
            assertSame(outer,cards.origin(FreeTileRow.icon(grid.memberFrame(i))));
            assertNull(FreeTileRow.boundsForDetail(FreeTileRow.get(grid.memberFrame(i)).tile));
        }
        var unrelated=grid.items.get(3).view();
        assertSame(unrelated,cards.origin(unrelated));
        var original=grid.items.get(2).view();
        show(grid,true);
        assertSame(original,cards.origin(original));
        show(grid,false);
        cards.clear();
        assertSame(original,cards.origin(original));
        assertNull(outer.getParent());
    }

    public record ExtraViews(Object getFirst,Object getSecond,Object getThird) {}

    @Test public void horizontalGestureRegistersEachMountedHostOnceAndKeepsNativeGroups() throws Exception {
        var slide=new FreeTileSlide(ExtraViews.class);
        var board=grid.board.create(grid.layout,20);
        for (int i=3;i<6;i++) board=board.place(grid.layout,"a"+i,i);
        show(preview(board),false);
        var first=grid.surfaces.get("group_0");
        var second=grid.surfaces.get("group_1");
        var nativeViews=List.of(panel,first.target);
        var original=new ExtraViews(nativeViews,List.of(top),List.of(bottom));
        var answer=(ExtraViews)slide.include(original,grid.surfaces.values());
        assertEquals(List.of(panel,first.target,second.target),answer.getFirst());
        assertSame(original.getSecond(),answer.getSecond());
        assertSame(original.getThird(),answer.getThird());
        assertEquals(2,nativeViews.size());
        assertSame(answer,slide.include(answer,grid.surfaces.values()));
        cards.clear();
        assertSame(original,slide.include(original,List.of(first,second)));
    }

    @Test public void unavailableHorizontalContractPreservesRomResult() throws Exception {
        var slide=new FreeTileSlide(ExtraViews.class);
        show(grid,false);
        for (var bad:List.of(new Object(),new ExtraViews(null,null,null),new ExtraViews(1,2,3)))
            assertSame(bad,slide.include(bad,grid.surfaces.values()));
        assertThrows(NoSuchMethodException.class,()->new FreeTileSlide(Object.class));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void quickTapsLightOnlyTheTargetRowWithoutWaitingForScale() {
        show(grid,false);
        int[] location=new int[2];
        var source=grid.surfaces.get("group_0").target;
        int side=source.getWidth();
        var bitmap=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(bitmap);
        for (int i=0;i<3;i++) {
            var row=FreeTileRow.get(grid.memberFrame(i));
            row.tile.getLocationOnScreen(location);
            groups.press(location[0]+row.tile.getWidth()*.7f,location[1]+10);
            groups.releasePress();
            groups.prepare(true,false,true);
            assertEquals(1,row.tile.getScaleX(),0);
            bitmap.eraseColor(0);
            source.draw(canvas);
            for (int j=0;j<3;j++) {
                int color=bitmap.getPixel(side/2,Math.round(side*FreeTileRow.center(j)));
                assertEquals("press "+i+" row "+j,i==j,android.graphics.Color.alpha(color)>0);
            }
            assertEquals(0,bitmap.getPixel(0,0));
            assertEquals(0,bitmap.getPixel(side-1,side-1));
            groups.cancelLight();
            bitmap.eraseColor(0);
            source.draw(canvas);
            assertEquals(0,bitmap.getPixel(side/2,Math.round(side*FreeTileRow.center(i))));
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void iconAndPaddingSkipTheRowLightButKeepNativePress() {
        show(grid,false);
        var card=grid.surfaces.get("group_0");
        int side=card.target.getWidth();
        var image=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(image);
        var clip=new android.graphics.Path();
        var bounds=new android.graphics.RectF();
        var location=new int[2];
        for (int i=0;i<3;i++) {
            var row=FreeTileRow.get(grid.memberFrame(i));
            row.start.getLocationOnScreen(location);
            for (int dx:new int[]{1,row.start.getWidth()/2,row.start.getWidth()-1}) {
                groups.press(location[0]+dx,location[1]+row.start.getHeight()/2);
                row.tile.setScaleX(.95f);
                groups.prepare(true,false,true);
                assertEquals(.95f,card.content.getScaleX(),.001f);
                image.eraseColor(0);
                card.target.draw(canvas);
                assertEquals(0,image.getPixel(side/2,Math.round(side*FreeTileRow.center(i))));
                assertTrue(FreeTileRow.spotlight(row.tile,clip));
                clip.computeBounds(bounds,true);
                assertTrue(bounds.width()>0 && bounds.width()<side*.3f);
                row.tile.setScaleX(1);
                groups.releasePress();
                groups.prepare(true,false,true);
            }
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void firstRowMaterialReplacementCannotStrandTheOldPressTarget() {
        show(grid,false);
        var card=grid.surfaces.get("group_0");
        var frame=grid.memberFrame(0);
        int side=card.target.getWidth();
        var image=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(image);
        var location=new int[2];
        for (int n=0;n<3;n++) {
            var before=FreeTileRow.get(frame);
            FreeTileRow.find(before.tile,"qs_tile_bg").setBackground(
                    new android.graphics.drawable.ColorDrawable(0xff212121+n));
            card.content.requestLayout();
            int exact=View.MeasureSpec.makeMeasureSpec(side,View.MeasureSpec.EXACTLY);
            card.content.measure(exact,exact);
            card.content.layout(0,0,side,side);
            var current=FreeTileRow.get(frame);
            assertFalse(before.bound());
            assertNotSame(before,current);
            current.tile.getLocationOnScreen(location);
            int y=Math.round(side*FreeTileRow.center(0));
            card.target.draw(canvas);
            int base=android.graphics.Color.red(image.getPixel(side/2,y));
            groups.press(location[0]+current.tile.getWidth()*.7f,location[1]+10);
            groups.releasePress();
            card.target.draw(canvas);
            assertTrue("replacement "+n,android.graphics.Color.red(image.getPixel(side/2,y))>base+20);
            groups.cancelLight();
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void undrawnTapDoesNotFlashWhenReturningFromDetail() {
        show(grid,false);
        var rows=(FreeTileRows)grid.surfaces.get("group_0").content;
        int side=rows.getWidth();
        var image=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(image);
        rows.light(0);
        rows.releaseLight();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
                java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout()+300L));
        rows.draw(canvas);
        assertEquals(0,image.getPixel(side/2,Math.round(side*FreeTileRow.center(0))));
    }

    @Test public void anyPressedRowMovesTheMaterialAndTextTogetherExactlyOnce() {
        show(grid,false);
        var content=grid.surfaces.get("group_0").content;
        int[] location=new int[2];
        for (int i=0;i<3;i++) {
            var row=FreeTileRow.get(grid.memberFrame(i));
            row.tile.getLocationOnScreen(location);
            groups.press(location[0]+10,location[1]+10);
            for (float scale:new float[]{.98f,.92f,1.01f,1f}) {
                row.tile.setScaleX(scale);row.tile.setScaleY(scale);
                if (scale==.92f) groups.releasePress();
                groups.prepare(true,false,true);
                assertEquals(scale,content.getScaleX(),.001);
                assertEquals(1,row.frame.getScaleX()*row.tile.getScaleX(),.001);
                assertEquals(1,row.frame.getScaleY()*row.tile.getScaleY(),.001);
                assertEquals(1,grid.items.get(i).view().getScaleX(),0);
            }
        }
        assertEquals(1,content.getScaleY(),0);
    }

    @Test public void inactiveFramesLeaveRowsAloneAndVisibilityChangesResumeThem() {
        show(grid,false);
        var frame=grid.memberFrame(1);
        var row=FreeTileRow.get(frame);
        var background=FreeTileRow.find(row.tile,"qs_tile_bg");
        background.setAlpha(.35f);
        for (int n=0;n<120;n++) {
            cards.prepare(false);
            groups.prepare(true,false,true);
        }
        // A native child change must not trigger the old per-frame correction.
        assertEquals(.35f,background.getAlpha(),.001);
        groups.pause();
        groups.prepare(true,false,true);
        assertEquals(0,background.getAlpha(),0);
        assertEquals(3,obtained);
    }

    @Test public void restoredNativeVisibilityNeverCreatesAnotherAccessibleTarget() {
        show(grid,false);
        View original=grid.items.get(2).view();
        original.setVisibility(View.VISIBLE);
        original.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        cards.prepare(true);
        assertEquals(View.INVISIBLE,original.getVisibility());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,original.getImportantForAccessibility());
        show(preview(grid.board.dissolve(grid.layout,"group_0")),false);
        assertEquals(View.VISIBLE,original.getVisibility());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,original.getImportantForAccessibility());
        assertEquals(1,root.getChildCount());
    }

    @Test public void wholeLiftAndCancelledMemberDragRestoreOnlyTheirOwnContent() {
        show(grid,true);
        var surface=grid.surfaces.get("group_0");
        var lift=new FreeTileLift(panel);
        lift.begin(grid,"group_0",groups.face("group_0"));
        assertTrue(lift.active());
        assertEquals(0,surface.target.getAlpha(),0);
        Rect start=lift.copyBounds();
        lift.move(19,12);
        assertEquals(19,lift.getBounds().left-start.left);
        assertTrue(lift.bound(grid));
        lift.clear();
        assertEquals(1,surface.target.getAlpha(),0);
        var before=grid.board;
        lift.beginMember(grid,"a2",42,71);
        assertTrue(lift.active());
        assertEquals(0,FreeTileRow.get(grid.memberFrame(2)).start.getAlpha(),0);
        show(preview(before.release(grid.layout,"a2",0)),true);
        lift.concealMember(grid);
        assertEquals(0,grid.items.get(2).view().getAlpha(),0);
        show(preview(before),true);
        lift.concealMember(grid);
        lift.clear();
        assertEquals(before,grid.board);
        assertEquals(1,FreeTileRow.get(grid.memberFrame(2)).start.getAlpha(),0);
        assertEquals(1,grid.items.get(2).view().getAlpha(),0);
        assertSame(surface,grid.surfaces.get("group_0"));
    }

    @Test public void reorderingSlotsDoesNotTranslateTheSharedBackground() {
        show(grid,true);
        var reflow=new FreeTileReflow();
        var before=grid.board;
        cards.remember(reflow);
        grid=preview(before.place(grid.layout,"a0",2));
        cards.bind(grid,true);
        reflow.move(grid,grid.saved,0);
        var surface=grid.surfaces.get("group_0");
        assertEquals(0,surface.target.getTranslationY(),0);
        assertEquals("a1",grid.board.at(0));
        assertEquals("a2",grid.board.at(1));
        assertEquals("a0",grid.board.at(2));
        assertEquals(0,FreeTileRow.surface(grid.memberFrame(1)).getTranslationY(),0);
        reflow.stop();
        for (int i=0;i<3;i++) {
            var row=FreeTileRow.get(grid.memberFrame(i));
            assertEquals(0,row.start.getTranslationY(),0);
            assertEquals(0,row.label.getTranslationY(),0);
        }
    }

    @Test public void cardDoesNotDodgeAnIncomingIconOrReplayTheGridMoveAfterDrop() {
        show(preview(grid.board.release(grid.layout,"a2",22)),true);
        var start=grid;
        var card=grid.surfaces.get("group_0").target;
        int left=card.getLeft(), top=card.getTop();
        var drag=new FreeTileDrag(2,grid,50,50);
        // Cross another icon first, then dwell over the third row of the card.
        assertTrue(drag.update(start,150,250,false));
        assertNotEquals(start.saved,drag.gridDrop());
        assertTrue(drag.update(start,110,445,false));
        assertEquals(0,drag.group());
        assertNull(drag.gridDrop());
        assertNull(drag.cardDrop());
        start.apply(drag.plan(drag.display(start)));
        assertEquals(left,card.getLeft());
        assertEquals(top,card.getTop());
        assertTrue(drag.snap(start));
        show(drag.display(start),true);
        assertEquals(2,drag.highlight());
        assertEquals("a2",grid.board.at(2));
        assertFalse(drag.update(start,111,446,true));
        assertNull(drag.gridDrop());
        var draft=new FreeTileDraft();
        draft.stage(Map.of(),start.capture(drag.cardDrop()));
        show(start.withPositions(draft.read(Map.of())),true);
        assertSame(card,grid.surfaces.get("group_0").target);
        assertEquals(left,card.getLeft());
        assertEquals(top,card.getTop());
        var edit=grid.board;
        var saved=FreeTileSnapshot.encode(draft.finish(Map.of()));
        assertNotNull(saved);
        show(start.withPositions(FreeTileSnapshot.decode(saved)),false);
        assertEquals(edit,grid.board);
        assertEquals(left,card.getLeft());
        assertEquals(top,card.getTop());
    }

    @Test public void offCentreShadowCannotDisplaceTheCardBeforeTheFingerEnters() {
        show(grid,true);
        var drag=new FreeTileDrag(3,grid,92,50);
        // The finger is outside on the right, but the icon centre is already inside.
        drag.update(grid,220,430,false);
        assertEquals(-1,drag.group());
        assertSame(grid.saved,drag.plan(grid));
        drag.update(grid,160,430,false);
        assertEquals(0,drag.group());
        assertSame(grid.saved,drag.plan(grid));
        assertTrue(drag.update(grid,300,650,false));
        assertEquals(-1,drag.group());
        assertNotNull(drag.gridDrop());
        assertFalse(drag.snap(grid));
        assertNull(drag.cardDrop());
    }

    @Test public void earlyReleaseStillMovesAnOrdinaryTileAndNeverAddsAMember() {
        show(grid,true);
        var drag=new FreeTileDrag(3,grid,50,50);
        drag.update(grid,100,445,false);
        assertTrue(drag.update(grid,100,445,true));
        assertEquals(grid.layout.move(grid.saved,grid.board.index("a3"),17),drag.gridDrop());
        assertNull(drag.cardDrop());
        assertFalse(drag.snap(grid));
    }

    @Test public void fullCardTracksTheLatestRowAndLeavingCancelsTheExchange() {
        show(grid,true);
        var start=grid;
        var drag=new FreeTileDrag(3,start,50,50);
        drag.update(start,125,320,false);
        drag.update(start,125,391,false);
        assertTrue(drag.snap(start));
        assertEquals("a3",drag.cardDrop().at(1));
        assertTrue(drag.update(start,125,444,false));
        assertEquals("a3",drag.cardDrop().at(2));
        assertEquals("a1",drag.cardDrop().at(1));
        show(drag.display(start),true);
        assertTrue(drag.leave());
        assertFalse(drag.snap(start));
        show(drag.display(start),true);
        assertSame(start,grid);
        assertEquals("a2",grid.board.at(2));
        assertEquals(View.VISIBLE,grid.items.get(3).view().getVisibility());
    }

    @Test public void movingBetweenCardsRequiresANewDwell() {
        show(preview(grid.board.create(grid.layout,14)),true);
        var drag=new FreeTileDrag(3,grid,50,50);
        drag.update(grid,120,440,false);
        assertTrue(drag.snap(grid));
        assertTrue(drag.update(grid,290,440,false));
        assertEquals(1,drag.group());
        assertNull(drag.cardDrop());
        assertNull(drag.gridDrop());
        assertTrue(drag.snap(grid));
        assertEquals("a3",drag.cardDrop().at(5));
        assertEquals("a2",drag.cardDrop().at(2));
    }

    @Test public void previewSwapAndCancelReuseBothCardsWithoutDuplicatingRows() {
        var board=grid.board.create(grid.layout,20);
        for (int i=3;i<6;i++) board=board.place(grid.layout,"a"+i,i);
        show(preview(board),true);
        assertEquals(3,root.getChildCount());
        View first=FreeTileRow.get(grid.memberFrame(0)).tile;
        View last=FreeTileRow.get(grid.memberFrame(5)).tile;
        show(preview(board.place(grid.layout,"a0",5)),true);
        assertSame(first,FreeTileRow.get(grid.memberFrame(0)).tile);
        assertSame(last,FreeTileRow.get(grid.memberFrame(5)).tile);
        assertSame(grid.surfaces.get("group_1").content,grid.memberFrame(0).getParent());
        show(preview(board),true);
        assertSame(grid.surfaces.get("group_0").content,grid.memberFrame(0).getParent());
        assertEquals(6,obtained);
        assertEquals(0,recycled);
        show(preview(board.dissolve(grid.layout,"group_0")),true);
        assertEquals(3,recycled);
        for(int i=0;i<3;i++) assertEquals(View.VISIBLE,grid.items.get(i).view().getVisibility());
        assertEquals(2,root.getChildCount());
    }

    @Test public void failureReleasesEveryBorrowedRowAndLeavesOriginalParentsAccessible() {
        failAt=2;
        cards.bind(grid,false);
        assertTrue(grid.surfaces.isEmpty());
        assertEquals(2,recycled);
        for (var item:grid.items) {
            assertSame(item.owner(),item.view().getParent());
            assertEquals(View.VISIBLE,item.view().getVisibility());
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,item.view().getImportantForAccessibility());
        }
        assertEquals(1,root.getChildCount());
    }

    @Test public void realRebindReplacesOnlyOneMemberAndEmptyCardsRemainSingleTargets() {
        show(grid,false);
        states[1]=new Object();
        show(grid,false);
        assertEquals(4,obtained);
        assertEquals(1,recycled);
        var plan=grid.board;
        for (int i=0;i<3;i++) plan=plan.release(grid.layout,"a"+i,-1);
        show(preview(plan),true);
        assertEquals(obtained,recycled);
        assertEquals(2,root.getChildCount());
        assertTrue(groups.face("group_0").isVisible());
    }
}
