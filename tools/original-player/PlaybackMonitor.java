package com.tvrongo.app.ui;

/** Detects lack of progress while Media3 reports that it is playing.
 * Buffering is handled separately by the connection watchdog. */
final class PlaybackMonitor {
    static final int OK = 0, STALLED = 1, STABLE = 2;
    static final long STALL_MS = 18_000L, STABLE_MS = 30_000L;
    private long lastPosition = -1;
    private long lastMovementAt;
    private long playingSince = -1;

    /** Returns the next direct source, or -1 once all direct sources failed. */
    static int nextDirect(boolean[] direct, int current, int failures) {
        int count = 0;
        for (boolean candidate : direct) if (candidate) count++;
        if (failures >= count || current < 0 || current >= direct.length) return -1;
        for (int offset = 1; offset <= direct.length; offset++) {
            int index = (current + offset) % direct.length;
            if (direct[index]) return index;
        }
        return -1;
    }

    void reset() {
        lastPosition = -1;
        playingSince = -1;
        lastMovementAt = 0;
    }

    int sample(long now, long position, boolean playing) {
        if (!playing || position < 0) {
            reset();
            return OK;
        }
        if (lastPosition < 0 || now < lastMovementAt) {
            lastPosition = position;
            lastMovementAt = now;
            playingSince = now;
            return OK;
        }
        if (position != lastPosition) {
            lastMovementAt = now;
            lastPosition = position;
        } else if (now - lastMovementAt >= STALL_MS) {
            return STALLED;
        }
        return now - playingSince >= STABLE_MS ? STABLE : OK;
    }
}
