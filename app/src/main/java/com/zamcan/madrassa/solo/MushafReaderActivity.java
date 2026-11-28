package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.quran.QuranAssetIntegrity;
import com.zamcan.madrassa.domain.quran.QuranCorpusValidator;
import com.zamcan.madrassa.domain.quran.QuranKnowledgeCatalog;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Parchment Mushaf reader. Only displays corpus text after checksum and
 * structural validation. Never substitutes lesson snippets for scripture.
 * Expected assets: quran/corpus.json and quran/manifest.json.
 */
public final class MushafReaderActivity extends Activity {
    private int surah = 1;
    private ScrollView readerScroll;
    private final java.util.Map<String,String> translations = new java.util.HashMap<>();
    private String language;
    private android.widget.EditText activeSearch;
    private static final int VOICE_SEARCH=730;
    private boolean alwaysTranslate;
    private List<QuranCorpusValidator.Verse> corpus;
    private LinearLayout body;
    private TextView title;
    private int dp(int n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LanguageManager.wrap(base));
    }
    private TextView text(String s, int size, int color) {
        TextView v = new TextView(this); v.setText(s); v.setTextSize(size); v.setTextColor(color);
        v.setGravity(Gravity.CENTER); return v;
    }
    private GradientDrawable paper() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfffcf5e5,0xfff3e8cf,0xfffcf7eb});
        bg.setCornerRadius(dp(9)); bg.setStroke(dp(2),0xffc9ac72);
        return bg;
    }
    private String readAsset(String path) throws Exception {
        try (InputStream in=getAssets().open(path);
             java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] b=new byte[8192]; int n;
            while ((n=in.read(b))!=-1) out.write(b,0,n);
            return out.toString("UTF-8");
        }
    }
    private List<QuranCorpusValidator.Verse> verifiedCorpus() throws Exception {
        JSONObject manifest = new JSONObject(readAsset("quran/manifest.json"));
        if (!"quran/corpus.json".equals(manifest.getString("asset"))
                || manifest.optInt("verseCount") != 6236
                || manifest.optInt("surahCount") != 114
                || manifest.optString("source").trim().isEmpty()
                || manifest.optString("license").trim().isEmpty()) {
            throw new SecurityException("Missing provenance");
        }
        try (InputStream in=getAssets().open("quran/corpus.json")) {
            QuranAssetIntegrity.verify(in,manifest.getString("sha256"));
        }
        JSONArray arr = new JSONArray(readAsset("quran/corpus.json"));
        List<QuranCorpusValidator.Verse> verses = new ArrayList<>(arr.length());
        for (int i=0;i<arr.length();i++) {
            JSONObject v=arr.getJSONObject(i);
            verses.add(new QuranCorpusValidator.Verse(v.getInt("surah"),
                    v.getInt("ayah"),v.getString("arabic")));
        }
        QuranCorpusValidator.validate(verses);
        return verses;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        readerScroll = scroll;
        language=getPreferences(MODE_PRIVATE).getString("translationLanguage","sw");
        alwaysTranslate=getPreferences(MODE_PRIVATE).getBoolean("alwaysTranslate",false);
        loadTranslations();
        surah = Math.max(1, Math.min(114, getPreferences(MODE_PRIVATE).getInt("surah",1)));
        scroll.setBackgroundColor(0xffe8decb);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14),dp(18),dp(14),dp(18));
        LinearLayout nav=new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        TextView previous=text("‹",30,0xff70533b);
        TextView next=text("›",30,0xff70533b);
        title=text("",17,0xff59402c); title.setTypeface(null,Typeface.BOLD);
        nav.addView(previous,new LinearLayout.LayoutParams(dp(48),dp(48)));
        nav.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));
        nav.addView(next,new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(nav);
        TextView settings=text("⚙  Translation",14,0xff70533b);
        settings.setMinHeight(dp(48));
        settings.setOnClickListener(v->translationSettings());
        root.addView(settings);
        title.setOnClickListener(v -> chooseSurah());
        title.setContentDescription("Choose Surah");
        title.setFocusable(true);
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18),dp(28),dp(18),dp(32));
        body.setBackground(paper());
        root.addView(body,new LinearLayout.LayoutParams(-1,-2));
        scroll.addView(root);
        setContentView(scroll);
        try { corpus=verifiedCorpus(); }
        catch (Exception unavailable) { corpus=null; }
        previous.setOnClickListener(v->{ if(surah>1){surah--;render();scroll.smoothScrollTo(0,0);} });
        next.setOnClickListener(v->{ if(surah<114){surah++;render();scroll.smoothScrollTo(0,0);} });
        render();
    }
    private void chooseSurah() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        android.widget.EditText query = new android.widget.EditText(this);
        query.setSingleLine(true);
        query.setHint("Surah / سورة");
        panel.addView(query);
        TextView voice=text("🎙",24,0xff70533b);
        voice.setContentDescription("Voice search");
        voice.setMinHeight(dp(48));
        android.content.Intent speech=new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        speech.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        speech.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,LanguageManager.getLanguage(this));
        voice.setOnClickListener(v->{
            try { activeSearch=query; startActivityForResult(speech,VOICE_SEARCH); }
            catch(android.content.ActivityNotFoundException e){ activeSearch=null; android.widget.Toast.makeText(this,"Voice search unavailable; type a Surah name.",android.widget.Toast.LENGTH_SHORT).show(); }
        });
        panel.addView(voice);
        android.widget.ListView list = new android.widget.ListView(this);
        panel.addView(list, new LinearLayout.LayoutParams(-1, dp(320)));
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        for (int i=1;i<=114;i++) names.add(i+" · "+QuranKnowledgeCatalog.surahName(i));
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1,names);
        list.setAdapter(adapter);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this).setView(panel).setNegativeButton(android.R.string.cancel,null).create();
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { adapter.getFilter().filter(s); }
            public void afterTextChanged(android.text.Editable e) {}
        });
        list.setOnItemClickListener((parent,view,pos,id)->{
            String selected=adapter.getItem(pos);
            if(selected==null)return;
            surah=Integer.parseInt(selected.substring(0,selected.indexOf(' ')));
            dialog.dismiss(); render(); readerScroll.smoothScrollTo(0,0);
        });
        dialog.setOnDismissListener(d->activeSearch=null);
        dialog.show();
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==VOICE_SEARCH && result==RESULT_OK && data!=null && activeSearch!=null){
            java.util.ArrayList<String> words=data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if(words!=null && !words.isEmpty()) activeSearch.setText(words.get(0));
        }
    }
    private void loadTranslations() {
        translations.clear();
        for(String lang:new String[]{"sw","en","ar"}) {
            try {
                String path="quran/translation-"+lang+".json";
                JSONObject m=new JSONObject(readAsset("quran/translation-"+lang+"-manifest.json"));
                if(!path.equals(m.getString("asset")) || !lang.equals(m.getString("language")) || m.getString("source").trim().isEmpty() || m.getString("license").trim().isEmpty() || m.getString("translator").trim().isEmpty()) continue;
                try(InputStream in=getAssets().open(path)){ QuranAssetIntegrity.verify(in,m.getString("sha256")); }
                JSONArray rows=new JSONArray(readAsset(path));
                java.util.Map<String,String> verified=new java.util.HashMap<>();
                for(int i=0;i<rows.length();i++){
                    JSONObject row=rows.getJSONObject(i);
                    String key=lang+":"+row.getInt("surah")+":"+row.getInt("ayah");
                    String value=row.getString("text");
                    if(value.trim().isEmpty() || verified.put(key,value)!=null) throw new SecurityException("Invalid translation");
                }
                if(verified.size()==6236) translations.putAll(verified);
            } catch(Exception unavailable) { /* Never substitute invented translations. */ }
        }
    }
    private void translationSettings(){
        String[] choices={"Kiswahili","English","العربية (تفسير)","Kiswahili + English"};
        String[] codes={"sw","en","ar","both"};
        int checked=java.util.Arrays.asList(codes).indexOf(language);
        new android.app.AlertDialog.Builder(this).setTitle("Translation language")
            .setSingleChoiceItems(choices,checked,(d,i)->{
                language=codes[i]; d.dismiss();
                new android.app.AlertDialog.Builder(this).setTitle("Translation visibility")
                    .setItems(new String[]{"On request","Always show"},(dialog,mode)->{
                        alwaysTranslate=mode==1;
                        getPreferences(MODE_PRIVATE).edit().putString("translationLanguage",language).putBoolean("alwaysTranslate",alwaysTranslate).apply();
                        render();
                    }).show();
            }).show();
    }
    private String translationFor(int chapter,int ayah){
        String suffix=":"+chapter+":"+ayah;
        if("both".equals(language)){
            String sw=translations.get("sw"+suffix), en=translations.get("en"+suffix);
            return (sw==null?"":sw)+(sw!=null&&en!=null?"\n\n":"")+(en==null?"":en);
        }
        String value=translations.get(language+suffix);
        return value==null?"":value;
    }
    private void render() {
        getPreferences(MODE_PRIVATE).edit().putInt("surah",surah).apply();
        body.removeAllViews();
        title.setText(QuranKnowledgeCatalog.surahName(surah)+"  ·  "+surah+"/114");
        if(corpus==null) {
            TextView unavailable=text("Verified Qur'an pages are not installed. Add a licensed, checksum-verified 6,236-ayah corpus before reading.",15,0xff70533b);
            unavailable.setPadding(dp(8),dp(65),dp(8),dp(65));
            body.addView(unavailable);
            return;
        }
        TextView heading=text("۞  "+QuranKnowledgeCatalog.surahName(surah)+"  ۞",21,0xff6c4c2b);
        heading.setPadding(0,0,0,dp(22));
        body.addView(heading);
        for(QuranCorpusValidator.Verse verse:corpus) {
            if(verse.surah!=surah) continue;
            TextView arabic=text(verse.arabic+"  ﴿"+verse.ayah+"﴾",25,0xff342b24);
            arabic.setTextDirection(View.TEXT_DIRECTION_RTL);
            arabic.setGravity(Gravity.RIGHT);
            arabic.setLineSpacing(dp(8),1.2f);
            arabic.setPadding(0,dp(12),0,dp(8));
            body.addView(arabic);
            String value=translationFor(verse.surah,verse.ayah);
            TextView translated=text(value.isEmpty()?"Translation not installed":value,16,0xff59402c);
            translated.setGravity(Gravity.START);
            translated.setPadding(0,0,0,dp(12));
            translated.setVisibility(alwaysTranslate?View.VISIBLE:View.GONE);
            body.addView(translated);
            arabic.setOnClickListener(v->translated.setVisibility(translated.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        }
    }
}
