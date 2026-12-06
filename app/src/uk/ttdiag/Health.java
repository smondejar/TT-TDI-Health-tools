package uk.ttdiag;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Health scores, 0 to 100. The limits are starting values from the owner's
 * brief and have not been verified against VW data.
 */
public final class Health {
    private static final double ASH_FULL_G = 80;
    public static final double EGR_NEEDED_S = 300;
    private static final int CARBON_DRIVES = 3, CARBON_RECENT = 30;
    private static final double CARBON_SECONDS = 1800, REAL_DRIVE_S = 120;
    private static final double[] REGEN_KM = { 100, 200, 350 }, REGEN_SCORE = { 30, 70, 100 };

    public static final class Result {
        /** null = not enough data. */
        public final Integer score;
        /** The weakest part first. */
        public final List<String> reasons;
        /** A few words about the weakest part, for the car tile. */
        public final String note;
        public final String advice;

        Result(Integer score, List<String> reasons, String note, String advice) {
            this.score = score;
            this.reasons = reasons;
            this.note = note;
            this.advice = advice;
        }
    }

    private static final class Part {
        final double score;
        final String reason, note, advice;

        Part(double score, String reason, String note, String advice) {
            this.score = score;
            this.reason = reason;
            this.note = note;
            this.advice = advice;
        }
    }

    private Health() {
    }

    /** Straight lines between the points (xs rising), flat outside them. */
    static double line(double x, double[] xs, double[] ys) {
        if (x <= xs[0]) return ys[0];
        for (int i = 1; i < xs.length; i++) {
            if (x <= xs[i]) return ys[i - 1] + (ys[i] - ys[i - 1]) * (x - xs[i - 1]) / (xs[i] - xs[i - 1]);
        }
        return ys[ys.length - 1];
    }

    /** The middle of the last five intervals; NaN with fewer than two. */
    static double typicalInterval(List<Double> intervals) {
        if (intervals.size() < 2) return Double.NaN;
        List<Double> last = new ArrayList<>(intervals.subList(Math.max(0, intervals.size() - 5), intervals.size()));
        Collections.sort(last);
        int n = last.size();
        return (last.get((n - 1) / 2) + last.get(n / 2)) / 2;
    }

    public static Result dpf(double sootG, double ashG, List<Double> intervals, Collection<String> dtcs) {
        List<Part> parts = new ArrayList<>();
        if (!Double.isNaN(sootG)) {
            parts.add(new Part(line(sootG, new double[] { 10, 24, 40, 50 }, new double[] { 100, 80, 50, 0 }),
                    say("Soot %.1f g", sootG), say("soot %.0f g", sootG),
                    "Take a steady drive of 20 to 30 minutes at speed so the filter can regenerate, "
                            + "and do not switch off while it is doing so."));
        }
        if (!Double.isNaN(ashG)) {
            double full = ashG / ASH_FULL_G * 100;
            parts.add(new Part(line(full, new double[] { 0, 50, 80, 100 }, new double[] { 100, 90, 60, 0 }),
                    say("Ash %.1f g, %.0f %% of capacity", ashG, full), say("ash %.0f %% full", full),
                    "Ash does not burn off. Plan for the filter to be cleaned or replaced as it nears 80 g."));
        }
        double typical = typicalInterval(intervals);
        if (!Double.isNaN(typical)) {
            parts.add(new Part(line(typical, REGEN_KM, REGEN_SCORE),
                    say("Regenerating every %.0f km", typical), "regen spacing",
                    "Favour longer drives. If the spacing stays short, have the pressure sensor checked "
                            + "and the filter checked for cracks or filling up."));
        }
        return result(parts, dtcs,
                "Have the fault diagnosed: check the filter pressure sensor and for a cracked filter, "
                        + "which can also clog the low-pressure EGR cooler.",
                "P2002", "P2463", "P242F");
    }

    public static Result egr(double countedS, double badS, Collection<String> dtcs) {
        List<Part> parts = new ArrayList<>();
        if (countedS >= EGR_NEEDED_S) {
            double share = badS / countedS * 100;
            parts.add(new Part(line(share, new double[] { 0, 5, 20, 50 }, new double[] { 100, 80, 50, 0 }),
                    say("Valves away from the asked position %.0f %% of the time", share), "valve position",
                    "Watch it over a few warm drives. If it stays, have the EGR valves and intake pipe "
                            + "checked with a borescope."));
        }
        return result(parts, dtcs,
                "Have the code diagnosed: check the EGR cooler, valves and intake ports for clogging.",
                "P0401", "P0402");
    }

    /**
     * The carbon score: how much the way the car is driven encourages deposits,
     * 100 = little. It does not measure carbon. Weights and limits are our own
     * estimates. Uses the newest drives that ran for two minutes or more.
     */
    public static Result carbon(List<Map<String, String>> drives, List<Double> intervals) {
        double temp = 0, cold = 0, run = 0, idle = 0;
        int used = 0, never = 0;
        for (int i = drives.size() - 1; i >= 0 && used < CARBON_RECENT; i--) {
            Map<String, String> d = drives.get(i);
            double r = Overview.number(d, "run_s"), t = Overview.number(d, "temp_s");
            double c = Overview.number(d, "cold_s"), still = Overview.number(d, "idle_s");
            if (!(r >= REAL_DRIVE_S) || Double.isNaN(t + c + still)) continue;
            used++;
            run += r;
            temp += t;
            cold += c;
            idle += still;
            if (!"1".equals(d.get("warm"))) never++;
        }
        List<Part> parts = new ArrayList<>();
        if (used < CARBON_DRIVES || run < CARBON_SECONDS || temp <= 0) {
            List<String> progress = new ArrayList<>();
            progress.add(say("Needs 3 drives and 30 minutes: %d and %.0f so far", used, Math.floor(run / 60)));
            return new Result(null, progress, "not enough data", "");
        }
        List<Double> weights = new ArrayList<>();
        double coldShare = cold / temp, neverShare = (double) never / used, idleShare = idle / run;
        parts.add(new Part(line(coldShare, new double[] { .15, .35, .60, .85 }, new double[] { 100, 70, 35, 0 }),
                say("Engine cold %.0f %% of the time", coldShare * 100), "cold running",
                "Combine short errands into longer trips, so more of the driving is done warm."));
        weights.add(40.0);
        parts.add(new Part(line(neverShare, new double[] { 0, .25, .5, .8 }, new double[] { 100, 70, 40, 0 }),
                say("%d of %d drives never warmed up", never, used), "short trips",
                "Give the car a run of 20 minutes or more at least once a week."));
        weights.add(30.0);
        parts.add(new Part(line(idleShare, new double[] { .15, .30, .50, .70 }, new double[] { 100, 70, 30, 0 }),
                say("Idling %.0f %% of the time", idleShare * 100), "idling",
                "Avoid warming up or waiting with the engine idling."));
        weights.add(20.0);
        double typical = typicalInterval(intervals);
        if (!Double.isNaN(typical)) {
            parts.add(new Part(line(typical, REGEN_KM, REGEN_SCORE),
                    say("Regenerating every %.0f km", typical), "regen spacing",
                    "Favour longer drives at a steady speed."));
            weights.add(10.0);
        }
        double sum = 0, weight = 0;
        for (int i = 0; i < parts.size(); i++) {
            sum += parts.get(i).score * weights.get(i);
            weight += weights.get(i);
        }
        int score = (int) Math.round(sum / weight);
        parts.sort((a, b) -> Double.compare(a.score, b.score));
        List<String> reasons = new ArrayList<>();
        for (Part p : parts) reasons.add(p.reason);
        return new Result(score, reasons, parts.get(0).note, score >= 80 ? "Nothing to do." : parts.get(0).advice);
    }

    private static Result result(List<Part> parts, Collection<String> dtcs, String codeAdvice, String... capping) {
        for (String code : capping) {
            if (dtcs.contains(code)) {
                parts.add(new Part(40, "Fault code " + code + " stored", "code " + code, codeAdvice));
            }
        }
        parts.sort((a, b) -> Double.compare(a.score, b.score));
        List<String> reasons = new ArrayList<>();
        for (Part p : parts) reasons.add(p.reason);
        if (parts.isEmpty()) return new Result(null, reasons, "not enough data", "");
        Part worst = parts.get(0);
        int score = (int) Math.round(worst.score);
        return new Result(score, reasons, worst.note, score >= 80 ? "Nothing to do." : worst.advice);
    }

    private static String say(String pattern, Object... args) {
        return String.format(Locale.UK, pattern, args);
    }
}
