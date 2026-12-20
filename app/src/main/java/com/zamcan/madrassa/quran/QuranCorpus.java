package com.zamcan.madrassa.quran;

import android.content.Context;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class QuranCorpus {
    static final class Surah {
        final int number;
        final int start;
        final int count;
        final String name;
        final String transliteration;

        Surah(int number, int start, int count, String name, String transliteration) {
            this.number = number;
            this.start = start;
            this.count = count;
            this.name = name;
            this.transliteration = transliteration;
        }
    }

    final List<Surah> surahs = new ArrayList<>();
    final List<String> verses = new ArrayList<>();
    final int[] pages = new int[605];
    final Surah[] surahByVerse = new Surah[6236];

    QuranCorpus(Context context) throws Exception {
        Pack.verify(context,"quran/quran-data.xml");
        Pack.verify(context,"quran/quran-uthmani.txt");
        try (InputStream metadata = context.getAssets().open("quran/quran-data.xml")) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(metadata, "UTF-8");
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.getEventType() != XmlPullParser.START_TAG) {
                    continue;
                }
                if ("sura".equals(parser.getName())) {
                    Surah surah = new Surah(number(parser, "index"), number(parser, "start"),
                            number(parser, "ayas"), parser.getAttributeValue(null, "name"),
                            parser.getAttributeValue(null, "tname"));
                    if(surah.number!=surahs.size()+1 || surah.count!=com.zamcan.madrassa.domain.quran.QuranCorpusValidator.expectedVerses(surah.number))
                        throw new java.io.IOException("Surah metadata mismatch");
                    surahs.add(surah);
                    Arrays.fill(surahByVerse, surah.start, surah.start + surah.count, surah);
                } else if ("page".equals(parser.getName())) {
                    Surah surah = surahs.get(number(parser, "sura") - 1);
                    pages[number(parser, "index") - 1] = surah.start + number(parser, "aya") - 1;
                }
            }
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("quran/quran-uthmani.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty() && !line.startsWith("#")) {
                    String[] record = line.split("\\|", 3);
                    int index = verses.size();
                    Surah surah = surahByVerse[index];
                    if (record.length != 3 || Integer.parseInt(record[0]) != surah.number
                            || Integer.parseInt(record[1]) != index - surah.start + 1) {
                        throw new IllegalStateException("Qur’an verse index mismatch");
                    }
                    verses.add(record[2]);
                }
            }
        }
        pages[604] = verses.size();
        if (verses.size() != surahByVerse.length || surahs.size() != 114 || pages[603] <= 0) {
            throw new IllegalStateException("Qur’an corpus is incomplete");
        }
    }

    private static int number(XmlPullParser parser, String attribute) {
        return Integer.parseInt(parser.getAttributeValue(null, attribute));
    }

    int pageOf(int verse) {
        int index = Arrays.binarySearch(pages, verse);
        return index >= 0 ? index : -index - 2;
    }

    String filename(int index) {
        Surah surah = surahByVerse[index];
        return String.format(Locale.ROOT, "%03d%03d.mp3", surah.number, index - surah.start + 1);
    }
}
