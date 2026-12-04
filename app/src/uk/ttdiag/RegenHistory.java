package uk.ttdiag;

import java.util.ArrayList;
import java.util.List;

/**
 * Where past regenerations happened, as positions on the "distance since fault
 * codes were cleared" counter (0131): position = counter - distance since regen.
 * Reliable only if the app runs on most drives.
 */
public final class RegenHistory {
    private static final double SAME_KM = 3;    // 0131 is whole kilometres

    private double lastOdo = Double.NaN;
    private double position = Double.NaN;       // the latest regeneration
    private final List<Double> intervals = new ArrayList<>();

    public void observe(double odoKm, double sinceKm) {
        if (Double.isNaN(odoKm) || Double.isNaN(sinceKm)) return;
        // The counter went back: codes were cleared (or it overflowed). New series.
        if (!Double.isNaN(lastOdo) && odoKm < lastOdo - SAME_KM) position = Double.NaN;
        lastOdo = odoKm;
        double now = odoKm - sinceKm;
        if (Double.isNaN(position)) {
            position = now;
        } else if (now > position + SAME_KM) {
            intervals.add(now - position);
            position = now;
        }
    }

    public List<Double> intervals() {
        return new ArrayList<>(intervals);
    }

    public String save() {
        StringBuilder s = new StringBuilder().append(lastOdo).append(' ').append(position);
        for (double i : intervals) s.append(' ').append(i);
        return s.toString();
    }

    public static RegenHistory load(String text) {
        RegenHistory h = new RegenHistory();
        String[] parts = text.trim().split(" ");
        if (parts.length < 2) return h;
        try {
            h.lastOdo = Double.parseDouble(parts[0]);
            h.position = Double.parseDouble(parts[1]);
            for (int i = 2; i < parts.length; i++) h.intervals.add(Double.parseDouble(parts[i]));
        } catch (NumberFormatException e) {
            return new RegenHistory();
        }
        return h;
    }
}
