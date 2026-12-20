package com.zamcan.madrassa.quran;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.quran.RecitationQueue;
import java.util.*;
import java.util.concurrent.*;

/** Single owner of Qur'an media across activities, lock screen and Bluetooth controls. */
public final class QuranPlaybackService extends Service {
    public static final String PLAY = "com.zamcan.madrassa.QURAN_PLAY";
    public static final String PAUSE = "com.zamcan.madrassa.QURAN_PAUSE";
    public static final String RESUME = "com.zamcan.madrassa.QURAN_RESUME";
    public static final String STOP = "com.zamcan.madrassa.QURAN_STOP";
    private static final String NEXT = "com.zamcan.madrassa.QURAN_NEXT", PREVIOUS = "com.zamcan.madrassa.QURAN_PREVIOUS";
    private static final String CHANNEL = "edunoor_quran_media";
    private static final int NOTIFICATION = 631;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<Listener> listeners = new HashSet<>();
    private final LocalBinder binder = new LocalBinder();
    private final Runnable pauseTimeout = () -> end(0);
    private static QuranPlaybackService instance;
    private boolean loading;
    private QuranCorpus corpus;
    private PublishedTranslation translation;
    private RecitationQueue queue;
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private android.speech.tts.TextToSpeech voice;
    private Boolean voiceReady;
    private Runnable pendingSpeech;
    private boolean destroyed, prepared, paused, translating, recording, network, resumeOnGain;
    private String language = "", recordedLanguage="en";
    private final BroadcastReceiver noisy=new BroadcastReceiver(){ @Override public void onReceive(Context context,Intent intent){pause(false);} };
    private int generation, error, remaining;
    private Reciter reciter=Reciter.ALAFASY;
    static void example(Context c,int index,int repetitions) {
        c.startForegroundService(new Intent(c,QuranPlaybackService.class).setAction(PLAY)
            .putExtra("index",index).putExtra("repetitions",repetitions).putExtra("network",Reciter.online(c)));
    }
    private long speechRequest;
    public interface Listener { void changed(Snapshot state); }
    public static final class Snapshot {
        public final boolean active, paused, preparing, translating, recording;
        public final int index, position, duration, error;
        public final String language;
        Snapshot(boolean active, boolean paused, boolean preparing, boolean translating, boolean recording,
                 int index, int position, int duration, int error, String language) {
            this.active=active; this.paused=paused; this.preparing=preparing; this.translating=translating;
            this.recording=recording; this.index=index; this.position=position; this.duration=duration;
            this.error=error; this.language=language;
        }
    }
    public final class LocalBinder extends Binder {
        public void add(Listener listener) { listeners.add(listener); listener.changed(snapshot()); }
        public void remove(Listener listener) { listeners.remove(listener); }
        public Snapshot state() { return snapshot(); }
        public void seek(int milliseconds) { if(prepared && player!=null && !translating){player.seekTo(Math.max(0,Math.min(milliseconds,player.getDuration())));publish();} }
    }
    public static void start(Context context, int index, boolean follow, boolean recording, boolean network, String language, String recordingLanguage) {
        context.startForegroundService(new Intent(context, QuranPlaybackService.class).setAction(PLAY)
                .putExtra("index", index).putExtra("follow", follow).putExtra("recording", recording)
                .putExtra("network", network).putExtra("language", language).putExtra("recordingLanguage",recordingLanguage));
    }
    public static void stop(Context context) {
        QuranPlaybackService current=instance;
        if (current!=null) current.main.post(() -> { if (!current.destroyed) current.end(0); });
        else context.stopService(new Intent(context,QuranPlaybackService.class));
    }
    public static void control(Context context, String action) {
        context.startForegroundService(new Intent(context, QuranPlaybackService.class).setAction(action));
    }
    @Override public void onCreate() {
        super.onCreate();
        instance=this;
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        audio = getSystemService(AudioManager.class);
        session = new MediaSession(this, "EduNoorQuran");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { makeForeground(); resume(); }
            @Override public void onPause() { pause(false); }
            @Override public void onStop() { end(0); }
            @Override public void onSkipToNext() { skip(false); }
            @Override public void onSkipToPrevious() { skip(true); }
            @Override public void onSeekTo(long position) {
                if (prepared && player != null && !translating) {
                    player.seekTo((int)Math.max(0, Math.min(position, player.getDuration()))); publish();
                }
            }
        });
        session.setActive(false);
        AudioAttributes attributes = attributes();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS) end(0);
                    else if (change < 0) pause(true);
                    else if (change == AudioManager.AUDIOFOCUS_GAIN && resumeOnGain) resume();
                }, main).build();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,
                local().getString(R.string.quran_media_channel), NotificationManager.IMPORTANCE_LOW));
    }
    private Context local() { return LanguageManager.wrap(this); }
    private AudioAttributes attributes() { return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(); }
    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { end(0); return START_NOT_STICKY; }
        try {
            makeForeground();
            String action = intent.getAction();
            if (PLAY.equals(action)) configure(intent);
            else if (PAUSE.equals(action)) pause(false);
            else if (RESUME.equals(action)) resume();
            else if (NEXT.equals(action)) skip(false);
            else if (PREVIOUS.equals(action)) skip(true);
            else end(0);
        } catch (RuntimeException unavailable) { end(R.string.quran_audio_failed); }
        return START_NOT_STICKY;
    }
    private void configure(Intent intent) {
        getSystemService(NotificationManager.class).cancel(633);
        final int token = ++generation;
        releasePlayer(); stopSpeech(); main.removeCallbacks(pauseTimeout);
        loading=true; error = 0; paused = false; resumeOnGain = false; queue = null;
        reciter=Reciter.current(this);
        remaining=Math.min(3,Math.max(1,intent.getIntExtra("repetitions",1)));
        recording = intent.getBooleanExtra("recording", false);
        recordedLanguage="sw".equals(intent.getStringExtra("recordingLanguage"))?"sw":"en";
        network = intent.getBooleanExtra("network", false);
        String chosen = intent.getStringExtra("language");
        language = "en".equals(chosen) || "sw".equals(chosen) ? chosen : "";
        final String selected = language;
        final boolean chapterAudio = recording, follow = intent.getBooleanExtra("follow", false);
        final int index = intent.getIntExtra("index", -1);
        publish();
        worker.execute(() -> {
            try {
                QuranCorpus loaded = corpus == null ? new QuranCorpus(this) : corpus;
                PublishedTranslation meaning = selected.isEmpty() || chapterAudio ? null : PublishedTranslation.load(this, loaded, selected);
                int[] starts = new int[loaded.surahs.size()], counts = starts.clone();
                for (int i=0;i<starts.length;i++) { starts[i]=loaded.surahs.get(i).start; counts[i]=loaded.surahs.get(i).count; }
                RecitationQueue plan = new RecitationQueue(starts, counts, index, chapterAudio, follow);
                main.post(() -> {
                    if (destroyed || token != generation) return;
                    boolean wait=paused; corpus=loaded; translation=meaning; queue=plan; prepareCurrent(); if(wait)pause(false);
                });
            } catch (Exception failure) { main.post(() -> { if (!destroyed && token==generation) end(R.string.quran_audio_failed); }); }
        });
    }
    private void prepareCurrent() {
        if (queue == null || destroyed) return;
        loading=false; ++generation; final int token=generation;
        releasePlayer(); stopSpeech(); paused=false; resumeOnGain=false;
        MediaPlayer next = new MediaPlayer(); player=next;
        try {
            next.setAudioAttributes(attributes()); next.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            String name = recording ? String.format(Locale.ROOT,recordedLanguage+"-%03d.mp3",queue.chapter()+1) : corpus.filename(queue.index());
            java.io.File cached=reciter.local(this,name);
            if (QuranAudioDownload.intact(cached)) next.setDataSource(cached.getPath());
            else {
                String linked=getSharedPreferences("quran_audio_links",MODE_PRIVATE).getString(name,null);
                boolean supplied=false;
                if(linked!=null && (recording || reciter==Reciter.LOCAL)){
                    try{next.setDataSource(this,Uri.parse(linked));supplied=true;}
                    catch(Exception revoked){next.reset();next.setAudioAttributes(attributes());next.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);}
                }
                if(!supplied && !recording && reciter==Reciter.ALAFASY){
                    try { Pack.verify(this,"solo/audio/"+name); } catch(java.io.FileNotFoundException absent){}
                    try(android.content.res.AssetFileDescriptor asset=getAssets().openFd("solo/audio/"+name)){
                        next.setDataSource(asset.getFileDescriptor(),asset.getStartOffset(),asset.getLength());supplied=true;
                    }catch(java.io.IOException absent){ }
                }
                if(!supplied){
                    if(recording && "sw".equals(recordedLanguage)){end(R.string.quran_sw_local_notice);return;}
                    if(!recording && reciter==Reciter.LOCAL){end(R.string.voice_local_only);return;}
                    if(!network){end(R.string.quran_audio_missing);return;}
                    next.setDataSource(recording ? "https://d.quranenc.com/data/audio/english_rwwad_merged/en-"
                            +String.format(Locale.ROOT,"%03d.mp3",queue.chapter()+1) : reciter.url(name));
                }
            }
            next.setOnPreparedListener(ready -> {
                if (token!=generation || player!=ready || destroyed) return;
                prepared=true;
                if (!paused) {
                    if (!gainFocus()) { end(R.string.quran_audio_failed); return; }
                    ready.start();
                }
                publish();
            });
            next.setOnCompletionListener(done -> {
                if (player!=done || token!=generation || destroyed) return;
                if (!recording && translation!=null) speakTranslation();
                else advance();
            });
            next.setOnErrorListener((failed,what,extra) -> {
                if (player==failed && token==generation) end(R.string.quran_audio_failed); return true;
            });
            next.prepareAsync(); publish();
        } catch (Exception unavailable) { end(R.string.quran_audio_failed); }
    }
    private void advance() { if(queue != null && --remaining>0) { prepareCurrent(); return; } if (queue != null && queue.advance(false)) prepareCurrent(); else end(0); }
    private void skip(boolean previous) {
        if (queue == null) { end(0); return; }
        if (previous ? queue.previous() : queue.advance(true)) prepareCurrent();
        else end(0);
    }
    private boolean gainFocus() { return audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED; }
    private void pause(boolean temporaryLoss) {
        if (queue==null) {
            if(loading){paused=true;resumeOnGain=false;main.removeCallbacks(pauseTimeout);main.postDelayed(pauseTimeout,120000);publish();}
            else end(0);
            return;
        }
        if (paused) { if (!temporaryLoss) {resumeOnGain=false;audio.abandonAudioFocusRequest(focus);} return; }
        resumeOnGain=temporaryLoss; paused=true;
        if (translating) { if (voice!=null) voice.stop(); pendingSpeech=null; ++speechRequest; }
        else if (prepared && player!=null) player.pause();
        // Explicit pause releases audio focus; transient interruption retains it for the gain event.
        if (!temporaryLoss) audio.abandonAudioFocusRequest(focus);
        main.removeCallbacks(pauseTimeout); main.postDelayed(pauseTimeout,120000); publish();
    }
    private void resume() {
        if (queue==null) { end(0); return; }
        if (!gainFocus()) { end(R.string.quran_audio_failed); return; }
        main.removeCallbacks(pauseTimeout); paused=false; resumeOnGain=false;
        if (translating) speakTranslation();
        else if (prepared && player!=null) player.start();
        publish();
    }
    private void speakTranslation() {
        if (translation==null || queue==null) { advance(); return; }
        translating=true; publish();
        final int token=generation;
        pendingSpeech=() -> {
            if (destroyed || paused || token!=generation) return;
            java.util.Set<android.speech.tts.Voice> available=voice.getVoices();
            android.speech.tts.Voice installed=available==null ? null : available.stream()
                    .filter(v -> !v.isNetworkConnectionRequired() && language.equals(v.getLocale().getLanguage())
                            && (v.getFeatures()==null || !v.getFeatures().contains("notInstalled")))
                    .max(java.util.Comparator.comparingInt(android.speech.tts.Voice::getQuality)).orElse(null);
            if (!Boolean.TRUE.equals(voiceReady) || installed==null
                    || voice.setVoice(installed)!=android.speech.tts.TextToSpeech.SUCCESS) { end(R.string.quran_voice_missing); return; }
            final long request=++speechRequest;
            List<String> chunks=chunks(translation.text[queue.index()]);
            if (chunks.isEmpty()) { advance(); return; }
            String finalId=request+":"+(chunks.size()-1);
            voice.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                public void onStart(String id) { }
                public void onDone(String id) { main.post(() -> { if (request==speechRequest && token==generation && !paused && id.equals(finalId)) advance(); }); }
                public void onError(String id) { main.post(() -> { if (request==speechRequest && token==generation) end(R.string.quran_voice_missing); }); }
            });
            for (int i=0;i<chunks.size();i++) if (voice.speak(chunks.get(i),i==0?0:1,null,request+":"+i)==android.speech.tts.TextToSpeech.ERROR) { end(R.string.quran_voice_missing); return; }
        };
        if (voice==null) voice=new android.speech.tts.TextToSpeech(this,status -> main.post(() -> {
            if (destroyed) return; voiceReady=status==android.speech.tts.TextToSpeech.SUCCESS; runSpeech();
        }));
        else if (voiceReady!=null) runSpeech();
    }
    private void runSpeech() { Runnable action=pendingSpeech; pendingSpeech=null; if (action!=null) action.run(); }
    private static List<String> chunks(String text) {
        List<String> result=new ArrayList<>(); int limit=android.speech.tts.TextToSpeech.getMaxSpeechInputLength();
        for (int start=0;start<text.length();) {
            int end=Math.min(start+limit,text.length());
            if (end<text.length()) { int space=text.lastIndexOf(' ',end-1); if (space>start) end=space+1;
                if (Character.isHighSurrogate(text.charAt(end-1))) --end; }
            result.add(text.substring(start,end)); start=end;
        }
        return result;
    }
    private void stopSpeech() { pendingSpeech=null; ++speechRequest; if (voice!=null) voice.stop(); translating=false; }
    private void releasePlayer() { prepared=false; if (player!=null) { player.release(); player=null; } }
    private Snapshot snapshot() {
        int position=0,duration=0;
        try { if (prepared && player!=null) { position=player.getCurrentPosition(); duration=player.getDuration(); } } catch (RuntimeException ignored) { }
        return new Snapshot(queue!=null || loading,paused,!prepared,translating,recording,queue==null?-1:queue.index(),position,duration,error,language);
    }
    private void publish() {
        Snapshot state=snapshot();
        long actions=PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_SEEK_TO;
        int mode=!state.active?PlaybackState.STATE_STOPPED:state.paused?PlaybackState.STATE_PAUSED:
                state.preparing?PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PLAYING;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions).setState(mode,state.position,state.paused?0:1).build());
        if (queue!=null && corpus!=null) {
            String title=corpus.surahByVerse[queue.index()].name;
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST,recording?("sw".equals(recordedLanguage)?local().getString(R.string.quran_sw_local):"QuranEnc · Rowwad"):reciter.label(local())+(reciter==Reciter.LOCAL?"":" · EveryAyah"))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION,state.duration).build());
            getSharedPreferences("quran_playback",MODE_PRIVATE).edit().putInt("last_index",queue.index()).putLong("last_at",System.currentTimeMillis()).apply();
            getSystemService(NotificationManager.class).notify(NOTIFICATION,notification());
        }
        for (Listener listener:new ArrayList<>(listeners)) listener.changed(state);
    }
    private PendingIntent action(String action,int code) { return PendingIntent.getForegroundService(this,code,
            new Intent(this,QuranPlaybackService.class).setAction(action),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT); }
    private Notification notification() {
        Context c=local();
        Intent open=new Intent(this,QuranReaderActivity.class).putExtra(QuranReaderActivity.EXTRA_AUDIO,true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (queue!=null && corpus!=null) {
            QuranCorpus.Surah chapter=corpus.surahByVerse[queue.index()];
            open.putExtra(QuranReaderActivity.EXTRA_SURAH,chapter.number).putExtra(QuranReaderActivity.EXTRA_AYAH,queue.index()-chapter.start+1);
        }
        PendingIntent view=PendingIntent.getActivity(this,22,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String title=queue==null || corpus==null ? c.getString(R.string.quran_media_channel) : corpus.surahByVerse[queue.index()].name;
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.edunoor_icon).setContentTitle(title)
                .setContentText(c.getString(translating?R.string.quran_voice_reading:paused?R.string.quran_paused:R.string.quran_media_channel))
                .setContentIntent(view).setDeleteIntent(action(STOP,25)).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(!paused).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,c.getString(R.string.hadith_previous),action(PREVIOUS,26)).build())
                .addAction(new Notification.Action.Builder(paused?android.R.drawable.ic_media_play:android.R.drawable.ic_media_pause,
                        c.getString(paused?R.string.quran_resume:R.string.quran_pause),action(paused?RESUME:PAUSE,23)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,c.getString(R.string.hadith_next),action(NEXT,27)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,c.getString(R.string.media_stop),action(STOP,24)).build())
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();
    }
    private void makeForeground() {
        session.setActive(true);
        Notification notice=notification();
        if (Build.VERSION.SDK_INT>=29) startForeground(NOTIFICATION,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTIFICATION,notice);
    }
    private void end(int reason) {
        ++generation; loading=false; error=reason; releasePlayer(); stopSpeech(); paused=false; resumeOnGain=false;
        audio.abandonAudioFocusRequest(focus); queue=null; publish();
        main.removeCallbacks(pauseTimeout); session.setActive(false); stopForeground(STOP_FOREGROUND_REMOVE);
        if(reason!=0){
            Context c=local();PendingIntent open=PendingIntent.getActivity(this,633,new Intent(this,QuranReaderActivity.class)
                    .putExtra(QuranReaderActivity.EXTRA_AUDIO,true),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            getSystemService(NotificationManager.class).notify(633,new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.edunoor_icon)
                    .setContentTitle(c.getString(R.string.quran_media_channel)).setContentText(c.getString(reason)).setContentIntent(open).setAutoCancel(true).build());
        }
        stopSelf();
    }
    @Override public void onTaskRemoved(Intent rootIntent) { /* Explicit media playback remains user-controlled. */ }
    @Override public void onDestroy() {
        try{unregisterReceiver(noisy);}catch(IllegalArgumentException ignored){ }
        destroyed=true; loading=false; if (instance==this) instance=null; ++generation; releasePlayer(); stopSpeech(); queue=null; publish();
        main.removeCallbacksAndMessages(null); worker.shutdownNow(); if (voice!=null) voice.shutdown();
        audio.abandonAudioFocusRequest(focus); session.release(); listeners.clear();
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
}
