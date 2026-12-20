package com.zamcan.madrassa.quran;

import android.content.Context;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import org.json.JSONObject;

final class TafsirStore {
    private static final int MAXIMUM = 512_000;
    private final File directory;

    TafsirStore(Context context) {
        directory = new File(context.getFilesDir(), "tafsir");
    }

    JSONObject load(int surah, int ayah, boolean swahili, boolean refresh) throws Exception {
        File cached = new File(directory, (swahili ? "sw-" : "en-") + surah + "-" + ayah + ".json");
        if (!refresh && cached.isFile()) {
            try (Reader reader = new InputStreamReader(new FileInputStream(cached), StandardCharsets.UTF_8)) {
                JSONObject content = new JSONObject(read(reader));
                validate(content, surah, ayah, swahili);
                return content;
            } catch (Exception invalidCache) {
                cached.delete();
            }
        }
        String endpoint = swahili
                ? "https://quranenc.com/api/v1/translation/aya/swahili_abubakr/" + surah + "/" + ayah
                : "https://api.quran.com/api/v4/tafsirs/169/by_ayah/" + surah + ":" + ayah;
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Tafsir unavailable");
            String response;
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                response = read(reader);
            }
            JSONObject payload = new JSONObject(response);
            validate(payload, surah, ayah, swahili);
            if (directory.isDirectory() || directory.mkdirs()) {
                File temporary = File.createTempFile("tafsir", ".part", directory);
                try {
                    try (Writer writer = new OutputStreamWriter(new FileOutputStream(temporary), StandardCharsets.UTF_8)) {
                        writer.write(response);
                    }
                    temporary.renameTo(cached);
                } finally {
                    temporary.delete();
                }
            }
            return payload;
        } finally {
            connection.disconnect();
        }
    }

    private static String read(Reader reader) throws IOException {
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[4096];
        int count;
        while ((count = reader.read(buffer)) != -1) {
            result.append(buffer, 0, count);
            if (result.length() > MAXIMUM) throw new IOException("Tafsir response too large");
        }
        return result.toString();
    }

    private static void validate(JSONObject payload, int surah, int ayah, boolean swahili) throws Exception {
        if (swahili) {
            JSONObject entry = payload.getJSONObject("result");
            if (entry.getInt("sura") != surah || entry.getInt("aya") != ayah
                    || entry.getString("translation").trim().isEmpty()) {
                throw new IOException("Swahili tafsir reference mismatch");
            }
        } else {
            JSONObject entry = payload.getJSONObject("tafsir");
            if (!entry.getJSONObject("verses").has(surah + ":" + ayah)
                    || entry.getInt("resource_id") != 169 || entry.getString("text").trim().isEmpty()) {
                throw new IOException("English tafsir reference mismatch");
            }
        }
    }
}
