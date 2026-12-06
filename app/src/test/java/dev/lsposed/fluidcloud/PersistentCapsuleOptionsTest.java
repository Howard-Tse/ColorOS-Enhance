package dev.lsposed.fluidcloud;

import org.junit.Test;
import java.util.Map;
import static org.junit.Assert.*;

public class PersistentCapsuleOptionsTest {
    @Test public void enablingPersistenceOverridesSavedSkipWithoutChangingIt() {
        var values = Map.of("enabled", true, "skip_empty_capsule", true, PersistentCapsuleOptions.ENABLED, true);
        var config = CloudConfig.from(values);
        assertTrue(config.extras().skipEmpty());
        assertFalse(config.skipEmptyCapsule());
        assertTrue(config.persistentCapsule().showsIn(false));
        assertFalse(config.persistentCapsule().showsIn(true));
        assertEquals(config.persistentCapsule(), config.forOrientation(true).withCapsuleOnTop(true).persistentCapsule());
        assertTrue(CloudConfig.from(Map.of("enabled", true, "skip_empty_capsule", true)).skipEmptyCapsule());
    }

    @Test public void widthUsesDensityAndFitsTheCameraAndAvailableSpace() {
        var options = PersistentCapsuleOptions.from(Map.of(PersistentCapsuleOptions.ENABLED, true,
                PersistentCapsuleOptions.LANDSCAPE, true, PersistentCapsuleOptions.WIDTH, 80));
        assertTrue(options.showsIn(true));
        assertEquals(160, options.widthPx(2f, 105, 350));
        assertEquals(190, options.widthPx(2f, 190, 350));
        assertEquals(135, options.widthPx(2f, 105, 135));
        assertEquals(72, PersistentCapsuleOptions.OFF.widthDp());
        assertEquals(240, PersistentCapsuleOptions.from(Map.of(PersistentCapsuleOptions.WIDTH, 400)).widthDp());
        assertFalse(CloudConfig.from(Map.of(PersistentCapsuleOptions.ENABLED, true))
                .persistentCapsule().showsIn(false));
    }

}
