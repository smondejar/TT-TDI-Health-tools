package uk.ttdiag;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

/**
 * A notification plus a spoken sentence. The speech goes out like a navigation
 * prompt: through the car speakers with the music briefly turned down.
 */
final class Alert {
    private static final AudioAttributes VOICE = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private final AudioFocusRequest focus = new AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(VOICE).build();
    private TextToSpeech speech;
    private boolean ready;
    private String waiting;     // asked for before the voice was ready

    Alert(Context c) {
        context = c.getApplicationContext();
        audio = context.getSystemService(AudioManager.class);
        speech = new TextToSpeech(context, result -> main.post(() -> started(result)));
    }

    private void started(int result) {
        if (speech == null || result != TextToSpeech.SUCCESS) {
            Log.w("ttdiag", "no speech available: " + result);
            return;
        }
        speech.setAudioAttributes(VOICE);
        speech.setLanguage(java.util.Locale.UK);
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onDone(String id) {
                audio.abandonAudioFocusRequest(focus);
            }

            @Override
            public void onError(String id) {
                audio.abandonAudioFocusRequest(focus);
            }
        });
        ready = true;
        if (waiting != null) speak(waiting);
        waiting = null;
    }

    /** Safe to call from any thread. */
    void say(String title, String spoken) {
        main.post(() -> {
            notification(title, spoken);
            // let the notification sound finish first
            main.postDelayed(() -> {
                if (ready) speak(spoken);
                else waiting = spoken;
            }, 1500);
        });
    }

    private void speak(String text) {
        if (speech == null) return;
        audio.requestAudioFocus(focus);
        speech.speak(text, TextToSpeech.QUEUE_ADD, null, "alert");
    }

    private void notification(String title, String text) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel("regen", "Alerts", NotificationManager.IMPORTANCE_HIGH));
        // one notification each for battery, breathing test and regeneration
        int id = title.startsWith("Battery") ? 3 : title.startsWith("Breathing") ? 4 : 2;
        manager.notify(id, new Notification.Builder(context, "regen")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(PendingIntent.getActivity(context, 0,
                        new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build());
    }

    void close() {
        main.removeCallbacksAndMessages(null);
        if (speech != null) speech.shutdown();
        speech = null;
        ready = false;
        audio.abandonAudioFocusRequest(focus);
    }
}
