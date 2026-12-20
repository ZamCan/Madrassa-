package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SearchView;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.quran.QuranAssetIntegrity;
import com.zamcan.madrassa.domain.quran.QuranCorpusValidator;
import com.zamcan.madrassa.domain.quran.QuranKnowledgeCatalog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** The Android back stack preserves each subject, lesson and passage as its own page. */
public final class CurriculumActivity extends Activity {
    private static final String PACK = "curriculum/passages.json";
    private static final String[] LANGS = {"sw", "en"};
    private static final String[] LANG_NAMES = {"Kiswahili", "English"};
    private final Set<String> expanded = new HashSet<>();
    private LinearLayout body;
    private String language;
    private String searchText = "";
    private String subjectId;
    private String lessonId;
    private boolean answerVisible;

    @Override protected void attachBaseContext(Context context) {
        super.attachBaseContext(LanguageManager.wrap(context));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        language = LanguageManager.getLanguage(this);
        subjectId = getIntent().getStringExtra("subject");
        lessonId = getIntent().getStringExtra("lesson");
        String ref = getIntent().getStringExtra("passage");
        if (state != null) {
            searchText = state.getString("query", "");
            answerVisible = state.getBoolean("answer");
            String[] saved = state.getStringArray("expanded");
            if (saved != null) java.util.Collections.addAll(expanded, saved);
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(getColor(R.color.edunoor_background));
        page.setLayoutDirection("ar".equals(language) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        // Consume system insets on Android versions that enforce edge-to-edge.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        Button back = button(getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        page.addView(back, new LinearLayout.LayoutParams(-2, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.curriculum_scroll);
        body = new LinearLayout(this);
        body.setPadding(dp(20), dp(4), dp(20), dp(30));
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);

        try {
            if (ref == null) showCurriculum();
            else showPassage(ref);
        } catch (IOException | JSONException | IllegalArgumentException | SecurityException unavailable) {
            body.removeAllViews();
            heading(getString(ref == null ? R.string.curriculum_error : R.string.curriculum_passage_error));
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("query", searchText);
        out.putBoolean("answer", answerVisible);
        out.putStringArray("expanded", expanded.toArray(new String[0]));
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private byte[] asset(String path) throws IOException {
        try (InputStream in = getAssets().open(path); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private JSONObject json(byte[] bytes) throws JSONException {
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private String local(JSONObject item, String key) throws JSONException {
        return item.getJSONObject(key).getString(language);
    }

    private TextView words(String text, int sp, boolean strong) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(getColor(R.color.edunoor_walnut));
        view.setTextSize(sp);
        view.setGravity(Gravity.START);
        view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        view.setLineSpacing(dp(2), 1.05f);
        view.setPadding(0, dp(strong ? 14 : 6), 0, dp(6));
        if (strong) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (strong && android.os.Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        return view;
    }

    private void heading(String title) {
        setTitle(title);
        body.addView(words(title, 24, true));
    }

    private Button button(String title) {
        Button view = new Button(this, null, android.R.attr.borderlessButtonStyle);
        view.setAllCaps(false);
        view.setText(title);
        view.setTextColor(getColor(R.color.edunoor_clay));
        view.setTextSize(16);
        view.setMinHeight(dp(48));
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        view.setPadding(dp(8), dp(6), dp(8), dp(6));
        return view;
    }

    private void action(String title, Runnable run) {
        Button view = button(title);
        view.setOnClickListener(v -> run.run());
        body.addView(view);
    }

    private void open(String subject, String lesson, String passage) {
        startActivity(new Intent(this, CurriculumActivity.class)
                .putExtra("subject", subject).putExtra("lesson", lesson).putExtra("passage", passage));
    }

    private static JSONObject byId(JSONArray entries, String id) throws JSONException {
        for (int i = 0; i < entries.length(); i++) {
            JSONObject item = entries.getJSONObject(i);
            if (item.getString("id").equals(id)) return item;
        }
        throw new JSONException("Unknown curriculum ID");
    }

    private void showCurriculum() throws JSONException, IOException {
        JSONObject catalog = json(asset("curriculum/lessons.json"));
        JSONArray subjects = catalog.getJSONArray("subjects");
        if (subjectId == null) {
            heading(getString(R.string.curriculum_title));
            body.addView(words(getString(R.string.curriculum_intro), 16, false));
            SearchView search = new SearchView(this);
            search.setQueryHint(getString(R.string.curriculum_search));
            search.setContentDescription(getString(R.string.curriculum_search));
            body.addView(search);
            LinearLayout results = new LinearLayout(this);
            results.setOrientation(LinearLayout.VERTICAL);
            body.addView(results);
            showMatches(subjects, results, searchText);
            if (!searchText.isEmpty()) {
                search.setIconified(false);
                search.setQuery(searchText, false);
                search.clearFocus();
            }
            search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                public boolean onQueryTextSubmit(String value) { search.clearFocus(); return true; }
                public boolean onQueryTextChange(String value) {
                    searchText = value;
                    try {
                        showMatches(subjects, results, value);
                    } catch (JSONException e) {
                        results.removeAllViews();
                        results.addView(words(getString(R.string.curriculum_error), 16, false));
                    }
                    return true;
                }
            });
            return;
        }
        JSONObject subject = byId(subjects, subjectId);
        JSONArray lessons = subject.getJSONArray("lessons");
        if (lessonId == null) {
            heading(local(subject, "title"));
            body.addView(words(getString(R.string.curriculum_lesson_count, lessons.length()), 16, false));
            for (int i = 0; i < lessons.length(); i++) {
                JSONObject lesson = lessons.getJSONObject(i);
                String id = lesson.getString("id");
                action(local(lesson, "title"), () -> open(subjectId, id, null));
            }
            return;
        }
        JSONObject lesson = byId(lessons, lessonId);
        heading(local(lesson, "title"));
        for (String field : new String[]{"concept", "explanation"})
            body.addView(words(local(lesson, field), 17, false));
        body.addView(words(getString(R.string.curriculum_connection), 19, true));
        body.addView(words(local(lesson, "connection"), 17, false));
        JSONArray passages = lesson.getJSONArray("passages");
        for (int i = 0; i < passages.length(); i++) {
            String ref = passages.getString(i);
            action(passageTitle(ref), () -> open(subjectId, lessonId, ref));
        }
        body.addView(words(getString(R.string.curriculum_practice), 19, true));
        body.addView(words(local(lesson, "question"), 17, false));
        Button reveal = button("");
        TextView answer = words(local(lesson, "answer"), 17, false);
        Runnable sync = () -> {
            reveal.setText(answerVisible ? R.string.curriculum_hide_answer : R.string.curriculum_show_answer);
            answer.setVisibility(answerVisible ? View.VISIBLE : View.GONE);
        };
        reveal.setOnClickListener(v -> { answerVisible = !answerVisible; sync.run(); });
        sync.run();
        body.addView(reveal);
        body.addView(answer);
        body.addView(words(getString(R.string.curriculum_sources), 19, true));
        JSONArray sources = lesson.getJSONArray("sources");
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = catalog.getJSONObject("sources").getJSONObject(sources.getString(i));
            sourceLink(source.getString("name"), source.getString("url"));
        }
        for (int i = 0; i + 1 < lessons.length(); i++) {
            if (lessons.getJSONObject(i).getString("id").equals(lessonId)) {
                JSONObject next = lessons.getJSONObject(i + 1);
                String id = next.getString("id");
                action(getString(R.string.curriculum_next, local(next, "title")), () -> {
                    open(subjectId, id, null);
                    finish();
                });
                break;
            }
        }
    }

    private void showMatches(JSONArray subjects, LinearLayout results, String value) throws JSONException {
        results.removeAllViews();
        String query = value.trim().toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < subjects.length(); i++) {
            JSONObject subject = subjects.getJSONObject(i);
            String id = subject.getString("id");
            String name = local(subject, "title");
            if (query.isEmpty()) {
                Button link = button(name);
                link.setOnClickListener(v -> open(id, null, null));
                results.addView(link);
                continue;
            }
            JSONArray lessons = subject.getJSONArray("lessons");
            boolean hasHeading = false;
            for (int n = 0; n < lessons.length(); n++) {
                JSONObject lesson = lessons.getJSONObject(n);
                String title = local(lesson, "title");
                String searchable = name + " " + title + " " + local(lesson, "concept") + " "
                        + lesson.getJSONArray("passages").join(" ");
                if (!searchable.toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
                if (!hasHeading) {
                    results.addView(words(name, 17, true));
                    hasHeading = true;
                }
                String lessonKey = lesson.getString("id");
                Button link = button(title);
                link.setOnClickListener(v -> open(id, lessonKey, null));
                results.addView(link);
            }
        }
        if (results.getChildCount() == 0)
            results.addView(words(getString(R.string.curriculum_no_matches), 16, false));
    }

    private String passageTitle(String ref) {
        int chapter = Integer.parseInt(ref.substring(0, ref.indexOf(':')));
        return QuranKnowledgeCatalog.surahName(chapter) + "  " + ref;
    }

    private void sourceLink(String label, String url) {
        Uri uri = Uri.parse(url);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException();
        action(label + "  ↗", () -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, R.string.curriculum_website_error, Toast.LENGTH_SHORT).show(); }
        });
    }

    private void showPassage(String ref) throws IOException, JSONException {
        JSONObject manifest = json(asset("curriculum/manifest.json"));
        if (manifest.getInt("version") != 1 || !PACK.equals(manifest.getString("asset"))) throw new SecurityException();
        byte[] bytes = asset(PACK);
        QuranAssetIntegrity.verify(new ByteArrayInputStream(bytes), manifest.getString("sha256"));
        JSONObject pack = json(bytes);
        JSONObject editions = pack.getJSONObject("editions");
        JSONObject verses = pack.getJSONObject("verses");
        if (verses.length() != manifest.getInt("verseCount")) throw new SecurityException();
        for (String lang : new String[]{"ar", "sw", "en"}) {
            JSONObject edition = editions.getJSONObject(lang);
            for (String field : new String[]{"title", "version", "source", "license", "sourceSha256"})
                if (edition.getString(field).trim().isEmpty()) throw new SecurityException();
        }
        if (!ref.matches("[1-9][0-9]{0,2}:[1-9][0-9]{0,2}(-[1-9][0-9]{0,2})?"))
            throw new IllegalArgumentException("Invalid passage reference");
        String[] parts = ref.split("[:-]");
        int chapter = Integer.parseInt(parts[0]);
        int first = Integer.parseInt(parts[1]);
        int last = parts.length == 3 ? Integer.parseInt(parts[2]) : first;
        if (first < 1 || last < first || last > QuranCorpusValidator.expectedVerses(chapter)) throw new SecurityException();
        heading(passageTitle(ref));
        action(getString(R.string.curriculum_defaults), this::defaults);
        for (int verse = first; verse <= last; verse++) {
            String key = chapter + ":" + verse;
            JSONObject row = verses.getJSONObject(key);
            TextView reference=words(key,16,true);
            ScriptureLink.bind(this,reference,chapter,verse);
            body.addView(reference);
            TextView arabic = words(row.getString("ar"), 26, false);
            arabic.setTextDirection(View.TEXT_DIRECTION_RTL);
            arabic.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
            arabic.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            arabic.setGravity(Gravity.START);
            arabic.setLineSpacing(dp(5), 1.22f);
            ScriptureLink.bind(this,arabic,chapter,verse);
            body.addView(arabic);
            for (int i = 0; i < LANGS.length; i++) {
                String lang = LANGS[i];
                JSONObject translation = row.getJSONObject(lang);
                boolean defaultOn = getPreferences(MODE_PRIVATE).getBoolean(lang, false);
                TextView rendered = words(translation.getString("text"), 17, false);
                String note = translation.getString("notes");
                if (!note.isEmpty()) rendered.append("\n\n" + getString(R.string.curriculum_notes) + "\n" + note);
                rendered.setTextDirection(View.TEXT_DIRECTION_LTR);
                rendered.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
                String toggleKey = key + "/" + lang;
                String label = LANG_NAMES[i];
                Button toggle = button(label);
                Runnable sync = () -> {
                    boolean visible = defaultOn != expanded.contains(toggleKey);
                    rendered.setVisibility(visible ? View.VISIBLE : View.GONE);
                    toggle.setText(getString(visible ? R.string.curriculum_expanded : R.string.curriculum_collapsed, label));
                };
                toggle.setOnClickListener(v -> {
                    if (!expanded.remove(toggleKey)) expanded.add(toggleKey);
                    sync.run();
                });
                sync.run();
                body.addView(toggle);
                body.addView(rendered);
            }
        }
        body.addView(words(getString(R.string.curriculum_editions), 19, true));
        for (String lang : new String[]{"ar", "sw", "en"}) {
            JSONObject ed = editions.getJSONObject(lang);
            String publisher = ed.optString("publisher");
            String label = ed.getString("title") + " · v" + ed.getString("version");
            sourceLink(publisher.isEmpty() ? label : label + " · " + publisher, ed.getString("source"));
            if (!ed.optString("description").isEmpty()) body.addView(words(ed.getString("description"), 14, false));
            sourceLink(getString(R.string.curriculum_licence), ed.getString("license"));
        }
        String notice = editions.getJSONObject("ar").getString("notice");
        action(getString(R.string.curriculum_notice), () -> new AlertDialog.Builder(this)
                .setMessage(notice).setPositiveButton(android.R.string.ok, null).show());
    }

    private void defaults() {
        boolean[] selected = new boolean[LANGS.length];
        for (int i = 0; i < LANGS.length; i++) selected[i] = getPreferences(MODE_PRIVATE).getBoolean(LANGS[i], false);
        new AlertDialog.Builder(this).setTitle(R.string.curriculum_defaults)
                .setMultiChoiceItems(LANG_NAMES, selected, (dialog, which, checked) -> selected[which] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, ignored) -> {
                    android.content.SharedPreferences.Editor edit = getPreferences(MODE_PRIVATE).edit();
                    for (int i = 0; i < LANGS.length; i++) edit.putBoolean(LANGS[i], selected[i]);
                    edit.apply();
                    expanded.clear();
                    recreate();
                }).show();
    }
}
