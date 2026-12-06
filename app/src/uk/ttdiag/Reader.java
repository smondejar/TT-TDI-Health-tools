package uk.ttdiag;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The one connection to the adapter, shared by the phone screen, Android Auto
 * and the recorder. Polls while anybody listens; reconnects after a failure.
 */
final class Reader {
    interface Listener {
        void changed();
    }

    /** Receives every round, on the reading thread. Codes are null if unknown. */
    interface Sink {
        void add(Sample sample, List<String> stored, List<String> pending);

        void batteryLow();
    }

    private static final long SLOW_EVERY_MS = 30_000;
    private static final UUID SERIAL = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final Reader INSTANCE = new Reader();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private Context context;
    private Thread thread;
    private volatile Sink sink;
    private volatile BluetoothSocket socket;
    private volatile String status = "Not connected";
    private volatile List<String[]> rows = new ArrayList<>();
    private volatile List<Tiles.Tile> engine = new Engine().tiles();

    static Reader get() {
        return INSTANCE;
    }

    String status() {
        return status;
    }

    /** {label, value} pairs of the latest full round. */
    List<String[]> rows() {
        return rows;
    }

    /** Battery, boost, warm-up and turbo tiles of the latest round. */
    List<Tiles.Tile> engine() {
        return engine;
    }

    void sink(Sink s) {
        sink = s;
    }

    synchronized void add(Context c, Listener l) {
        context = c.getApplicationContext();
        if (!listeners.contains(l)) listeners.add(l);
        if (thread == null) {
            thread = new Thread(this::run, "obd");
            thread.start();
        }
    }

    synchronized void remove(Listener l) {
        listeners.remove(l);
        if (listeners.isEmpty() && thread != null) {
            thread.interrupt();
            thread = null;
            status = "Not connected";
            close();
        }
    }

    private void publish() {
        main.post(() -> {
            List<Listener> copy;
            synchronized (this) {
                copy = new ArrayList<>(listeners);
            }
            for (Listener l : copy) l.changed();
        });
    }

    private void close() {
        BluetoothSocket s = socket;
        socket = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private synchronized boolean current() {
        return thread == Thread.currentThread();
    }

    private void run() {
        while (current()) {
            try {
                session();
            } catch (InterruptedException e) {
                break;
            } catch (SecurityException e) {
                status = "Open the app on the phone and allow Bluetooth";
            } catch (Exception e) {
                status = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            if (!current()) break;      // a replaced thread must not close the new connection
            close();
            publish();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private BluetoothDevice adapter() throws IOException {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter bt = manager == null ? null : manager.getAdapter();
        if (bt == null || !bt.isEnabled()) throw new IOException("Bluetooth is off");
        for (BluetoothDevice d : bt.getBondedDevices()) {
            String name = d.getName();
            if (name != null && name.toUpperCase(java.util.Locale.ROOT).contains("OBD")
                    && !name.toUpperCase(java.util.Locale.ROOT).contains("OBDELEVEN")) {
                return d;
            }
        }
        throw new IOException("No paired adapter named OBDII");
    }

    private void session() throws IOException, InterruptedException {
        status = "Connecting to the adapter";
        publish();
        BluetoothSocket s = adapter().createRfcommSocketToServiceRecord(SERIAL);
        socket = s;
        s.connect();
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        for (String c : Obd.SETUP) send(in, out, c, 6000);
        if (Obd.data(Obd.CONTACT, send(in, out, Obd.CONTACT, 12000)) == null) {
            throw new IOException("Engine computer not answering (ignition on?)");
        }
        for (String c : Obd.ADDRESS) send(in, out, c, 3000);
        List<String> stored = Dtc.decode("03", send(in, out, "03", 6000));
        List<String> pending = Dtc.decode("07", send(in, out, "07", 6000));

        Map<String, String> replies = new HashMap<>();
        Engine gauges = new Engine();
        Sample sample = new Sample(System.currentTimeMillis());
        long slowAt = 0;
        int silent = 0;
        boolean candidates = false;
        while (current()) {
            // during a breathing test's pull, read only what it needs, without pausing
            boolean burst = Breath.SHARED.armed() && Breath.hard(sample);
            sample = sample.next(System.currentTimeMillis());
            boolean answered = false;
            for (String c : burst ? Obd.BURST : Obd.FAST) {
                String reply = send(in, out, c, 6000);
                replies.put(c, reply);
                Obd.extract(c, reply, sample);
                answered |= Obd.data(c, reply) != null;
            }
            candidates = !candidates;
            boolean slow = !burst && SystemClock.elapsedRealtime() >= slowAt;
            if (candidates && !slow && !burst) {
                for (String c : Obd.CANDIDATES) Obd.extract(c, send(in, out, c, 6000), sample);
            }
            if (slow) {
                slowAt = SystemClock.elapsedRealtime() + SLOW_EVERY_MS;
                for (String c : Obd.SLOW) {
                    String reply = send(in, out, c, 6000);
                    replies.put(c, reply);
                    Obd.extract(c, reply, sample);
                }
            }
            silent = answered ? 0 : silent + 1;
            if (silent >= 2) throw new IOException("Engine computer stopped answering");
            rows = screenRows(replies);
            status = "Live";
            boolean batteryLow = gauges.add(sample);
            engine = gauges.tiles();
            Sink receiver = sink;
            if (receiver != null) {
                receiver.add(sample, stored, pending);
                if (batteryLow) receiver.batteryLow();
            }
            publish();
            if (!burst && !(Breath.SHARED.armed() && Breath.hard(sample))) Thread.sleep(500);
        }
    }

    private static List<String[]> screenRows(Map<String, String> replies) {
        List<String[]> result = new ArrayList<>();
        for (Obd.Query q : Obd.QUERIES) {
            String reply = replies.get(q.command);
            String[] values = Obd.decode(q, reply == null ? "" : reply);
            for (int i = 0; i < q.labels.length; i++) result.add(new String[] { q.labels[i], values[i] });
        }
        return result;
    }

    /** Sends one command and returns the reply up to the adapter's prompt. */
    private static String send(InputStream in, OutputStream out, String command, long timeoutMs)
            throws IOException, InterruptedException {
        while (in.available() > 0) in.read();
        out.write((command + "\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        StringBuilder reply = new StringBuilder();
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        byte[] buffer = new byte[256];
        while (SystemClock.elapsedRealtime() < end) {
            if (in.available() > 0) {
                int n = in.read(buffer);
                if (n < 0) throw new IOException("Adapter disconnected");
                reply.append(new String(buffer, 0, n, StandardCharsets.US_ASCII));
                if (reply.indexOf(">") >= 0) return reply.toString();
            } else {
                Thread.sleep(10);
            }
        }
        throw new IOException("Adapter did not reply to " + command);
    }
}
