package dev.howard.colorosenhance;

import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=android.app.Application.class)
public class ShadeBackgroundSettingsTest {
    @Test public void settingsAndBackupKeepTheMaterialIndependentAndOptIn() {
        assertFalse(ControlCenterConfig.from(Map.of("enabled", true, DISABLE_BACKGROUND_ZOOM, true)).iosShadeBackground());
        var item = SettingsCatalog.find(GROUP).items().stream()
                .filter(i -> IOS_SHADE_BACKGROUND.equals(i.key())).findFirst().orElseThrow();
        assertFalse(item.checked(Map.of()));
        assertTrue(item.visible(Map.of()));
        assertTrue(SettingsCatalog.controlEnabled(GROUP, item.key(), Map.of()));
        assertTrue(SettingsCoordinator.validValue(GROUP, item.key(), true));
        var values = Map.of("enabled", false, IOS_SHADE_BACKGROUND, true);
        var encoded = SettingsBackup.encode(Map.of(GROUP, values), Set.of(GROUP), List.of());
        var decoded = SettingsBackup.decode(encoded);
        assertTrue(decoded.issues().isEmpty());
        var config = ControlCenterConfig.from(decoded.groups().get(GROUP));
        assertTrue(config.iosShadeBackground());
        assertFalse(config.enabled());
        assertFalse(config.disableBackgroundZoom());
    }
}
