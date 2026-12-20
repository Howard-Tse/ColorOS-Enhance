package dev.lsposed.fluidcloud;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveTracksTest {
    private static final MediaWaveTracks.Track FIRST = new MediaWaveTracks.Track(77, 3, 8, true);
    private static final MediaWaveTracks.Track SECOND = new MediaWaveTracks.Track(88, 4, 8, true);

    static MediaWaveCapture.Request group(int... sessions) {
        var tracks = new ArrayList<MediaWaveTracks.Track>();
        for (int id : sessions) tracks.add(new MediaWaveTracks.Track(id, tracks.size()+1, 8, true));
        return request(new MediaWaveTracks(tracks, false));
    }

    private static MediaWaveCapture.Request request(MediaWaveTracks group) {
        return new MediaWaveCapture.Request(10352, group.tracks().getFirst().session(), 39, 0,
                true, false, MediaWaveOutput.SPEAKER, false, true, 0, group);
    }

    @Test public void orderingIsStableButChangesInTrackIdentityAndMultiplicityAreVisible() {
        var selected = new ArrayList<>(List.of(SECOND, FIRST));
        var original = new MediaWaveTracks(selected, false);
        selected.clear();
        assertEquals(request(original), request(new MediaWaveTracks(List.of(FIRST, SECOND), false)));
        assertEquals(List.of(77, 88), original.sessions());
        assertNotEquals(request(original), group(77, 88));
        assertNotEquals(group(77, 88), group(77, 88, 88));
        assertFalse(request(original).allowOutputMix());
        assertArrayEquals(new int[]{8}, original.ports());
    }

    @Test public void unknownOrForbiddenSessionsNeverBecomeAPartialOrGlobalCopy() {
        for (var other : List.of(new MediaWaveTracks.Track(0, 4, 8, true),
                new MediaWaveTracks.Track(-1, 4, 8, true), new MediaWaveTracks.Track(77, 4, 8, false),
                new MediaWaveTracks.Track(88, 4, 9, true), new MediaWaveTracks.Track(88, 3, 8, true),
                MediaWaveTracks.Track.from(88, 4, new int[]{8,9}, true))) {
            var group = new MediaWaveTracks(List.of(FIRST, other), false);
            assertNotNull(group.blocker());
            assertThrows(IllegalArgumentException.class, () -> request(group));
        }
        var valid = new MediaWaveTracks(List.of(FIRST, SECOND), true);
        assertThrows(IllegalArgumentException.class, () -> new MediaWaveCapture.Request(
                10352, 77, 39, 0, true, true, MediaWaveOutput.SPEAKER, false, true, 0, valid));
        assertThrows(IllegalArgumentException.class, () -> new MediaWaveCapture.Request(
                10352, 77, 39, 0, true, false, MediaWaveOutput.SPEAKER, false, false, 0, valid));
    }

    @Test public void missingPortsCanBeSuppliedByTheVerifiedMixer() {
        var empty = MediaWaveTracks.Track.from(77, 0, null, true);
        var pair = new MediaWaveTracks(List.of(empty, MediaWaveTracks.Track.from(88, 0, new int[0], true)), false);
        assertNull(pair.blocker());
        assertEquals(0, pair.ports().length);
        assertArrayEquals(new int[]{8}, new MediaWaveTracks(List.of(empty, SECOND), false).ports());
    }

    @Test public void failedMergedCopyDoesNotPoisonASingleSessionOrANewCombination() {
        var copies = new AndroidMediaWaveBackend.CopyAttempts();
        copies.failed(group(77, 88), 77);
        assertFalse(copies.select(group(88, 77), 77));
        assertTrue(copies.select(group(77, 99), 77));
        copies.failed(group(77, 88), 77);
        assertTrue(copies.select(new MediaWaveCapture.Request(10352, 77, 39, 0,
                false, false, MediaWaveOutput.SPEAKER, false, true), 77));
    }

    @Test public void sharedSessionFailuresAreIsolatedFromTheNormalSingleTrackFallback() {
        var single = new MediaWaveCapture.Request(10352, 77, 39, 0,
                false, false, MediaWaveOutput.SPEAKER, false, true);
        var pair = group(77, 77);
        var copies = new AndroidMediaWaveBackend.CopyAttempts();
        copies.failed(pair, 77);
        assertTrue(copies.select(single, 77));
        assertFalse(copies.select(pair, 77));
        copies.failed(single, 77);
        assertTrue(copies.select(group(77,88), 77));
        assertFalse(copies.select(single, 77));
    }

    @Test public void diagnosticsCountDeliveryOncePerRequestAndNeverExposeIdentifiers() {
        var delivery = new MediaWaveDelivery();
        var merged = group(77, 88, 88);
        assertEquals("capture delivering spectrum tracks=3 sessions=2 mode=merged-sessions", delivery.accept(merged));
        assertNull(delivery.accept(merged));
        assertEquals("capture consecutive spectra=3 tracks=3 sessions=2 mode=merged-sessions", delivery.accept(merged));
        for (int i = 0; i < 1000; i++) assertNull(delivery.accept(merged));
        delivery.reset();
        assertTrue(delivery.accept(group(77, 77)).endsWith("tracks=2 sessions=1 mode=shared-session"));
        delivery.reset();
        var single = new MediaWaveCapture.Request(10352, 77, 39);
        assertTrue(delivery.accept(single).endsWith("tracks=1 sessions=1 mode=single"));
        for (int i = 0; i < 1000; i++) assertNull(delivery.accept(single));
    }
}
