package dev.howard.colorosenhance;

import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.GROUP;
import static dev.howard.colorosenhance.controlcenter.CloudCardTint.*;
import static org.junit.Assert.*;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=android.app.Application.class)
public class CloudCardTintSettingsTest {
    @Test public void tintIsIndependentOfControlCenter() {
        assertFalse(SettingsCatalog.find(GROUP).items().stream().anyMatch(i->TINT.equals(i.valueKey())));
        var tint=SettingsCatalog.find("cloud").items().stream().filter(i->TINT_ENABLED.equals(i.key())).findFirst().orElseThrow();
        assertEquals("通知中心",tint.section());
        assertEquals(TINT,tint.valueKey());
        assertEquals(15,tint.valueDefault());
        assertFalse(tint.checked(Map.of()));
        assertTrue(SettingsCatalog.controlEnabled("cloud",TINT_ENABLED,Map.of("enabled",true)));
        assertFalse(from(Map.of(TINT_ENABLED,true)).active());
        assertFalse(from(Map.of("enabled",true,TINT_ENABLED,true,TINT,100)).active());
        assertTrue(from(Map.of("enabled",true,TINT_ENABLED,true)).active());
    }

    @Test public void backupKeepsDormantValuesAndZero() {
        for (int tint:List.of(0,15,37,100)) {
            var cloud=Map.of("enabled",true,TINT_ENABLED,false,TINT,tint);
            var saved=SettingsBackup.decode(SettingsBackup.encode(Map.of("cloud",cloud),Set.of("cloud"),List.of()));
            assertTrue(saved.issues().isEmpty());
            assertEquals(tint,saved.groups().get("cloud").get(TINT));
            assertFalse(SettingsCoordinator.validValue(GROUP,TINT,tint));
            assertTrue(SettingsCoordinator.validValue("cloud",TINT,tint));
        }
        assertFalse(SettingsCoordinator.validValue("cloud",TINT,101));
        assertFalse(SettingsCoordinator.validValue("cloud",TINT,-1));
        assertFalse(SettingsCoordinator.validValue("cloud",TINT,true));
    }
}
