package uk.ttdiag;

import java.util.Locale;

/** The CSV layout of a recorded drive: one line per round, empty = not measured. */
public final class Record {
    private Record() {
    }

    public static String header() {
        StringBuilder s = new StringBuilder("time_ms");
        for (Sample.S name : Sample.S.values()) s.append(',').append(name.name().toLowerCase(Locale.ROOT));
        return s.toString();
    }

    public static String line(Sample sample) {
        StringBuilder s = new StringBuilder().append(sample.timeMs);
        for (Sample.S name : Sample.S.values()) {
            double v = sample.get(name);
            s.append(',');
            if (!Double.isNaN(v)) s.append(number(v));
        }
        return s.toString();
    }

    static String number(double v) {
        if (Double.isNaN(v)) return "";
        if (v == Math.rint(v)) return Long.toString((long) v);
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
