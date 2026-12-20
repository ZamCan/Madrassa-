package com.zamcan.madrassa.sources;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Stores the publisher's original response bytes; never invents a missing translation. */
final class HadithStore {
    private static final int LIMIT = 1024 * 1024;
    private final File directory;
    HadithStore(Context context) { directory = new File(context.getFilesDir(), "published_hadith"); }
    synchronized JSONObject load(int id, String language, boolean refresh) throws Exception {
        if (id < 1 || !("sw".equals(language) || "en".equals(language) || "ar".equals(language))) throw new IOException();
        File saved = new File(directory, id + "-" + language + ".json");
        if (!refresh && saved.isFile()) {
            try (InputStream input = new FileInputStream(saved)) { return validate(read(input), id); }
            catch (Exception corrupt) { saved.delete(); }
        }
        HttpURLConnection connection = (HttpURLConnection) new URL("https://hadeethenc.com/api/v1/hadeeths/one/?language="
                + language + "&id=" + id).openConnection();
        connection.setConnectTimeout(12000); connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(false); connection.setRequestProperty("Accept", "application/json");
        byte[] bytes;
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Publisher unavailable");
            try (InputStream input = connection.getInputStream()) { bytes = read(input); }
        } finally { connection.disconnect(); }
        JSONObject result = validate(bytes, id);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Storage unavailable");
        File temporary = File.createTempFile("hadith-", ".part", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) { output.write(bytes); output.getFD().sync(); }
            if (!temporary.renameTo(saved)) throw new IOException("Unable to save source");
        } finally { temporary.delete(); }
        return result;
    }
    synchronized JSONObject catalogue(int category, int page, String language, boolean refresh) throws Exception {
        if (category < 1 || category > 7 || page < 1 || page > 10000
                || !("sw".equals(language) || "en".equals(language) || "ar".equals(language))) throw new IOException();
        File saved = new File(directory, "catalogue-" + category + "-" + page + "-" + language + ".json");
        if (!refresh && saved.isFile()) {
            try (InputStream input = new FileInputStream(saved)) { return validateList(read(input), page); }
            catch (Exception corrupt) { saved.delete(); }
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://hadeethenc.com/api/v1/hadeeths/list/?language=" + language
                + "&category_id=" + category + "&page=" + page + "&per_page=20").openConnection();
        connection.setConnectTimeout(12000); connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(false); connection.setRequestProperty("Accept", "application/json");
        byte[] bytes;
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Publisher unavailable");
            try (InputStream input = connection.getInputStream()) { bytes = read(input); }
        } finally { connection.disconnect(); }
        JSONObject result = validateList(bytes, page);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Storage unavailable");
        File temporary = File.createTempFile("catalogue-", ".part", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) { output.write(bytes); output.getFD().sync(); }
            if (!temporary.renameTo(saved)) throw new IOException("Unable to save source");
        } finally { temporary.delete(); }
        return result;
    }
    private JSONObject validateList(byte[] raw, int page) throws Exception {
        JSONObject value = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (value.getJSONObject("meta").getInt("current_page") != page) throw new IOException("Page mismatch");
        org.json.JSONArray records = value.getJSONArray("data");
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.getJSONObject(i);
            if (record.getInt("id") < 1 || record.getString("title").trim().isEmpty()) throw new IOException("Invalid record");
        }
        return value;
    }
    private JSONObject validate(byte[] raw, int id) throws Exception {
        JSONObject value = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (value.getInt("id") != id || value.getString("hadeeth").trim().isEmpty()
                || value.getString("title").trim().isEmpty()) throw new IOException("Publisher reference mismatch");
        return value;
    }
    private byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096]; int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > LIMIT) throw new IOException("Source too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
