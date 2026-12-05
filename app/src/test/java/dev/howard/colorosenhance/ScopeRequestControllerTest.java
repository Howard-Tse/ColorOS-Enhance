package dev.howard.colorosenhance;

import static org.junit.Assert.assertEquals;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class ScopeRequestControllerTest {
    @Test public void requestsOnlyMissingDeclaredAndInstalledHosts() {
        assertEquals(List.of("com.android.launcher"), ScopeRequestController.missing(
                List.of("system", "com.android.systemui", "some.other.app"),
                Set.of("com.android.systemui", "com.android.launcher", "some.other.app")::contains));
    }

    @Test public void frameworkUsesTheVirtualSystemServerScope() {
        assertEquals(List.of("system"), ScopeRequestController.missing(List.of("android"), name -> false));
    }
}
