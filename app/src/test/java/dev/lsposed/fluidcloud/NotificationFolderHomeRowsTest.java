package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class NotificationFolderHomeRowsTest {
    interface Spec { boolean getKeepGone(); }
    interface Renderer {
        Spec current(Object root, List<?> gone, Map<?,?> sections);
        Spec legacy(Object root, List<?> gone, List<?> entries);
        Object unknown(Object root, List<?> gone, Map<?,?> sections);
    }
    static class Filters {
        final List<Object> mNotifPreGroupFilters = new ArrayList<>();
        final List<Object> mNotifFinalizeFilters = new ArrayList<>();
        List<Object> mNotifFinalizeFiltersForKeyguard = new ArrayList<>();
    }
    static final class Builder extends Filters {
        final List<Object> mGoneNotifList = new ArrayList<>();
    }

    private NotificationFolderHomeRows resolve(Class<?> builder, String method) throws Exception {
        return NotificationFolderHomeRows.resolve(builder, Renderer.class.getDeclaredMethod(
                method, Object.class, List.class, method.equals("legacy") ? List.class : Map.class));
    }

    @Test public void oldAndIncompletePipelinesKeepOriginalFilter() throws Exception {
        assertNull(resolve(Builder.class, "legacy"));
        assertNull(resolve(Builder.class, "unknown"));
        assertNull(resolve(Filters.class, "current"));
        assertNull(resolve(Object.class, "current"));
    }

    @Test public void onlyTheTwoExactEarlyListsCanPass() throws Exception {
        var rows = resolve(Builder.class, "current");
        var b = new Builder();
        assertTrue(rows.earlyPass(b, b.mNotifPreGroupFilters));
        assertTrue(rows.earlyPass(b, b.mNotifFinalizeFilters));
        assertFalse(rows.earlyPass(b, b.mNotifFinalizeFiltersForKeyguard));
        assertFalse(rows.earlyPass(b, b.mGoneNotifList));
        assertFalse(rows.earlyPass(b, new ArrayList<>()));
        assertFalse(rows.earlyPass(new Builder(), b.mNotifPreGroupFilters));
        assertFalse(rows.earlyPass(null, b.mNotifPreGroupFilters));
        assertFalse(rows.earlyPass(b, null));
    }

    @Test public void finalPassCannotBeMistakenForAnEarlyPass() throws Exception {
        var rows = resolve(Builder.class, "current");
        var b = new Builder();
        b.mNotifFinalizeFiltersForKeyguard = null;
        assertFalse(rows.earlyPass(b, b.mNotifPreGroupFilters));
        b.mNotifFinalizeFiltersForKeyguard = b.mNotifFinalizeFilters;
        assertFalse(rows.earlyPass(b, b.mNotifFinalizeFilters));
    }

    @Test public void currentRoutingExcludesAllOtherFoldersAndMixedGroups() {
        var routes = new NotificationFolderIndex(List.of(), Map.of("work", "a", "parcel", "b"), Set.of("shared"));
        assertTrue(NotificationFolderHomeRows.homeOnly(routes, "local", null));
        assertTrue(NotificationFolderHomeRows.homeOnly(routes, "summary", "home"));
        assertFalse(NotificationFolderHomeRows.homeOnly(routes, "summary", "shared"));
        assertFalse(NotificationFolderHomeRows.homeOnly(routes, "local", "shared"));
        assertFalse(NotificationFolderHomeRows.homeOnly(routes, "work", null));
        assertFalse(NotificationFolderHomeRows.homeOnly(routes, "parcel", "b"));
        assertTrue(NotificationFolderHomeRows.homeOnly(NotificationFolderIndex.EMPTY, "work", null));
    }
}
