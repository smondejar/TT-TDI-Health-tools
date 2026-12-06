package uk.ttdiag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the saved drive summaries say about the car's health. No Android classes. */
public final class Overview {
    private static final int EGR_DRIVES = 10;

    public final Health.Result dpf, egr;
    /** Driving habits; not part of the overall figure. */
    public final Health.Result carbon;
    /** The lower of DPF and EGR; null until both are known. */
    public final Integer overall;
    /** Fault codes from the newest drive that could read them; null if none could. */
    public final List<String> stored, pending;
    public final List<Double> intervals;
    public final double egrSeconds;
    public final int warmDrives;

    private Overview(Health.Result dpf, Health.Result egr, List<String> stored, List<String> pending,
            List<Double> intervals, double egrSeconds, int warmDrives, Health.Result carbon) {
        this.carbon = carbon;
        this.dpf = dpf;
        this.egr = egr;
        this.overall = dpf.score == null || egr.score == null ? null : Math.min(dpf.score, egr.score);
        this.stored = stored;
        this.pending = pending;
        this.intervals = intervals;
        this.egrSeconds = egrSeconds;
        this.warmDrives = warmDrives;
    }

    /** "key=value" lines of one drive summary. */
    public static Map<String, String> parse(String text) {
        Map<String, String> map = new HashMap<>();
        for (String line : text.split("\n")) {
            int at = line.indexOf('=');
            if (at > 0) map.put(line.substring(0, at), line.substring(at + 1).trim());
        }
        return map;
    }

    public static double number(Map<String, String> drive, String key) {
        try {
            return Double.parseDouble(drive.getOrDefault(key, ""));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static List<String> codes(List<Map<String, String>> drives, String key) {
        for (int i = drives.size() - 1; i >= 0; i--) {
            String value = drives.get(i).get(key);
            if (value == null || "unknown".equals(value)) continue;
            if (value.isEmpty()) return Collections.emptyList();
            return Arrays.asList(value.split(" "));
        }
        return null;
    }

    private static double newest(List<Map<String, String>> drives, String key) {
        for (int i = drives.size() - 1; i >= 0; i--) {
            double v = number(drives.get(i), key);
            if (!Double.isNaN(v)) return v;
        }
        return Double.NaN;
    }

    /** @param drives summaries, oldest first */
    public static Overview of(List<Map<String, String>> drives, List<Double> intervals) {
        List<String> stored = codes(drives, "stored");
        List<String> pending = codes(drives, "pending");
        List<String> known = stored == null ? new ArrayList<>() : stored;

        double counted = 0, bad = 0;
        int used = 0, warm = 0;
        for (int i = drives.size() - 1; i >= 0; i--) {
            Map<String, String> d = drives.get(i);
            if ("1".equals(d.get("warm"))) warm++;
            double c = number(d, "egr_counted_s");
            double b = number(d, "egr_bad_s");
            if (used < EGR_DRIVES && c > 0 && !Double.isNaN(b)) {
                counted += c;
                bad += b;
                used++;
            }
        }
        return new Overview(
                Health.dpf(newest(drives, "soot_calc_g"), newest(drives, "ash_g"), intervals, known),
                Health.egr(counted, bad, known),
                stored, pending, intervals, counted, warm, Health.carbon(drives, intervals));
    }
}
