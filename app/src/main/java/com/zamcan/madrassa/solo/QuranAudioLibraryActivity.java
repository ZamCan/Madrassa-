package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import java.io.IOException;
import java.util.Arrays;

/**
 * Direct MP3 playback of the existing bundled educational clips.
 * Audio provenance is not independently certified as Quran recitation.
 */
public final class QuranAudioLibraryActivity extends Activity {
    private final SoloAudioPlayer player = new SoloAudioPlayer();
    private TextView active;
    private String l(String en,String sw,String ar) {
        String code=LanguageManager.getLanguage(this);
        return "ar".equals(code)?ar:"sw".equals(code)?sw:en;
    }
    private int dp(int n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LanguageManager.wrap(base));
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        player.setOnStoppedListener(this::clearActive);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.edunoor_background));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(24),dp(20),dp(24));
        TextView title = new TextView(this);
        title.setText(l("Audio library","Maktaba ya sauti","مكتبة الصوت"));
        title.setTextSize(25); title.setTypeface(null,Typeface.BOLD);
        title.setTextColor(getColor(R.color.edunoor_walnut));
        root.addView(title);
        android.widget.Button full = new android.widget.Button(this);
        full.setText(l("Open Quran recitation reader","Fungua kisomaji cha Qur’ani","افتح قارئ القرآن"));
        full.setOnClickListener(v -> {
            player.stop();
            startActivity(new android.content.Intent(this, com.zamcan.madrassa.quran.QuranReaderActivity.class)
                    .putExtra(com.zamcan.madrassa.quran.QuranReaderActivity.EXTRA_AUDIO,true));
        });
        root.addView(full);
        TextView note = new TextView(this);
        note.setText(l("Bundled educational samples — reciter identity not independently verified.",
                "Sampuli za masomo zilizomo — utambulisho wa msomaji haujathibitishwa kwa kujitegemea.",
                "عينات تعليمية مرفقة — لم يتم التحقق مستقلاً من هوية القارئ."));
        note.setTextSize(12); note.setPadding(0,dp(8),0,dp(18));
        root.addView(note);
        try {
            String[] files = getAssets().list("solo/audio");
            if (files != null) {
                Arrays.sort(files);
                for (String file : files) {
                    if (!file.endsWith(".mp3") || !file.matches("[0-9]{6}\\.mp3")) continue;
                    int surah = Integer.parseInt(file.substring(0,3));
                    int ayah = Integer.parseInt(file.substring(3,6));
                    TextView row = new TextView(this);
                    row.setText(String.format(java.util.Locale.ROOT,"▶  %s  •  %d:%d",
                            com.zamcan.madrassa.domain.quran.QuranKnowledgeCatalog.surahName(surah),
                            surah,ayah));
                    row.setTextSize(16); row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setTextColor(getColor(R.color.edunoor_walnut));
                    row.setPadding(dp(16),dp(10),dp(16),dp(10));
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,dp(58));
                    params.bottomMargin=dp(6);
                    root.addView(row,params);
                    row.setOnClickListener(v -> {
                        if (player.isPlaying(file)) {
                            player.stop();
                        } else if (player.play(this,file)) {
                            active=row; row.setSelected(true);
                            row.setText(row.getText().toString().replace("▶","■"));
                        } else {
                            android.widget.Toast.makeText(this,l("Audio unavailable","Sauti haipatikani","الصوت غير متاح"),android.widget.Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        } catch (IOException e) {
            note.setText(l("Audio library cannot be opened.","Maktaba ya sauti haifunguki.","تعذر فتح مكتبة الصوت."));
        }
        scroll.addView(root);
        setContentView(scroll);
    }
    private void clearActive() {
        if (active == null) return;
        active.setSelected(false);
        active.setText(active.getText().toString().replace("■","▶"));
        active = null;
    }
    @Override protected void onStop() { player.release(); super.onStop(); }
}
