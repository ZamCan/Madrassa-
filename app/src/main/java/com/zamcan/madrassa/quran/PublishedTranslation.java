package com.zamcan.madrassa.quran;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class PublishedTranslation {
    final String metadata;
    final String[] text;
    final String[] notes;

    private PublishedTranslation(String metadata, int count) {
        this.metadata = metadata;
        text = new String[count];
        notes = new String[count];
    }

    static PublishedTranslation load(Context context, QuranCorpus corpus, String language) throws IOException {
        Pack.verify(context,"quran/translations/"+language+".csv");
        try (PushbackReader reader = new PushbackReader(new BufferedReader(new InputStreamReader(
                context.getAssets().open("quran/translations/" + language + ".csv"), StandardCharsets.UTF_8)), 1)) {
            List<String> metadata = row(reader);
            List<String> header = row(reader);
            if (metadata.size() != 5 || header.size() != 5 || !"translation".equals(header.get(3))) {
                throw new IOException("Translation header");
            }
            PublishedTranslation edition = new PublishedTranslation(metadata.get(0), corpus.verses.size());
            for (int index = 0; index < edition.text.length; index++) {
                List<String> fields = row(reader);
                QuranCorpus.Surah chapter = corpus.surahByVerse[index];
                if (fields.size() != 5 || !Integer.toString(index + 1).equals(fields.get(0))
                        || !Integer.toString(chapter.number).equals(fields.get(1))
                        || !Integer.toString(index - chapter.start + 1).equals(fields.get(2))) {
                    throw new IOException("Translation index");
                }
                edition.text[index] = fields.get(3);
                edition.notes[index] = fields.get(4);
            }
            if (!row(reader).isEmpty()) throw new IOException("Unexpected translation rows");
            return edition;
        }
    }

    private static List<String> row(PushbackReader reader) throws IOException {
        List<String> fields = new ArrayList<>(5);
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int ch;
        while ((ch = reader.read()) != -1) {
            if (ch == '"') {
                if (quoted) {
                    int next = reader.read();
                    if (next == '"') {
                        field.append('"');
                        continue;
                    }
                    if (next != -1) reader.unread(next);
                }
                quoted = !quoted;
            } else if (!quoted && (ch == ',' || ch == '\r' || ch == '\n')) {
                fields.add(field.toString());
                field.setLength(0);
                if (ch == ',') continue;
                if (ch == '\r') {
                    int next = reader.read();
                    if (next != -1 && next != '\n') reader.unread(next);
                }
                return fields;
            } else {
                field.append((char) ch);
            }
        }
        if (quoted) throw new IOException("Unclosed translation field");
        if (field.length() > 0 || !fields.isEmpty()) fields.add(field.toString());
        return fields;
    }
}
