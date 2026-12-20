package com.zamcan.madrassa.quran;

import android.content.Context;
import java.util.Map;

/** The reader and the focus screen must use the same immutable editions. */
public final class StudyCorpus {
    private StudyCorpus(){}
    public static void load(Context context, Map<String,String> arabic, Map<String,String> translations,
                            Map<String,String> editions, Map<String,String> audio) throws Exception {
        QuranCorpus corpus = new QuranCorpus(context);
        for (int i=0;i<corpus.verses.size();i++){
            String key=key(corpus,i);
            arabic.put(key,corpus.verses.get(i));
            String path="solo/audio/"+corpus.filename(i);
            try {audio.put(key,Pack.verify(context,path));}
            catch(java.io.FileNotFoundException missing){ /* Reading is available for all ayahs. */ }
        }
        for (String language:new String[]{"sw","en"}){
            PublishedTranslation edition=PublishedTranslation.load(context, corpus,language);
            for(int i=0;i<edition.text.length;i++)translations.put(language+":"+key(corpus,i),edition.text[i]);
            editions.put(language, "sw".equals(language)?"QuranEnc · Ali Mohsin Al-Barwani":"QuranEnc · Rowwad");
        }
    }
    private static String key(QuranCorpus corpus,int i){
        QuranCorpus.Surah s=corpus.surahByVerse[i];
        return s.number+":"+(i-s.start+1);
    }
}
