package dev.lsposed.fluidcloud;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class MediaWaveBluetoothTest {
    @Test public void recognizesReportedNamesAndStandardIdsWithoutExportingArbitraryLabels() {
        assertEquals("LHDCV5", MediaWaveBluetooth.codecName("LHDC V5", -1, -1));
        assertEquals("LHDCV5", MediaWaveBluetooth.codecName(null, 0x4c35_053a_ffL, 18));
        assertEquals("LHDC", MediaWaveBluetooth.codecName(null, 0x4c33_053a_ffL, 17));
        assertEquals("AAC", MediaWaveBluetooth.codecName(null, -1L, 1));
        assertEquals("unknown", MediaWaveBluetooth.codecName("Custom device 123456", 0xa1ff, 13));
    }
}
