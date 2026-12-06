import uk.ttdiag.Obd;

/** Checks the decoding against replies and values recorded on the car 2026-12-04. */
public class ObdTest {
    private static int failed;

    private static void check(String command, String reply, String... expected) {
        for (Obd.Query q : Obd.QUERIES) {
            if (!q.command.equals(command)) continue;
            String[] got = Obd.decode(q, reply);
            boolean ok = java.util.Arrays.equals(got, expected);
            if (!ok) failed++;
            System.out.println((ok ? "ok   " : "FAIL ") + command + " " + String.join(" | ", got));
            return;
        }
        failed++;
        System.out.println("FAIL no query " + command);
    }

    private static void tiles() {
        String[] values = { "15.91 g", "-5.40 g", "27.3 g", "141.8 km", "772 min", "52 °C", "29 °C",
                "20 % / 19 %", "--", "11.5 g/s", "882 rpm" };
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        for (String v : values) rows.add(new String[] { "", v });
        uk.ttdiag.Overview none = uk.ttdiag.Overview.of(new java.util.ArrayList<>(), new java.util.ArrayList<>());
        String got = uk.ttdiag.Tiles.of(rows, none).toString();
        String want = "[DPF health|--||not enough data, EGR health|--||not enough data, "
                + "Carbon score|--||not enough data, Soot calculated|15.9|g|measured -5.4 g, Oil ash|27.3|g|, "
                + "Since regeneration|142|km|772 min, EGR A|19|%|asked 20 %, EGR B|--|%|asked --]";
        boolean ok = want.equals(got) && uk.ttdiag.Tiles.of(new java.util.ArrayList<>(), none).isEmpty()
                && Obd.QUERIES.length == uk.ttdiag.Tiles.ROWS - 1;
        if (!ok) failed++;
        System.out.println((ok ? "ok   " : "FAIL ") + "tiles " + got);

        // each car tile holds the two readings its title names, with the unit beside the name
        StringBuilder car = new StringBuilder();
        for (uk.ttdiag.Tiles.Pair p : uk.ttdiag.Tiles.car(uk.ttdiag.Tiles.of(rows, none))) {
            car.append(p.title).append(": ").append(p.top.label).append(' ').append(p.top.value)
                    .append(" / ").append(p.bottom.label).append(' ').append(p.bottom.value).append("; ");
        }
        String pairs = "DPF · Ash: DPF health -- / Ash  g 27.3; "
                + "EGR · Carbon: EGR health -- / Carbon score --; "
                + "Soot · Regen: Soot  g 15.9 / Since regen  km 142; "
                + "EGR valves: EGR A  % 19 / EGR B  % --; ";
        boolean paired = pairs.equals(car.toString())
                && uk.ttdiag.Tiles.car(new java.util.ArrayList<>()).isEmpty();
        if (!paired) failed++;
        System.out.println((paired ? "ok   " : "FAIL ") + "car pairs " + car);
    }

    public static void main(String[] args) {
        check("22114F", "62 11 4F 06 32 \r\r>", "15.86 g");
        check("22114E", "62 11 4E FD E4 \r\r>", "-5.40 g");
        check("22178C", "62 17 8C 01 11 \r\r>", "27.3 g");
        check("221156", "62 11 56 00 02 29 D5 \r\r>", "141.8 km");
        check("22115E", "62 11 5E 00 00 B4 CA \r\r>", "771 min");
        check("2211B2", "62 11 B2 0B 8A \r\r>", "22 °C");
        check("0169", "009 \r0: 41 69 3F 32 31 7E \r1: 36 36 80 00 00 00 00 \r\r>",
                "20 % / 19 %", "21 % / 21 %");
        check("0110", "41 10 04 7B \r\r>", "11.5 g/s");
        check("010C", "41 0C 0D C8 \r\r>", "882 rpm");
        check("22114F", "NO DATA\r\r>", "--");
        check("22114F", "7F 22 31 \r\r>", "--");
        tiles();
        if (failed > 0) {
            System.out.println(failed + " FAILED");
            System.exit(1);
        }
        System.out.println("all decoding tests passed");
    }
}
