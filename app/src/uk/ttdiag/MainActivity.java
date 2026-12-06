package uk.ttdiag;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The phone screen: Health, Live and History pages; asks for Bluetooth. */
public final class MainActivity extends Activity implements Reader.Listener {
    private static final long RELOAD_MS = 10_000;
    private static final int PICK_PHOTO = 2;

    private TextView status, banner;
    private LinearLayout health, live, history;
    private Button[] tabs;
    private Alert test;

    private Views.Gauge dpfGauge, egrGauge, carbonGauge;
    private TextView habits;
    private TextView overall, whyTitle, why, todo, dpfList, trend, codes;
    private Button breath;

    private LinearLayout values;
    private TextView soot, measured, ash, distance, time, before, after, air, rpm;
    private Views.EgrBar egrA, egrB;
    private TextView[] engine;
    private Button record;

    private TextView past;
    private long loadedAt;
    private List<Breath.Result> breaths = new java.util.ArrayList<>();
    private boolean intakeCodes;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout page = Views.column(this);
        int pad = Views.dp(this, 16);
        page.setPadding(pad, pad, pad, pad);

        LinearLayout head = Views.row(this);
        head.addView(Views.label(this, "TT Diagnostics", 22, Tiles.INK, true), Views.weighted());
        status = Views.label(this, "", 14, Tiles.MUTE, false);
        status.setGravity(Gravity.END);
        head.addView(status, Views.weighted());
        page.addView(head);

        banner = Views.label(this, "Possible regeneration running: keep driving", 20, Tiles.AMBER, true);
        banner.setPadding(0, pad, 0, 0);
        banner.setVisibility(View.GONE);
        page.addView(banner);

        LinearLayout bar = Views.row(this);
        page.addView(bar);
        health = Views.column(this);
        live = Views.column(this);
        history = Views.column(this);
        String[] names = { "Health", "Live", "History" };
        LinearLayout[] pages = { health, live, history };
        tabs = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            int chosen = i;
            tabs[i] = new Button(this);
            tabs[i].setText(names[i]);
            tabs[i].setOnClickListener(view -> show(chosen, pages));
            bar.addView(tabs[i], Views.weighted());
            page.addView(pages[i]);
        }
        buildHealth();
        buildLive();
        buildHistory();
        show(0, pages);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(Look.back(this));
        Bitmap photo = Look.photo(this);
        if (photo != null) {
            ImageView picture = new ImageView(this);
            picture.setImageBitmap(photo);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setColorFilter(0x66000000, PorterDuff.Mode.SRC_ATOP);     // dimmed for the text
            screen.addView(picture);
        }
        screen.addView(scroll);
        setContentView(screen);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {
                    Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS }, 1);
        } else if (saved == null) {
            RecordService.start(this);
        }
    }

    private void show(int chosen, LinearLayout[] pages) {
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == chosen ? View.VISIBLE : View.GONE);
            tabs[i].setAlpha(i == chosen ? 1f : 0.5f);
        }
    }

    private TextView text(LinearLayout card, int size, int colour, boolean bold) {
        TextView t = Views.label(this, "", size, colour, bold);
        card.addView(t);
        return t;
    }

    private TextView titled(String title) {
        LinearLayout card = Views.card(health);
        card.addView(Views.label(this, title, 15, Tiles.MUTE, false));
        return text(card, 16, Tiles.INK, false);
    }

    private void buildHealth() {
        LinearLayout first = Views.card(health);
        LinearLayout gauges = Views.row(this);
        dpfGauge = new Views.Gauge(this, "DPF");
        egrGauge = new Views.Gauge(this, "EGR");
        gauges.addView(dpfGauge, Views.weighted());
        gauges.addView(egrGauge, Views.weighted());
        carbonGauge = new Views.Gauge(this, "Carbon");
        gauges.addView(carbonGauge, Views.weighted());
        first.addView(gauges);
        overall = text(first, 14, Tiles.MUTE, false);
        overall.setGravity(Gravity.CENTER);

        LinearLayout second = Views.card(health);
        whyTitle = text(second, 15, Tiles.MUTE, false);
        why = text(second, 16, Tiles.INK, false);
        second.addView(Views.label(this, "What to do", 15, Tiles.MUTE, false));
        todo = text(second, 16, Tiles.INK, false);

        dpfList = titled("DPF, weakest first");
        habits = titled("Carbon score: driving habits, weakest first");
        trend = titled("Intake breathing (estimate)");
        breath = new Button(this);
        breath.setOnClickListener(view -> breathingTest());
        ((LinearLayout) trend.getParent()).addView(breath);
        codes = titled("Fault codes (read only)");
        health.addView(Views.label(this, "Score limits are starting values, not VW data. "
                + "EGR health judges valve position, not gas flow. The carbon score "
                + "rates how you drive; it does not measure carbon.", 13, Tiles.MUTE, false));
    }

    private void buildLive() {
        values = Views.column(this);
        live.addView(values);

        LinearLayout first = Views.card(values);
        first.addView(Views.label(this, "Soot, calculated", 15, Tiles.MUTE, false));
        soot = Views.label(this, "--", 60, Tiles.AMBER, true);
        first.addView(soot);
        measured = Views.pair(first, "Measured");
        ash = Views.pair(first, "Oil ash");

        LinearLayout second = Views.card(values);
        distance = Views.pair(second, "Since regeneration");
        time = Views.pair(second, "Time since");
        before = Views.pair(second, "Before DPF");
        after = Views.pair(second, "After DPF");

        LinearLayout third = Views.card(values);
        egrA = new Views.EgrBar(this, "EGR A");
        egrB = new Views.EgrBar(this, "EGR B");
        third.addView(egrA);
        third.addView(egrB);
        third.addView(Views.label(this, "White mark = asked, blue bar = actual", 13, Tiles.MUTE, false));

        LinearLayout fourth = Views.card(values);
        air = Views.pair(fourth, "Air mass");
        rpm = Views.pair(fourth, "Engine speed");

        LinearLayout fifth = Views.card(values);
        fifth.addView(Views.label(this, "Engine (limits are estimates)", 15, Tiles.MUTE, false));
        List<Tiles.Tile> tiles = Reader.get().engine();
        engine = new TextView[tiles.size()];
        for (int i = 0; i < engine.length; i++) engine[i] = Views.pair(fifth, tiles.get(i).label);

        record = new Button(this);
        record.setOnClickListener(view -> {
            if (RecordService.running()) RecordService.stop(this);
            else RecordService.start(this);
            view.postDelayed(this::changed, 500);
        });
        live.addView(record);
        Button alertTest = new Button(this);
        alertTest.setText("Test spoken alert");
        alertTest.setOnClickListener(view -> {
            if (test == null) test = new Alert(this);
            test.say("Test alert", "This is a test of the regeneration alert.");
        });
        live.addView(alertTest);
        Button background = new Button(this);
        background.setText("Background");
        background.setOnClickListener(view -> chooseBackground());
        live.addView(background);
    }

    private void buildHistory() {
        Button export = new Button(this);
        export.setText("Export recordings");
        export.setOnClickListener(view -> export());
        history.addView(export);
        past = text(Views.card(history), 15, Tiles.INK, false);
    }

    private void chooseBackground() {
        String[] choices = Arrays.copyOf(Look.NAMES, Look.NAMES.length + 1);
        choices[Look.NAMES.length] = "My photo...";
        new AlertDialog.Builder(this).setTitle("Background").setItems(choices, (dialog, which) -> {
            if (which < Look.NAMES.length) {
                Look.choose(this, which);
                recreate();
            } else {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PHOTO);
            }
        }).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_PHOTO || result != RESULT_OK || data == null) return;
        try {
            Look.setPhoto(this, data.getData());
            recreate();
        } catch (Exception e) {
            Toast.makeText(this, "Could not use that picture: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        RecordService.start(this);      // does nothing without the Bluetooth permission
    }

    private void export() {
        try {
            Uri zip = Store.export(this);
            if (zip == null) {
                Toast.makeText(this, "Nothing recorded yet", Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, "Saved in Downloads/TT-Diagnostics", Toast.LENGTH_LONG).show();
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, zip)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share recordings"));
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        Reader.get().add(this, this);
        loadedAt = 0;
        changed();
    }

    @Override
    protected void onDestroy() {
        if (test != null) test.close();
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        Reader.get().remove(this);
        super.onStop();
    }

    @Override
    public void changed() {
        String state = Reader.get().status();
        status.setText(state);
        banner.setVisibility(RecordService.regenerating() ? View.VISIBLE : View.GONE);
        record.setText(RecordService.running() ? "Stop recording" : "Start recording");
        // Saved health changes slowly: no need to read the files every round.
        if (loadedAt == 0 || SystemClock.elapsedRealtime() - loadedAt > RELOAD_MS) {
            loadedAt = SystemClock.elapsedRealtime();
            Overview o = Store.overview(this);
            showHealth(o);
            showHistory(Store.drives(this), o.intervals);
            breaths = Store.breaths(this);
        }
        showBreath();
        showLive(state);
    }

    private void showHealth(Overview o) {
        dpfGauge.set(o.dpf.score);
        egrGauge.set(o.egr.score);
        carbonGauge.set(o.carbon.score);
        StringBuilder carbon = new StringBuilder();
        for (String reason : o.carbon.reasons) carbon.append(reason).append('\n');
        habits.setText(carbon.append(o.carbon.score == null ? "" : o.carbon.advice).toString().trim());
        overall.setText(o.overall == null ? "Overall: waiting for both scores"
                : "Overall " + o.overall + " (the lower of DPF and EGR)");

        boolean egrWorse = o.egr.score != null && (o.dpf.score == null || o.egr.score < o.dpf.score);
        Health.Result worst = egrWorse ? o.egr : o.dpf;
        String name = egrWorse ? "EGR" : "DPF";
        if (worst.score == null) {
            whyTitle.setText("No scores yet");
            why.setText("Record a drive with the adapter connected.");
            todo.setText("Nothing yet.");
        } else {
            whyTitle.setText("Weakest: " + name + " " + worst.score);
            why.setText(worst.reasons.get(0));
            todo.setText(worst.advice);
        }
        String egrLine = o.egr.score == null
                ? String.format(Locale.UK, "\nEGR needs 5 minutes of steady warm driving (%.0f so far)",
                        Math.floor(o.egrSeconds / 60))
                : "";

        StringBuilder dpf = new StringBuilder();
        for (String reason : o.dpf.reasons) dpf.append(reason).append('\n');
        if (o.intervals.size() < 2) dpf.append("Regeneration spacing: not measured yet\n");
        dpf.append("Filter pressure: not measured").append(egrLine);
        dpfList.setText(dpf);

        intakeCodes = o.stored != null && (o.stored.contains("P0299") || o.stored.contains("P0401"));
        codes.setText("Stored: " + list(o.stored) + "\nPending: " + list(o.pending));
    }

    private void breathingTest() {
        if (Breath.SHARED.armed()) {
            Breath.SHARED.cancel();
            changed();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Breathing test")
                .setMessage("Start this while parked, then put the phone away.\n\n"
                        + "With the engine warm, in 3rd gear, accelerate firmly from below 2000 to "
                        + "3500 rpm. Only where it is safe and legal; there is no hurry, the app waits.\n\n"
                        + "It says aloud whether it caught the pull. Use 3rd gear every time, "
                        + "on a similar flat road.")
                .setPositiveButton("Start the test", (dialog, which) -> {
                    if (RecordService.start(this)) {
                        Breath.SHARED.arm();
                    } else {
                        Toast.makeText(this, "Recording could not start", Toast.LENGTH_LONG).show();
                    }
                    changed();
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    private void showBreath() {
        breath.setText(Breath.SHARED.armed() ? "Cancel breathing test" : "Breathing test");
        StringBuilder s = new StringBuilder();
        if (Breath.SHARED.armed()) {
            s.append("Waiting for a hard pull.");
            if (!Breath.SHARED.problem().isEmpty()) {
                s.append(" Last try: ").append(Breath.SHARED.problem()).append('.');
            }
            s.append("\n\n");
        }
        if (breaths.isEmpty()) {
            s.append("No test captured yet.");
        } else {
            SimpleDateFormat when = new SimpleDateFormat("d MMM HH:mm", Locale.UK);
            for (int i = breaths.size() - 1; i >= 0 && i >= breaths.size() - 5; i--) {
                Breath.Result r = breaths.get(i);
                s.append(String.format(Locale.UK, "%s   %.1f %%   %s%n",
                        when.format(new Date(r.timeMs)), r.efficiency, Breath.change(breaths, i)));
            }
            s.append("Only a lasting fall over several tests means anything.");
        }
        if (intakeCodes) s.append("\nA stored fault code suggests having the intake checked.");
        trend.setText(s);
    }

    private static String list(List<String> codes) {
        if (codes == null) return "not read yet";
        return codes.isEmpty() ? "none" : String.join(", ", codes);
    }

    private void showHistory(List<Map<String, String>> drives, List<Double> intervals) {
        StringBuilder s = new StringBuilder("Kilometres between regenerations: ");
        if (intervals.isEmpty()) s.append("none seen yet");
        for (int i = 0; i < intervals.size(); i++) {
            s.append(i > 0 ? ", " : "").append(Math.round(intervals.get(i)));
        }
        s.append("\n\n").append(drives.size()).append(" drives recorded");
        SimpleDateFormat when = new SimpleDateFormat("d MMM yyyy HH:mm", Locale.UK);
        for (int i = drives.size() - 1; i >= 0 && i >= drives.size() - 50; i--) {
            Map<String, String> d = drives.get(i);
            double start = Overview.number(d, "start_ms"), end = Overview.number(d, "end_ms");
            if (Double.isNaN(start + end)) continue;
            s.append("\n\n").append(when.format(new Date((long) start)))
                    .append(String.format(Locale.UK, ", %.0f min", (end - start) / 60000))
                    .append("\nsoot ").append(value(d, "soot_calc_g")).append(" g, ash ")
                    .append(value(d, "ash_g")).append(" g");
        }
        past.setText(s);
    }

    private static String value(Map<String, String> d, String key) {
        String v = d.getOrDefault(key, "");
        return v.isEmpty() ? "--" : v;
    }

    private void showLive(String state) {
        // Faded numbers are the last ones read, not live ones.
        values.setAlpha("Live".equals(state) ? 1f : 0.4f);
        List<String[]> rows = Reader.get().rows();
        if (rows.size() < Tiles.ROWS) return;
        soot.setText(Tiles.number(rows.get(Tiles.SOOT)[1], 1) + " g");
        measured.setText(rows.get(Tiles.MEASURED)[1]);
        ash.setText(rows.get(Tiles.ASH)[1]);
        distance.setText(rows.get(Tiles.DISTANCE)[1]);
        time.setText(rows.get(Tiles.TIME)[1]);
        before.setText(rows.get(Tiles.BEFORE)[1]);
        after.setText(rows.get(Tiles.AFTER)[1]);
        egrA.set(Tiles.egr(rows.get(Tiles.EGR_A)[1]));
        egrB.set(Tiles.egr(rows.get(Tiles.EGR_B)[1]));
        List<Tiles.Tile> tiles = Reader.get().engine();
        for (int i = 0; i < engine.length; i++) {
            Tiles.Tile t = tiles.get(i);
            engine[i].setText(t.value + " " + t.unit + (t.note.isEmpty() ? "" : "  " + t.note));
            engine[i].setTextColor(t.colour);
        }
        air.setText(rows.get(Tiles.AIR)[1]);
        rpm.setText(rows.get(Tiles.RPM)[1]);
    }
}
