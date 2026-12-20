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
    static final class ParallelCOUIRecyclerView extends FrameLayout {
        ParallelCOUIRecyclerView() { super(RuntimeEnvironment.getApplication()); }
    }
    private final FrameLayout panel = new FrameLayout(RuntimeEnvironment.getApplication());
    private final ParallelCOUIRecyclerView top = new ParallelCOUIRecyclerView(), bottom = new ParallelCOUIRecyclerView();
    private final List<FreeTileGrid.Item> items = new ArrayList<>();
    private final List<Tile> tiles = new ArrayList<>();
    private int scroll;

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
        var moved = new FreeTileLayout(3, 7, 25).move(tiles, 0, 12);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : moved) storage.put(tile.id(), tile.cell());
        var grid = new FreeTileGrid(items, tiles, 3, 3, 4, 7, () -> 0, storage, card, true);
        grid.apply(grid.saved, 0);
        assertFalse(card.handle(60, 351, 100));
        assertTrue(card.handle(222, 490, 100));
        var wide = grid.resize(4);
        grid.apply(wide, 0);
        assertEquals(400, media.getWidth());
        assertEquals(2, frame.width);
        assertEquals(200, grid.items.get(0).nativeRect().width());
        assertEquals(700, items.get(27).view().getTop());
        grid.apply(grid.saved, 0);
        assertEquals(200, media.getWidth());
        assertEquals(1, frame.width);
        for (Tile tile : wide) storage.put(tile.id(), tile.cell());
        storage.put(FreeTileGrid.WIDTH + "media", 4);
        var reopened = new FreeTileGrid(items, tiles, 3, 3, 4, 7, () -> 0, storage, card, true);
        assertEquals(wide, reopened.saved);
        assertEquals(1, reopened.extraRows());
        assertEquals(8, reopened.pageRows);
        reopened.apply(reopened.saved, 0);
        assertEquals(400, media.getWidth());
        assertEquals(460, top.getTop() + media.getTop());
        assertEquals(700, items.get(27).view().getTop());
        assertTrue(reopened.hit(top, 383, 493));
        assertEquals(moved, reopened.resize(2));
        reopened.apply(reopened.original, 0);
        assertEquals(1, frame.width);
        assertEquals(200, media.getWidth());
        assertEquals(0, media.getTop());
        assertEquals(25, bottom.getChildCount());
    }

    static class Pull16 { void updateState(float alpha, float scale, int row, int node) {} }
    static class Pull17 { void updateState(int row, int node, float alpha, float scale, float progress) {} }

    @Test public void rowArgumentDependsOnTheFirmwareContract() throws Exception {
        assertEquals(int.class, ControlCenterFreeEdit.stateMethod(Pull16.class).getParameterTypes()[2]);
        assertEquals(int.class, ControlCenterFreeEdit.stateMethod(Pull17.class).getParameterTypes()[0]);
        assertThrows(NoSuchMethodException.class, () -> ControlCenterFreeEdit.stateMethod(Object.class));
    }

    @Test public void pullUsesActualRowIncludingRowsWithNoNativeHolder() {
        var base = grid(6, Map.of());
        var moved = base.layout.move(tiles, 2, 12);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : moved) storage.put(tile.id(), tile.cell());
        var grid = new FreeTileGrid(items, tiles, 3, 3, 3, 6, () -> 0, storage);
        grid.apply(grid.saved, 0);
        var motion = new FreeTileMotion();
        View media = items.get(2).view(), first = items.get(3).view(), second = items.get(7).view();
        media.setTranslationY(10);
        media.setScaleX(.9f);
        media.setTransitionAlpha(.8f);
        motion.sample(grid, top, 1, 0, true);
        first.setTranslationY(30);
        first.setScaleX(.7f);
        first.setTransitionAlpha(.4f);
        motion.sample(grid, bottom, 0, 0, true);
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
        grid.apply(moved, 0);
        assertEquals(660, items.get(2).view().getTop() + top.getTop());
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
        return new FreeTileGrid(items, tiles, 3, 3, 3, pageRows, () -> scroll, saved);
    }

    @Test public void dropAndCancellationKeepViewsInOriginalAdapters() {
        var grid = grid(3, Map.of());
        int target = grid.target(tiles.get(2), 234, 564);
        assertEquals(12, target);
        var plan = grid.layout.move(tiles, 2, target);
        grid.apply(plan, 0);
        var media = items.get(2).view();
        assertSame(top, media.getParent());
        assertEquals(460, media.getTop() + top.getTop());
        assertEquals(400, media.getWidth());
        assertEquals(200, media.getHeight());
        for (int n = 0; n < 8; n++) {
            var small = items.get(3 + n).view();
            assertSame(bottom, small.getParent());
            assertEquals(250 + n / 4 * 100, bottom.getTop() + small.getTop());
            assertEquals(40 + n % 4 * 100, small.getLeft());
        }
        grid.apply(grid.saved, 0);
        for (var item : items) {
            assertEquals(item.nativeRect().left, item.view().getLeft());
            assertEquals(item.nativeRect().top, item.view().getTop());
        }
    }

    @Test public void pagingFollowsLowerAreaAndUpperIconsStayPinned() {
        var grid = grid(3, Map.of());
        scroll = 480;
        assertEquals(24, grid.target(tiles.get(2), 240, 560));
        var moved = grid.layout.move(tiles, 2, 24);
        grid.apply(moved, 0);
        assertEquals(520, items.get(2).view().getLeft());
        assertEquals(40, items.get(15).view().getLeft());
        grid.apply(moved, scroll);
        assertEquals(40, items.get(2).view().getLeft());
        assertEquals(40, items.get(15).view().getLeft());
        assertEquals(250, items.get(15).view().getTop() + bottom.getTop());
        assertEquals(-440, items.get(3).view().getLeft());
    }

    @Test public void aReboundHolderMatchesByIdAndTouchFollowsTheVisibleTile() {
        var grid = grid(3, Map.of());
        assertEquals(2, grid.indexOf(new String("media")));
        assertEquals(-1, grid.indexOf("removed"));
        assertFalse(grid.hit(top, 80, 340));
        assertFalse(grid.hit(bottom, 80, -160));
        grid.apply(grid.layout.move(tiles, 2, 12), 0);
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
        var arrangement = new FreeTileLayout(3, 3, 24).move(nativeTiles, 2, 24);
        var storage = new HashMap<String, Integer>();
        for (Tile tile : arrangement) storage.put(tile.id(), tile.cell());
        var grid = grid(6, storage);
        grid.apply(grid.saved, 0);
        assertEquals(760, items.get(2).view().getTop() + top.getTop());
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
        grid.apply(grid.layout.move(tiles, 2, 12), 0);
        assertFalse(ControlCenterScroller.protectedControl(panel, 140, 340));
        assertTrue(ControlCenterScroller.protectedControl(panel, 140, 550));
        assertFalse(ControlCenterScroller.protectedControl(panel, 140, 580));
    }
}
