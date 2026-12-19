package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.AudioManager;
import com.zamcan.madrassa.voice.VoiceAudioFocus;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.quran.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Offline, ayah-by-ayah cinematic playback. Only manifest-verified assets are used.
 *  Phrase cues and background playback are not yet supported. */
public final class CinematicQuranActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String,String> arabic = new HashMap<>();
    private final Map<String,String> translations = new HashMap<>();
    private final Map<String,String> editions = new HashMap<>();
    private final Map<String,Track> tracks = new HashMap<>();
    private TextView heading, verse, meaning, status, attribution;
    private Button play, previous, next, repeat;
    private SeekBar seek;
    private LinearLayout scene;
    private MediaPlayer player;
    private VoiceAudioFocus focus;
    private boolean checkingAudio;
    private int surah=1, ayah=1, generation=0;
    private boolean ready, loading, resumed, looping, dark, dragging;
    private String language="sw", reciter="";
    private static final String[] LANGS={"ar","sw","en","both"};
    private static final class Track {
        final String asset, hash;
        Track(String asset,String hash){this.asset=asset;this.hash=hash;}
    }
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(LanguageManager.wrap(base));}
    private String l(String en,String sw,String ar){String c=LanguageManager.getLanguage(this);return "ar".equals(c)?ar:"sw".equals(c)?sw:en;}
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(int sp){TextView t=new TextView(this);t.setTextSize(sp);t.setGravity(Gravity.CENTER);t.setTextColor(0xff473323);return t;}
    private Button button(String label){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setMinHeight(dp(48));return b;}
    private String key(int s,int a){return s+":"+a;}
    private String current(){return key(surah,ayah);}
    private byte[] read(String path)throws Exception{try(InputStream in=getAssets().open(path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}}
    private JSONObject json(String path)throws Exception{return new JSONObject(new String(read(path),java.nio.charset.StandardCharsets.UTF_8));}
    private String required(JSONObject o,String k)throws Exception{String v=o.getString(k).trim();if(v.isEmpty())throw new IOException("Missing "+k);return v;}
    private JSONArray checkedRows(String path,JSONObject manifest)throws Exception{
        if(!path.equals(manifest.getString("asset")))throw new IOException("Asset mismatch");
        required(manifest,"source");required(manifest,"license");
        byte[] bytes=read(path);
        QuranAssetIntegrity.verify(new ByteArrayInputStream(bytes),manifest.getString("sha256"));
        return new JSONArray(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
    }
    private void load() throws Exception {
        JSONObject manifest=json("quran/manifest.json");
        if(manifest.getInt("verseCount")!=6236||manifest.getInt("surahCount")!=114)throw new IOException("Corpus coverage");
        JSONArray rows=checkedRows("quran/corpus.json",manifest);
        List<QuranCorpusValidator.Verse> all=new ArrayList<>();
        for(int i=0;i<rows.length();i++){JSONObject v=rows.getJSONObject(i);all.add(new QuranCorpusValidator.Verse(v.getInt("surah"),v.getInt("ayah"),v.getString("arabic")));}
        QuranCorpusValidator.validate(all);
        for(QuranCorpusValidator.Verse v:all)arabic.put(key(v.surah,v.ayah),v.arabic);
        for(String lang:new String[]{"sw","en"})try{
            JSONObject m=json("quran/translation-"+lang+"-manifest.json");
            if(!lang.equals(m.getString("language")))throw new IOException("Language mismatch");
            String translator=required(m,"translator");
            JSONArray ts=checkedRows("quran/translation-"+lang+".json",m);
            Map<String,String> verified=new HashMap<>();
            for(int i=0;i<ts.length();i++){JSONObject v=ts.getJSONObject(i);String k=key(v.getInt("surah"),v.getInt("ayah"));if(!arabic.containsKey(k)||verified.put(lang+":"+k,required(v,"text"))!=null)throw new IOException("Translation coverage");}
            if(verified.size()==6236){translations.putAll(verified);editions.put(lang,translator);}
        }catch(Exception unavailable){/* Explicit missing translation in render. */}
        try {
            JSONObject pack=json("quran/cinematic/manifest.json");
            required(pack,"source");required(pack,"license");required(pack,"riwayah");
            String namedReciter=required(pack,"reciter");
            if(!"human-recitation".equals(pack.getString("kind")))throw new IOException("Not recitation");
            JSONArray items=pack.getJSONArray("tracks");
            Map<String,Track> checked=new HashMap<>();
            for(int i=0;i<items.length();i++){JSONObject t=items.getJSONObject(i);String k=key(t.getInt("surah"),t.getInt("ayah"));String asset=t.getString("asset"), hash=t.getString("sha256");
                if(!arabic.containsKey(k)||!asset.matches("quran/cinematic/audio/[0-9]{6}\\.mp3")||!hash.matches("[a-fA-F0-9]{64}")||!asset.endsWith(String.format(Locale.ROOT,"%03d%03d.mp3",t.getInt("surah"),t.getInt("ayah")))||checked.put(k,new Track(asset,hash))!=null)throw new IOException("Invalid track");}
            tracks.putAll(checked);reciter=namedReciter;
        }catch(Exception unavailable){/* No lesson-audio fallback. */}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        focus=new VoiceAudioFocus(this);
        language=getPreferences(MODE_PRIVATE).getString("language","sw");
        dark=getPreferences(MODE_PRIVATE).getBoolean("dark",false);
        if(state!=null){surah=state.getInt("surah",1);ayah=state.getInt("ayah",1);}
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(12));root.setBackgroundColor(0xffeee4d3);
        Button choose=button(l("Choose Surah","Chagua sura","اختر السورة"));root.addView(choose);choose.setOnClickListener(v->chooseSurah());
        heading=text(18);heading.setTypeface(null,Typeface.BOLD);root.addView(heading);
        scene=new LinearLayout(this);scene.setOrientation(LinearLayout.VERTICAL);scene.setGravity(Gravity.CENTER);scene.setPadding(dp(20),dp(20),dp(20),dp(20));
        ScrollView viewport=new ScrollView(this);viewport.setFillViewport(true);viewport.addView(scene);root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
        verse=text(30);verse.setTextDirection(View.TEXT_DIRECTION_RTL);verse.setLineSpacing(dp(5),1.15f);scene.addView(verse);
        meaning=text(19);meaning.setPadding(0,dp(18),0,dp(12));scene.addView(meaning);
        attribution=text(12);scene.addView(attribution);
        status=text(13);status.setPadding(0,dp(8),0,dp(8));root.addView(status);
        seek=new SeekBar(this);seek.setEnabled(false);root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){dragging=true;}public void onStopTrackingTouch(SeekBar s){dragging=false;if(ready&&player!=null)player.seekTo(s.getProgress());}public void onProgressChanged(SeekBar s,int p,boolean user){}});
        LinearLayout controls=new LinearLayout(this);previous=button("‹");play=button(l("Play","Cheza","تشغيل"));next=button("›");repeat=button("↻");
        previous.setContentDescription(l("Previous ayah","Aya iliyopita","الآية السابقة"));next.setContentDescription(l("Next ayah","Aya inayofuata","الآية التالية"));
        for(Button b:new Button[]{previous,play,next,repeat})controls.addView(b,new LinearLayout.LayoutParams(0,-2,b==play?2:1));root.addView(controls);
        previous.setOnClickListener(v->move(-1));next.setOnClickListener(v->move(1));play.setOnClickListener(v->toggle());repeat.setOnClickListener(v->{looping=!looping;repeat.setText(looping?"↻  ✓":"↻");repeat.setContentDescription(looping?"Repeat on":"Repeat off");});
        LinearLayout settings=new LinearLayout(this);Button lang=button(l("Language","Lugha","اللغة")),theme=button(l("Theme","Mandhari","المظهر"));
        settings.addView(lang,new LinearLayout.LayoutParams(0,-2,1));settings.addView(theme,new LinearLayout.LayoutParams(0,-2,1));root.addView(settings);
        lang.setOnClickListener(v->new AlertDialog.Builder(this).setItems(new String[]{"العربية","Kiswahili","English","Kiswahili + English"},(d,i)->{language=LANGS[i];getPreferences(MODE_PRIVATE).edit().putString("language",language).apply();render(false);}).show());
        theme.setOnClickListener(v->{dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();render(false);});
        setContentView(root);setControls(false);status.setText(l("Checking Quran resources…","Inakagua rasilimali…","جارٍ التحقق من الموارد…"));paint();
        loading=true;
        io.execute(()->{try{load();handler.post(()->{if(!isDestroyed()){loading=false;render(false);}});}catch(Exception e){handler.post(()->{if(!isDestroyed()){loading=false;status.setText(l("Verified Quran corpus not installed.","Qur'ani iliyothibitishwa haijasakinishwa.","المصحف الموثق غير مثبت."));}});}});
    }
    private void paint(){GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,dark?new int[]{0xff182223,0xff30302a}:new int[]{0xfffff8e7,0xffead9b8});bg.setCornerRadius(dp(16));bg.setStroke(dp(1),0xffb69864);scene.setBackground(bg);for(TextView t:new TextView[]{verse,meaning,attribution})t.setTextColor(dark?0xfff4e8d0:0xff473323);}
    private void chooseSurah(){if(loading)return;String[] names=new String[114];for(int i=0;i<114;i++)names[i]=(i+1)+" · "+QuranKnowledgeCatalog.surahName(i+1);new AlertDialog.Builder(this).setItems(names,(d,i)->{stop();surah=i+1;ayah=1;render(false);}).show();}
    private void setControls(boolean enabled){play.setEnabled(enabled);previous.setEnabled(enabled);next.setEnabled(enabled);}
    private void render(boolean fade){
        paint();if(loading)return;heading.setText(QuranKnowledgeCatalog.surahName(surah)+"  ·  "+current());
        String a=arabic.get(current());if(a==null){setControls(false);verse.setText("");meaning.setText("");attribution.setText("");status.setText(l("Verified Quran corpus unavailable.","Qur'ani iliyothibitishwa haipatikani.","المصحف الموثق غير متاح."));return;}
        setControls(true);play.setEnabled(!checkingAudio&&tracks.containsKey(current()));
        StringBuilder m=new StringBuilder(),credit=new StringBuilder();
        for(String c:new String[]{"sw","en"})if(language.equals(c)||language.equals("both")){if(m.length()>0)m.append("\n\n");String t=translations.get(c+":"+current());m.append(t==null?(c.equals("sw")?"Tafsiri haipatikani":"Translation unavailable"):t);if(editions.containsKey(c)){if(credit.length()>0)credit.append(" · ");credit.append(editions.get(c));}}
        verse.setText(a);meaning.setText(m.toString());attribution.setText(credit.toString());
        if(fade&&android.animation.ValueAnimator.areAnimatorsEnabled()){scene.animate().cancel();scene.setAlpha(.35f);scene.animate().alpha(1f).setDuration(280).start();}else{scene.animate().cancel();scene.setAlpha(1f);}
        status.setText(tracks.containsKey(current())?reciter:l("Verified recitation not installed for this ayah.","Kisomo kilichothibitishwa hakipo kwa aya hii.","لا توجد تلاوة موثقة لهذه الآية."));
    }
    private void move(int by){if(loading)return;int dest=ayah+by;int s=surah;if(dest<1){if(s<=1)return;s--;dest=1;while(arabic.containsKey(key(s,dest+1)))dest++;}else if(!arabic.containsKey(key(s,dest))){if(s>=114)return;s++;dest=1;}if(!arabic.containsKey(key(s,dest)))return;boolean was=ready&&player!=null&&player.isPlaying();stop();surah=s;ayah=dest;render(true);if(was)start();}
    private void toggle(){
        if(loading||checkingAudio)return;
        if(ready&&player!=null){
            if(player.isPlaying())pausePlayback();
            else resumePlayback();
            return;
        }
        start();
    }
    private void pausePlayback(){
        if(ready&&player!=null&&player.isPlaying())player.pause();
        focus.release();
        play.setText(l("Play","Cheza","تشغيل"));
    }
    private void resumePlayback(){
        if(!ready||player==null||!resumed)return;
        if(!focus.acquire(VoiceAudioFocus.mediaAttributes(),AudioManager.AUDIOFOCUS_GAIN,
                this::pausePlayback)){
            status.setText(l("Audio focus unavailable.","Sauti inatumiwa na programu nyingine.","الصوت غير متاح الآن."));
            play.setText(l("Play","Cheza","تشغيل"));
            return;
        }
        try{
            player.start();
            play.setText(l("Pause","Sitisha","إيقاف مؤقت"));
            status.setText(reciter);
        }catch(RuntimeException failure){
            stop();
            status.setText(l("Audio unavailable.","Sauti haipatikani.","الصوت غير متاح."));
        }
    }
    private void start(){
        Track track=tracks.get(current());if(track==null||!resumed)return;stop();final int token=generation;checkingAudio=true;play.setEnabled(false);status.setText(l("Checking audio…","Inakagua sauti…","جارٍ التحقق من الصوت…"));
        io.execute(()->{try(InputStream in=getAssets().open(track.asset)){QuranAssetIntegrity.verify(in,track.hash);handler.post(()->{if(token==generation&&resumed&&!isDestroyed())prepare(track);});}
        catch(Exception e){handler.post(()->{if(token==generation&&resumed){checkingAudio=false;play.setEnabled(true);status.setText(l("Audio failed integrity check or is missing.","Sauti haipo au haijathibitishwa.","الصوت غير متاح أو غير موثق."));}});}});
    }
    private void prepare(Track track){
        try{MediaPlayer p=new MediaPlayer();player=p;p.setAudioAttributes(VoiceAudioFocus.mediaAttributes());
            try(AssetFileDescriptor fd=getAssets().openFd(track.asset)){p.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());}
            p.setOnPreparedListener(m->{if(player!=m||!resumed)return;ready=true;checkingAudio=false;seek.setMax(m.getDuration());seek.setEnabled(true);play.setEnabled(true);resumePlayback();});
            p.setOnCompletionListener(m->{if(player!=m)return;stop();if(looping){start();return;}if(arabic.containsKey(key(surah,ayah+1))){ayah++;render(true);start();}else render(false);});
            p.setOnErrorListener((m,w,e)->{if(player==m){stop();render(false);status.setText(l("Audio could not be played.","Sauti haikuweza kuchezwa.","تعذر تشغيل الصوت."));}return true;});p.prepareAsync();
        }catch(Exception e){stop();render(false);status.setText(l("Audio unavailable.","Sauti haipatikani.","الصوت غير متاح."));}
    }
    private void stop(){generation++;ready=false;checkingAudio=false;dragging=false;focus.release();if(player!=null){MediaPlayer old=player;player=null;old.release();}seek.setEnabled(false);seek.setProgress(0);play.setText(l("Play","Cheza","تشغيل"));play.setEnabled(tracks.containsKey(current()));}
    private final Runnable ticker=new Runnable(){public void run(){if(!resumed)return;if(ready&&player!=null&&!dragging)seek.setProgress(player.getCurrentPosition());handler.postDelayed(this,250);}};
    @Override protected void onStart(){super.onStart();resumed=true;handler.post(ticker);}
    @Override protected void onStop(){resumed=false;handler.removeCallbacks(ticker);stop();super.onStop();}
    @Override protected void onSaveInstanceState(Bundle b){b.putInt("surah",surah);b.putInt("ayah",ayah);super.onSaveInstanceState(b);}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);io.shutdownNow();super.onDestroy();}
}
