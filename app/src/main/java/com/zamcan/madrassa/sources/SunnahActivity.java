package com.zamcan.madrassa.sources;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.speech.tts.*;
import android.text.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.quran.Pack;
import com.zamcan.madrassa.solo.ScriptureLink;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;

/** Offline publisher editions. A draft never becomes part of a hadith or ayah. */
public final class SunnahActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private String lang,notice,selected="",query="";
    private int topic=-1,position,request;
    private boolean savedOnly;
    private List<Entry> entries=Collections.emptyList();
    private LinearLayout root;
    private TextToSpeech speech;
    private ListView results;
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private static final String[] LANGS={"sw","en","ar"};
    private static final String[] NAMES={"Kiswahili","English","العربية"};
    // Local reading suggestions, not quotations or fiqh rulings. Each ID must exist in every edition.
    private static final int[][] TOPICS={
        {R.string.study_intent,98,5,18,110,66511,6460},
        {R.string.study_words,33,70,49,12,10101,66541},
        {R.string.study_mercy,49,10,90,17,8289,66520},
        {R.string.study_families,17,23,30,21,3260,6460},
        {R.string.study_learning,20,114,96,1,65047,65566},
        {R.string.study_giving,2,261,2,264,66527,65566},
        {R.string.study_salah,5,6,2,43,65004,3365},
        {R.string.study_dhikr,13,28,33,41,66541,65004}
    };
    private static final class Entry {
        final String id,title,key,body,arabic,grade,source,explanation,benefits,link;
        Entry(JSONArray row,boolean ar)throws Exception{
            id=row.getString(0);title=row.getString(ar?1:2);body=row.getString(ar?2:4);
            arabic=ar?"":row.getString(3);grade=row.getString(ar?6:11);
            source=row.getString(ar?7:12);explanation=row.getString(ar?3:6);
            benefits=row.getString(ar?5:8);link=row.getString(ar?8:14);
            key=normalize(title+" "+body+" "+arabic);
        }
    }
    private static final java.util.regex.Pattern MARKS=java.util.regex.Pattern.compile("[\\p{M}ـ]");
    private static String normalize(String input){
        return MARKS.matcher(input.toLowerCase(Locale.ROOT)).replaceAll("").replace('أ','ا').replace('إ','ا').replace('آ','ا');
    }
    @Override protected void attachBaseContext(Context c){super.attachBaseContext(LanguageManager.wrap(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("sunnah_study",MODE_PRIVATE);
        lang=prefs.getString("edition",LanguageManager.getLanguage(this));
        if(!Arrays.asList(LANGS).contains(lang))lang="sw";
        if(state!=null){
            selected=state.getString("selection","");topic=state.getInt("topic",-1);
            query=state.getString("query","");savedOnly=state.getBoolean("saved");
            position=state.getInt("position");
        }
        root=column();root.setPadding(dp(15),dp(8),dp(15),dp(6));
        root.setBackgroundColor(getColor(R.color.edunoor_background));setContentView(root);
        load();
    }
    private LinearLayout column(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    private LinearLayout row(LinearLayout parent){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setBaselineAligned(false);
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private TextView button(LinearLayout parent,String title,Runnable task){
        TextView b=EduNoorButton.secondary(this,title);b.setMinHeight(dp(48));b.setOnClickListener(v->task.run());
        parent.addView(b,parent.getOrientation()==LinearLayout.HORIZONTAL?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));return b;
    }
    private TextView line(LinearLayout parent,String value,int sp){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(getColor(R.color.edunoor_ink));
        t.setLineSpacing(dp(3),1.12f);t.setPadding(dp(4),dp(8),dp(4),dp(8));
        if(sp>=19)t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        parent.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private LinearLayout page(){
        ScrollView view=new ScrollView(this);LinearLayout body=column();view.addView(body);
        root.addView(view,new LinearLayout.LayoutParams(-1,0,1));return body;
    }
    private void header(){
        stopSpeech();request++;root.removeAllViews();results=null;
        LinearLayout bar=row(root);
        button(bar,getString(R.string.navigation_back),this::back);
        button(bar,NAMES[Arrays.asList(LANGS).indexOf(lang)],()->new AlertDialog.Builder(this)
                .setItems(NAMES,(d,i)->{lang=LANGS[i];prefs.edit().putString("edition",lang).apply();position=0;load();}).show());
        button(bar,getString(R.string.study_talk),()->{remember();selected="";topic=-2;plans();});
    }
    private void load(){
        header();line(root,getString(R.string.study_loading),18);
        String language=lang;
        int token=request;
        worker.execute(()->{
            try{
                String path="hadith/"+language+".jsonl.gzip";
                Pack.verify(this,path);
                ArrayList<Entry> data=new ArrayList<>();
                try(BufferedReader r=new BufferedReader(new InputStreamReader(
                        new GZIPInputStream(getAssets().open(path)),"UTF-8"))){
                    String info=new JSONArray(r.readLine()).getString(0);
                    String value;
                    while((value=r.readLine())!=null){
                        if(Thread.interrupted())return;
                        data.add(new Entry(new JSONArray(value),"ar".equals(language)));
                    }
                    main.post(()->{
                        if(isDestroyed()||isFinishing()||token!=request)return;
                        entries=data;notice=info;
                        if(!selected.isEmpty())detail(selected);
                        else if(topic>=0)plan(topic);
                        else if(topic==-2)plans();
                        else list();
                    });
                }
            }catch(Exception invalid){main.post(()->{
                if(!isDestroyed()&&token==request)line(root,getString(R.string.study_unavailable),16);
            });}
        });
    }
    private void remember(){if(results!=null)position=results.getFirstVisiblePosition();}
    private void list(){
        header();topic=-1;selected="";
        line(root,getString(R.string.study_range,entries.size(),"HadeethEnc"),19);
        EditText search=new EditText(this);search.setSingleLine();search.setHint(R.string.study_search);
        search.setText(query);search.setTextColor(getColor(R.color.edunoor_ink));search.setMinHeight(dp(48));root.addView(search);
        LinearLayout bar=row(root);
        button(bar,getString(savedOnly?R.string.study_all:R.string.study_saved),()->{savedOnly=!savedOnly;position=0;list();});
        button(bar,getString(R.string.study_published),()->new AlertDialog.Builder(this).setMessage(notice)
                .setPositiveButton(R.string.dialog_ok,null).show());
        results=new ListView(this);results.setDividerHeight(dp(1));
        root.addView(results,new LinearLayout.LayoutParams(-1,0,1));
        filter();
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable text){query=text.toString();position=0;filter();}
        });
    }
    private void filter(){
        if(results==null)return;
        int token=++request;String q=normalize(query.trim());
        boolean bookmarks=savedOnly;
        List<Entry> data=entries;
        Set<String> marks=new HashSet<>(prefs.getStringSet("marks",Collections.emptySet()));
        main.postDelayed(()->{
            if(request!=token||isDestroyed())return;
            worker.execute(()->{
                List<Entry> found=new ArrayList<>();
                for(Entry e:data) if((!bookmarks||marks.contains(e.id))&&(e.id.equals(q)||e.key.contains(q)))found.add(e);
                main.post(()->{
                    if(isDestroyed()||request!=token||results==null)return;
                    results.setAdapter(new BaseAdapter(){
                        public int getCount(){return Math.max(found.size(),1);}
                        public Object getItem(int i){return found.isEmpty()?null:found.get(i);}
                        public long getItemId(int i){return i;}
                        public View getView(int i,View recycled,ViewGroup parent){
                            TextView t=recycled==null?new TextView(SunnahActivity.this):(TextView)recycled;
                            t.setTextSize(17);t.setTextColor(getColor(R.color.edunoor_ink));t.setPadding(dp(6),dp(16),dp(6),dp(16));
                            t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);t.setMinHeight(dp(55));
                            if(found.isEmpty())t.setText(R.string.study_no);
                            else {Entry e=found.get(i);t.setText((marks.contains(e.id)?"★  ":"")+e.id+"   "+e.title);}
                            return t;
                        }
                    });
                    results.setOnItemClickListener((p,v,i,id)->{if(!found.isEmpty()){remember();detail(found.get(i).id);}});
                    results.setSelection(Math.min(position,Math.max(found.size()-1,0)));
                });
            });
        },q.isEmpty()?0:180);
    }
    private void detail(String id){
        header();selected=id;LinearLayout body=page();
        for(Entry e:entries)if(e.id.equals(id)){
            line(body,"HadeethEnc  ·  "+id,20);
            line(body,e.grade+"   "+e.source,15);
            if(!e.arabic.isEmpty())line(body,e.arabic,21).setTextDirection(View.TEXT_DIRECTION_RTL);
            line(body,e.body,18).setTextIsSelectable(true);
            LinearLayout actions=row(body);
            Set<String> marks=new HashSet<>(prefs.getStringSet("marks",Collections.emptySet()));
            button(actions,getString(marks.contains(id)?R.string.study_remove:R.string.study_keep),()->{
                if(!marks.remove(id))marks.add(id);
                prefs.edit().putStringSet("marks",marks).apply();detail(id);
            });
            button(actions,getString(R.string.study_read),()->speak(e.body));
            button(body,getString(R.string.media_stop),this::stopSpeech);
            if(!e.explanation.isEmpty()){
                line(body,getString(R.string.study_explanation),19);
                TextView explanation=line(body,e.explanation,17);
                ScriptureLink.inline(this,explanation);
                if(!e.benefits.isEmpty())line(body,e.benefits,16);
            }
            button(body,e.link,()->SourcePageActivity.open(this,e.link));
            line(body,notice,13);return;
        }
        line(body,getString(R.string.study_no)+"  ·  "+id,17);
    }
    private void plans(){
        header();topic=-2;selected="";
        LinearLayout body=page();
        line(body,getString(R.string.study_talk),24);
        line(body,getString(R.string.study_outline),16);
        for(int i=0;i<TOPICS.length;i++){
            final int which=i;
            button(body,getString(TOPICS[i][0]),()->plan(which));
        }
    }
    private void plan(int index){
        header();topic=index;selected="";
        LinearLayout body=page();int[] t=TOPICS[index];
        line(body,getString(t[0]),23);
        line(body,getString(R.string.study_outline),15);
        line(body,getString(R.string.study_first),19);
        LinearLayout verses=row(body);
        for(int i:new int[]{1,3})button(verses,"القرآن  "+t[i]+":"+t[i+1],()->ScriptureLink.open(this,t[i],t[i+1]));
        notes(body,index+"a");
        line(body,getString(R.string.study_second),19);
        LinearLayout hadith=row(body);
        for(int i:new int[]{5,6})button(hadith,"HadeethEnc "+t[i],()->detail(Integer.toString(t[i])));
        notes(body,index+"b");
        Chronometer timer=new Chronometer(this);timer.setTextSize(25);timer.setGravity(Gravity.CENTER);
        timer.setTextColor(getColor(R.color.edunoor_walnut));body.addView(timer);
        LinearLayout controls=row(body);long[] remaining={0};
        button(controls,getString(R.string.study_timer),()->{
            if(remaining[0]>=0){timer.setBase(SystemClock.elapsedRealtime()-remaining[0]);timer.start();remaining[0]=-1;}
        });
        button(controls,getString(R.string.study_pause),()->{
            if(remaining[0]<0){timer.stop();remaining[0]=SystemClock.elapsedRealtime()-timer.getBase();}
        });
    }
    private void notes(LinearLayout body,String key){
        EditText note=new EditText(this);note.setMinLines(3);note.setHint(R.string.study_notes);
        note.setGravity(Gravity.TOP|Gravity.START);note.setTextColor(getColor(R.color.edunoor_ink));
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8000)});
        note.setText(prefs.getString(key,""));body.addView(note);
        note.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable value){prefs.edit().putString(key,value.toString()).apply();}
        });
    }
    private void speak(String value){
        stopSpeech();
        int token=request;
        speech=new TextToSpeech(this,status->main.post(()->{
            if(speech==null||token!=request||isDestroyed())return;
            if(status==TextToSpeech.SUCCESS && speech.getVoices()!=null)for(Voice voice:speech.getVoices()){
                if(voice.isNetworkConnectionRequired()||!voice.getLocale().getLanguage().equals(lang)
                        ||voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))continue;
                if(speech.setVoice(voice)!=TextToSpeech.SUCCESS)continue;
                int max=TextToSpeech.getMaxSpeechInputLength()-2;
                for(int start=0;start<value.length();){
                    int end=Math.min(value.length(),start+max);
                    if(end<value.length()&&value.lastIndexOf(' ',end)>start)end=value.lastIndexOf(' ',end);
                    speech.speak(value.substring(start,end),TextToSpeech.QUEUE_ADD,null,"hadith-"+start);
                    start=end;
                }
                return;
            }
            Toast.makeText(this,R.string.quran_voice_missing,Toast.LENGTH_LONG).show();
        }));
    }
    private void stopSpeech(){if(speech!=null){speech.stop();speech.shutdown();speech=null;}}
    private void back(){if(!selected.isEmpty()){if(topic>=0)plan(topic);else list();}else if(topic>=0)plans();else if(topic==-2)list();else finish();}
    @Override public void onBackPressed(){back();}
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);remember();state.putInt("position",position);
        state.putString("selection",selected);state.putInt("topic",topic);state.putString("query",query);state.putBoolean("saved",savedOnly);
    }
    @Override protected void onStop(){stopSpeech();super.onStop();}
    @Override protected void onDestroy(){main.removeCallbacksAndMessages(null);worker.shutdownNow();super.onDestroy();}
}
