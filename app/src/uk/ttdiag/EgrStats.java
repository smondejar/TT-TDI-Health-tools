package uk.ttdiag;

/**
 * Seconds in which the EGR valves should have been where asked (warm, request
 * steady for 5 s) and how many of those they were more than 5 points away.
 */
public final class EgrStats {
    private static final double WARM_C = 80, STEADY_BAND = 2, OFF_BY = 5;
    private static final long STEADY_MS = 5000, GAP_MS = 8000;

    private double askA = Double.NaN, askB = Double.NaN;    // request at the start of the steady spell
    private long since, previous = Long.MIN_VALUE;
    private double counted, bad;

    public void add(Sample s) {
        double a = s.get(Sample.S.EGR_A_ASK), b = s.get(Sample.S.EGR_B_ASK);
        double actA = s.get(Sample.S.EGR_A_ACT), actB = s.get(Sample.S.EGR_B_ACT);
        boolean gap = previous == Long.MIN_VALUE || s.timeMs - previous > GAP_MS;
        long step = gap ? 0 : s.timeMs - previous;
        previous = s.timeMs;
        if (Double.isNaN(a + b + actA + actB)) {
            askA = Double.NaN;
            return;
        }
        if (gap || Double.isNaN(askA) || Math.abs(a - askA) > STEADY_BAND || Math.abs(b - askB) > STEADY_BAND) {
            askA = a;
            askB = b;
            since = s.timeMs;
            return;
        }
        if (s.timeMs - since < STEADY_MS || !(s.get(Sample.S.COOLANT_C) >= WARM_C)) return;
        counted += step / 1000.0;
        if (Math.abs(a - actA) > OFF_BY || Math.abs(b - actB) > OFF_BY) bad += step / 1000.0;
    }

    public double counted() {
        return counted;
    }

    public double bad() {
        return bad;
    }
}
