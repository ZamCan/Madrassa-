package com.zamcan.madrassa.quran;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import android.speech.*;
import android.app.AlertDialog;
import com.zamcan.madrassa.domain.quran.RecitationReview;

public final class HifzPracticeActivity extends Activity {
    public static final String VERSE_INDEX = "practice_verse";
    private MediaRecorder microphone;
    private MediaPlayer player;
    private File recording;
    private TextView record, replay, status;
    private boolean reviewAvailable;
    private int verseIndex;
    private QuranCorpus corpus;
    private SharedPreferences history;
    private TextView check, due, speaker;
    private SpeechRecognizer recognizer;

    @Override protected void attachBaseContext(Context context) {
        super.attachBaseContext(LanguageManager.wrap(context));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        QuranPlaybackService.stop(this);
        history = getSharedPreferences("solo_hifz",MODE_PRIVATE);
        try { corpus = new QuranCorpus(this); }
        catch (Exception unavailable) { finish(); return; }
        verseIndex = Math.max(0, Math.min(getIntent().getIntExtra(VERSE_INDEX, history.getInt("resume",0)), corpus.verses.size() - 1));
        history.edit().putInt("resume",verseIndex).apply();
        QuranCorpus.Surah chapter = corpus.surahByVerse[verseIndex];
        int ayah = verseIndex - chapter.start + 1;
        recording = new File(getCacheDir(), "hifz-current.m4a");
        recording.delete();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(1);
        int inset = Math.round(20 * getResources().getDisplayMetrics().density);
        content.setPadding(inset, inset / 2, inset, inset);
        content.setBackgroundColor(getColor(R.color.edunoor_background));
        action(content, R.string.navigation_back, this::finish);
        label(content, getString(R.string.hifz_practice), 24);
        label(content, getString(R.string.quran_verse_menu, chapter.name, ayah), 17);
        LinearLayout navigation=row(content);
        action(navigation,R.string.hifz_pick,this::selectVerse);
        due=action(navigation,R.string.hifz_start,this::openReview);
        updateDue();
        speaker=action(content,R.string.voice_pick,()-> Reciter.choose(this,this::updateSpeaker));
        updateSpeaker();
        LinearLayout listen=row(content);
        action(listen,R.string.hifz_example,()->example(1));
        action(listen,R.string.hifz_repeat,()->example(3));
        action(content,R.string.media_stop,()->QuranPlaybackService.stop(this));
        TextView verse = label(content, corpus.verses.get(verseIndex), 28);
        verse.setTextDirection(View.TEXT_DIRECTION_RTL);
        verse.setVisibility(View.GONE);
        action(content, R.string.hifz_show_hide, () -> verse.setVisibility(
                verse.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        check=action(content,R.string.hifz_check,this::listen);
        check.setBackgroundResource(R.drawable.quran_study_primary);
        check.setTextColor(getColor(R.color.edunoor_walnut));
        status = label(content, "", 16);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout audio=row(content);
        record = action(audio, R.string.hifz_record, this::toggleRecording);
        replay = action(audio, R.string.hifz_replay, this::replayRecording);
        replay.setEnabled(false);
        action(content,R.string.hifz_clear,()->{
            finishRecording();stopPlayer();recording.delete();reviewAvailable=false;
            replay.setEnabled(false);status.setText("");
        });
        label(content,getString(R.string.hifz_explain),14);
        LinearLayout ratings=row(content);
        action(ratings,R.string.hifz_again,()->rate(false));
        action(ratings,R.string.hifz_known,()->rate(true));
        TextView next=action(content,R.string.hifz_next,()->moveTo(verseIndex+1));
        next.setEnabled(verseIndex+1<corpus.verses.size());
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content);
        setContentView(scroll);
    }

    private TextView action(LinearLayout content, int title, Runnable run) {
        TextView view = EduNoorButton.secondary(this, getString(title));
        if(content.getOrientation()==LinearLayout.HORIZONTAL)content.addView(view,new LinearLayout.LayoutParams(0,-2,1));
        else content.addView(view);
        view.setOnClickListener(button -> run.run());
        return view;
    }

    private TextView label(LinearLayout content, String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(getColor(R.color.edunoor_ink));
        view.setPadding(0, 12, 0, 12);
        content.addView(view);
        return view;
    }

    private LinearLayout row(LinearLayout body){
        LinearLayout row=new LinearLayout(this);
        row.setBaselineAligned(false);body.addView(row);return row;
    }
    private void updateSpeaker(){speaker.setText(getString(R.string.voice_pick)+" · "+Reciter.current(this).label(this));}
    private void example(int count) {
        if(microphone!=null)return;
        cancelListening();
        stopPlayer();
        Reciter r=Reciter.current(this);
        if(!r.available(this,corpus.filename(verseIndex))) {
            if(r==Reciter.LOCAL){ status.setText(R.string.voice_local_only);return; }
            if(!Reciter.online(this)){Reciter.allow(this,()->example(count));return;}
        }
        QuranPlaybackService.example(this,verseIndex,count);
    }
    private void moveTo(int index){
        if(index<0||index>=corpus.verses.size())return;
        finishRecording();cancelListening();stopPlayer();QuranPlaybackService.stop(this);
        getIntent().putExtra(VERSE_INDEX,index);
        recreate();
    }
    private void selectVerse(){
        String[] names=new String[114];
        for(QuranCorpus.Surah chapter:corpus.surahs) names[chapter.number-1]=chapter.number+" · "+chapter.name+" · "+chapter.transliteration;
        new AlertDialog.Builder(this).setTitle(R.string.hifz_pick).setItems(names,(d,i)->{
            QuranCorpus.Surah chapter=corpus.surahs.get(i);
            String[] numbers=new String[chapter.count];
            for(int n=0;n<numbers.length;n++)numbers[n]=chapter.number+":"+(n+1);
            new AlertDialog.Builder(this).setTitle(chapter.name).setItems(numbers,(d2,n)->moveTo(chapter.start+n)).show();
        }).show();
    }
    private void rate(boolean remembered){
        long today=LocalDate.now().toEpochDay();
        String key="interval"+verseIndex;
        int days=history.getInt(key,0);
        if(!remembered||history.getLong("due"+verseIndex,0)<=today)
            days=RecitationReview.interval(days,remembered);
        long date=remembered ? Math.max(today+days,history.getLong("due"+verseIndex,0)) : today;
        if(history.getLong("due"+verseIndex,0)>today && remembered)date=history.getLong("due"+verseIndex,0);
        history.edit().putInt(key,days).putLong("due"+verseIndex,date).apply();
        status.setText(getString(R.string.hifz_saved, LocalDate.ofEpochDay(date).toString()));
        updateDue();
    }
    private ArrayList<Integer> dueNow(){
        ArrayList<Integer> reviews=new ArrayList<>();
        long today=LocalDate.now().toEpochDay();
        for(Map.Entry<String,?> entry:history.getAll().entrySet()){
            String key=entry.getKey();
            if(!key.matches("due[0-9]{1,4}")||!(entry.getValue() instanceof Long)||(Long)entry.getValue()>today)continue;
            int index=Integer.parseInt(key.substring(3));
            if(index<corpus.verses.size())reviews.add(index);
        }
        java.util.Collections.sort(reviews);
        return reviews;
    }
    private void updateDue(){
        int count=dueNow().size();
        due.setText(getString(R.string.hifz_due,count));due.setEnabled(count>0);
    }
    private void openReview(){
        ArrayList<Integer> ids=dueNow();
        String[] titles=new String[ids.size()];
        for(int n=0;n<ids.size();n++){
            int index=ids.get(n);QuranCorpus.Surah c=corpus.surahByVerse[index];
            titles[n]=getString(R.string.quran_verse_menu,c.name,index-c.start+1);
        }
        new AlertDialog.Builder(this).setTitle(due.getText()).setItems(titles,(d,n)->moveTo(ids.get(n))).show();
    }
    private void cancelListening(){
        SpeechRecognizer old=recognizer;recognizer=null;
        if(old!=null){old.cancel();old.destroy();}
        if(check!=null)check.setText(R.string.hifz_check);
    }
    private void listen(){
        if(recognizer!=null){recognizer.stopListening();return;}
        if(microphone!=null)return;
        if(android.os.Build.VERSION.SDK_INT<31||!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){
            status.setText(R.string.hifz_offline);return;
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},2);return;
        }
        stopPlayer();QuranPlaybackService.stop(this);
        try {
            SpeechRecognizer local=SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            recognizer=local;
            local.setRecognitionListener(new RecognitionListener(){
                public void onReadyForSpeech(Bundle b){if(recognizer==local)status.setText(R.string.hifz_listen);}
                public void onBeginningOfSpeech(){}
                public void onRmsChanged(float v){}
                public void onBufferReceived(byte[] b){}
                public void onEndOfSpeech(){}
                public void onPartialResults(Bundle b){}
                public void onEvent(int t,Bundle b){}
                public void onError(int error){
                    if(recognizer!=local)return;
                    cancelListening();
                    status.setText(error==SpeechRecognizer.ERROR_NO_MATCH||error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT?
                        R.string.hifz_retry:R.string.hifz_offline);
                }
                public void onResults(Bundle b){
                    if(recognizer!=local)return;
                    cancelListening();
                    ArrayList<String> results=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    float[] confidence=b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
                    if(results==null||results.isEmpty()||confidence==null||confidence.length==0){
                        status.setText(R.string.hifz_retry);return;
                    }
                    RecitationReview review=RecitationReview.compare(corpus.verses.get(verseIndex),results.get(0),confidence[0]);
                    if(review.result==RecitationReview.Result.REVIEW){
                        status.setText(getString(R.string.hifz_phrase)+"\n"+review.phrase);
                        if(Reciter.current(HifzPracticeActivity.this).available(HifzPracticeActivity.this,corpus.filename(verseIndex))
                            || Reciter.online(HifzPracticeActivity.this))example(1);
                    } else status.setText(review.result==RecitationReview.Result.MATCH?R.string.hifz_match:R.string.hifz_retry);
                }
            });
            Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-SA")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
            check.setText(R.string.hifz_end);status.setText(R.string.hifz_listen);
            local.startListening(i);
        } catch(RuntimeException unavailable){cancelListening();status.setText(R.string.hifz_offline);}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] granted){
        super.onRequestPermissionsResult(request,permissions,granted);
        if(granted.length>0&&granted[0]==PackageManager.PERMISSION_GRANTED){
            if(request==2)listen();else if(request==1)toggleRecording();
        } else status.setText(R.string.hifz_audio_error);
    }
    private void toggleRecording() {
        cancelListening();
        if (microphone != null) { finishRecording(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        stopPlayer();
        QuranPlaybackService.stop(this);
        recording.delete();
        reviewAvailable = false;
        replay.setEnabled(false);
        try {
            microphone = new MediaRecorder();
            microphone.setAudioSource(MediaRecorder.AudioSource.MIC);
            microphone.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            microphone.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            microphone.setOutputFile(recording.getAbsolutePath());
            microphone.setMaxDuration(120000);
            microphone.setOnInfoListener((recorder, what, extra) -> {
                if (recorder == microphone && what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finishRecording();
            });
            microphone.setOnErrorListener((recorder, what, extra) -> {
                if (recorder != microphone) return;
                releaseMicrophone();
                recording.delete();
                record.setText(R.string.hifz_record);
                status.setText(R.string.hifz_audio_error);
            });
            microphone.prepare();
            microphone.start();
            record.setText(R.string.hifz_stop);
            status.setText(R.string.hifz_recording);
        } catch (Exception failure) {
            releaseMicrophone();
            recording.delete();
            status.setText(R.string.hifz_audio_error);
        }
    }

    private void finishRecording() {
        if (microphone == null) return;
        try { microphone.stop(); reviewAvailable = recording.length() > 0; }
        catch (RuntimeException tooShort) { recording.delete(); reviewAvailable = false; }
        finally { releaseMicrophone(); }
        replay.setEnabled(reviewAvailable);
        record.setText(R.string.hifz_record);
        status.setText(reviewAvailable ? R.string.hifz_replay : R.string.hifz_audio_error);
    }

    private void releaseMicrophone() {
        if (microphone != null) { microphone.release(); microphone = null; }
    }

    private void replayRecording() {
        cancelListening();
        if (microphone != null || !reviewAvailable) return;
        QuranPlaybackService.stop(this);
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(recording.getAbsolutePath());
            player.setOnCompletionListener(done -> stopPlayer());
            player.prepare();
            player.start();
        } catch (Exception failure) {
            stopPlayer();
            status.setText(R.string.hifz_audio_error);
        }
    }

    private void stopPlayer() {
        if (player != null) { player.release(); player = null; }
    }

    @Override protected void onStop() {
        cancelListening();
        finishRecording();
        stopPlayer();
        QuranPlaybackService.stop(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (recording != null) recording.delete();
        super.onDestroy();
    }
}
