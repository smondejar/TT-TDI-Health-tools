package uk.ttdiag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Turns the rows read from the car into the eight tiles on screen. No Android classes. */
public final class Tiles {
    public static final int INK = 0xFFF2F5F8;
    public static final int MUTE = 0xFFA6B3C0;
    public static final int AMBER = 0xFFFFB300;
    public static final int BLUE = 0xFF5AB0FF;
    public static final int TILE = 0xFF1A222C;
    public static final int BACK = 0xFF0F141A;
    public static final int GREEN = 0xFF4CD07D;
    public static final int RED = 0xFFFF6B6B;

    /** Green 80-100, amber 50-79, red below; grey when there is no score. */
    public static int colour(Integer score) {
        if (score == null) return MUTE;
        return score >= 80 ? GREEN : score >= 50 ? AMBER : RED;
    }

    private static Tile score(String label, Health.Result r) {
        return new Tile(label, r.score == null ? "--" : String.valueOf(r.score), "", r.note, colour(r.score));
    }

    /** Row numbers, in the order of Obd.QUERIES. */
    public static final int SOOT = 0, MEASURED = 1, ASH = 2, DISTANCE = 3, TIME = 4,
            BEFORE = 5, AFTER = 6, EGR_A = 7, EGR_B = 8, AIR = 9, RPM = 10, ROWS = 11;

    public static final class Tile {
        public final String label, value, unit, note;
        public final int colour;

        Tile(String label, String value, String unit, String note, int colour) {
            this.label = label;
            this.value = value;
            this.unit = unit;
            this.note = note;
            this.colour = colour;
        }

        @Override
        public String toString() {
            return label + "|" + value + "|" + unit + "|" + note;
        }
    }

    private Tiles() {
    }

    /** The number at the front of "15.86 g", with the given decimals; "--" if none. */
    public static String number(String text, int decimals) {
        try {
            return String.format(Locale.UK, "%." + decimals + "f", Double.parseDouble(text.split(" ")[0]));
        } catch (NumberFormatException e) {
            return "--";
        }
    }

    /** Asked and actual from "20 % / 19 %"; "--" for both if there is no value. */
    public static String[] egr(String text) {
        String[] parts = text.split(" / ");
        if (parts.length != 2) return new String[] { "--", "--" };
        return new String[] { number(parts[0], 0), number(parts[1], 0) };
    }

    private static String with(String value, String unit) {
        return "--".equals(value) ? value : value + " " + unit;
    }

    /** The eight car tiles: health on the top row, live values below. */
    public static List<Tile> of(List<String[]> rows, Overview health) {
        List<Tile> tiles = new ArrayList<>();
        if (rows.size() < ROWS) return tiles;
        String[] v = new String[ROWS];
        for (int i = 0; i < ROWS; i++) v[i] = rows.get(i)[1];
        String[] a = egr(v[EGR_A]);
        String[] b = egr(v[EGR_B]);
        tiles.add(score("DPF health", health.dpf));
        tiles.add(score("EGR health", health.egr));
        // the comparison itself is not built yet: show what has been collected
        tiles.add(new Tile("Intake trend", String.valueOf(health.warmDrives), "", "warm drives", MUTE));
        tiles.add(new Tile("Soot calculated", number(v[SOOT], 1), "g",
                "measured " + with(number(v[MEASURED], 1), "g"), INK));
        tiles.add(new Tile("Oil ash", number(v[ASH], 1), "g", "", INK));
        tiles.add(new Tile("Since regeneration", number(v[DISTANCE], 0), "km", with(number(v[TIME], 0), "min"), INK));
        tiles.add(new Tile("EGR A", a[1], "%", "asked " + with(a[0], "%"), BLUE));
        tiles.add(new Tile("EGR B", b[1], "%", "asked " + with(b[0], "%"), BLUE));
        return tiles;
    }
}
