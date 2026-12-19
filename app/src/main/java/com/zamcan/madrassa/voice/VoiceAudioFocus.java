package com.zamcan.madrassa.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

/**
 * Main-thread voice playback lease. Interruption always stops/pauses speech;
 * no automatic restart or ducking of recitation after another source takes focus.
 */
public final class VoiceAudioFocus {
    private final AudioManager manager;
    private AudioFocusRequest request;
    private int generation;

    public VoiceAudioFocus(Context context) {
        manager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    public static AudioAttributes mediaAttributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    public boolean acquire(AudioAttributes attributes, int gain, Runnable interrupted) {
        release();
        if (manager == null) return false;
        final int token = ++generation;
        try {
            request = new AudioFocusRequest.Builder(gain)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change < 0 && token == generation && request != null) {
                            release();
                            interrupted.run();
                        }
                    }, new Handler(Looper.getMainLooper()))
                    .build();
            if (manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                return true;
            }
        } catch (RuntimeException failure) {
            // No audio on a denied or unavailable focus request.
        }
        release();
        return false;
    }

    public void release() {
        generation++;
        AudioFocusRequest old = request;
        request = null;
        if (manager != null && old != null) {
            try { manager.abandonAudioFocusRequest(old); }
            catch (RuntimeException ignored) { /* platform may be unavailable */ }
        }
    }
}
