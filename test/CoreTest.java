import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import uk.ttdiag.Dtc;
import uk.ttdiag.Engine;
import uk.ttdiag.EgrStats;
import uk.ttdiag.Health;
import uk.ttdiag.Obd;
import uk.ttdiag.Overview;
import uk.ttdiag.Record;
import uk.ttdiag.RegenHistory;
import uk.ttdiag.RegenWatch;
import uk.ttdiag.Sample;
import uk.ttdiag.Sample.S;

/** Readings, record format, regeneration history and scores. */
public class CoreTest {
    private static int failed;

    private static void check(String name, Object want, Object got) {
        boolean ok = String.valueOf(want).equals(String.valueOf(got));
        if (!ok) failed++;
        System.out.println((ok ? "ok   " : "FAIL ") + name + (ok ? "" : ": wanted " + want + ", got " + got));
    }

    private static String one(Sample s, S name) {
        return String.format(java.util.Locale.ROOT, "%.1f", s.get(name));
    }

    private static Sample egr(long ms, double coolant, double ask, double actual) {
        Sample s = new Sample(ms);
        s.set(S.COOLANT_C, coolant);
        s.set(S.EGR_A_ASK, ask);
        s.set(S.EGR_A_ACT, actual);
        s.set(S.EGR_B_ASK, 20);
        s.set(S.EGR_B_ACT, 20);
        return s;
    }

    private static java.util.Map<String, String> drive(double soot, double ash, int counted, int bad, String codes) {
        return Overview.parse("soot_calc_g=" + soot + "\nash_g=" + ash + "\negr_counted_s=" + counted
                + "\negr_bad_s=" + bad + "\nwarm=1\nstored=" + codes + "\npending=\n");
    }

    private static Sample running(double volts, double map, double coolant, double exhaust) {
        Sample s = new Sample(0);
        s.set(S.RPM, 900);
        s.set(S.BATTERY_V, volts);
        s.set(S.MAP_KPA, map);
        s.set(S.BARO_KPA, 102);
        s.set(S.COOLANT_C, coolant);
        s.set(S.EGT1_C, exhaust);
        return s;
    }

    /** Feeds one sample a second and lists the events with their second. */
    private static String events(RegenWatch w, int from, int to, double temp, double flag, double rpm) {
        StringBuilder out = new StringBuilder();
        for (int t = from; t <= to; t++) {
            Sample s = new Sample(t * 1000L);
            s.set(S.DPF_IN_C, temp);
            s.set(S.REGEN_BYTE, flag);
            s.set(S.RPM, rpm);
            RegenWatch.Event e = w.add(s);
            if (e != RegenWatch.Event.NONE) out.append(e).append('@').append(t).append(' ');
        }
        return out.toString();
    }

    public static void main(String[] args) {
        Sample s = new Sample(5);
        Obd.extract("22114E", "62 11 4E FD E4 \r>", s);
        check("measured soot is signed", "-5.4", one(s, S.SOOT_MEAS_G));
        Obd.extract("221156", "62 11 56 00 02 29 D5 \r>", s);
        check("distance since regen", "141.8", one(s, S.REGEN_DIST_KM));
        Obd.extract("0178", "00B \r0: 41 78 0F 02 C8 02 \r1: 82 02 74 02 18 00 00 \r>", s);
        check("exhaust temperatures", "31.2 24.2", one(s, S.EGT1_C) + " " + one(s, S.EGT2_C));
        Obd.extract("0131", "41 31 12 34 \r>", s);
        check("distance since codes cleared", "4660.0", one(s, S.CODES_DIST_KM));
        Obd.extract("0105", "41 05 7B \r>", s);
        check("coolant", "83.0", one(s, S.COOLANT_C));
        Obd.extract("0105", "NO DATA\r>", s);
        check("no data clears the value", "NaN", one(s, S.COOLANT_C));

        check("two codes", "[P2463, P0401]", Dtc.decode("03", "43 02 24 63 04 01 \r>"));
        check("pending P0299", "[P0299]", Dtc.decode("07", "47 01 02 99 \r>"));
        check("no codes", "[]", Dtc.decode("03", "43 00 \r>"));
        check("no answer", null, Dtc.decode("03", "NO DATA\r>"));

        Sample r = new Sample(7);
        r.set(S.RPM, 882);
        r.set(S.MAF_GS, 11.47);
        check("record line", "7,882,11.47" + ",".repeat(S.values().length - 2), Record.line(r));
        check("header columns", S.values().length + 1, Record.header().split(",").length);

        RegenHistory h = new RegenHistory();
        h.observe(1000, 100);               // regen at 900
        h.observe(1200, 300);
        h.observe(1310, 10);                // regen at 1300
        h.observe(1320, 20);
        check("one interval", "[400.0]", h.intervals());
        check("save and load", h.save(), RegenHistory.load(h.save()).save());
        h.observe(5, 200);                  // codes cleared
        h.observe(50, 5);                   // regen at 45: first of the new series
        check("after clearing", "[400.0, 240.0]", h.intervals());
        check("damaged file", "[]", RegenHistory.load("x y").intervals());

        List<Double> none = Collections.emptyList();
        List<String> ok = Collections.emptyList();
        check("soot 24 g", 80, Health.dpf(24, Double.NaN, none, ok).score);
        check("ash half full", 90, Health.dpf(Double.NaN, 40, none, ok).score);
        check("interval 200 km", 70, Health.dpf(Double.NaN, Double.NaN, Arrays.asList(200.0, 200.0), ok).score);
        check("one interval is not enough", null, Health.dpf(Double.NaN, Double.NaN, Arrays.asList(90.0), ok).score);
        check("code caps", 40, Health.dpf(5, 5, none, Arrays.asList("P2463")).score);
        check("worst part first", "Soot 40.0 g", Health.dpf(40, 10, none, ok).reasons.get(0));
        check("egr needs 300 s", null, Health.egr(299, 0, ok).score);
        check("egr 5 percent", 80, Health.egr(400, 20, ok).score);
        check("egr code", 40, Health.egr(0, 0, Arrays.asList("P0401")).score);

        EgrStats e = new EgrStats();
        for (int t = 0; t <= 20; t++) e.add(egr(t * 1000L, 90, 30, t > 10 ? 40 : 30));
        check("counted after 5 s steady", "16.0 10.0", e.counted() + " " + e.bad());
        e.add(egr(600_000, 90, 30, 40));    // a long gap counts nothing
        check("gap", 16.0, e.counted());
        EgrStats cold = new EgrStats();
        for (int t = 0; t <= 20; t++) cold.add(egr(t * 1000L, 40, 30, 40));
        check("cold engine", 0.0, cold.counted());

        RegenWatch w = new RegenWatch();
        check("hot for 59 s is not enough", "", events(w, 0, 59, 600, 0, 2000));
        check("hot for 60 s starts", "STARTED@60 ", events(w, 60, 70, 600, 0, 2000));
        check("engine off does not finish", "", events(w, 71, 300, 200, 0, 0));
        check("a short cool spell does not finish", "", events(w, 301, 400, 300, 0, 2000)
                + events(w, 401, 410, 600, 0, 2000));
        check("cool for 120 s finishes", "FINISHED@531 ", events(w, 411, 540, 300, 0, 2000));
        check("flag starts after 10 s", "STARTED@10 ", events(new RegenWatch(), 0, 20, 300, 1, 2000));
        check("no temperature, no flag", "", events(new RegenWatch(), 0, 200, Double.NaN, Double.NaN, 2000));
        RegenWatch lost = new RegenWatch();
        events(lost, 0, 70, 600, 0, 2000);
        check("a break in readings says nothing", "false", events(lost, 600, 601, 300, 0, 2000) + lost.active());

        // the brief's example cars
        Overview motorway = Overview.of(Arrays.asList(drive(6, 20, 600, 0, "")), Arrays.asList(500.0, 520.0));
        check("healthy motorway", "95 100 95", motorway.dpf.score + " " + motorway.egr.score + " " + motorway.overall);
        Overview city = Overview.of(Arrays.asList(drive(32, 20, 600, 0, "")), Arrays.asList(150.0, 160.0));
        check("city short trips", "52 Regenerating every 155 km", city.dpf.score + " " + city.dpf.reasons.get(0));
        Overview ash = Overview.of(Arrays.asList(drive(8, 72, 600, 0, "")), none);
        check("high mileage ash", "30 ash 90 % full", ash.dpf.score + " " + ash.dpf.note);
        Overview sticking = Overview.of(Arrays.asList(drive(8, 20, 600, 150, "P0401")), none);
        check("sticking EGR", "42 40 [P0401]",
                Health.egr(600, 150, ok).score + " " + sticking.egr.score + " " + sticking.stored);
        Overview empty = Overview.of(Collections.emptyList(), none);
        check("nothing recorded", "null null null null",
                empty.dpf.score + " " + empty.egr.score + " " + empty.overall + " " + empty.stored);
        Overview unread = Overview.of(Arrays.asList(drive(8, 20, 100, 0, "P2463"), drive(8, 20, 100, 0, "unknown")), none);
        check("codes kept when a later drive could not read them", "[P2463] null", unread.stored + " " + unread.overall);

        Sample volts = new Sample(0);
        Obd.extract("ATRV", "14.7V\r\r>", volts);
        check("adapter voltage", "14.7", one(volts, S.BATTERY_V));
        Obd.extract("ATRV", "?\r>", volts);
        check("no voltage", "NaN", one(volts, S.BATTERY_V));
        Engine engine = new Engine();
        check("nothing read", "[Battery|--|V|, Boost|--|bar|, Coolant|--|°C|, Exhaust|--|°C|]", engine.tiles());
        Sample run = running(14.4, 201, 70, 400);
        check("no warning", false, engine.add(run));
        check("tiles", "[Battery|14.4|V|engine running, Boost|0.99|bar|peak 0.99, "
                + "Coolant|70|°C|warming up, Exhaust|400|°C|idle before off]", engine.tiles());
        engine.add(running(14.4, 96, 85, 200));
        check("peak kept, boost not negative", "Boost|0.00|bar|peak 0.99", engine.tiles().get(1));
        int warnings = 0;
        for (int i = 0; i < 20; i++) if (engine.add(running(11.6, 100, 85, 200))) warnings++;
        check("one battery warning", 1, warnings);
        Engine dip = new Engine();
        for (int i = 0; i < 4; i++) dip.add(running(11.6, 100, 85, 200));
        check("a short dip is ignored", false, dip.add(running(14.2, 100, 85, 200)));

        Sample guess = new Sample(0);
        Obd.extract("22116F", "62 11 6F 00 0C \r>", guess);
        Obd.extract("2210E2", "62 10 E2 FF FE \r>", guess);
        Obd.extract("22116A", "62 11 6A 0C F3 \r>", guess);
        check("candidates", "12.0 -2.0 58.4",
                one(guess, S.P_116F) + " " + one(guess, S.P_10E2) + " " + one(guess, S.T_116A));

        if (failed > 0) {
            System.out.println(failed + " FAILED");
            System.exit(1);
        }
        System.out.println("all core tests passed");
    }
}
