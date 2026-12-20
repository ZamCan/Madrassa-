package com.zamcan.madrassa.sources;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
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

/** Native, paginated browse of the publisher's full seven-category catalogue. */
public final class HadithCatalogActivity extends Activity {
    private int category = 1, page = 1, lastPage = 1, generation;
    private String language;
    private LinearLayout rows;
    private TextView status, previous, next;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LanguageManager.wrap(base)); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        language = LanguageManager.getLanguage(this);
        if (state != null) { category = state.getInt("category", 1); page = state.getInt("page", 1); language = state.getString("language", language); }
        LinearLayout root = new LinearLayout(this); root.setOrientation(1);
        root.setPadding(dp(16), dp(8), dp(16), dp(8)); root.setBackgroundColor(getColor(R.color.edunoor_surface));
        LinearLayout tools = new LinearLayout(this);
        addButton(tools, getString(R.string.navigation_back), () -> finish());
        addButton(tools, getString(R.string.hadith_category), () -> new AlertDialog.Builder(this)
                .setTitle(R.string.hadith_category).setItems(getResources().getStringArray(R.array.hadith_categories),
                        (d, which) -> { category = which + 1; page = 1; load(false); }).show());
        addButton(tools, getString(R.string.source_reload), () -> load(true)); root.addView(tools);
        LinearLayout langs = new LinearLayout(this);
        for (String code : new String[]{"ar", "sw", "en"}) addButton(langs,
                "ar".equals(code) ? "العربية" : "sw".equals(code) ? "Kiswahili" : "English",
                () -> { language = code; page = 1; load(false); });
        root.addView(langs);
        status = new TextView(this); status.setTextColor(getColor(R.color.edunoor_ink));
        status.setPadding(0, dp(12), 0, dp(12)); root.addView(status);
        ScrollView scroll = new ScrollView(this); rows = new LinearLayout(this); rows.setOrientation(1);
        scroll.addView(rows); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout navigation = new LinearLayout(this);
        previous = addButton(navigation, getString(R.string.hadith_previous), () -> { if (page > 1) { page--; load(false); } });
        next = addButton(navigation, getString(R.string.hadith_next), () -> { if (page < lastPage) { page++; load(false); } });
        root.addView(navigation); setContentView(root); load(false);
    }
    private void load(boolean refresh) {
        final int ticket = ++generation, selectedCategory = category, selectedPage = page;
        final String selectedLanguage = language;
        rows.removeAllViews(); status.setText(R.string.source_connecting);
        previous.setEnabled(false); next.setEnabled(false);
        worker.execute(() -> {
            JSONObject result = null;
            try { result = new HadithStore(this).catalogue(selectedCategory, selectedPage, selectedLanguage, refresh); }
            catch (Exception unavailable) { }
            final JSONObject record = result;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || ticket != generation) return;
                if (record == null) {
                    status.setText(R.string.hadith_download_required);
                    previous.setEnabled(page > 1); return;
                }
                JSONObject meta = record.optJSONObject("meta");
                lastPage = meta == null ? page : meta.optInt("last_page", page);
                status.setText(getResources().getStringArray(R.array.hadith_categories)[selectedCategory - 1]
                        + " · " + selectedPage + " / " + lastPage + " · HadeethEnc.com");
                JSONArray data = record.optJSONArray("data");
                for (int i = 0; data != null && i < data.length(); i++) {
                    JSONObject entry = data.optJSONObject(i); if (entry == null) continue;
                    final int id = entry.optInt("id");
                    TextView row = EduNoorButton.secondary(this, entry.optString("title"));
                    row.setTextSize(17); row.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
                    row.setTextDirection("ar".equals(selectedLanguage) ? android.view.View.TEXT_DIRECTION_RTL : android.view.View.TEXT_DIRECTION_LOCALE);
                    row.setOnClickListener(v -> startActivity(new Intent(this, PublishedHadithActivity.class)
                            .putExtra(PublishedHadithActivity.EXTRA_ID, id)));
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                    params.bottomMargin = dp(8); rows.addView(row, params);
                }
                if (data != null && data.length() == 0) status.setText(R.string.hadith_empty);
                previous.setEnabled(page > 1); next.setEnabled(page < lastPage);
            });
        });
    }
    private TextView addButton(LinearLayout parent, String title, Runnable action) {
        TextView button = EduNoorButton.secondary(this, title); button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1)); return button;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override protected void onSaveInstanceState(Bundle out) { out.putInt("category", category); out.putInt("page", page); out.putString("language", language); super.onSaveInstanceState(out); }
    @Override protected void onDestroy() { ++generation; worker.shutdownNow(); super.onDestroy(); }
}
