package uk.ttdiag;

/**
 * Notices a possible active DPF regeneration. Two clues: the engine computer's
 * flag (PID 8B, byte B, bit 0) and a very hot exhaust before the filter. Neither
 * has been seen during a real regeneration on this car yet, and the limits are
 * guesses, so the result is only "possible".
 */
public final class RegenWatch {
    public enum Event { NONE, STARTED, FINISHED }

    private static final double HOT_C = 550, COOL_C = 450, RUNNING_RPM = 400;
    private static final long FLAG_MS = 10_000, HOT_MS = 60_000, COOL_MS = 120_000, GAP_MS = 60_000;
    private static final long UNSET = -1;

    private boolean active;
    private long previous = UNSET, flagSince = UNSET, hotSince = UNSET, coolSince = UNSET;

    public boolean active() {
        return active;
    }

    public Event add(Sample s) {
        long now = s.timeMs;
        // After a break in the readings nothing is known: start again, say nothing.
        if (previous != UNSET && now - previous > GAP_MS) {
            active = false;
            flagSince = hotSince = coolSince = UNSET;
        }
        previous = now;
        double flagByte = s.get(Sample.S.REGEN_BYTE);
        boolean flag = !Double.isNaN(flagByte) && ((int) flagByte & 1) == 1;
        double temp = s.get(Sample.S.DPF_IN_C);
        boolean running = s.get(Sample.S.RPM) >= RUNNING_RPM;

        flagSince = since(flag && running, flagSince, now);
        hotSince = since(temp >= HOT_C && running, hotSince, now);
        // An engine switched off cools too: that is not a finished regeneration.
        coolSince = since(!flag && temp < COOL_C && running, coolSince, now);

        if (!active) {
            if (held(flagSince, now, FLAG_MS) || held(hotSince, now, HOT_MS)) {
                active = true;
                coolSince = UNSET;
                return Event.STARTED;
            }
        } else if (held(coolSince, now, COOL_MS)) {
            active = false;
            return Event.FINISHED;
        }
        return Event.NONE;
    }

    private static long since(boolean condition, long start, long now) {
        if (!condition) return UNSET;
        return start == UNSET ? now : start;
    }

    private static boolean held(long start, long now, long needed) {
        return start != UNSET && now - start >= needed;
    }
}
