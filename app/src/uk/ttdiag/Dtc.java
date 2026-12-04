package uk.ttdiag;

import java.util.ArrayList;
import java.util.List;

/** Reading (never clearing) fault codes: mode 03 stored, mode 07 pending. */
public final class Dtc {
    private Dtc() {
    }

    /** The codes in the reply; empty if there are none, null if there was no answer. */
    public static List<String> decode(String mode, String reply) {
        String hex = Obd.payload(reply);
        String marker = "03".equals(mode) ? "43" : "47";
        if (!hex.startsWith(marker) || hex.length() < 4) return null;
        List<String> codes = new ArrayList<>();
        try {
            int count = Integer.parseInt(hex.substring(2, 4), 16);
            for (int i = 0; i < count && 8 + 4 * i <= hex.length(); i++) {
                int v = Integer.parseInt(hex.substring(4 + 4 * i, 8 + 4 * i), 16);
                codes.add("PCBU".charAt(v >> 14) + String.valueOf(v >> 12 & 3)
                        + String.format("%03X", v & 0xFFF));
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return codes;
    }
}
