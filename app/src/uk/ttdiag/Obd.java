package uk.ttdiag;

import java.util.ArrayList;
import java.util.List;

/**
 * Parsing and decoding of ELM327 replies. No Android classes, so it can be
 * tested on a computer. Everything here is read-only: standard OBD "current
 * data" (mode 01) and UDS ReadDataByIdentifier (22) to the engine computer.
 *
 * VW identifiers and formulas from github.com/blizniukp/WIFI_kit_32_dpf (MIT),
 * checked against OBDeleven on the owner's 04L906021ED engine.
 */
public final class Obd {
    /** Adapter set-up. The engine must be contacted (0100) before the
     *  physical addressing is set, or this adapter answers NODATA. */
    public static final String[] SETUP = { "ATZ", "ATE0", "ATL0", "ATH0", "ATS1", "ATSP6" };
    public static final String CONTACT = "0100";
    public static final String[] ADDRESS = { "ATSH7E0", "ATCRA7E8", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATAL" };

    /** One request and the rows it fills. */
    public static final class Query {
        public final String command;
        public final String[] labels;

        Query(String command, String... labels) {
            this.command = command;
            this.labels = labels;
        }
    }

    public static final Query[] QUERIES = {
        new Query("22114F", "Soot calculated"),
        new Query("22114E", "Soot measured"),
        new Query("22178C", "Oil ash"),
        new Query("221156", "Since regeneration"),
        new Query("22115E", "Time since regeneration"),
        new Query("2211B2", "Temp before DPF"),
        new Query("2210F9", "Temp after DPF"),
        new Query("0169", "EGR A  asked / actual", "EGR B  asked / actual"),
        new Query("0110", "Air mass"),
        new Query("010C", "Engine speed"),
    };

    private Obd() {
    }

    /** Read every round. */
    public static final String[] FAST = { "010C", "0110", "010B", "0149", "0169", "018B", "2211B2",
        "0104", "010D", "0134" };
    /** Read, and nothing else, while the driver pulls hard during a breathing test. */
    public static final String[] BURST = { "010C", "0110", "0149", "0169", "010D", "22103C" };
    /** Pressure and sensor voltage candidates: read every other round, not in the slow rounds. */
    public static final String[] CANDIDATES = { "2210E2", "22116F", "2214F5", "22162F", "22103C", "22158F" };
    /** Read about every 30 s. */
    public static final String[] SLOW = {
        "22114F", "22114E", "22178C", "221156", "22115E", "2210F9",
        "0105", "010F", "0133", "0178", "0131", "ATRV",
        "221064", "2211D0", "2211E9", "221644", "0167", "0177",
    };

    /** Puts the numbers of one reply into the sample; NaN if there was no value. */
    public static void extract(String command, String reply, Sample into) {
        if ("ATRV".equals(command)) {      // the adapter's own voltage reading, e.g. "14.7V"
            into.set(Sample.S.BATTERY_V, volts(reply));
            return;
        }
        int[] d = data(command, reply);
        switch (command) {
        case "010C": into.set(Sample.S.RPM, word(d, 0) / 4.0); break;
        case "0110": into.set(Sample.S.MAF_GS, word(d, 0) / 100.0); break;
        case "010B": into.set(Sample.S.MAP_KPA, one(d, 0)); break;
        case "0149": into.set(Sample.S.PEDAL_PCT, percent(one(d, 0))); break;
        case "0169":
            into.set(Sample.S.EGR_A_ASK, percent(one(d, 1)));
            into.set(Sample.S.EGR_A_ACT, percent(one(d, 2)));
            into.set(Sample.S.EGR_B_ASK, percent(one(d, 4)));
            into.set(Sample.S.EGR_B_ACT, percent(one(d, 5)));
            break;
        case "22114F": into.set(Sample.S.SOOT_CALC_G, signed(d) / 100.0); break;
        case "22114E": into.set(Sample.S.SOOT_MEAS_G, signed(d) / 100.0); break;
        case "22178C": into.set(Sample.S.ASH_G, word(d, 0) / 10.0); break;
        case "221156": into.set(Sample.S.REGEN_DIST_KM, (word(d, 0) * 65536 + word(d, 2)) / 1000.0); break;
        case "22115E": into.set(Sample.S.REGEN_TIME_MIN, (word(d, 0) * 65536 + word(d, 2)) / 60.0); break;
        case "2211B2": into.set(Sample.S.DPF_IN_C, (word(d, 0) - 2731) / 10.0); break;
        case "2210F9": into.set(Sample.S.DPF_OUT_C, (word(d, 0) - 2731) / 10.0); break;
        case "0105": into.set(Sample.S.COOLANT_C, one(d, 0) - 40); break;
        case "010F": into.set(Sample.S.INTAKE_C, one(d, 0) - 40); break;
        case "0133": into.set(Sample.S.BARO_KPA, one(d, 0)); break;
        case "0178":
            into.set(Sample.S.EGT1_C, word(d, 1) / 10.0 - 40);
            into.set(Sample.S.EGT2_C, word(d, 3) / 10.0 - 40);
            into.set(Sample.S.EGT3_C, word(d, 5) / 10.0 - 40);
            into.set(Sample.S.EGT4_C, word(d, 7) / 10.0 - 40);
            break;
        case "018B": into.set(Sample.S.REGEN_BYTE, one(d, 1)); break;   // recorded, not interpreted
        case "0131": into.set(Sample.S.CODES_DIST_KM, word(d, 0)); break;
        case "0104": into.set(Sample.S.LOAD_PCT, percent(one(d, 0))); break;
        case "010D": into.set(Sample.S.SPEED_KMH, one(d, 0)); break;
        case "0134":
            into.set(Sample.S.LAMBDA, word(d, 0) / 32768.0);
            into.set(Sample.S.O2_MA, word(d, 2) / 256.0 - 128);
            break;
        case "0167":    // the first byte says which sensors are fitted
            into.set(Sample.S.ECT1_C, fitted(d, 0, 1) - 40);
            into.set(Sample.S.ECT2_C, fitted(d, 1, 2) - 40);
            break;
        case "0177":
            into.set(Sample.S.CACT1_C, fitted(d, 0, 1) - 40);
            into.set(Sample.S.CACT2_C, fitted(d, 1, 2) - 40);
            break;
        case "2210E2": into.set(Sample.S.P_10E2, signed(d)); break;
        case "22116F": into.set(Sample.S.P_116F, signed(d)); break;
        case "2214F5": into.set(Sample.S.P_14F5, signed(d)); break;
        case "22162F": into.set(Sample.S.P_162F, signed(d)); break;
        case "22103C": into.set(Sample.S.V_103C, word(d, 0)); break;
        case "22158F": into.set(Sample.S.V_158F, word(d, 0)); break;
        case "221064": into.set(Sample.S.T_1064, (word(d, 0) - 2731) / 10.0); break;
        case "2211D0": into.set(Sample.S.T_11D0, (word(d, 0) - 2731) / 10.0); break;
        case "2211E9": into.set(Sample.S.T_11E9, (word(d, 0) - 2731) / 10.0); break;
        case "221644": into.set(Sample.S.T_1644, (word(d, 0) - 2731) / 10.0); break;
        default: break;
        }
    }

    private static double volts(String reply) {
        String text = reply.replace(">", "").trim();
        if (!text.endsWith("V")) return Double.NaN;
        try {
            return Double.parseDouble(text.substring(0, text.length() - 1));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static double one(int[] d, int at) {
        return d != null && d.length > at ? d[at] : Double.NaN;
    }

    /** The byte at a place, if the bit of the first byte says that sensor exists. */
    private static double fitted(int[] d, int bit, int at) {
        return d != null && d.length > 0 && (d[0] & 1 << bit) != 0 ? one(d, at) : Double.NaN;
    }

    private static double word(int[] d, int at) {
        return one(d, at) * 256 + one(d, at + 1);
    }

    private static double signed(int[] d) {
        double v = word(d, 0);
        return v >= 32768 ? v - 65536 : v;
    }

    /** The response bytes of a reply as one hex string, single or multi frame. */
    public static String payload(String reply) {
        List<String> lines = new ArrayList<>();
        boolean multi = false;
        for (String line : reply.replace(">", "").split("[\r\n]+")) {
            if (line.trim().isEmpty()) continue;
            lines.add(line.trim());
            if (line.indexOf(':') >= 0) multi = true;
        }
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            if (multi) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;          // the length line
                line = line.substring(colon + 1);
            }
            out.append(line.replace(" ", ""));
        }
        return out.toString().toUpperCase(java.util.Locale.ROOT);
    }

    /** The data bytes after the positive-response marker, or null. */
    public static int[] data(String command, String reply) {
        String marker = command.startsWith("22") ? "62" + command.substring(2) : "41" + command.substring(2);
        String hex = payload(reply);
        int at = hex.indexOf(marker);
        if (at < 0) return null;
        String rest = hex.substring(at + marker.length());
        int[] bytes = new int[rest.length() / 2];
        try {
            for (int i = 0; i < bytes.length; i++) bytes[i] = Integer.parseInt(rest.substring(2 * i, 2 * i + 2), 16);
        } catch (NumberFormatException e) {
            return null;
        }
        return bytes;
    }

    /** One text per label of the query; "--" when the engine gave no value. */
    public static String[] decode(Query q, String reply) {
        String[] out = new String[q.labels.length];
        for (int i = 0; i < out.length; i++) out[i] = "--";
        int[] d = data(q.command, reply);
        if (d == null) return out;
        switch (q.command) {
        case "22114F":
        case "22114E":
            if (d.length >= 2) out[0] = fmt("%.2f g", (short) (d[0] << 8 | d[1]) / 100.0);
            break;
        case "22178C":
            if (d.length >= 2) out[0] = fmt("%.1f g", (d[0] << 8 | d[1]) / 10.0);
            break;
        case "221156":
            if (d.length >= 4) out[0] = fmt("%.1f km", u32(d) / 1000.0);
            break;
        case "22115E":
            if (d.length >= 4) out[0] = fmt("%.0f min", u32(d) / 60.0);
            break;
        case "2211B2":
        case "2210F9":
            if (d.length >= 2) out[0] = fmt("%.0f °C", ((d[0] << 8 | d[1]) - 2731) / 10.0);
            break;
        case "0169":
            // A: support bits; then commanded, actual, error for EGR A and for EGR B
            if (d.length >= 7) {
                out[0] = fmt("%.0f %% / %.0f %%", percent(d[1]), percent(d[2]));
                out[1] = fmt("%.0f %% / %.0f %%", percent(d[4]), percent(d[5]));
            }
            break;
        case "0110":
            if (d.length >= 2) out[0] = fmt("%.1f g/s", (d[0] << 8 | d[1]) / 100.0);
            break;
        case "010C":
            if (d.length >= 2) out[0] = fmt("%.0f rpm", (d[0] << 8 | d[1]) / 4.0);
            break;
        default:
            break;
        }
        return out;
    }

    private static long u32(int[] d) {
        return (long) d[0] << 24 | d[1] << 16 | d[2] << 8 | d[3];
    }

    private static double percent(double v) {
        return v * 100.0 / 255.0;
    }

    private static String fmt(String pattern, Object... args) {
        return String.format(java.util.Locale.UK, pattern, args);
    }
}
