package com.zamcan.madrassa.sources;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native typesetting of complete HadeethEnc records, directly from its published API. */
public final class PublishedHadithActivity extends Activity {
    private static final int[] IDS = {4560, 4792, 65000};
    public static final String EXTRA_ID = "hadith_id";
    private int position, generation, requestedId;
    private String language = "ar";
    private LinearLayout content;
    private ScrollView scroll;
    private TextView status;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LanguageManager.wrap(base)); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        requestedId = getIntent().getIntExtra(EXTRA_ID, 0);
        if (state != null) { position = Math.max(0, Math.min(IDS.length - 1, state.getInt("position"))); language = state.getString("language", "ar"); }
        LinearLayout root = new LinearLayout(this); root.setOrientation(1);
        root.setPadding(dp(18), dp(8), dp(18), dp(8));
        root.setBackgroundColor(getColor(R.color.edunoor_surface));
        LinearLayout header = new LinearLayout(this);
        button(header, getString(R.string.navigation_back), () -> finish());
        button(header, getString(R.string.source_reload), () -> load(true));
        root.addView(header);
        TextView heading = text(getString(R.string.hadith_published), 25); root.addView(heading);
        TextView note = text(getString(R.string.hadith_source_note), 13); root.addView(note);
        LinearLayout languages = new LinearLayout(this);
        for (String code : new String[]{"ar", "sw", "en"}) {
            String name = "ar".equals(code) ? "العربية" : "sw".equals(code) ? "Kiswahili" : "English";
            button(languages, name, () -> { language = code; load(false); });
        }
        root.addView(languages);
        status = text("", 13); status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status);
        scroll = new ScrollView(this);
        content = new LinearLayout(this); content.setOrientation(1);
        scroll.addView(content); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout pages = new LinearLayout(this);
        button(pages, getString(R.string.hadith_previous), () -> { requestedId = 0; position = (position + IDS.length - 1) % IDS.length; load(false); });
        button(pages, getString(R.string.hadith_next), () -> { requestedId = 0; position = (position + 1) % IDS.length; load(false); });
        root.addView(pages);
        TextView browse = EduNoorButton.secondary(this, getString(R.string.hadith_all));
        browse.setOnClickListener(v -> startActivity(new android.content.Intent(this, HadithCatalogActivity.class)));
        root.addView(browse);
        setContentView(root); load(false);
    }
    private void load(boolean refresh) {
        final int ticket = ++generation, id = requestedId > 0 ? requestedId : IDS[position];
        final String selected = language;
        content.removeAllViews(); status.setText(R.string.source_connecting);
        scroll.scrollTo(0, 0);
        worker.execute(() -> {
            JSONObject arabic = null, translation = null;
            try { arabic = new HadithStore(this).load(id, "ar", refresh); } catch (Exception unavailable) { }
            if (!"ar".equals(selected)) {
                try { translation = new HadithStore(this).load(id, selected, refresh); } catch (Exception unavailable) { }
            }
            final JSONObject original = arabic, translated = translation;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || ticket != generation) return;
                status.setText("HadeethEnc.com · " + id + " · " + selected.toUpperCase(java.util.Locale.ROOT));
                if (original != null) render(original, true);
                else content.addView(text(getString(R.string.hadith_download_required), 15));
                if (!"ar".equals(selected)) {
                    if (translated != null) render(translated, false);
                    else content.addView(text(getString(R.string.hadith_translation_missing), 15));
                }
                TextView source = EduNoorButton.secondary(this, getString(R.string.hadith_original));
                source.setOnClickListener(v -> SourcePageActivity.open(this,
                        "https://hadeethenc.com/" + selected + "/browse/hadith/" + id));
                content.addView(source);
            });
        });
    }
    private void render(JSONObject record, boolean arabic) {
        String revision = record.optString("version", record.optString("translation_version", ""));
        if (!revision.isEmpty()) field("HadeethEnc.com · " + revision, 13, arabic);
        field(record.optString("title"), arabic ? 24 : 21, arabic);
        field(record.optString("hadeeth"), arabic ? 26 : 18, arabic);
        field(record.optString("attribution"), 14, arabic);
        field(record.optString("grade"), 14, arabic);
        field(record.optString("explanation"), arabic ? 21 : 17, arabic);
        JSONArray hints = record.optJSONArray("hints");
        if (hints != null) for (int i = 0; i < hints.length(); i++) field(hints.optString(i), 17, arabic);
        JSONArray words = record.optJSONArray("words_meanings");
        if (words != null) for (int i = 0; i < words.length(); i++) {
            JSONObject word = words.optJSONObject(i);
            if (word != null) field(word.optString("word") + "\n" + word.optString("meaning"), 17, arabic);
        }
        field(record.optString("reference"), 14, arabic);
        // Keep credits when publishers add them to API records.
        for (String key : new String[]{"author", "translator", "publisher"}) field(record.optString(key), 13, arabic);
    }
    private void field(String value, int size, boolean arabic) {
        if (value == null || value.trim().isEmpty()) return;
        TextView view = text(value, size); view.setTextIsSelectable(true);
        view.setTextDirection(arabic ? android.view.View.TEXT_DIRECTION_RTL : android.view.View.TEXT_DIRECTION_LOCALE);
        view.setGravity(arabic ? Gravity.RIGHT : Gravity.START);
        view.setLineSpacing(dp(arabic ? 7 : 5), 1.1f); content.addView(view);
    }
    private TextView text(String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size);
        view.setTextColor(getColor(R.color.edunoor_ink));
        view.setPadding(0, dp(8), 0, dp(12)); return view;
    }
    private void button(LinearLayout row, String label, Runnable action) {
        TextView view = EduNoorButton.secondary(this, label); view.setOnClickListener(v -> action.run());
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("position", position); out.putString("language", language); super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() { ++generation; worker.shutdownNow(); super.onDestroy(); }
}
