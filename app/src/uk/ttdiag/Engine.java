package uk.ttdiag;

import java.util.ArrayList;
import java.util.List;

/**
 * Battery, boost, warm-up and turbo cool-down for one connection. Every limit
 * here is a guess, not a VW figure. No Android classes.
 */
public final class Engine {
    private static final double RUNNING_RPM = 400;
    // The car's smart alternator lets the voltage sag while driving, so the
    // running limit is low.
    private static final double LOW_OFF_V = 12.0, LOW_RUNNING_V = 11.8;
    private static final double COLD_C = 60, WARM_C = 80, HOT_EXHAUST_C = 350;
    private static final int LOW_SAMPLES = 5;

    private Sample last = new Sample(0);
    private double peak = Double.NaN;
    private int low;
    private boolean warned;

    /** True once per connection, when the battery has stayed low for several rounds. */
    public boolean add(Sample s) {
        last = s;
        double boost = boost();
        if (!Double.isNaN(boost) && !(boost <= peak)) peak = boost;
        low = batteryLow() ? low + 1 : 0;
        if (warned || low < LOW_SAMPLES) return false;
        warned = true;
        return true;
    }

    private boolean batteryLow() {
        double v = last.get(Sample.S.BATTERY_V);
        return v < (last.get(Sample.S.RPM) >= RUNNING_RPM ? LOW_RUNNING_V : LOW_OFF_V);
    }

    /** Pressure above the surrounding air, in bar. */
    private double boost() {
        double bar = (last.intakeKpa() - last.get(Sample.S.BARO_KPA)) / 100;
        return Double.isNaN(bar) ? bar : Math.max(0, bar);
    }

    /** The tiles: battery, boost, warm-up, turbo, filter pressure. */
    public List<Tiles.Tile> tiles() {
        List<Tiles.Tile> tiles = new ArrayList<>();

        double volts = last.get(Sample.S.BATTERY_V);
        boolean running = last.get(Sample.S.RPM) >= RUNNING_RPM;
        tiles.add(new Tiles.Tile("Battery", number(volts, "%.1f"), "V",
                Double.isNaN(volts) ? "" : batteryLow() ? "LOW" : running ? "engine running" : "engine off",
                batteryLow() ? Tiles.AMBER : Tiles.INK));

        tiles.add(new Tiles.Tile("Boost", number(boost(), "%.2f"), "bar",
                Double.isNaN(peak) ? "" : "peak " + number(peak, "%.2f"), Tiles.BLUE));

        double coolant = last.get(Sample.S.COOLANT_C);
        String warmth = Double.isNaN(coolant) ? "" : coolant < COLD_C ? "cold: go gently"
                : coolant < WARM_C ? "warming up" : "warm";
        tiles.add(new Tiles.Tile("Coolant", number(coolant, "%.0f"), "°C", warmth,
                Double.isNaN(coolant) ? Tiles.INK : coolant < COLD_C ? Tiles.BLUE
                        : coolant < WARM_C ? Tiles.AMBER : Tiles.GREEN));

        double exhaust = last.get(Sample.S.EGT1_C);
        boolean hot = exhaust >= HOT_EXHAUST_C;
        tiles.add(new Tiles.Tile("Exhaust", number(exhaust, "%.0f"), "°C",
                Double.isNaN(exhaust) ? "" : hot ? "idle before off" : "ok to switch off",
                hot ? Tiles.AMBER : Tiles.INK));

        double filter = last.get(Sample.S.P_162F);
        tiles.add(new Tiles.Tile("Filter pressure", number(filter, "%.0f"), "hPa",
                Double.isNaN(filter) ? "" : "unconfirmed", Tiles.INK));
        return tiles;
    }

    private static String number(double v, String pattern) {
        return Double.isNaN(v) ? "--" : String.format(java.util.Locale.UK, pattern, v);
    }
}
