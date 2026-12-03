package dev.lsposed.fluidcloud;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.ref.WeakReference;
import org.junit.Test;

public class NativeMediaWaveIdentityTest {
    @Test public void returningFromASecondPlayerWaitsForBothNativeBindings() {
        var barsA = new NativeMediaWaveIdentity.Presentation("A", new WeakReference<>(null), false);
        var coverA = new NativeMediaWaveIdentity.Presentation("A", new WeakReference<>(null), true);
        var barsB = new NativeMediaWaveIdentity.Presentation("B", new WeakReference<>(null), false);
        var coverB = new NativeMediaWaveIdentity.Presentation("B", new WeakReference<>(null), true);
        assertTrue(NativeMediaWaveIdentity.owns(barsA, coverA, "A"::equals));
        assertFalse(NativeMediaWaveIdentity.owns(barsA, coverA, "B"::equals));
        assertFalse(NativeMediaWaveIdentity.owns(barsB, coverA, "B"::equals));
        assertFalse(NativeMediaWaveIdentity.owns(barsA, coverB, "B"::equals));
        assertTrue(NativeMediaWaveIdentity.owns(barsB, coverB, "B"::equals));
    }
}
