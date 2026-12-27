package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.SettingsCatalog;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;
import static dev.howard.colorosenhance.controlcenter.FreeTileProfiles.*;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.EMPTY;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.SLOT;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.encode;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.decode;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.valid;

public class FreeTileProfilesTest {
    private static final String LEGACY="v3|g0=0|ra=0|sa=21|b=2|hb=1|c=8|mc=4";
    @Test public void switchLeavesNativePreferencesUntouchedAndScopesBothUis() {
        var items=SettingsCatalog.find(ControlCenterConfig.GROUP).items();
        var mode=items.stream().filter(it->it.key().equals(LANDSCAPE_MODE)).findFirst().orElseThrow();
        assertEquals(List.of("原厂布局","跟随竖屏","独立布局"),mode.options());
        assertEquals(FOLLOW,mode.selectedOption(Map.of()));
        assertFalse(mode.visible(Map.of()));
        for (int which:List.of(NATIVE,FOLLOW,INDEPENDENT)) {
            var prefs=Map.of("enabled",true,FREE_EDIT,true,LANDSCAPE_MODE,which,"fade_landscape",true);
            var config=ControlCenterConfig.from(prefs);
            assertTrue(mode.visible(prefs));
            assertTrue(config.freeTiles(false));
            assertEquals(which!=NATIVE,config.freeTiles(true));
            assertEquals(which==NATIVE,config.fade(true));
            assertFalse(config.separate(false));
            assertEquals(which==INDEPENDENT,config.separate(true));
            for (var item:items) if (List.of("fade_landscape","vertical_landscape").contains(item.key()))
                assertEquals(which==NATIVE,item.visible(prefs));
        }
        var stock=ControlCenterConfig.from(Map.of("enabled",true,FREE_EDIT,true,LANDSCAPE_MODE,NATIVE,
                "vertical_landscape",true));
        assertFalse(stock.freeTiles(true));
        assertTrue(stock.vertical(true));
    }

    @Test public void copiesAllOldVersionsAndRestoresEachLayoutWithoutMutatingTheOther() {
        for (String old:List.of("v1","v1|a=0","v2|a=0|sa=22",LEGACY)) {
            var initial=decode(old);
            assertNotNull(initial);
            assertFalse(initialized(old));
            assertEquals(initial,select(initial,true));
            String copied=Action.COPY.apply(old);
            assertTrue(initialized(copied));
            assertEquals(initial,select(decode(copied),false));
            var other=Map.of(BREAK,3,"b",0,HIDDEN+"a",21);
            var both=replace(decode(copied),true,other);
            String text=encode(both);
            assertEquals(both,decode(text));
            assertEquals(initial,select(decode(text),false));
            assertEquals(other,select(decode(text),true));
            assertEquals(other,select(decode(Action.PORTRAIT.apply(text)),true));
            var reset=decode(Action.LANDSCAPE.apply(text));
            assertEquals(initial,select(reset,false));
            assertEquals(Map.of(BREAK,0),select(reset,true));
            var cleared=decode(Action.ALL.apply(text));
            assertTrue(select(cleared,false).isEmpty());
            assertEquals(Map.of(BREAK,0),select(cleared,true));
            assertEquals(EMPTY,Action.ALL.apply(old));
            assertEquals(copied,Action.COPY.apply(text));
        }
    }

    @Test public void editAcrossRotationMergesBothDraftsAndRejectsStaleReset() {
        var draft=new FreeTileDraft();
        var stored=decode(Action.COPY.apply(LEGACY));
        var p=Map.of("b",0,"c",1,HIDDEN+"a",21);
        var w=Map.of("a",8,"b",0,"c",2,BREAK,2);
        draft.stageProfile(stored,false,p);
        draft.stageProfile(stored,true,w);
        var updated=draft.finish(stored);
        assertEquals(p,select(updated,false));
        assertEquals(w,select(updated,true));
        draft.stageProfile(updated,false,Map.of("a",0));
        assertNull(draft.finish(Map.of()));
        assertNull(draft.finish(updated));
    }

    @Test public void rotationHandoffIsSingleUseAndRejectsStaleOrUnrelatedSessions() {
        var saved=decode(LEGACY);
        var edits=Map.of("a",0,"b",1);
        var rotation=new FreeTileDraft.Rotation();
        var original=new FreeTileDraft();
        original.stage(saved,edits);
        for (int test=0;test<5;test++) {
            rotation.leave(original,0,false);
            var draft=new FreeTileDraft();
            rotation.enter(draft,test==1?10:0,test!=2,test!=3,test==4?Map.of():saved);
            assertEquals(test==0?edits:null,draft.finish(saved));
            rotation.enter(draft,0,true,true,saved);
            assertNull(draft.finish(saved));
        }
    }

    @Test public void invalidDirectionNeverPartiallyRestores() {
        for (String text:List.of("v4|","v4|9::v4|0::v1","v4|0::v1;1::v1;1::v1",
                "v4|0:a=11:v1|a=0","v4|0::v1;161::v1","v4|0::v1;0::v2|a=3|sa=21",
                "v4|0:a=11,a=21:v1","v4|0:a=23:v1","v4|0::v1;0:a=11:"+LEGACY)) {
            assertFalse(text,valid(text));
            assertNull(Action.COPY.apply(text));
        }
        assertNull(encode(Map.of("wide/a",0)));
    }

    @Test public void confirmedAddOnlyHidesNewIdsOnOtherSideAndNeverDisplacesMembers() {
        var saved=decode(Action.COPY.apply(LEGACY));
        var draft=new FreeTileDraft();
        var landscape=Map.of("a",0,"b",1,"c",2,"d",3,BREAK,2);
        draft.stageProfile(saved,true,landscape,Map.of("d",11,"a",11));
        var next=decode(encode(draft.finish(saved)));
        var other=select(next,false);
        assertEquals(landscape,select(next,true));
        assertEquals(11,(int)other.get(HIDDEN+"d"));
        assertEquals(0,(int)other.get(SLOT+"a"));
        assertFalse(other.containsKey(HIDDEN+"a"));
    }

    @Test public void dividerBalancesWithNamesHonoursPinnedRowsAndNeverSplitsCards() {
        var tiles=List.of(new FreeTileLayout.Tile("a",0,4,2),new FreeTileLayout.Tile("b",8,2,2),
                new FreeTileLayout.Tile("c",12+2,2,1),new FreeTileLayout.Tile("d",16,1,1),
                new FreeTileLayout.Tile("e",20,1,1));
        var rows=new FreeTileGeometry(tiles,50,100,125);
        assertEquals(4,rows.divide(tiles,0));
        assertEquals(4,rows.divide(tiles,3));
        assertEquals(2,rows.divide(tiles,2));
        var banks=new FreeTileGeometry(tiles,50,100,125,4);
        assertEquals(50,banks.top(4));
        assertEquals(175,banks.top(5));
        assertEquals(450,banks.end(false));
        assertEquals(450,banks.end(true));
        assertEquals(-1,banks.rowAt(450,false));
        assertEquals(4,banks.rowAt(174,true));
        assertEquals(5,banks.rowAt(175,true));
        assertEquals(4,banks.target(tiles.get(3),112,true));
    }

    @Test public void displacementNeverStraddlesBanksIncludingResizeAndGroupRelease() {
        var layout=new FreeTileLayout(12,3);
        var original=List.of(new FreeTileLayout.Tile("a",0,2,2),new FreeTileLayout.Tile("b",2,2,2),
                new FreeTileLayout.Tile("c",8,1,1),new FreeTileLayout.Tile("d",12,4,2));
        assertTrue(layout.valid(original));
        assertEquals(4,layout.target(original.get(0),0,2));
        var grown=layout.resize(original,2,2,2);
        assertTrue(layout.valid(grown));
        assertEquals(4,grown.get(2).cell());
        assertNull(layout.move(original,1,8));
        for (int cell=0;cell<44;cell++) {
            var plan=layout.move(original,0,layout.target(original.get(0),cell%4,cell/4));
            assertTrue(layout.valid(plan));
            assertTrue(layout.valid(layout.resize(plan,0,4,2)));
        }
    }
}
