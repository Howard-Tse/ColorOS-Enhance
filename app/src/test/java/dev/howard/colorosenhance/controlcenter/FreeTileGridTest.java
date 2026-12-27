package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class FreeTileGridTest {
    @Test public void compactRowsAreNotStandaloneCellsAndRebindByIdentity() {
        panel.addView(top);panel.addView(bottom);
        top.layout(0,0,480,200);bottom.layout(0,200,480,1000);
        add(top,40,0,new Tile("a",0,2,1));
        add(top,240,0,new Tile("b",2,2,2));
        add(bottom,40,0,new Tile("c",8,1,1));
        add(bottom,140,0,new Tile("d",9,1,1));
        var binding = new FreeTileSizes.Binding(List.of(11,21,22),v->{});
        var grid = new FreeTileGrid(items,tiles,2,2,3,Map.of(),null,Map.of(0,binding,2,binding,3,binding));
        var next=grid.board.create(grid.layout,12).place(grid.layout,"a",2).place(grid.layout,"c",0);
        var values=grid.capture(next);
        assertNotNull(FreeTileSnapshot.encode(values));
        assertFalse(values.containsKey("c"));
        var again=grid.withPositions(values);
        assertTrue(again.grouped(0));
        assertEquals(again.owner(0),again.owner(2));
        assertEquals("group_0",again.owner(2).id());
        assertEquals("d",again.owner(3).id());
        assertEquals(values,again.capture(again.saved));
        var changed=again.resize(3,21);
        assertNotNull(changed);
        var reopened=again.withPositions(again.capture(changed));
        assertEquals(2,reopened.owner(3).width());
        assertTrue(reopened.grouped(2));
        assertEquals(tiles,reopened.withPositions(Map.of()).saved);
    }

    @Test public void repeatedPickerUpdatesPreviewRowsWithoutConsumingOrOverwritingThem() {
        panel.addView(top);panel.addView(bottom);
        top.layout(0,0,480,200);bottom.layout(0,200,480,1000);
        add(top,40,0,new Tile("a",0,2,1));
        add(bottom,40,0,new Tile("b",8,1,1));
        var binding=new FreeTileSizes.Binding(List.of(11,21,22),v->{});
        var grid=new FreeTileGrid(items,tiles,1,2,3,Map.of(),null,Map.of(0,binding,1,binding));
        var group=grid.board.create(grid.layout,12).place(grid.layout,"a",1);
        var values=grid.capture(group);
        var pending=new FreeTileChanges();
        pending.remember(grid.withPositions(values));
        pending.reserve("c",2);
        pending.reserve("d",0);
        assertEquals(group,pending.applyRows(grid.withPositions(values),false).board);
        add(bottom,140,0,new Tile("d",9,1,1));
        var partial=new FreeTileGrid(items,tiles,1,2,3,values,null,Map.of(0,binding,1,binding,2,binding));
        var preview=pending.applyRows(pending.reconcile(partial,false),false);
        assertEquals("d",preview.board.at(0));
        assertNull(preview.board.at(2));
        add(bottom,240,0,new Tile("c",10,1,1));
        var complete=new FreeTileGrid(items,tiles,1,2,3,values,null,Map.of(0,binding,1,binding,2,binding,3,binding));
        var saved=pending.applyRows(pending.reconcile(complete),true);
        assertEquals("d",saved.board.at(0));
        assertEquals("a",saved.board.at(1));
        assertEquals("c",saved.board.at(2));
        assertEquals(saved.board,complete.withPositions(saved.capture(saved.saved)).board);
        assertSame(complete,pending.applyRows(complete,true));
    }

    @Test public void marqueeWaitsAndFadesOnlyWhereTextIsClipped() {
        assertEquals(FreeTileRow.RADIUS,FreeTileRow.center(0),.001f);
        assertEquals(.5f,FreeTileRow.center(1),.001f);
        assertEquals(FreeTileRow.RADIUS,1-FreeTileRow.center(2),.001f);
        assertEquals(0,FreeTileMarquee.position(1,3),.001f);
        assertEquals(0,FreeTileMarquee.position(2.4f,3),.001f);
        assertEquals(1,FreeTileMarquee.position(3.4f,3),.001f);
        assertEquals(3,FreeTileMarquee.position(5.4f,3),.001f);
        assertEquals(3,FreeTileMarquee.position(7.8f,3),.001f);
        assertEquals(1,FreeTileMarquee.position(9.8f,3),.001f);
        assertEquals(0,FreeTileMarquee.position(10.8f,3),.001f);
        assertEquals(1,FreeTileMarquee.edge(0,20),0);
        assertEquals(.5f,FreeTileMarquee.edge(10,20),0);
        assertEquals(0,FreeTileMarquee.edge(21,20),0);
    }

    @Test public void marqueeSleepsAtBothEndsAndOnlyWakesAtThirtyHertzWhileMoving() {
        assertEquals(2433,FreeTileMarquee.delay(0,3,1));
        assertEquals(1233,FreeTileMarquee.delay(1.2f,3,1));
        assertEquals(33,FreeTileMarquee.delay(2.7f,3,1));
        assertEquals(2433,FreeTileMarquee.delay(5.4f,3,1));
        assertEquals(1233,FreeTileMarquee.delay(5.4f,3,.5f));
        assertEquals(33,FreeTileMarquee.delay(9,3,1));
    }
    private static final class QSPersonalBorderDrawable extends android.graphics.drawable.GradientDrawable {}

    @Test public void thePersonalBorderStaysHiddenThroughExitAndLateAnimationFrames() {
        var outline = new QSPersonalBorderDrawable();
        outline.setAlpha(255);
        FreeTilePanel.setBorder(outline,false);
        assertEquals(0,outline.getAlpha());
        outline.setAlpha(0);
        FreeTilePanel.setBorder(outline,false);
        assertEquals(0,outline.getAlpha());
        outline.setAlpha(128);
        FreeTilePanel.setBorder(outline,false);
        assertEquals(0,outline.getAlpha());
        FreeTilePanel.setBorder(outline,true);
        assertEquals(255,outline.getAlpha());
        var theme = new android.graphics.drawable.GradientDrawable();
        theme.setAlpha(173);
        FreeTilePanel.setBorder(theme,false);
        assertEquals(173,theme.getAlpha());
    }

    static final class ParallelCOUIRecyclerView extends FrameLayout {
        ParallelCOUIRecyclerView() { super(RuntimeEnvironment.getApplication()); }
    }
    private final FrameLayout panel = new FrameLayout(RuntimeEnvironment.getApplication());
    private final ParallelCOUIRecyclerView top = new ParallelCOUIRecyclerView(), bottom = new ParallelCOUIRecyclerView();
    private final List<FreeTileGrid.Item> items = new ArrayList<>();
    private final List<Tile> tiles = new ArrayList<>();

    static final class MediaFrame {
        int width = 1;
        int getCurSize() { return width; }
        void setCurSize(int value) { width = value; }
    }

    @Test public void lowerHandleResizesTheActualHolderReopensAndCancelsWithoutChangingAdapterSize() throws Exception {
        panel.addView(top);
        panel.addView(bottom);
        panel.layout(0, 0, 480, 1400);
        top.layout(0, 150, 480, 450);
        bottom.layout(0, 460, 480, 1260);
        add(top, 40, 0, new Tile("media", 0, 2, 2));
        add(top, 240, 0, new Tile("sliders", 2, 2, 2));
        add(top, 40, 200, new Tile("device", 8, 4, 1));
        for (int i = 0; i < 25; i++)
            add(bottom, 40 + i % 4 * 100, i / 4 * 100, new Tile("other" + i, 12 + i, 1, 1));
        var frame = new MediaFrame();
        var media = items.get(0).view();
        var card = new FreeMediaSize.Card(0, media, frame, 1, 2,
                MediaFrame.class.getDeclaredMethod("getCurSize"), MediaFrame.class.getDeclaredMethod("setCurSize", int.class));
        var moved = new FreeTileLayout(10).move(tiles, 0, 12);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : moved) storage.put(tile.id(), tile.cell());
        var grid = new FreeTileGrid(items, tiles, 3, 3, 7, storage, card, Map.of());
        grid.apply(grid.saved);
        assertEquals(List.of(22,42), grid.choices(0));
        assertNull(grid.resize(1,42));
        var wide = grid.resize(0,42);
        grid.apply(wide);
        assertEquals(400, media.getWidth());
        assertEquals(2, frame.width);
        assertEquals(200, grid.items.get(0).nativeRect().width());
        assertEquals(690, items.get(27).view().getTop());
        grid.apply(grid.saved);
        assertEquals(200, media.getWidth());
        assertEquals(1, frame.width);
        for (Tile tile : wide) storage.put(tile.id(), tile.cell());
        storage.put(FreeTileGrid.WIDTH + "media", 4);
        var reopened = new FreeTileGrid(items, tiles, 3, 3, 7, storage, card, Map.of());
        assertEquals(wide, reopened.saved);
        assertEquals(1, reopened.extraRows(reopened.saved,false));
        assertEquals(2, reopened.extraRows(reopened.saved,true));
        reopened.apply(reopened.saved);
        assertEquals(400, media.getWidth());
        assertEquals(450, top.getTop() + media.getTop());
        assertEquals(690, items.get(27).view().getTop());
        assertTrue(reopened.hit(top, 383, 493));
        assertEquals(moved, reopened.resize(0,22));
        reopened.apply(reopened.original);
        assertEquals(1, frame.width);
        assertEquals(200, media.getWidth());
        assertEquals(0, media.getTop());
        assertEquals(25, bottom.getChildCount());
    }

    static class Pull16 { void updateState(float alpha, float scale, int row, int node) {} }

    @Test public void ordinaryAndDeviceResizeRoundTripWithoutChangingOwners() {
        grid(6,Map.of());
        var rendered = new HashMap<Integer,Integer>();
        var bindings = Map.of(0,new FreeTileSizes.Binding(List.of(11,21,22),v -> rendered.put(0,v)),
                1,new FreeTileSizes.Binding(List.of(21,41),v -> rendered.put(1,v)),
                6,new FreeTileSizes.Binding(List.of(11,21,22),v -> rendered.put(6,v)));
        var first = new FreeTileGrid(items,tiles,3,3,6,Map.of(),null,bindings);
        assertTrue(first.snapshot(first.saved).isEmpty());
        assertEquals(Integer.valueOf(21),first.capture(first.saved).get(FreeTileSizes.SPAN+"wifi"));
        assertEquals(Integer.valueOf(11),first.capture(first.saved).get(FreeTileSizes.SPAN+"other3"));
        first.apply(first.saved);
        assertEquals(Map.of(0,21,1,21,6,11),rendered);
        var big = first.resize(6,22);
        first.apply(big);
        var icon = items.get(6).view();
        assertSame(bottom,icon.getParent());
        assertEquals(200,icon.getHeight());
        assertEquals(200,icon.getWidth());
        assertEquals(240,icon.getLeft());
        first.apply(first.saved);
        assertEquals(100,icon.getHeight());
        assertEquals(340,icon.getLeft());
        var second = new FreeTileGrid(items,tiles,3,3,6,first.snapshot(big),null,bindings);
        assertEquals(big,second.saved);
        var resized = second.resize(1,41);
        var third = new FreeTileGrid(items,tiles,3,3,6,second.snapshot(resized),null,bindings);
        assertEquals(resized,third.saved);
        var finalPlan = third.resize(0,11);
        third.apply(finalPlan);
        assertEquals(Map.of(0,11,1,41,6,22),rendered);
        assertEquals(400,items.get(1).view().getWidth());
        assertEquals(100,items.get(0).view().getWidth());
        assertTrue(third.layout.valid(finalPlan));
        assertNull(third.resize(0,12));
        assertNull(third.resize(1,22));
        assertNull(third.resize(6,42));
        assertFalse(third.snapshot(finalPlan).containsKey(FreeTileGrid.WIDTH+"media"));
    }

    @Test public void movingAgainMidAnimationKeepsCurrentPoseThenReturnsExactly() throws Exception {
        var base = grid(6,Map.of());
        var binding = new FreeTileSizes.Binding(List.of(11,21,22),v -> {});
        var grid = new FreeTileGrid(items,tiles,3,3,6,Map.of(),null,Map.of(3,binding));
        grid.apply(base.saved);
        var motion = new FreeTileReflow();
        var field = FreeTileReflow.class.getDeclaredField("animation");
        field.setAccessible(true);
        var icon = items.get(3).view();
        var neighbour = items.get(4).view();
        int initial = neighbour.getLeft();
        motion.move(grid,grid.resize(3,21),-1);
        var animator = (android.animation.ValueAnimator)field.get(motion);
        assertNotNull(animator);
        animator.setCurrentFraction(.2f);
        float size = icon.getWidth()*icon.getScaleX();
        float x = neighbour.getX();
        assertTrue(size > 100 && size < 200);
        assertTrue(x > initial && x < initial+100);
        motion.move(grid,grid.saved,-1);
        animator = (android.animation.ValueAnimator)field.get(motion);
        animator.setCurrentFraction(0);
        assertEquals(size,icon.getWidth()*icon.getScaleX(),.01f);
        assertEquals(x,neighbour.getX(),.01f);
        animator.end();
        assertEquals(1f,icon.getScaleX(),.001f);
        assertEquals(100,icon.getWidth());
        assertEquals(initial,neighbour.getX(),.001f);
        motion.move(grid,grid.resize(3,22),-1);
        motion.stop();
        assertEquals(0f,neighbour.getTranslationX(),.001f);
        assertEquals(1f,icon.getScaleY(),.001f);
    }
    static class Pull17 { void updateState(int row, int node, float alpha, float scale, float progress) {} }
    static class PullEarly { void updateState(int row,float alpha,float scale,float progress,int node) {} }
    static class Both extends Pull17 { void updateState(int row,float alpha,float scale,float progress,int node) {} }
    static class Wrong { int updateState(int row,float alpha,float scale,float progress,int node) { return 0; } }

    @Test public void rowArgumentDependsOnTheFirmwareContract() throws Exception {
        assertEquals(2,ControlCenterFreeEdit.rowArgument(ControlCenterFreeEdit.stateMethod(Pull16.class)));
        assertEquals(0,ControlCenterFreeEdit.rowArgument(ControlCenterFreeEdit.stateMethod(Pull17.class)));
        assertEquals(0,ControlCenterFreeEdit.rowArgument(ControlCenterFreeEdit.stateMethod(PullEarly.class)));
        assertEquals(int.class, ControlCenterFreeEdit.stateMethod(Pull16.class).getParameterTypes()[2]);
        assertEquals(int.class, ControlCenterFreeEdit.stateMethod(Pull17.class).getParameterTypes()[0]);
        assertEquals(int.class, ControlCenterFreeEdit.stateMethod(PullEarly.class).getParameterTypes()[4]);
        assertEquals(Pull17.class,ControlCenterFreeEdit.stateMethod(Both.class).getDeclaringClass());
        assertThrows(NoSuchMethodException.class,()->ControlCenterFreeEdit.stateMethod(Wrong.class));
        assertThrows(NoSuchMethodException.class, () -> ControlCenterFreeEdit.stateMethod(Object.class));
    }

    @Test public void pullUsesActualRowIncludingRowsWithNoNativeHolder() {
        var base = grid(6, Map.of());
        var moved = base.layout.move(tiles, 2, 12);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : moved) storage.put(tile.id(), tile.cell());
        var grid = new FreeTileGrid(items, tiles, 3, 3, 6, storage, null, Map.of());
        grid.apply(grid.saved);
        var motion = new FreeTileMotion();
        View media = items.get(2).view(), first = items.get(3).view(), second = items.get(7).view();
        media.setTranslationY(10);
        media.setScaleX(.9f);
        media.setTransitionAlpha(.8f);
        motion.sample(grid, top, 1, true);
        first.setTranslationY(30);
        first.setScaleX(.7f);
        first.setTransitionAlpha(.4f);
        motion.sample(grid, bottom, 0, true);
        motion.draw(grid);
        assertEquals(30, media.getTranslationY(), .001f);
        assertEquals(10, first.getTranslationY(), .001f);
        assertEquals(20, second.getTranslationY(), .001f);
        assertEquals(.4f, media.getTransitionAlpha(), .001f);
        assertEquals(.8f, first.getTransitionAlpha(), .001f);
        assertEquals(240f, first.getPivotX() + first.getLeft(), .01f);
        assertEquals(240f, media.getPivotX() + media.getLeft(), .01f);
        assertEquals(first.getScaleX(), items.get(4).view().getScaleY(), .001f);
        assertTrue(first.getScaleX() > media.getScaleX());
        media.setScaleX(.98f);
        motion.draw(grid);
        assertEquals(.98f, media.getScaleX(), .001f);
    }

    @Test public void aVerticalDragCrossesTheFormerPageBreak() {
        var grid = grid(6, Map.of());
        assertEquals(20, grid.target(tiles.get(2), 240, 760));
        var moved = grid.layout.move(tiles, 2, 20);
        grid.apply(moved);
        assertEquals(650, items.get(2).view().getTop() + top.getTop());
    }

    @Test public void emptySlotsFollowVisualCellsAndScrollingCancelsTheTap() {
        var base = grid(6,Map.of("other0",36));
        var slots = new FreeTileSlots(panel);
        slots.show(base);
        assertEquals(12,slots.hit(90,500));
        assertEquals(-1,slots.hit(190,500));
        assertEquals(-1,slots.hit(90,1100));
        assertEquals(40,slots.hit(90,1200));
        var down = android.view.MotionEvent.obtain(1,1,0,90,500,0);
        var up = android.view.MotionEvent.obtain(1,10,1,90,500,0);
        assertTrue(slots.begin(down,90,500));
        assertEquals(-1,slots.update(up,true));
        assertTrue(slots.begin(down,90,500));
        assertEquals(12,slots.update(up,false));
        slots.clear();
        assertEquals(-1,slots.hit(90,500));
        down.recycle();
        up.recycle();
    }

    @Test public void pickerKeepsBothPagersAndTheCrossAreaLayoutThroughFadeFrames() {
        var base = grid(4,Map.of());
        var plan = base.layout.move(base.saved,2,12);
        base.apply(plan);
        var media = items.get(2).view();
        var small = items.get(3).view();
        int smallRow = bottom.getTop()+small.getTop();
        assertTrue(smallRow < bottom.getTop());
        small.setAlpha(.65f);
        for (int visibility : new int[]{View.INVISIBLE,View.VISIBLE,View.GONE}) {
            bottom.setVisibility(visibility);
            top.setTransitionAlpha(.2f);
            bottom.setAlpha(.4f);
            FreeTilePanel.showPager(top);
            FreeTilePanel.showPager(bottom);
            assertEquals(View.VISIBLE,bottom.getVisibility());
            assertEquals(1f,top.getTransitionAlpha(),0);
            assertEquals(1f,bottom.getAlpha(),0);
            assertEquals(.65f,small.getAlpha(),.001f);
            assertEquals(400,media.getWidth());
            assertEquals(450,top.getTop()+media.getTop());
            assertEquals(smallRow,bottom.getTop()+small.getTop());
        }
    }

    @Test public void pickerPreviewDoesNotConsumeTheRequestedCellBeforeTheDraftIsComplete() {
        var complete = grid(6,Map.of());
        var partial = new FreeTileGrid(items.subList(0,26),tiles.subList(0,26),3,3,6,Map.of(),null,Map.of());
        var edits = new FreeTileChanges();
        edits.remember(partial);
        edits.anchor(39);
        assertSame(partial,edits.reconcile(partial,false));
        edits.expect("other23");
        var preview = edits.reconcile(complete,false);
        assertEquals(39,preview.saved.get(26).cell());
        assertEquals(preview.saved,edits.reconcile(complete,false).saved);
        assertSame(partial,edits.reconcile(partial,false));
        assertEquals(preview.saved,edits.reconcile(complete).saved);
    }

    @Test public void removalPreservesHolesAndReaddingTargetsTheChosenCell() {
        var first = grid(6, Map.of());
        var edits = new FreeTileChanges();
        edits.remember(first);
        var fewerItems = new ArrayList<>(items);
        var fewerTiles = new ArrayList<>(tiles);
        fewerItems.remove(4);
        fewerTiles.remove(4);
        for (int i=4;i<fewerTiles.size();i++) fewerTiles.set(i,fewerTiles.get(i).at(9+i));
        var removed = edits.reconcile(new FreeTileGrid(fewerItems,fewerTiles,3,3,6,Map.of(),null,Map.of()));
        assertEquals(14,removed.saved.get(4).cell());
        assertEquals(35,removed.saved.get(removed.saved.size()-1).cell());
        edits.remember(removed);
        edits.anchor(36);
        edits.expect("other1");
        var restored = edits.reconcile(first);
        assertEquals(36,restored.saved.get(4).cell());
        assertEquals(14,restored.saved.get(5).cell());
        assertEquals(restored.saved,first.withPositions(restored.capture(restored.saved)).saved);
        edits.reset();
        assertFalse(edits.ready());
    }

    private void add(FrameLayout owner, int x, int y, Tile tile) {
        var child = new FrameLayout(panel.getContext());
        owner.addView(child);
        var rect = new Rect(x, y, x + tile.width() * 100, y + tile.height() * 100);
        child.layout(rect.left, rect.top, rect.right, rect.bottom);
        items.add(new FreeTileGrid.Item(child, owner, rect));
        tiles.add(tile);
    }

    private FreeTileGrid grid(int pageRows, Map<String, ?> saved) {
        panel.addView(top);
        panel.addView(bottom);
        panel.layout(0, 0, 480, 1400);
        top.layout(0, 150, 480, 450);
        bottom.layout(0, 460, 480, 460 + pageRows * 100);
        add(top, 40, 0, new Tile("wifi", 0, 2, 1));
        add(top, 240, 0, new Tile("bt", 2, 2, 1));
        add(top, 40, 100, new Tile("media", 4, 4, 2));
        for (int i = 0; i < 24; i++)
            add(bottom, 40 + i % 4 * 100 + i / (pageRows * 4) * 480, i / 4 % pageRows * 100,
                    new Tile("other" + i, 12 + i, 1, 1));
        return new FreeTileGrid(items, tiles, 3, 3, pageRows, saved, null, Map.of());
    }

    private FreeTileGrid landscape() {
        panel.addView(top);
        panel.addView(bottom);
        panel.layout(0,0,980,560);
        top.layout(0,60,480,460);
        bottom.layout(500,60,980,660);
        add(top,40,0,new Tile("a",0,2,2));
        add(top,240,0,new Tile("b",2,2,2));
        for (int i=0;i<16;i++) add(bottom,40+i%4*100,i/4*100,new Tile(Integer.toHexString(i+16),8+i,1,1));
        var binding=new FreeTileSizes.Binding(List.of(11,21,22),v->{});
        return new FreeTileGrid(items,tiles,2,2,4,Map.of(),null,Map.of(2,binding,3,binding,4,binding),true,0);
    }

    @Test public void landscapeSheetUsesViewportInsteadOfTallPanelAndReleasesNativeHeights() {
        var pencil=new View(panel.getContext());
        pencil.setVisibility(View.GONE);
        var sheet=new FrameLayout(panel.getContext());
        var content=new View(panel.getContext());
        panel.addView(sheet,new FrameLayout.LayoutParams(-1,-1));
        sheet.addView(content,new FrameLayout.LayoutParams(-1,67));
        panel.layout(0,0,2772,1272);
        var toolbar=new FreeTileToolbar(panel,pencil,top,top,bottom,bottom,sheet);
        toolbar.reveal();
        assertEquals(View.VISIBLE,pencil.getVisibility());
        toolbar.arrange(304,2468,false,true);
        assertEquals(992,sheet.getLayoutParams().height);
        assertEquals(992,content.getLayoutParams().height);
        toolbar.arrange(304,2468,true,false);
        assertEquals(-1,sheet.getLayoutParams().height);
        assertEquals(67,content.getLayoutParams().height);
        toolbar.arrange(304,2468,false,true);
        content.getLayoutParams().height=1010;
        toolbar.clear(true);
        assertEquals(1010,content.getLayoutParams().height);
        assertEquals(-1,sheet.getLayoutParams().height);
        assertEquals(View.GONE,pencil.getVisibility());
    }

    @Test public void wideToolbarKeepsThePortraitPencilAndAnAlreadyUsableSheet() {
        var pencil=new View(panel.getContext());
        var sheet=new FrameLayout(panel.getContext());
        var content=new View(panel.getContext());
        panel.addView(sheet,new FrameLayout.LayoutParams(-1,-1));
        sheet.addView(content,new FrameLayout.LayoutParams(-1,500));
        panel.layout(0,0,980,560);
        var toolbar=new FreeTileToolbar(panel,pencil,top,top,bottom,bottom,sheet);
        toolbar.arrange(220,760,false,true);
        assertEquals(-1,sheet.getLayoutParams().height);
        assertEquals(500,content.getLayoutParams().height);
        toolbar.clear(false);
        assertEquals(View.VISIBLE,pencil.getVisibility());
    }

    @Test public void gutterBelongsOnlyToTheVisibleDoubleBankRows() {
        var grid=landscape();
        grid.apply(grid.saved);
        assertTrue(grid.inGutter(490,60,false));
        assertFalse(grid.inGutter(490,59,false));
        assertFalse(grid.inGutter(439,100,false));
        assertFalse(grid.inGutter(540,100,false));
        assertFalse(grid.inGutter(490,360,false));
        assertTrue(grid.inGutter(490,360,true));
        assertFalse(grid.inGutter(490,460,true));
        var portrait=new FreeTileGrid(items,tiles,2,2,4,Map.of(),null,grid.sizes);
        assertFalse(portrait.inGutter(490,100,true));
    }

    @Test public void landscapeTargetsAndHostsRoundTripAcrossBothBanks() {
        var grid=landscape();
        assertTrue(FreeTileGrid.fitsBanks(top,bottom,items.get(0).nativeRect(),tiles.get(0),items.get(2).nativeRect()));
        assertFalse(FreeTileGrid.fitsBanks(bottom,top,items.get(0).nativeRect(),tiles.get(0),items.get(2).nativeRect()));
        assertEquals(3,grid.rows.split);
        grid.apply(grid.saved);
        assertEquals(360,grid.namedEnd(false));
        assertEquals(460,grid.namedEnd(true));
        for (int i=0;i<tiles.size();i++) {
            var item=items.get(i);
            float x=item.view().getX()+item.owner().getLeft()+item.view().getWidth()*.5f;
            float y=item.view().getY()+item.owner().getTop()+item.view().getHeight()*.5f;
            assertEquals(tiles.get(i).cell(),grid.target(tiles.get(i),x,y));
        }
        int target=grid.target(tiles.get(0),640,160);
        assertEquals(12,target);
        var moved=grid.layout.move(grid.saved,0,target);
        grid.apply(moved);
        assertSame(top,items.get(0).view().getParent());
        assertEquals(540,items.get(0).view().getLeft());
        assertTrue(grid.hit(top,600,70));
        var saved=FreeTileSnapshot.decode(FreeTileSnapshot.encode(grid.capture(moved)));
        var next=new FreeTileGrid(items,tiles,2,2,4,saved,null,grid.sizes,true,0);
        assertEquals(moved,next.saved);
        assertEquals(3,next.rows.split);
        var portrait=new FreeTileGrid(items,tiles,2,2,4,saved,null,grid.sizes);
        assertEquals(moved,portrait.saved);
        assertEquals(0,portrait.rows.split);
    }

    @Test public void landscapeGroupHitAndVacantCellUsePhysicalBankDuringEditing() {
        var grid=landscape();
        var board=grid.board.create(grid.layout,12).place(grid.layout,"10",0)
                .place(grid.layout,"11",1).place(grid.layout,"12",2);
        var next=grid.withPositions(grid.capture(board));
        assertEquals(3,next.rows.split);
        assertEquals("11",FreeTileGroups.hit(next,650,151).id());
        assertNull(FreeTileGroups.hit(next,150,151));
        var slots=new FreeTileSlots(panel);
        slots.show(next);
        assertEquals(8,slots.hit(90,310));
        assertEquals(-1,slots.hit(590,110));
        assertEquals(-1,slots.hit(490,110));
        int last=FreeTileLayout.height(next.saved);
        assertEquals(4*last,slots.hit(590,next.rows.top(last)+50));
        assertNull(next.toggleVisibility(2,-1));
        slots.clear();
    }

    @Test public void landscapeMediaResizesInsideRightBankAndKeepsBothBanksOnReopen() throws Exception {
        var initial=landscape();
        var frame=new MediaFrame();
        var holder=items.get(0).view();
        var media=new FreeMediaSize.Card(0,holder,frame,1,2,MediaFrame.class.getDeclaredMethod("getCurSize"),
                MediaFrame.class.getDeclaredMethod("setCurSize",int.class));
        var moved=initial.layout.move(initial.saved,0,14);
        var grid=new FreeTileGrid(items,tiles,2,2,4,initial.capture(moved),media,initial.sizes,true,0);
        var large=grid.resize(0,42);
        assertEquals(12,large.get(0).cell());
        assertTrue(grid.layout.valid(large));
        grid.apply(large);
        assertEquals(540,holder.getLeft());
        assertEquals(400,holder.getWidth());
        assertEquals(2,frame.width);
        grid.apply(grid.saved);
        assertEquals(740,holder.getLeft());
        assertEquals(200,holder.getWidth());
        assertEquals(1,frame.width);
        var values=FreeTileSnapshot.decode(FreeTileSnapshot.encode(grid.capture(large)));
        var reopened=new FreeTileGrid(items,tiles,2,2,4,values,media,initial.sizes,true,0);
        assertEquals(large,reopened.saved);
        assertEquals(3,reopened.rows.split);
        assertEquals(12,reopened.target(large.get(0),740,160));
    }

    @Test public void addedTileConfirmedOnceOnlyAfterItsAdapterBinds() {
        var grid=landscape();
        var changes=new FreeTileChanges();
        changes.expect("ff");
        assertTrue(changes.confirmed(grid).isEmpty());
        changes.remember(grid);
        changes.expect("10");
        assertTrue(changes.confirmed(grid).isEmpty());
        add(bottom,40,400,new Tile("ff",24,1,1));
        var after=new FreeTileGrid(items,tiles,2,2,5,Map.of(),null,grid.sizes,true,grid.rows.split);
        assertEquals(Map.of("ff",11),changes.confirmed(after));
        changes.reconcile(after,false);
        assertEquals(Map.of("ff",11),changes.confirmed(after));
        changes.reconcile(after);
        assertTrue(changes.confirmed(after).isEmpty());
    }

    @Test public void hiddenViewsLeaveNoHitOrAccessibilityNodeAndRestoreOnDirectionChange() {
        var grid=landscape();
        var item=items.get(2).view();
        var visibility=new FreeTileVisibility();
        int a11y=item.getImportantForAccessibility();
        var hidden=grid.withPositions(grid.toggleVisibility(2,-1));
        visibility.sync(hidden);
        hidden.apply(hidden.saved);
        assertEquals(View.INVISIBLE,item.getVisibility());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,item.getImportantForAccessibility());
        assertTrue(hidden.masked(2));
        assertEquals(-1,hidden.board.index("10"));
        assertNotNull(FreeTileSnapshot.encode(hidden.capture(hidden.board)));
        var again=hidden.withPositions(hidden.toggleVisibility(2,8));
        visibility.sync(again);
        assertEquals(grid.saved,again.saved);
        assertEquals(View.VISIBLE,item.getVisibility());
        assertEquals(a11y,item.getImportantForAccessibility());
        visibility.sync(hidden);
        visibility.clear();
        assertEquals(View.VISIBLE,item.getVisibility());
    }

    @Test public void dropAndCancellationKeepViewsInOriginalAdapters() {
        var grid = grid(3, Map.of());
        int target = grid.target(tiles.get(2), 234, 564);
        assertEquals(12, target);
        var plan = grid.layout.move(tiles, 2, target);
        grid.apply(plan);
        var media = items.get(2).view();
        assertSame(top, media.getParent());
        assertEquals(450, media.getTop() + top.getTop());
        assertEquals(400, media.getWidth());
        assertEquals(200, media.getHeight());
        for (int n = 0; n < 8; n++) {
            var small = items.get(3 + n).view();
            assertSame(bottom, small.getParent());
            assertEquals(250 + n / 4 * 100, bottom.getTop() + small.getTop());
            assertEquals(40 + n % 4 * 100, small.getLeft());
        }
        grid.apply(grid.saved);
        for (int i=0; i<items.size(); i++) {
            var item = items.get(i);
            assertEquals(40 + tiles.get(i).cell()%4*100, item.view().getLeft());
            assertEquals(150 + tiles.get(i).cell()/4*100, item.owner().getTop()+item.view().getTop());
        }
    }

    @Test public void formerPageOffsetsAndGapAreNotPartOfThePhysicalGrid() {
        var grid = grid(3, Map.of());
        assertEquals(24, grid.target(tiles.get(2), 240, 850));
        var moved = grid.layout.move(tiles, 2, 24);
        grid.apply(moved);
        assertEquals(40, items.get(2).view().getLeft());
        assertEquals(40, items.get(15).view().getLeft());
        assertEquals(250, items.get(15).view().getTop() + bottom.getTop());
        assertEquals(40, items.get(3).view().getLeft());
        assertEquals(450, items.get(3).view().getTop() + bottom.getTop());
    }

    @Test public void aReboundHolderMatchesByIdAndTouchFollowsTheVisibleTile() {
        var grid = grid(3, Map.of());
        assertEquals(2, grid.indexOf(new String("media")));
        assertEquals(-1, grid.indexOf("removed"));
        assertFalse(grid.hit(top, 80, 340));
        assertFalse(grid.hit(bottom, 80, -160));
        grid.apply(grid.layout.move(tiles, 2, 12));
        assertTrue(grid.hit(top, 80, 340));
        assertTrue(grid.hit(bottom, 80, -160));
        assertFalse(grid.hit(top, 80, 150));
        assertFalse(grid.hit(bottom, 80, 30));
        assertFalse(grid.hit(top, 12, 340));
        items.get(2).view().setVisibility(View.INVISIBLE);
        assertFalse(grid.hit(top, 80, 340));
    }

    @Test public void verticalFlatteningRestoresSavedSecondPageBelowFirstPage() {
        var nativeTiles = new ArrayList<Tile>();
        nativeTiles.add(new Tile("wifi", 0, 2, 1));
        nativeTiles.add(new Tile("bt", 2, 2, 1));
        nativeTiles.add(new Tile("media", 4, 4, 2));
        for (int i = 0; i < 24; i++) nativeTiles.add(new Tile("other" + i, 12 + i, 1, 1));
        var arrangement = new FreeTileLayout(9).move(nativeTiles, 2, 24);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : arrangement) storage.put(tile.id(), tile.cell());
        var grid = grid(6, storage);
        grid.apply(grid.saved);
        assertEquals(750, items.get(2).view().getTop() + top.getTop());
        assertEquals(40, items.get(2).view().getLeft());
        assertEquals(250, items.get(15).view().getTop() + bottom.getTop());
        assertEquals(24, grid.target(tiles.get(2), 240, 860));
    }

    @Test public void sliderIsProtectedEvenWhenParentPagerIsOutsideTouch() {
        var grid = grid(3, Map.of());
        var media = (FrameLayout) items.get(2).view();
        var seek = new SeekBar(panel.getContext());
        media.addView(seek);
        seek.layout(10, 70, 390, 110);
        top.setClipChildren(false);
        assertTrue(ControlCenterScroller.protectedControl(panel, 140, 340));
        grid.apply(grid.layout.move(tiles, 2, 12));
        assertFalse(ControlCenterScroller.protectedControl(panel, 140, 340));
        assertTrue(ControlCenterScroller.protectedControl(panel, 140, 550));
        assertFalse(ControlCenterScroller.protectedControl(panel, 140, 580));
    }
}
