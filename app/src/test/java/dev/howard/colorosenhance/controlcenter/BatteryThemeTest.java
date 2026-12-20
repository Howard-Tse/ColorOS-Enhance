package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class BatteryThemeTest {
    private static final String ROOT = "com.oplus.systemui.statusbar.pipeline.battery.";
    private final ThemeHookHarness host = new ThemeHookHarness();

    @Test public void followsRealRevisionAcrossNightChangesWithoutReplacingExistingId() throws Throwable {
        install(Current.class);
        Current owner = new Current();
        assertEquals(0, id(owner, 0));
        Style style = owner.locationThemeStyle = new Style();
        assertEquals(37, id(owner, 0));
        style.revision = 51;
        assertEquals(51, id(owner, 0));
        assertEquals(93, id(owner, 93));
        style.mode = 0x11;
        assertEquals(0, id(owner, 0));
        style.mode = 0x21;
        style.isThirdTheme = false;
        assertEquals(0, id(owner, 0));
        style.isThirdTheme = true;
        style.revision = 0;
        assertEquals(0, id(owner, 0));
    }

    @Test public void oldCombinedBatteryStyleStillWorks() throws Throwable {
        install(Legacy.class);
        assertEquals(37, id(new Legacy(), 0));
    }

    @Test public void incompatibleNewModelDoesNotFallThroughToLegacy() {
        install(Incompatible.class);
        assertTrue(host.hooks.isEmpty());
    }

    private void install(Class<?> owner) {
        host.types.put(ROOT + "ui.viewmodel.LocationBasedBatteryViewModel", owner);
        host.types.put(ROOT + "data.model.BatteryThemeModel", Style.class);
        host.types.put(ROOT + "data.model.BatteryStyleModel", Style.class);
        BatteryTheme.install(host.module, host);
    }

    private Object id(Object owner, int nativeId) throws Throwable {
        Class<?> type = owner.getClass();
        return host.invoke(type.getDeclaredMethod("getThemeId$default", type), null, () -> nativeId, owner);
    }

    static class Style {
        boolean isThirdTheme = true;
        int mode = 0x21, revision = 37;
        int getUiMode() { return mode; }
        int getThemeChanged() { return revision; }
    }
    static class Current {
        private Style locationThemeStyle;
        static int getThemeId$default(Current model) { return 0; }
    }
    static class Legacy {
        private final Style batteryStyle = new Style();
        static int getThemeId$default(Legacy model) { return 0; }
    }
    static class Incompatible {
        private final Object locationThemeStyle = new Object();
        private final Style batteryStyle = new Style();
        static int getThemeId$default(Incompatible model) { return 0; }
    }
}
