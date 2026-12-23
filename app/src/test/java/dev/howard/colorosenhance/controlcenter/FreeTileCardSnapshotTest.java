package dev.howard.colorosenhance.controlcenter;

import java.util.List;
import java.util.Map;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;
import static org.junit.Assert.*;

public class FreeTileCardSnapshotTest {
    @Test public void sparseGroupsKeepOrderOriginalSpansAndDirection() {
        String value = "v3|a=2|g0=0|g9f=8|ha=1|rb=2|rc=0|rd=478|sb=22|sc=11|sd=21";
        var map = decode(value);
        assertNotNull(map);
        assertEquals(2,(int)map.get(SLOT+"b"));
        assertEquals(8,(int)map.get(group(GROUPS-1)));
        assertEquals(value,encode(map));
        assertEquals("v3|g0=0",encode(Map.of(group(0),0)));
        assertEquals("v3|a=2|ha=1",encode(Map.of("a",2,HORIZONTAL+"a",1)));
        assertEquals(EMPTY,encode(Map.of()));
    }

    @Test public void invalidMembersCannotDuplicateOrSwallowTiles() {
        for (String bad : List.of("v1|g0=0","v2|g0=0","v3|a=0","v3|g0=0|ra=3|sa=11",
                "v3|g0=0|ra=0|sa=11|a=8","v3|g0=0|ra=0|sa=11|rb=0|sb=21",
                "v3|g0=0|ra=0|sa=41","v3|g0=0|ra=0","v3|g0=0|ra=1|ma=2",
                "v3|ga0=0","v3|gffffffffffffffff=0","v3|g0=3","v3|g0=0|g1=5",
                "v3|g0=0|a=1","v3|a=0|ha=0","v3|a=0|ha=1|b=2|hb=1",
                "v3|a=0|ha=1|sa=22","v3|a=0|ma=4|ha=1","v3|ha=1","v3|a=3|ha=1",
                "v3|g0=0|a=2|ha=1|b=6","v3|g0=0|ra=0|sa=11|ra=1"))
            assertFalse(bad,valid(bad));
    }

    @Test public void concurrentAlignmentCancelsUnpublishedCardChanges() {
        var draft = new FreeTileDraft();
        var before = decode("v3|g0=0|ra=0|sa=11");
        draft.stage(before,decode("v3|g0=0|ra=1|sa=11"));
        assertNull(draft.finish(decode(EMPTY)));
    }
}
