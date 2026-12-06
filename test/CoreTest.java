import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import uk.ttdiag.Breath;
import uk.ttdiag.DriveStats;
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

    /** The readings added for the intake: load, speed, oxygen, coolant and charge cooler. */
    private static void extra() {
        Sample s = new Sample(0);
        Obd.extract("0104", "41 04 80 \r>", s);
        Obd.extract("010D", "41 0D 58 \r>", s);
        Obd.extract("0134", "41 34 80 00 81 00 \r>", s);
        Obd.extract("0167", "41 67 03 7B 50 \r>", s);
        check("load and speed", "50.2 88.0", one(s, S.LOAD_PCT) + " " + one(s, S.SPEED_KMH));
        check("oxygen sensor", "1.0 1.0", one(s, S.LAMBDA) + " " + one(s, S.O2_MA));
        check("coolant sensors", "83.0 40.0", one(s, S.ECT1_C) + " " + one(s, S.ECT2_C));
        Obd.extract("0177", "41 77 01 50 00 00 00 \r>", s);
        check("only the charge sensors fitted", "40.0 NaN", one(s, S.CACT1_C) + " " + one(s, S.CACT2_C));
        Obd.extract("0177", "NO DATA\r>", s);
        check("no charge sensors", "NaN", one(s, S.CACT1_C));
    }

    /** One moment of a hard pull: warm engine, EGR shut, 40 C after the cooler. */
    private static Sample pull(long ms, double rpm, double pedal, double egr, double map) {
        Sample s = new Sample(ms);
        s.set(S.COOLANT_C, 90);
        s.set(S.RPM, rpm);
        s.set(S.PEDAL_PCT, pedal);
        s.set(S.EGR_A_ASK, egr);
        s.set(S.EGR_A_ACT, egr);
        s.set(S.EGR_B_ASK, 0);
        s.set(S.EGR_B_ACT, 0);
        s.set(S.MAP_KPA, map);
        s.set(S.MAF_GS, rpm / 30000 * 1100);     // 1100 mg each intake stroke
        s.set(S.V_103C, map * 10);
        s.set(S.CACT1_C, 95);
        s.set(S.CACT2_C, 40);
        s.set(S.INTAKE_C, 20);
        s.set(S.SPEED_KMH, rpm * 0.025);
        return s;
    }

    /** Four samples up the rev range, then the foot comes off. */
    private static Breath.Outcome run(Breath b, double egr, double map) {
        Breath.Outcome last = null;
        int t = 0;
        for (double rpm : new double[] { 2100, 2500, 2900, 3300 }) {
            Breath.Outcome o = b.add(pull(t++ * 600, rpm, 70, egr, map));
            if (o != null) last = o;
        }
        Breath.Outcome o = b.add(pull(t * 600, 3000, 15, egr, map));
        return o != null ? o : last;
    }

    private static void breathing() {
        check("efficiency", "91.4", String.format(java.util.Locale.ROOT, "%.1f",
                Breath.efficiency(110, 3000, 220, 40)));

        Breath b = new Breath();
        check("not armed, nothing happens", null, run(b, 0, 220));
        b.arm();
        check("hard pull wanted", "true false false", Breath.hard(pull(0, 2500, 70, 0, 220)) + " "
                + Breath.hard(pull(0, 900, 70, 0, 220)) + " " + Breath.hard(pull(0, 2500, 15, 0, 220)));
        Breath.Outcome good = run(b, 0, 220);
        check("captured", "4 2100 3300 CACT 25.0 false", good.result.samples + " " + good.result.rpmLow + " "
                + good.result.rpmHigh + " " + good.result.source + " "
                + String.format(java.util.Locale.ROOT, "%.1f", good.result.speedPer1000) + " " + b.armed());
        check("median efficiency", "91.4", String.format(java.util.Locale.ROOT, "%.1f", good.result.efficiency));

        b.arm();
        check("EGR open", "the EGR stayed open true", run(b, 12, 220).problem + " " + b.armed());
        check("no pressure reading", "readings were missing", run(b, 0, Double.NaN).problem);
        Sample cold = pull(0, 2500, 70, 0, 220);
        cold.set(S.COOLANT_C, 60);
        b.add(cold);
        check("cold engine", "the engine is not warm yet", b.add(pull(600, 2500, 10, 0, 220)).problem);
        b.add(pull(10_000, 2500, 70, 0, 220));
        check("too short", "the pull was too short", b.add(pull(10_600, 2500, 10, 0, 220)).problem);
        b.add(pull(20_000, 1700, 70, 0, 220));
        check("below the rev range says nothing", null, b.add(pull(20_600, 1700, 10, 0, 220)));
        b.add(pull(30_000, 2200, 70, 0, 220));
        b.add(pull(30_600, 2700, 70, 0, 220));
        b.add(pull(31_200, 3200, 70, 0, 220));
        check("done as soon as the revs pass the top", false, b.add(pull(31_800, 3700, 70, 0, 220)).result == null);

        List<Breath.Result> saved = Breath.load(good.result.line() + "\nrubbish\n" + good.result.line() + "\n");
        check("save and load", "2 " + good.result.line(), saved.size() + " " + saved.get(1).line());
        check("first is the baseline", "baseline", Breath.change(saved, 0));
        check("same as the first", "+0.0 % from the first", Breath.change(saved, 1));
        Breath.Result other = Breath.load("1,80.00,4,2100,3300,220,100,40,CACT,36.00").get(0);
        check("another gear is not compared", "baseline", Breath.change(Arrays.asList(saved.get(0), other), 1));
    }

    /** One drive summary: seconds running, cold and idling, and whether it warmed up. */
    private static java.util.Map<String, String> trip(int run, int cold, int idle, int warm) {
        return Overview.parse("run_s=" + run + "\ntemp_s=" + run + "\ncold_s=" + cold + "\nidle_s=" + idle
                + "\nwarm=" + warm + "\n");
    }

    private static void carbon() {
        DriveStats d = new DriveStats();
        for (int t = 0; t <= 30; t++) {
            Sample s = new Sample(t * 1000L);
            s.set(S.RPM, t <= 10 ? 800 : 2000);
            s.set(S.SPEED_KMH, t <= 10 ? 0 : 60);
            s.set(S.COOLANT_C, t <= 20 ? 60 : 90);
            d.add(s);
        }
        d.add(new Sample(600_000));    // engine off after a long gap
        check("drive seconds", "run_s=30\ntemp_s=30\ncold_s=20\nidle_s=10\n", d.summary());
        check("the same from a recorded file", "run_s=2\ntemp_s=2\ncold_s=2\nidle_s=2\n",
                DriveStats.fromCsv("time_ms,rpm,coolant_c,pedal_pct\n0,800,50,14\n1000,800,50,14\n"
                        + "2000,800,50,14\nbroken\n").summary());

        List<Double> none = Collections.emptyList();
        java.util.Map<String, String> motorway = trip(1800, 240, 100, 1), city = trip(600, 600, 240, 0);
        Health.Result good = Health.carbon(Arrays.asList(motorway, motorway, motorway), none);
        check("long warm drives", 100, good.score);
        Health.Result bad = Health.carbon(Arrays.asList(city, city, city, city, city), none);
        check("short cold trips", "11 Engine cold 100 % of the time", bad.score + " " + bad.reasons.get(0));
        check("regeneration spacing counts", 97,
                Health.carbon(Arrays.asList(motorway, motorway, motorway), Arrays.asList(200.0, 200.0)).score);
        Health.Result few = Health.carbon(Arrays.asList(motorway, motorway, trip(60, 60, 60, 0)), none);
        check("three real drives needed", "null Needs 3 drives and 30 minutes: 2 and 60 so far",
                few.score + " " + few.reasons.get(0));
        check("summaries without the seconds are skipped", null,
                Health.carbon(Arrays.asList(drive(8, 20, 600, 0, "")), none).score);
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
        check("nothing read", "[Battery|--|V|, Boost|--|bar|, Coolant|--|°C|, Exhaust|--|°C|, Filter pressure|--|hPa|]", engine.tiles());
        Sample run = running(14.4, 201, 70, 400);
        check("no warning", false, engine.add(run));
        check("tiles", "[Battery|14.4|V|engine running, Boost|0.99|bar|peak 0.99, "
                + "Coolant|70|°C|warming up, Exhaust|400|°C|idle before off, Filter pressure|--|hPa|]", engine.tiles());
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
        Obd.extract("22162F", "62 16 2F FF FF \r>", guess);
        Obd.extract("22103C", "62 10 3C 04 3B \r>", guess);
        Obd.extract("2211D0", "62 11 D0 0C F3 \r>", guess);
        check("candidates", "12.0 -1.0 1083.0 58.4", one(guess, S.P_116F) + " " + one(guess, S.P_162F)
                + " " + one(guess, S.V_103C) + " " + one(guess, S.T_11D0));
        for (String command : Obd.CANDIDATES) {
            Sample filled = new Sample(0);
            Obd.extract(command, "62 " + command.substring(2, 4) + " " + command.substring(4) + " 00 01 \r>", filled);
            long set = Arrays.stream(S.values()).filter(n -> !Double.isNaN(filled.get(n))).count();
            check("candidate " + command + " is stored", 1L, set);
        }

        extra();
        breathing();
        carbon();

        if (failed > 0) {
            System.out.println(failed + " FAILED");
            System.exit(1);
        }
        System.out.println("all core tests passed");
    }
}
