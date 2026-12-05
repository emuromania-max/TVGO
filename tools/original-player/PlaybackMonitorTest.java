package com.tvrongo.app.ui;

public class PlaybackMonitorTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        PlaybackMonitor m = new PlaybackMonitor();
        check(m.sample(0, 1000, true) == PlaybackMonitor.OK, "first sample");
        check(m.sample(17000, 1000, true) == PlaybackMonitor.OK, "before stall threshold");
        check(m.sample(18000, 1000, true) == PlaybackMonitor.STALLED, "frozen player");
        m.reset();
        m.sample(0, 1, true);
        check(m.sample(30000, 1, false) == PlaybackMonitor.OK, "pause is not stall");
        check(m.sample(60000, 2, true) == PlaybackMonitor.OK, "resumption resets clock");
        for (int i = 1; i <= 10; i++) {
            int r = m.sample(60000 + i * 3000, 2 + i * 3000, true);
            check(r == (i == 10 ? PlaybackMonitor.STABLE : PlaybackMonitor.OK), "stable playback " + i);
        }
        m.reset();
        m.sample(100, 5000, true);
        check(m.sample(4000, 100, true) == PlaybackMonitor.OK, "live window/seek moved backwards");
        boolean[] sources = {true, false, true, true};
        check(PlaybackMonitor.nextDirect(sources, 0, 1) == 2, "skip web source");
        check(PlaybackMonitor.nextDirect(sources, 2, 2) == 3, "next direct source");
        check(PlaybackMonitor.nextDirect(sources, 3, 3) == -1, "stop after exhaustion");
        check(PlaybackMonitor.nextDirect(new boolean[]{true}, 0, 1) == -1, "single failing source");
        check(PlaybackMonitor.nextDirect(new boolean[0], 0, 1) == -1, "empty sources");
        System.out.println("OK: playback stall, pause, stable playback and bounded failover");
    }
}
