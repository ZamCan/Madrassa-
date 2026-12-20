package com.zamcan.madrassa.salah;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.geography.LocationProfile;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** User-initiated nearby lookup. Only the selected mosque is kept on this device. */
public final class MosqueActivity extends Activity {
    public static final String LATITUDE = "latitude", LONGITUDE = "longitude";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView selected, status, lookup;
    private double latitude, longitude;
    private boolean searching;

    @Override protected void attachBaseContext(Context context) { super.attachBaseContext(LanguageManager.wrap(context)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LocationProfile saved = new LocationProfileStore(this).load();
        latitude = getIntent().getDoubleExtra(LATITUDE, saved == null ? -6.8 : saved.latitude);
        longitude = getIntent().getDoubleExtra(LONGITUDE, saved == null ? 39.28 : saved.longitude);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(1);
        int inset = Math.round(getResources().getDisplayMetrics().density * 18);
        content.setPadding(inset, inset, inset, inset);
        content.setBackgroundColor(getColor(R.color.edunoor_background));
        button(content, R.string.navigation_back, this::finish);
        label(content, getString(R.string.mosque_title), 25);
        label(content, getString(R.string.mosque_detail), 15);
        selected = label(content, "", 19);
        showSelection();
        lookup = button(content, R.string.mosque_search, () -> new AlertDialog.Builder(this)
                .setMessage(R.string.mosque_location_notice)
                .setPositiveButton(R.string.mosque_search, (dialog, which) -> load())
                .setNegativeButton(R.string.dialog_cancel, null).show());
        button(content, R.string.mosque_manual, this::manual);
        button(content, R.string.mosque_clear, () -> {
            getSharedPreferences("mosque_choice", 0).edit().clear().apply();
            showSelection();
        });
        TextView attribution = label(content, "© OpenStreetMap contributors · ODbL", 13);
        attribution.setOnClickListener(view -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))); }
            catch (ActivityNotFoundException ignored) {}
        });
        status = label(content, "", 15);
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void load() {
        if (searching) return;
        searching = true;
        lookup.setEnabled(false);
        status.setText(R.string.source_connecting);
        worker.execute(() -> {
            try {
                String[] names = nearby();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    finishLookup();
                    status.setText(names.length == 0 ? getString(R.string.mosque_no_result) : "");
                    if (names.length > 0) new AlertDialog.Builder(this).setTitle(R.string.mosque_title)
                            .setItems(names, (dialog, which) -> store(names[which], "OpenStreetMap"))
                            .setNegativeButton(R.string.dialog_cancel, null).show();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    finishLookup();
                    status.setText(R.string.mosque_lookup_failed);
                });
            }
        });
    }

    private String[] nearby() throws Exception {
        String center = String.format(Locale.ROOT, "%.3f,%.3f", latitude, longitude);
        String query = "[out:json][timeout:12];(nwr(around:5000," + center
                + ")[amenity=place_of_worship][religion=muslim][name];nwr(around:5000," + center
                + ")[building=mosque][name];);out tags 70;";
        URL url = new URL("https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(query, "UTF-8"));
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(18000);
        connection.setRequestProperty("User-Agent", "Madrassa-EduNoor/0.15.0 (zamcannexus@gmail.com)");
        connection.setRequestProperty("Accept", "application/json");
        try (InputStream stream = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int count;
            while ((count = stream.read(chunk)) >= 0) {
                if (bytes.size() + count > 256000) throw new IOException("Oversized response");
                bytes.write(chunk, 0, count);
            }
            JSONArray entries = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("elements");
            Locale locale = getResources().getConfiguration().getLocales().get(0);
            java.util.TreeSet<String> names = new java.util.TreeSet<>(java.text.Collator.getInstance(locale));
            for (int i = 0; i < entries.length(); i++) {
                JSONObject tags = entries.getJSONObject(i).optJSONObject("tags");
                if (tags == null) continue;
                String name = tags.optString("name:" + locale.getLanguage(), tags.optString("name")).trim();
                if (!name.isEmpty() && name.length() <= 120) names.add(name);
            }
            return names.toArray(new String[0]);
        } finally { connection.disconnect(); }
    }

    private void finishLookup() { searching = false; lookup.setEnabled(true); }

    private void manual() {
        com.zamcan.madrassa.ui.components.FloatingOutlineField field =
                new com.zamcan.madrassa.ui.components.FloatingOutlineField(this);
        field.setLabel(getString(R.string.mosque_name));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.mosque_manual).setView(field)
                .setPositiveButton(R.string.dialog_ok, null)
                .setNegativeButton(R.string.dialog_cancel, null).create();
        dialog.setOnShowListener(window -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = field.getValue().trim();
            if (name.isEmpty() || name.length() > 120) { field.setErrorMessage(getString(R.string.mosque_name)); return; }
            store(name, "manual");
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void store(String name, String source) {
        getSharedPreferences("mosque_choice", 0).edit().putString("name", name).putString("source", source).apply();
        showSelection();
    }

    private void showSelection() {
        android.content.SharedPreferences prefs = getSharedPreferences("mosque_choice", 0);
        String name = prefs.getString("name", "");
        selected.setText(name.isEmpty() ? getString(R.string.mosque_no_selection)
                : name + ("OpenStreetMap".equals(prefs.getString("source", "")) ? " · OpenStreetMap" : ""));
    }

    private TextView button(LinearLayout content, int label, Runnable action) {
        TextView button = EduNoorButton.secondary(this, getString(label));
        content.addView(button);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private TextView label(LinearLayout content, String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(getColor(R.color.edunoor_ink));
        text.setPadding(0, 12, 0, 12);
        content.addView(text);
        return text;
    }

    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }
}
