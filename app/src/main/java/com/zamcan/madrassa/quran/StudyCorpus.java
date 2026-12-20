package com.zamcan.madrassa.quran;

import android.content.Context;
import com.zamcan.madrassa.domain.quran.RecitationProvenance;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** The reader and the focus screen use the same immutable editions.
 * The cinematic path may use only its separately reviewed human recitation pack. */
public final class StudyCorpus {
    private StudyCorpus(){}
    public static String load(Context context, Map<String,String> arabic,
                              Map<String,String> translations, Map<String,String> editions,
                              Map<String,String> audio) throws Exception {
        QuranCorpus corpus = new QuranCorpus(context);
        audio.clear();
        for (int i=0;i<corpus.verses.size();i++)
            arabic.put(key(corpus,i),corpus.verses.get(i));
        for (String language:new String[]{"sw","en"}){
            PublishedTranslation edition=PublishedTranslation.load(context, corpus,language);
            for(int i=0;i<edition.text.length;i++)
                translations.put(language+":"+key(corpus,i),edition.text[i]);
            editions.put(language, "sw".equals(language)?"QuranEnc · Ali Mohsin Al-Barwani":"QuranEnc · Rowwad");
        }
        // No fallback to lesson clips, even when their bytes match pack.json.
        // The existing pack hash is integrity metadata, not a reciter/rights attestation.
        try (InputStream in=context.getAssets().open("quran/cinematic/manifest.json");
             ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];
            int n;
            while ((n=in.read(buffer))!=-1) {
                if (data.size()+n>4_000_000) return "";
                data.write(buffer,0,n);
            }
            JSONObject manifest=new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
            String name=manifest.optString("reciter");
            if (!RecitationProvenance.humanPack(manifest.optString("kind"),
                    manifest.optString("source"), manifest.optString("license"), name,
                    manifest.optString("riwayah"))) return "";
            Map<String,String> verified=new HashMap<>();
            JSONArray items=manifest.getJSONArray("tracks");
            for(int i=0;i<items.length();i++){
                JSONObject entry=items.getJSONObject(i);
                int s=entry.getInt("surah"), a=entry.getInt("ayah");
                String ref=s+":"+a, hash=entry.getString("sha256");
                if(!arabic.containsKey(ref)||!RecitationProvenance.validTrack(s,a,
                        entry.getString("asset"),hash)||verified.put(ref,hash)!=null) return "";
            }
            audio.putAll(verified);
            return name;
        } catch (Exception unavailable) {
            return ""; // Text remains available; no unverified recitation is advertised.
        }
    }

    private static String key(QuranCorpus corpus,int i){
        QuranCorpus.Surah s=corpus.surahByVerse[i];
        return s.number+":"+(i-s.start+1);
    }
}
