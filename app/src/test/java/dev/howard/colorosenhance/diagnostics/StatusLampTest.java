package dev.howard.colorosenhance.diagnostics;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.assertEquals;

public class StatusLampTest {
    @Test public void onlyObservedRuntimeIsGreen() {
        assertEquals(StatusLamp.ON, StatusLamp.resolve(true, DiagnosticPoint.State.ACTIVE));
        assertEquals(StatusLamp.WAIT, StatusLamp.resolve(true, DiagnosticPoint.State.INSTALLED));
        assertEquals(StatusLamp.WAIT, StatusLamp.resolve(true, DiagnosticPoint.State.READY));
        assertEquals(StatusLamp.FAIL, StatusLamp.resolve(true, DiagnosticPoint.State.UNSUPPORTED));
        assertEquals(StatusLamp.NATIVE, StatusLamp.resolve(true, DiagnosticPoint.State.NATIVE));
    }

    @Test public void staleOrDisabledSettingsDoNotReuseARuntimeLamp() {
        assertEquals(StatusLamp.UNKNOWN, StatusLamp.resolve(true, null));
        assertEquals(StatusLamp.UNKNOWN, StatusLamp.resolve(null, DiagnosticPoint.State.ACTIVE));
        assertEquals(StatusLamp.OFF, StatusLamp.resolve(false, DiagnosticPoint.State.ACTIVE));
        assertEquals(StatusLamp.PARTIAL, StatusLamp.summarize(true, List.of(StatusLamp.ON, StatusLamp.FAIL)));
    }
}
