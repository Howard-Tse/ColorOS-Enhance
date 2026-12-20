package dev.lsposed.fluidcloud;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Extra identity for a simultaneous group. A single track never builds this list. */
record MediaWaveTracks(List<Track> tracks, boolean effectCompatibility) {
    record Track(int session, int player, int port, boolean copyAllowed) {
        static Track from(int session, int player, int[] ports, boolean copyAllowed) {
            int port = ports == null || ports.length == 0 ? 0 : ports.length == 1 ? ports[0] : -1;
            return new Track(session, player, port, copyAllowed);
        }
    }

    MediaWaveTracks {
        if (tracks.size() < 2) throw new IllegalArgumentException("Expected simultaneous tracks");
        // Callback ordering is not stable. Keep multiplicity and player replacements visible.
        tracks = tracks.stream().sorted(Comparator.comparingInt(Track::session)
                .thenComparingInt(Track::player).thenComparingInt(Track::port)).toList();
    }

    List<Integer> sessions() {
        return tracks.stream().map(Track::session).distinct().toList();
    }

    String blocker() {
        int port = 0;
        var players = new HashSet<Integer>();
        for (Track track : tracks) {
            if (!track.copyAllowed()) return "playback copy not allowed";
            if (track.session() <= 0) return "missing audio session";
            if (track.player() > 0 && !players.add(track.player())) return "duplicate player";
            if (track.port() == 0) continue; // Some tracks only report the native mixer sink.
            if (track.port() < 0 || port != 0 && port != track.port()) return "conflicting output ports";
            port = track.port();
        }
        return null;
    }

    int[] ports() {
        for (Track track : tracks) if (track.port() > 0) return new int[]{track.port()};
        return new int[0];
    }

    String summary() {
        int count = sessions().size();
        return "tracks=" + tracks.size() + " sessions=" + count
                + (count == 1 ? " mode=shared-session" : " mode=merged-sessions");
    }
}
