package uk.ttdiag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The breathing test: how much air the engine takes in during a hard pull,
 * compared with what the pressure and temperature in the intake say it should.
 * Only moments with both EGR valves shut count, because then the air mass meter
 * sees everything that goes in. A slow fall over months, in the same gear, would
 * point to a narrowing intake. Every limit here is a first guess, not a VW
 * figure. No Android classes.
 */
public final class Breath {
    private static final double SWEPT_M3 = 1968e-6 / 4;      // one cylinder of the 2.0
    private static final double GAS_CONSTANT = 287.05;       // air, J/(kg K)
    private static final double LOW_RPM = 2000, HIGH_RPM = 3500, PEDAL = 45, HARD_PEDAL = 40;
    private static final double WARM_C = 80, SHUT = 3;       // EGR position, %
    private static final int NEEDED = 2;
    private static final long GAP_MS = 6000;                 // a read round takes about 1 to 3 s
    private static final String[] PROBLEMS = {
        "the engine is not warm yet", "the EGR stayed open", "readings were missing",
    };

    /** The test the whole app shares. */
    static final Breath SHARED = new Breath();

    /** One captured pull. */
    public static final class Result {
        public final long timeMs;
        public final double efficiency, map, maf, temperature, speedPer1000;
        public final int samples, rpmLow, rpmHigh;
        /** Which temperature was used: CACT (charge cooler) or IAT. */
        public final String source;

        Result(long timeMs, double efficiency, int samples, int rpmLow, int rpmHigh,
                double map, double maf, double temperature, String source, double speedPer1000) {
            this.timeMs = timeMs;
            this.efficiency = efficiency;
            this.samples = samples;
            this.rpmLow = rpmLow;
            this.rpmHigh = rpmHigh;
            this.map = map;
            this.maf = maf;
            this.temperature = temperature;
            this.source = source;
            this.speedPer1000 = speedPer1000;
        }

        public String line() {
            return String.format(Locale.ROOT, "%d,%.2f,%d,%d,%d,%.0f,%.0f,%.0f,%s,%.2f",
                    timeMs, efficiency, samples, rpmLow, rpmHigh, map, maf, temperature, source, speedPer1000);
        }
    }

    /** What a pull came to: a result, or why there is none. */
    public static final class Outcome {
        public final Result result;
        public final String problem;

        private Outcome(Result result, String problem) {
            this.result = result;
            this.problem = problem;
        }
    }

    private boolean armed;
    private String problem = "";
    private final List<double[]> good = new ArrayList<>();   // efficiency, rpm, map, maf, temp, ratio
    private final int[] rejected = new int[PROBLEMS.length];
    private int inRange;
    private String source = "";
    private long lastMs, pullMs;

    public synchronized void arm() {
        armed = true;
        problem = "";
        clear();
    }

    public synchronized void cancel() {
        armed = false;
        clear();
    }

    public synchronized boolean armed() {
        return armed;
    }

    /** Why the last try gave nothing; empty if there has been none. */
    public synchronized String problem() {
        return problem;
    }

    /** The driver is pulling: worth reading only what the test needs, as fast as possible. */
    public static boolean hard(Sample s) {
        return s.get(Sample.S.PEDAL_PCT) >= HARD_PEDAL && s.get(Sample.S.RPM) >= 1500;
    }

    /** Percent of the air that would fill the cylinders at this pressure and temperature. */
    public static double efficiency(double mafGs, double rpm, double mapKpa, double tempC) {
        double taken = mafGs / 1000 / (rpm / 30);            // kg per intake stroke
        double room = mapKpa * 1000 * SWEPT_M3 / (GAS_CONSTANT * (tempC + 273.15));
        return taken / room * 100;
    }

    /** Null unless a pull has just ended. */
    public synchronized Outcome add(Sample s) {
        if (!armed) return null;
        if (s.timeMs - lastMs > GAP_MS) clear();
        lastMs = s.timeMs;
        double rpm = s.get(Sample.S.RPM);
        if (!hard(s) || rpm > HIGH_RPM) return finish();
        if (rpm >= LOW_RPM && s.get(Sample.S.PEDAL_PCT) >= PEDAL) take(s);
        return null;
    }

    private void take(Sample s) {
        if (inRange++ == 0) pullMs = s.timeMs;
        // CACT2 is the air after the charge cooler (CACT1 reads like a hot-side sensor)
        double temp = s.get(Sample.S.CACT2_C);
        String from = "CACT";
        if (Double.isNaN(temp)) {
            temp = s.get(Sample.S.INTAKE_C);
            from = "IAT";
        }
        // the engine computer's own pressure reading: PID 0B stops at 255 kPa
        double rpm = s.get(Sample.S.RPM), map = s.get(Sample.S.V_103C) / 10, maf = s.get(Sample.S.MAF_GS);
        double egr = Math.max(Math.max(s.get(Sample.S.EGR_A_ASK), s.get(Sample.S.EGR_A_ACT)),
                Math.max(s.get(Sample.S.EGR_B_ASK), s.get(Sample.S.EGR_B_ACT)));
        if (!(s.get(Sample.S.COOLANT_C) >= WARM_C)) rejected[0]++;
        else if (egr > SHUT) rejected[1]++;
        else if (Double.isNaN(egr + map + maf + temp)) rejected[2]++;
        else {
            source = from;
            good.add(new double[] { efficiency(maf, rpm, map, temp), rpm, map, maf, temp,
                    s.get(Sample.S.SPEED_KMH) * 1000 / rpm });
        }
    }

    private Outcome finish() {
        if (inRange == 0) return null;
        Outcome outcome;
        if (good.size() >= NEEDED) {
            armed = false;
            problem = "";
            int low = Integer.MAX_VALUE, high = 0;
            for (double[] g : good) {
                low = Math.min(low, (int) g[1]);
                high = Math.max(high, (int) g[1]);
            }
            outcome = new Outcome(new Result(pullMs, median(0), good.size(), low, high,
                    median(2), median(3), median(4), source, median(5)), null);
        } else {
            int worst = 0;
            for (int i = 1; i < rejected.length; i++) if (rejected[i] > rejected[worst]) worst = i;
            problem = rejected[worst] > 0 ? PROBLEMS[worst] : "the pull was too short";
            outcome = new Outcome(null, problem);
        }
        clear();
        return outcome;
    }

    private double median(int column) {
        double[] v = new double[good.size()];
        for (int i = 0; i < v.length; i++) v[i] = good.get(i)[column];
        Arrays.sort(v);
        return (v[(v.length - 1) / 2] + v[v.length / 2]) / 2;
    }

    private void clear() {
        good.clear();
        Arrays.fill(rejected, 0);
        inRange = 0;
    }

    /** Saved results, oldest first; damaged lines are skipped. */
    public static List<Result> load(String text) {
        List<Result> results = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] p = line.trim().split(",");
            if (p.length != 10) continue;
            try {
                results.add(new Result(Long.parseLong(p[0]), Double.parseDouble(p[1]), Integer.parseInt(p[2]),
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]), Double.parseDouble(p[5]),
                        Double.parseDouble(p[6]), Double.parseDouble(p[7]), p[8], Double.parseDouble(p[9])));
            } catch (NumberFormatException ignored) {
            }
        }
        return Collections.unmodifiableList(results);
    }

    /**
     * Compares a result with the first one made the same way: same gear (road
     * speed for the revs, within 5 %) and the same temperature sensor.
     */
    public static String change(List<Result> results, int at) {
        Result now = results.get(at);
        for (int i = 0; i < at; i++) {
            Result first = results.get(i);
            // an unknown speed (NaN) does not rule the comparison out
            if (first.source.equals(now.source)
                    && !(Math.abs(now.speedPer1000 - first.speedPer1000) > 0.05 * first.speedPer1000)) {
                return String.format(Locale.UK, "%+.1f %% from the first", now.efficiency - first.efficiency);
            }
        }
        return "baseline";
    }
}
