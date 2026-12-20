package com.zamcan.madrassa.salah;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

import com.zamcan.madrassa.IslamicToolsActivity;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;

public final class AdhanPlaybackService extends Service {
    private static final String CHANNEL = "edunoor_adhan";
    private static final String STOP = "com.zamcan.madrassa.STOP_ADHAN";
    private static boolean playing;
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;

    public static void play(Context context) {
        context.startForegroundService(new Intent(context, AdhanPlaybackService.class));
    }

    public static boolean handleVolumeKey(Context context, android.view.KeyEvent event) {
        int key = event.getKeyCode();
        return event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && (key == android.view.KeyEvent.KEYCODE_VOLUME_UP
                    || key == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
                && stopIfPlaying(context);
    }

    private static boolean stopIfPlaying(Context context) {
        if (!playing) return false;
        context.stopService(new Intent(context, AdhanPlaybackService.class));
        return true;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (player != null) return START_NOT_STICKY;
        try {
            Context localized = LanguageManager.wrap(this);
            String title = localized.getString(R.string.islamic_adhan_title);
            String stop = localized.getString(R.string.media_stop);
            NotificationManager notifications = getSystemService(NotificationManager.class);
            NotificationChannel channel = new NotificationChannel(CHANNEL, title,
                    NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null, null);
            notifications.createNotificationChannel(channel);
            int pendingFlags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent cancel = PendingIntent.getService(this, 1,
                    new Intent(this, AdhanPlaybackService.class).setAction(STOP), pendingFlags);
            PendingIntent open = PendingIntent.getActivity(this, 2,
                    new Intent(this, IslamicToolsActivity.class), pendingFlags);

            session = new MediaSession(this, "EduNoorAdhan");
            session.setCallback(new MediaSession.Callback() {
                @Override public void onStop() { stopSelf(); }
                @Override public void onPause() { stopSelf(); }
            });
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                            | PlaybackState.ACTION_PLAY_PAUSE)
                    .setState(PlaybackState.STATE_PLAYING, 0, 1).build());
            session.setActive(true);
            Notification notification = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.edunoor_icon)
                    .setContentTitle(title)
                    .setContentIntent(open)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .addAction(new Notification.Action.Builder(
                            android.R.drawable.ic_media_pause, stop, cancel).build())
                    .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                            .setShowActionsInCompactView(0)).build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(630, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(630, notification);
            }
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            audio = getSystemService(AudioManager.class);
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change < 0) stopSelf();
                    }).build();
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                stopSelf();
                return START_NOT_STICKY;
            }
            player = MediaPlayer.create(this, R.raw.adhan_opening, attributes, 0);
            if (player == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            player.setOnCompletionListener(done -> stopSelf());
            player.setOnErrorListener((failed, what, extra) -> {
                stopSelf();
                return true;
            });
            player.start();
            playing = true;
        } catch (RuntimeException error) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        playing = false;
        if (player != null) player.release();
        if (audio != null && focus != null) audio.abandonAudioFocusRequest(focus);
        if (session != null) session.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
