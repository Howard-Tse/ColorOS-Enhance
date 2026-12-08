package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class NativePanelExpansionTest {
    @Test public void oldAndNewCallbacksUseTheFirstFloatAsExpansion() throws Exception {
        assertEquals(4, NativePanelExpansion.controls(Previous.class).getParameterCount());
        assertEquals(3, NativePanelExpansion.controls(Updated.class).getParameterCount());
        assertThrows(NoSuchMethodException.class, () -> NativePanelExpansion.controls(Unrelated.class));
    }

    private static final class Previous {
        void updateQSExpandFraction(float expansion, float translation, float velocity, boolean expanded) { }
    }

    private static final class Updated {
        void updateQSExpandFraction(float expansion, float translation, boolean expanded) { }
    }

    private static final class Unrelated {
        static void updateQSExpandFraction(float expansion, float translation, boolean expanded) { }
    }
}
