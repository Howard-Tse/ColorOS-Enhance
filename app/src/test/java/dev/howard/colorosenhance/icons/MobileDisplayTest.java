package dev.howard.colorosenhance.icons;

import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class MobileDisplayTest {
    @Test public void sourceUsesSlotAndSubscriptionIdsInsteadOfListPosition() {
        var ids = Set.of(71, 8);
        assertEquals(-1, MobileDisplay.selected(0, ids, 71, 8, 8, 71));
        assertEquals(71, MobileDisplay.selected(1, ids, 71, 8, 8, 71));
        assertEquals(8, MobileDisplay.selected(2, ids, 71, 8, 8, 71));
        assertEquals(8, MobileDisplay.selected(3, ids, 71, 8, 8, 71));
        assertEquals(71, MobileDisplay.selected(4, ids, 71, 8, 8, 71));
        assertEquals(8, MobileDisplay.selected(4, ids, 71, 8, 71, 8));
        assertEquals(-1, MobileDisplay.selected(3, ids, 71, 8, -1, 8));
        assertEquals(-1, MobileDisplay.selected(4, ids, 71, 8, 8, 98));
        assertEquals(-1, MobileDisplay.selected(2, Set.of(71), 71, 8, 8, 71));
        assertEquals(-1, MobileDisplay.selected(1, null, 71, 8, 8, 71));
    }
    @Test public void namesAreIndependentAndOnlyAllowOneLine() {
        assertEquals(MobileDisplay.DEFAULT, MobileDisplay.from(Map.of()));
        assertFalse(StatusIconConfig.validValue(MobileDisplay.SOURCE, 5));
        assertFalse(StatusIconConfig.validValue(MobileDisplay.PROMPTS, "false"));
        assertFalse(StatusIconConfig.validValue(MobileDisplay.LOCK, "a\nb"));
        assertFalse(StatusIconConfig.validValue(MobileDisplay.PANEL, "字".repeat(65)));
        assertTrue(StatusIconConfig.validValue(MobileDisplay.PANEL, "🌙".repeat(64)));
        var options = MobileDisplay.from(Map.of(MobileDisplay.LOCK, "  锁屏  ", MobileDisplay.SOURCE, 4));
        assertEquals(new MobileDisplay(4, "", "锁屏", true), options);
    }
    record Info(String dataUsage, CharSequence carrierText, boolean anySimReady, boolean airplaneMode) {}

    static class First$1 { public void updateCarrierInfo(Info info) { } }
    static class Second$2 { public void updateCarrierInfo(Info info) { } }
    static class Moved$2 { public static void updateCarrierInfo(Info info) { } }
    static class Moved$1 { public void updateCarrierInfo(Info info) { } }
    static class Wrong$2 { public void updateCarrierInfo(Object info) { } }
    static class Wrong$1 { public boolean updateCarrierInfo(Info info) { return true; } }

    @Test public void panelCallbackRequiresTheConcreteInstanceMethodOnEitherLayout() throws Exception {
        var loader = getClass().getClassLoader();
        String prefix = getClass().getName() + "$";
        assertSame(First$1.class, CarrierNames.panelCallback(loader, prefix + "First", Info.class).getDeclaringClass());
        assertSame(Second$2.class, CarrierNames.panelCallback(loader, prefix + "Second", Info.class).getDeclaringClass());
        assertSame(Moved$1.class, CarrierNames.panelCallback(loader, prefix + "Moved", Info.class).getDeclaringClass());
        assertThrows(NoSuchMethodException.class, () -> CarrierNames.panelCallback(loader, prefix + "Wrong", Info.class));
        assertThrows(NoSuchMethodException.class, () -> CarrierNames.panelCallback(loader, prefix + "Missing", Info.class));
    }

    @Test public void nativeCallbackCopyKeepsMetadataAndRestoresOriginalWhenCleared() throws Exception {
        var copy = Info.class.getDeclaredConstructors()[0];
        var raw = new Info("1 GB", "A | B", true, false);
        assertEquals(new Info("1 GB", "自定义", true, false), CarrierNames.substitute(copy, raw, "自定义", true));
        assertSame(raw, CarrierNames.substitute(copy, raw, "", false));
        assertEquals("A | B", raw.carrierText());
        for (Info notice : new Info[]{new Info("", "飞行模式", true, true), new Info("", "未检测到卡", false, false),
                new Info("", "仅限紧急呼叫", true, false), new Info("", "No service", true, false)}) {
            assertSame(notice, CarrierNames.substitute(copy, notice, "替换", true));
            assertEquals("替换", ((Info) CarrierNames.substitute(copy, notice, "替换", false)).carrierText());
        }
        var hidden = new Info("", "", false, false);
        assertSame(hidden, CarrierNames.substitute(copy, hidden, "替换", false));
    }
}
