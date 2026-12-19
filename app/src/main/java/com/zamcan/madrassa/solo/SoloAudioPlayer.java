package com.zamcan.madrassa.solo;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaPlayer;
import com.zamcan.madrassa.domain.voice.OfflineVoicePolicy;
import com.zamcan.madrassa.voice.VoiceAudioFocus;

/** Offline player for bundled educational clips, not a verified recitation source. */
public final class SoloAudioPlayer {
    private MediaPlayer player;
    private String playingAsset;
    private VoiceAudioFocus focus;
    private Runnable onStopped;

    public void setOnStoppedListener(Runnable listener) { onStopped = listener; }

    public boolean isPlaying(String asset) {
        return asset != null && asset.equals(playingAsset) && player != null && player.isPlaying();
    }

    public boolean play(Context context, String asset) {
        stop();
        if (!OfflineVoicePolicy.isLessonClip(asset)) return false;
        try {
            focus = new VoiceAudioFocus(context);
            if (!focus.acquire(VoiceAudioFocus.mediaAttributes(), AudioManager.AUDIOFOCUS_GAIN,
                    this::stop)) {
                stop();
                return false;
            }
            MediaPlayer next = new MediaPlayer();
            player = next;
            next.setAudioAttributes(VoiceAudioFocus.mediaAttributes());
            try (android.content.res.AssetFileDescriptor fd =
                         context.getAssets().openFd("solo/audio/" + asset)) {
                next.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            }
            next.prepare();
            next.setOnCompletionListener(mp -> { if (player == mp) stop(); });
            next.setOnErrorListener((mp, what, extra) -> {
                if (player == mp) stop();
                return true;
            });
            playingAsset = asset;
            next.start();
            return true;
        } catch (RuntimeException | java.io.IOException unavailable) {
            stop();
            return false;
        }
    }

    public void stop() {
        MediaPlayer old = player;
        boolean wasActive = playingAsset != null;
        player = null;
        playingAsset = null;
        if (old != null) {
            try { old.release(); } catch (RuntimeException ignored) {}
        }
        if (focus != null) {
            focus.release();
            focus = null;
        }
        if (wasActive && onStopped != null) onStopped.run();
    }

    public void release() { stop(); }
}
