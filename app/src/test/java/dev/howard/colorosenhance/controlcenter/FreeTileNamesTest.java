package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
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
@Config(sdk=36,application=Application.class)
public class FreeTileNamesTest {
    private final Application context=RuntimeEnvironment.getApplication();
    private final FrameLayout root=new FrameLayout(context), panel=new FrameLayout(context);
    private final FrameLayout upper=new FrameLayout(context), lower=new FrameLayout(context);
    private final List<FreeTileGrid.Item> items=new ArrayList<>();
    private final List<Tile> tiles=new ArrayList<>();

    private void setup(int top,int split) {
        root.addView(panel);
        panel.addView(upper);
        panel.addView(lower);
        root.layout(0,0,1264,2780);
        root.setPadding(0,0,0,60);
        panel.layout(0,0,1264,4500);
        upper.layout(0,top,1264,split);
        lower.layout(0,split,1264,4500);
    }

    private void add(FrameLayout owner,Tile tile,int unit,int height) {
        var view=new FrameLayout(context);
        owner.addView(view);
        items.add(new FreeTileGrid.Item(view,owner,new Rect(0,0,unit*tile.width(),height*tile.height())));
        tiles.add(tile);
    }

    private int top(int index) {
        var item=items.get(index);
        return item.owner().getTop()+item.view().getTop();
    }

    @Test public void mediaGroupAndSlidersUseTwoCompactRowsEachAndNamesClearTheNavigationBar() {
        setup(470,1284);
        add(upper,new Tile("media",0,2,2),266,266);
        add(upper,new Tile("slider",2,2,2),266,266);
        add(upper,new Tile("wifi",8,2,1),266,266);
        add(upper,new Tile("bt",10,2,1),266,266);
        add(lower,new Tile("data",12,1,1),266,322);
        add(lower,new Tile("torch",13,1,1),266,322);
        var saved=new java.util.HashMap<String,Integer>();
        saved.put("media",0);
        saved.put(FreeTileSizes.SPAN+"media",42);
        saved.put("slider",10);
        saved.put("group_0",8);
        saved.put("slot_wifi",0);
        saved.put("slot_bt",1);
        saved.put("slot_data",2);
        saved.put("torch",16);
        saved.put(FreeTileSizes.SPAN+"torch",21);
        for(int i=0;i<27;i++) {
            add(lower,new Tile("icon"+i,14+i,1,1),266,322);
            saved.put("icon"+i,20+i);
        }
        var ordinary=new FreeTileSizes.Binding(List.of(11,21),v->{});
        var media=new FreeTileSizes.Binding(List.of(22,42),v->{});
        var grid=new FreeTileGrid(items,tiles,4,3,8,saved,null,
                Map.of(0,media,2,ordinary,3,ordinary,4,ordinary,5,ordinary));
        var surface=new FreeTileSurface(new FrameLayout(context),new FreeTileSurface.Content(context),panel);
        grid.surfaces=Map.of("group_0",surface);
        grid.apply(grid.saved);
        assertEquals(3,grid.board.members().size());
        assertEquals(470,top(0));
        assertEquals(1002,top(1));
        assertEquals(top(1),surface.target.getTop());
        assertEquals(1534,top(5));
        assertEquals(266,items.get(5).view().getHeight());
        assertEquals(1800,top(6));
        assertEquals(2122,top(10));
        assertEquals(3732,top(32));
        assertEquals(4054,grid.namedEnd(false));
        assertEquals(4320,grid.namedEnd(true));
        var height=new ControlCenterPanel(panel);
        int travel=height.gridRange(root,grid.namedEnd(false));
        assertEquals(1334,travel);
        assertEquals(2720,top(32)+items.get(32).view().getHeight()-travel);
        lower.offsetTopAndBottom(266);
        grid.apply(grid.saved);
        assertEquals(3732,top(32));
        assertEquals(travel,height.gridRange(root,grid.namedEnd(false)));
        assertEquals("bt",FreeTileGroups.hit(grid,266,1244).id());
        assertEquals(44,grid.target(grid.owner(32),133,3893));
        var slots=new FreeTileSlots(panel);
        slots.show(grid);
        assertEquals(47,slots.hit(931,3865));
        assertEquals(48,slots.hit(133,4187));
        slots.clear();
    }

    @Test public void mixedRowsAndResizePreviewMoveAllFollowingRowsAndRestoreOnCancel() {
        setup(100,330);
        add(upper,new Tile("large",0,2,2),100,100);
        add(lower,new Tile("small",8,1,1),100,124);
        add(lower,new Tile("last",9,1,1),100,124);
        var grid=new FreeTileGrid(items,tiles,1,2,4,Map.of("large",0,"small",2,"last",8),
                null,Map.of(1,new FreeTileSizes.Binding(List.of(11,21),n->{})));
        grid.apply(grid.saved);
        assertEquals(200,items.get(0).view().getHeight());
        assertEquals(124,items.get(1).view().getHeight());
        assertEquals(324,top(2));
        assertEquals(448,grid.namedEnd(false));
        assertEquals(0,grid.extraRows(grid.saved,false));
        root.layout(0,0,400,460);
        assertEquals(48,new ControlCenterPanel(panel).gridRange(root,grid.namedEnd(false)));
        grid.apply(grid.resize(1,21));
        assertEquals(300,top(2));
        assertEquals(424,grid.namedEnd(false));
        grid.apply(grid.saved);
        assertEquals(324,top(2));
        assertEquals(448,grid.namedEnd(false));
    }

    @Test public void oneSwipeDismissesOnlyWhenAllVisibleNamesFit() {
        setup(120,240);
        add(upper,new Tile("wide",0,2,1),100,100);
        add(lower,new Tile("icon",4,1,1),100,125);
        var grid=new FreeTileGrid(items,tiles,1,1,4,Map.of(),null,Map.of());
        var frame=(FrameLayout)items.get(1).view();
        var icon=new View(context);
        var name=new View(context);
        frame.addView(icon,90,90);
        frame.addView(name,100,116);
        grid.apply(grid.saved);
        assertEquals(0,grid.trimRange(9));
        assertEquals(10,grid.trimRange(10));
        name.setVisibility(View.INVISIBLE);
        assertEquals(0,grid.trimRange(10));
        assertEquals(36,grid.trimRange(36));
    }

    @Test public void equalHeightsAndUnrecognizedUpperDimensionsRetainUniformLayout() {
        setup(120,350);
        add(upper,new Tile("tile",0,2,1),100,100);
        add(lower,new Tile("icon",4,1,1),100,100);
        var grid=new FreeTileGrid(items,tiles,1,1,4,Map.of(),null,Map.of());
        grid.apply(grid.saved);
        assertEquals(220,top(1));
        assertEquals(0,grid.namedEnd(true));
        items.get(0).nativeRect().bottom=110;
        items.get(1).nativeRect().bottom=125;
        grid=grid.withPositions(Map.of());
        grid.apply(grid.saved);
        assertEquals(245,top(1));
        assertEquals(0,grid.namedEnd(false));
    }

    static class Holder {
        boolean visible;
        public void setEnableTileName(boolean enabled) { visible=enabled; }
    }
    static class Adapter {
        boolean visible;
        public boolean getTileNameEnabled() { return visible; }
    }

    @Test public void externalNameFollowsDisplayedSizeThenRestoresTheLiveAdapterSetting() {
        var api=FreeTileSizes.Names.resolve(Holder.class,Adapter.class);
        var h=new Holder();
        var adapter=new Adapter();
        var binding=new FreeTileSizes.Binding(List.of(11,21,22),n->{},h,null,api.bind(h,adapter));
        adapter.visible=true;
        binding.label(true,11);
        assertTrue(h.visible);
        binding.label(true,21);
        assertFalse(h.visible);
        binding.label(false,21);
        assertTrue(h.visible);
        binding.label(true,22);
        assertFalse(h.visible);
        binding.label(true,11);
        assertTrue(h.visible);
        adapter.visible=false;
        binding.label(false,11);
        assertFalse(h.visible);
        assertNull(FreeTileSizes.Names.resolve(Object.class,Adapter.class));
        assertNull(api.bind(h,new Object()));
    }
}
