package uk.ttdiag;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * One CSV per drive plus a small summary beside it, and the regeneration
 * history, all in the app's private storage. The summary is rewritten as the
 * drive goes, so it survives the app being killed.
 */
final class Store {
    private static final long LIMIT_BYTES = 200L * 1024 * 1024;
    private static final long SUMMARY_EVERY_MS = 30_000;

    private final File drives, regenFile;
    private final RegenHistory regen;
    private Writer log;
    private File logFile;
    private EgrStats egr;
    private DriveStats driving;
    private Sample first, last;
    private List<String> stored, pending;
    private long summaryAt;
    private boolean warm;

    Store(Context c) {
        drives = new File(c.getFilesDir(), "drives");
        drives.mkdirs();
        regenFile = new File(c.getFilesDir(), "regen.txt");
        regen = RegenHistory.load(read(regenFile));
    }

    synchronized void add(Sample sample, List<String> storedCodes, List<String> pendingCodes) throws IOException {
        if (log == null) {
            if (Double.isNaN(sample.get(Sample.S.RPM))) return;
            prune();
            String name = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date(sample.timeMs));
            logFile = new File(drives, name + ".csv");
            log = new FileWriter(logFile, true);
            log.write(Record.header() + "\n");
            egr = new EgrStats();
            driving = new DriveStats();
            first = sample;
            summaryAt = 0;
            warm = false;
        }
        last = sample;
        stored = storedCodes;
        pending = pendingCodes;
        log.write(Record.line(sample) + "\n");
        log.flush();
        egr.add(sample);
        driving.add(sample);
        warm |= sample.get(Sample.S.COOLANT_C) >= 80;
        regen.observe(sample.get(Sample.S.CODES_DIST_KM), sample.get(Sample.S.REGEN_DIST_KM));
        if (sample.timeMs >= summaryAt) {
            summaryAt = sample.timeMs + SUMMARY_EVERY_MS;
            save();
        }
    }

    synchronized void finish() {
        if (log == null) return;
        try {
            save();
            log.close();
        } catch (IOException ignored) {
        }
        log = null;
    }

    private void save() throws IOException {
        write(regenFile, regen.save());
        String summary = "start_ms=" + first.timeMs + "\nend_ms=" + last.timeMs
                + "\negr_counted_s=" + Record.number(egr.counted())
                + "\negr_bad_s=" + Record.number(egr.bad())
                + "\nwarm=" + (warm ? 1 : 0) + "\n" + driving.summary().trim()
                + "\ncodes_dist_km=" + Record.number(last.get(Sample.S.CODES_DIST_KM))
                + "\nsoot_calc_g=" + Record.number(last.get(Sample.S.SOOT_CALC_G))
                + "\nash_g=" + Record.number(last.get(Sample.S.ASH_G))
                + "\nstored=" + codes(stored) + "\npending=" + codes(pending) + "\n";
        write(new File(drives, logFile.getName().replace(".csv", ".sum")), summary);
    }

    private static String codes(List<String> list) {
        return list == null ? "unknown" : String.join(" ", list);
    }

    /** Never leaves a half-written file behind. */
    private static void write(File f, String text) throws IOException {
        File part = new File(f.getPath() + ".part");
        Files.write(part.toPath(), text.getBytes(StandardCharsets.UTF_8));
        Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE);
    }

    /** The summaries of all drives, oldest first. */
    static List<Map<String, String>> drives(Context c) {
        File[] files = new File(c.getFilesDir(), "drives").listFiles((d, n) -> n.endsWith(".sum"));
        List<Map<String, String>> result = new ArrayList<>();
        if (files == null) return result;
        Arrays.sort(files);
        for (File f : files) result.add(withDriving(f));
        return result;
    }

    /** Adds the carbon score's seconds, once, to a summary written before they were kept. */
    private static Map<String, String> withDriving(File summary) {
        String text = read(summary);
        Map<String, String> drive = Overview.parse(text);
        File log = new File(summary.getPath().replace(".sum", ".csv"));
        if (drive.containsKey("run_s") || text.isEmpty() || !log.exists()) return drive;
        text += DriveStats.fromCsv(read(log)).summary();
        try {
            write(summary, text);
        } catch (IOException ignored) {
        }
        return Overview.parse(text);
    }

    static Overview overview(Context c) {
        return Overview.of(drives(c), RegenHistory.load(read(new File(c.getFilesDir(), "regen.txt"))).intervals());
    }

    private static File breathFile(Context c) {
        return new File(c.getFilesDir(), "breathing.txt");
    }

    /** The captured breathing tests, oldest first. */
    static List<Breath.Result> breaths(Context c) {
        return Breath.load(read(breathFile(c)));
    }

    static synchronized void addBreath(Context c, Breath.Result r) throws IOException {
        write(breathFile(c), read(breathFile(c)) + r.line() + "\n");
    }

    private static String read(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** Removes the oldest drive logs over the limit; the summaries are kept. */
    private void prune() {
        File[] logs = drives.listFiles((d, n) -> n.endsWith(".csv"));
        if (logs == null) return;
        Arrays.sort(logs);
        long total = 0;
        for (File f : logs) total += f.length();
        for (int i = 0; i < logs.length && total > LIMIT_BYTES; i++) {
            total -= logs[i].length();
            logs[i].delete();
        }
    }

    /** Zips everything into Downloads/TT-Diagnostics; null if there is nothing yet. */
    static Uri export(Context c) throws IOException {
        File[] files = new File(c.getFilesDir(), "drives").listFiles();
        if (files == null || files.length == 0) return null;
        Arrays.sort(files);
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, "TT-Diagnostics-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".zip");
        v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
        v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/TT-Diagnostics");
        Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Could not create the file in Downloads");
        try (OutputStream out = c.getContentResolver().openOutputStream(uri);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (File f : files) add(zip, f);
            File regen = new File(c.getFilesDir(), "regen.txt");
            if (regen.exists()) add(zip, regen);
            if (breathFile(c).exists()) add(zip, breathFile(c));
        }
        return uri;
    }

    private static void add(ZipOutputStream zip, File f) throws IOException {
        zip.putNextEntry(new ZipEntry(f.getName()));
        Files.copy(f.toPath(), zip);
        zip.closeEntry();
    }
}
