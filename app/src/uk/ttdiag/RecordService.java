package uk.ttdiag;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.util.List;

/**
 * Keeps reading and recording while other apps are on screen. Stops on the
 * Stop button, or two minutes after the adapter was last heard.
 */
public final class RecordService extends Service implements Reader.Listener {
    private static final String STOP = "uk.ttdiag.STOP";
    private static final long LOST_MS = 120_000;
    private static volatile boolean running, regenerating;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Store store;
    private Alert alert;
    private final RegenWatch regen = new RegenWatch();
    private PowerManager.WakeLock awake;
    private volatile long heard;
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (SystemClock.elapsedRealtime() - heard > LOST_MS) stopSelf();
            else main.postDelayed(this, 10_000);
        }
    };

    static boolean running() {
        return running;
    }

    /** A possible active regeneration is going on. */
    static boolean regenerating() {
        return regenerating;
    }

    /** False if recording could not start (no permission, or not allowed from the background). */
    static boolean start(Context c) {
        if (running) return true;
        if (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        try {
            c.startForegroundService(new Intent(c, RecordService.class));
            return true;
        } catch (RuntimeException e) {
            Log.w("ttdiag", "recording not allowed to start", e);
            return false;
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, RecordService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (store != null) return START_NOT_STICKY;
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException e) {
            Log.w("ttdiag", "recording not allowed in the foreground", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        store = new Store(this);
        alert = new Alert(this);
        heard = SystemClock.elapsedRealtime();
        awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ttdiag:recording");
        awake.acquire(6 * 60 * 60 * 1000L);
        Reader.get().sink(new Reader.Sink() {
            @Override
            public void add(Sample sample, List<String> stored, List<String> pending) {
                record(sample, stored, pending);
            }

            @Override
            public void batteryLow() {
                alert.say("Battery voltage is low", "Warning. Battery voltage is low.");
            }
        });
        Reader.get().add(this, this);
        main.postDelayed(watch, 10_000);
        return START_NOT_STICKY;
    }

    private void record(Sample sample, List<String> stored, List<String> pending) {
        heard = SystemClock.elapsedRealtime();
        RegenWatch.Event event = regen.add(sample);
        regenerating = regen.active();
        if (event == RegenWatch.Event.STARTED) {
            alert.say("Possible regeneration: keep driving",
                    "Possible particle filter regeneration. Keep driving.");
        } else if (event == RegenWatch.Event.FINISHED) {
            alert.say("Regeneration seems finished",
                    "The particle filter regeneration seems to have finished.");
        }
        try {
            store.add(sample, stored, pending);
        } catch (IOException e) {
            Log.w("ttdiag", "could not write the drive log", e);
        }
        breathing(Breath.SHARED.add(sample));
    }

    private void breathing(Breath.Outcome outcome) {
        if (outcome == null) return;
        if (outcome.result == null) {
            alert.say("Breathing test: not captured",
                    "Breathing test not captured: " + outcome.problem + ".");
            return;
        }
        try {
            Store.addBreath(this, outcome.result);
            alert.say("Breathing test captured", "Breathing test captured.");
        } catch (IOException e) {
            Log.w("ttdiag", "could not save the breathing test", e);
            alert.say("Breathing test not saved", "The breathing test could not be saved.");
        }
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel("recording", "Recording", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, RecordService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "recording")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("TT Diagnostics is recording")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }

    @Override
    public void onDestroy() {
        running = false;
        regenerating = false;
        Breath.SHARED.cancel();     // nothing listens for the pull without recording
        main.removeCallbacks(watch);
        if (alert != null) alert.close();
        if (store != null) {
            Reader.get().sink(null);
            Reader.get().remove(this);
            store.finish();
        }
        if (awake != null && awake.isHeld()) awake.release();
        super.onDestroy();
    }

    @Override
    public void changed() {
        // only here so that polling goes on while no screen is showing
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
