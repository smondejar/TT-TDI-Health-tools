package uk.ttdiag;

import java.util.Arrays;
import java.util.List;

/**
 * How one drive was spent, for the carbon score: seconds with the engine
 * running, running cold and idling. No Android classes.
 */
public final class DriveStats {
    private static final double RUNNING_RPM = 400, IDLE_RPM = 950, WARM_C = 80;
    private static final long GAP_MS = 8000;

    private long previous = Long.MIN_VALUE;
    private double run, temp, cold, idle;      // temp = running with the coolant known

    public void add(Sample s) {
        boolean gap = previous == Long.MIN_VALUE || s.timeMs - previous > GAP_MS;
        double step = gap ? 0 : (s.timeMs - previous) / 1000.0;
        previous = s.timeMs;
        double rpm = s.get(Sample.S.RPM);
        if (!(rpm >= RUNNING_RPM)) return;
        run += step;
        double coolant = s.get(Sample.S.COOLANT_C);
        if (!Double.isNaN(coolant)) {
            temp += step;
            if (coolant < WARM_C) cold += step;
        }
        // standing with the foot off; older recordings have no road speed
        if (rpm < IDLE_RPM && !(s.get(Sample.S.SPEED_KMH) >= 3) && !(s.get(Sample.S.PEDAL_PCT) >= 18)) {
            idle += step;
        }
    }

    /** Lines for the drive summary. */
    public String summary() {
        return "run_s=" + Math.round(run) + "\ntemp_s=" + Math.round(temp)
                + "\ncold_s=" + Math.round(cold) + "\nidle_s=" + Math.round(idle) + "\n";
    }

    /** From a drive recorded before these were kept. Damaged lines are skipped. */
    public static DriveStats fromCsv(String text) {
        DriveStats stats = new DriveStats();
        String[] lines = text.split("\n");
        List<String> names = Arrays.asList(lines[0].trim().split(","));
        Sample.S[] wanted = { Sample.S.RPM, Sample.S.COOLANT_C, Sample.S.PEDAL_PCT, Sample.S.SPEED_KMH };
        int time = names.indexOf("time_ms");
        for (int i = 1; i < lines.length && time >= 0; i++) {
            String[] cells = lines[i].trim().split(",", -1);
            if (cells.length != names.size()) continue;
            try {
                Sample s = new Sample(Long.parseLong(cells[time]));
                for (Sample.S name : wanted) {
                    int at = names.indexOf(name.name().toLowerCase(java.util.Locale.ROOT));
                    if (at >= 0 && !cells[at].isEmpty()) s.set(name, Double.parseDouble(cells[at]));
                }
                stats.add(s);
            } catch (NumberFormatException ignored) {
            }
        }
        return stats;
    }
}
