package dev.howard.colorosenhance.installer;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class InstallerPreferencesTest {
    @Test public void onlyAnExplicitValidPackageCanSelectAnInstaller() {
        assertEquals("", InstallerPreferences.target(Map.of()));
        for (boolean enabled : new boolean[]{false, true}) {
            assertEquals("", InstallerPreferences.target(Map.of("enabled", enabled)));
            for (Object invalid : new Object[]{"", "bad/package", 42}) {
                assertEquals("", InstallerPreferences.target(Map.of("enabled", enabled, "target_package", invalid)));
            }
            assertEquals("custom.installer", InstallerPreferences.target(
                    Map.of("enabled", enabled, "target_package", "custom.installer")));
        }
    }
}
