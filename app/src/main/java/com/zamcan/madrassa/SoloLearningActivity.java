package com.zamcan.madrassa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.quran.QuranReaderActivity;
import com.zamcan.madrassa.solo.LessonActivity;
import com.zamcan.madrassa.solo.SoloContent;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import com.zamcan.madrassa.ui.components.EduNoorCard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SoloLearningActivity extends Activity {
    private static final int ADD_BOOK = 41;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LanguageManager.wrap(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(4), dp(14), dp(6));
        root.setBackgroundColor(getColor(R.color.edunoor_background));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(-2, -2));
        TextView title = new TextView(this);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(getColor(R.color.edunoor_walnut));
        title.setTextSize(21);
        title.setText(R.string.nav_study);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        android.widget.EditText search = new android.widget.EditText(this);
        search.setHint(R.string.nav_find);
        search.setTextSize(16);
        search.setTextColor(getColor(R.color.edunoor_walnut));
        search.setHintTextColor(getColor(R.color.edunoor_muted));
        search.setSingleLine();
        search.setMinHeight(dp(48));
        search.setBackgroundResource(R.drawable.edunoor_canvas);
        search.setPaddingRelative(dp(14),dp(8),dp(10),dp(8));
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        root.addView(search);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBaselineAligned(false);
        tabs.setPadding(0,dp(8),0,dp(6));
        root.addView(tabs);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        android.widget.ScrollView shelf = new android.widget.ScrollView(this);
        shelf.addView(body, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(shelf, new LinearLayout.LayoutParams(-1, 0, 1));
        int[] sections = {R.string.nav_practice,R.string.nav_listen,R.string.nav_library};
        for (int i=0; i<sections.length; i++) {
            final int tab=i;
            TextView choice=EduNoorButton.secondary(this,getString(sections[i]));
            choice.setOnClickListener(v -> {
                getPreferences(0).edit().putInt("tab",tab).apply();
                search.setText("");
                search.clearFocus();
            });
            tabs.addView(choice,new LinearLayout.LayoutParams(0,-2,1));
        }
        buildDirectory();
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                showShelf(body,tabs,sections,s.toString());
                shelf.scrollTo(0,0);
            }
            public void afterTextChanged(android.text.Editable s) {}
        });
        search.setText(state == null ? "" : state.getString("query", ""));
        directorySearch = search;
        setContentView(root);
    }

    private android.widget.EditText directorySearch;
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("query",directorySearch.getText().toString());
    }

    private final List<Entry> directory = new ArrayList<>();
    private static final class Entry {
        final int group, icon, title;
        final String keywords;
        final Runnable action;
        Entry(int group, int icon, int title, String keywords, Runnable action) {
            this.group=group; this.icon=icon; this.title=title; this.keywords=keywords; this.action=action;
        }
    }
    private void buildDirectory() {
        int book=R.drawable.ic_noor_book, study=R.drawable.ic_noor_study, audio=R.drawable.ic_noor_listen;
        directory.add(new Entry(0,book,R.string.nav_read,"quran قرآن",
                () -> startActivity(new Intent(this,QuranReaderActivity.class))));
        directory.add(new Entry(0,R.drawable.ic_noor_hifz,R.string.hifz_practice,"hifz حفظ",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.quran.HifzPracticeActivity.class))));
        directory.add(new Entry(0,study,R.string.curriculum_title,"",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.solo.CurriculumActivity.class))));
        directory.add(new Entry(0,R.drawable.ic_noor_school,R.string.study_teacher,"",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.academic.AcademicClassSessionActivity.class))));
        directory.add(new Entry(0,book,R.string.study_sunnah,"hadith حديث",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.sources.SunnahActivity.class))));
        directory.add(new Entry(0,study,R.string.solo_guides,"",this::showGuides));
        directory.add(new Entry(0,R.drawable.ic_noor_calendar,R.string.study_reminder,"",this::showStudyReminder));
        directory.add(new Entry(1,audio,R.string.nav_audio,"quran mp3 قرآن",
                () -> startActivity(new Intent(this,QuranReaderActivity.class).putExtra(QuranReaderActivity.EXTRA_AUDIO,true))));
        directory.add(new Entry(1,study,R.string.study_cinema,"quran قرآن",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.solo.CinematicQuranActivity.class))));
        directory.add(new Entry(1,book,R.string.solo_offline_recitation,"",this::showOfflineRecitation));
        directory.add(new Entry(1,audio,R.string.nav_clips,"mp3",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.solo.QuranAudioLibraryActivity.class))));
        directory.add(new Entry(2,book,R.string.tajwid_resources,"tajwid tajweed تجويد",this::showTajwidSources));
        directory.add(new Entry(2,book,R.string.nav_names,"أسماء الله الحسنى",this::showNames));
        directory.add(new Entry(2,book,R.string.hadith_published,"hadith حديث",
                () -> startActivity(new Intent(this,com.zamcan.madrassa.sources.PublishedHadithActivity.class))));
        directory.add(new Entry(2,R.drawable.ic_noor_folder,R.string.solo_books_title,"pdf",this::showBooks));
        directory.add(new Entry(2,book,R.string.mushaf_publisher,"quran قرآن",
                () -> com.zamcan.madrassa.sources.SourcePageActivity.open(this,"https://qurancomplex.gov.sa/mushaf-printing")));
        directory.add(new Entry(2,R.drawable.ic_noor_compass,R.string.nav_compass,"qibla salah",
                () -> startActivity(IslamicToolsActivity.openAt(this,IslamicToolsActivity.SECTION_QIBLA))));
    }
    private void showShelf(LinearLayout body, LinearLayout tabs, int[] sections, String query) {
        body.removeAllViews();
        String filter=key(query);
        int tab=getPreferences(0).getInt("tab",0);
        for (int i=0; i<tabs.getChildCount(); i++) {
            TextView t=(TextView)tabs.getChildAt(i);
            boolean active=i==tab && filter.isEmpty();
            t.setSelected(active);
            t.setTextColor(getColor(active ? R.color.edunoor_white : R.color.edunoor_walnut));
            t.setBackgroundResource(active ? R.drawable.quran_study_header : android.R.color.transparent);
        }
        int last=-1;
        for (Entry entry:directory) {
            String title=getString(entry.title);
            if (filter.isEmpty() ? entry.group!=tab : !key(title+" "+entry.keywords).contains(filter)) continue;
            if (!filter.isEmpty() && last!=entry.group) EduNoorCard.section(body,sections[entry.group]);
            last=entry.group;
            LinearLayout item=EduNoorCard.gateway(this,entry.icon,title,"");
            item.setOnClickListener(v -> entry.action.run());
            body.addView(item,new LinearLayout.LayoutParams(-1,-2));
        }
        if (last<0) EduNoorCard.section(body,R.string.study_no);
    }
    private static String key(String input) {
        return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFD)
                .toLowerCase(java.util.Locale.ROOT).replaceAll("[\\p{M}’'ـ]","").trim();
    }

    private void tajwidIndex(){
        try{
            String path="tajwid/lessons.json";
            com.zamcan.madrassa.quran.Pack.verify(this,path);
            StringBuilder data=new StringBuilder();
            try(java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(getAssets().open(path),"UTF-8"))){
                String line;while((line=reader.readLine())!=null)data.append(line);
            }
            org.json.JSONArray entries=new org.json.JSONArray(data.toString());
            String[] titles=new String[entries.length()];
            for(int i=0;i<titles.length;i++){
                org.json.JSONObject item=entries.getJSONObject(i);
                titles[i]=item.getString("id")+"  ·  "+item.getString("title");
            }
            new AlertDialog.Builder(this).setTitle("Alhidaaya · Kiswahili")
                .setItems(titles,(d,i)->{
                    Uri uri=Uri.parse(entries.optJSONObject(i).optString("url"));
                    if(!"https".equals(uri.getScheme())||!"www.alhidaaya.com".equals(uri.getHost()))return;
                    new AlertDialog.Builder(this).setMessage(titles[i])
                        .setPositiveButton(R.string.study_open_pdf,(dialog,which)->{
                            try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}
                            catch(ActivityNotFoundException error){Toast.makeText(this,R.string.curriculum_website_error,Toast.LENGTH_LONG).show();}
                        }).setNegativeButton(R.string.dialog_cancel,null).show();
                }).show();
        }catch(Exception failure){Toast.makeText(this,R.string.study_unavailable,Toast.LENGTH_LONG).show();}
    }

    private void showTajwidSources() {
        new AlertDialog.Builder(this).setTitle(R.string.tajwid_resources)
                .setItems(new String[]{getString(R.string.study_tajwid)+" · Kiswahili","At-Tibyan · V. Abdul Raheem", "An Introduction to Tajweed · Umm Muhammad"},
                        (dialog, which) -> { if(which==0){tajwidIndex();return;} com.zamcan.madrassa.sources.SourcePageActivity.open(this, which == 1
                                ? "https://islamhouse.com/en/books/717148/"
                                : "https://islamhouse.com/en/books/2828018/");})
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void showStudyReminder() {
        int saved = com.zamcan.madrassa.quran.StudyReminder.time(this);
        int start = saved < 0 ? 19 * 60 : saved;
        android.app.TimePickerDialog dialog = new android.app.TimePickerDialog(this, (picker, hour, minute) -> {
            com.zamcan.madrassa.quran.StudyReminder.set(this, hour * 60 + minute);
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 92);
            }
        }, start / 60, start % 60, android.text.format.DateFormat.is24HourFormat(this));
        dialog.setTitle(R.string.study_reminder);
        dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.study_reminder_off),
                (ignored, which) -> com.zamcan.madrassa.quran.StudyReminder.set(this, -1));
        dialog.show();
    }

    private void showOfflineRecitation() {
        SoloContent.Category recitation = new SoloContent(this).category("quran");
        if (recitation == null || recitation.lessons.isEmpty()) {
            Toast.makeText(this, R.string.solo_content_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        showCategory(recitation);
    }

    private void showGuides() {
        List<SoloContent.Category> categories = new ArrayList<>();
        for (SoloContent.Category category : new SoloContent(this).getCategories()) {
            if (!"quran".equals(category.id) && !"hadith".equals(category.id) && !"barazanj".equals(category.id)) categories.add(category);
        }
        LinearLayout catalog = new LinearLayout(this);
        catalog.setOrientation(LinearLayout.VERTICAL);
        catalog.setPadding(dp(12), dp(6), dp(12), 0);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.solo_guides)
                .setNegativeButton(R.string.dialog_cancel, null).create();
        for (SoloContent.Category category : categories) {
            LinearLayout card = EduNoorCard.gateway(this, category.artwork, category.title, category.desc);
            card.setOnClickListener(v -> {
                dialog.dismiss();
                showCategory(category);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(6);
            catalog.addView(card, params);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(catalog);
        dialog.setView(scroll);
        dialog.show();
    }

    private void showCategory(SoloContent.Category category) {
        if (category.lessons.size() == 1) {
            openLesson(category, category.lessons.get(0));
            return;
        }
        String[] titles = new String[category.lessons.size()];
        for (int i = 0; i < titles.length; i++) {
            SoloContent.Lesson lesson = category.lessons.get(i);
            titles[i] = getString(R.string.solo_lesson_summary, lesson.title, lesson.steps.size());
        }
        new AlertDialog.Builder(this).setTitle(category.title)
                .setItems(titles, (dialog, which) -> openLesson(category, category.lessons.get(which)))
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void openLesson(SoloContent.Category category, SoloContent.Lesson lesson) {
        startActivity(new Intent(this, LessonActivity.class)
                .putExtra(LessonActivity.EXTRA_CATEGORY_ID, category.id)
                .putExtra(LessonActivity.EXTRA_LESSON_ID, lesson.id));
    }

    private void showNames() {
        String[] names = getResources().getStringArray(R.array.names_arabic);
        String[] meanings = getResources().getStringArray(R.array.names_meanings);
        String[] references = getResources().getStringArray(R.array.names_references);
        new AlertDialog.Builder(this).setTitle("أسماء الله الحسنى")
                .setItems(names, (dialog, which) -> new AlertDialog.Builder(this)
                        .setTitle(names[which]).setMessage(meanings[which] + "\n\n" + references[which])
                        .setPositiveButton(R.string.solo_names_back, (detail, button) -> showNames())
                        .setNeutralButton(R.string.solo_read_reference, (detail, button) -> {
                            String[] citation = references[which].split(":", 2);
                            startActivity(new Intent(this, QuranReaderActivity.class)
                                    .putExtra(QuranReaderActivity.EXTRA_SURAH, Integer.parseInt(citation[0]))
                                    .putExtra(QuranReaderActivity.EXTRA_AYAH, Integer.parseInt(citation[1])));
                        })
                        .setNegativeButton(R.string.dialog_ok, null).show())
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void showBooks() {
        Map<String, ?> saved = new LinkedHashMap<>(getSharedPreferences("books", MODE_PRIVATE).getAll());
        String[] paths = saved.keySet().toArray(new String[0]);
        String[] titles = new String[paths.length];
        for (int i = 0; i < paths.length; i++) titles[i] = String.valueOf(saved.get(paths[i]));
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(R.string.solo_books_title)
                .setNeutralButton(R.string.books_published, (d, which) -> startActivity(new Intent(this,
                        com.zamcan.madrassa.sources.PublishedBooksActivity.class)))
                .setPositiveButton(R.string.solo_import_book, (d, which) -> startActivityForResult(
                        new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                                .addCategory(Intent.CATEGORY_OPENABLE), ADD_BOOK))
                .setNegativeButton(R.string.dialog_cancel, null);
        if (paths.length == 0) dialog.setMessage(R.string.solo_local_books);
        else dialog.setItems(titles, (d, which) -> {
            Uri uri = Uri.parse(paths[which]);
            new AlertDialog.Builder(this).setTitle(titles[which])
                    .setPositiveButton(R.string.solo_open_book, (detail, choice) -> openBook(uri))
                    .setNeutralButton(R.string.solo_remove_book, (detail, choice) -> {
                        getSharedPreferences("books", MODE_PRIVATE).edit().remove(paths[which]).apply();
                        try {
                            getContentResolver().releasePersistableUriPermission(uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (SecurityException ignored) { }
                        showBooks();
                    })
                    .setNegativeButton(R.string.dialog_cancel, null).show();
        });
        dialog.show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != ADD_BOOK || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String name = getString(R.string.solo_books_title);
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try (android.database.Cursor cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) name = cursor.getString(0);
            }
            getSharedPreferences("books", MODE_PRIVATE).edit().putString(uri.toString(), name).apply();
            showBooks();
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, R.string.solo_book_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void openBook(Uri uri) {
        try {
            startActivity(new Intent(this, com.zamcan.madrassa.solo.LocalBookActivity.class)
                    .setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, R.string.solo_book_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        return com.zamcan.madrassa.salah.AdhanPlaybackService.handleVolumeKey(this, event)
                || super.dispatchKeyEvent(event);
    }
}
