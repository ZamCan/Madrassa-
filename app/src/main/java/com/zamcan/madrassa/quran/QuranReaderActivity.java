package com.zamcan.madrassa.quran;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ImageButton;
import com.zamcan.madrassa.domain.quran.VerseReference;
import android.widget.Toast;

import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class QuranReaderActivity extends Activity {
    public static final String EXTRA_PAGES = "quran_pages";
    public static final String EXTRA_AUDIO = "quran_audio";
    private static final String ROWWAD_AUDIO = "https://d.quranenc.com/data/audio/english_rwwad_merged/en-";
    public static final String EXTRA_SURAH = "quran_surah";
    public static final String EXTRA_AYAH = "quran_ayah";
    private static final int PICK_AUDIO = 42;
    private static final String AUDIO_SOURCE = "https://everyayah.com/data/Alafasy_128kbps/";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private QuranCorpus corpus;
    private Map<String, Uri> offline = new HashMap<>();
    private ListView list;
    private TextView location;
    private TextView mode;
    private TextView playbackStatus;
    private int textSize;
    private int bookmark;
    private ImageButton playButton, repeatButton, previousButton, nextButton, stopButton;
    private TextView elapsed, speaker;
    private boolean repeat, scrolling;
    private android.widget.SeekBar seek;
    private boolean seeking;
    private String recordedLanguage="en";
    private final android.os.Handler progressHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable progressTick=new Runnable(){public void run(){
        if(playbackBinder!=null && seek!=null){QuranPlaybackService.Snapshot state=playbackBinder.state();
            seek.setEnabled(state.active && !state.translating && !state.preparing && state.duration>0);
            if(!seeking){seek.setMax(Math.max(1,state.duration));seek.setProgress(state.position);}
            if (!seeking) elapsed.setText(time(state.position)+" / "+time(state.duration));
        }progressHandler.postDelayed(this,1000);
    }};
    private QuranPlaybackService.LocalBinder playbackBinder;
    private QuranPlaybackService.Snapshot playback;
    private boolean bound;
    private int displayedError;
    private final QuranPlaybackService.Listener playbackListener = state -> {
        playback = state;
        applyPlayback(state);
    };
    private final android.content.ServiceConnection playbackConnection = new android.content.ServiceConnection() {
        @Override public void onServiceConnected(android.content.ComponentName name, android.os.IBinder binder) {
            playbackBinder=(QuranPlaybackService.LocalBinder) binder;
            playbackBinder.add(playbackListener);
        }
        @Override public void onServiceDisconnected(android.content.ComponentName name) { playbackBinder=null; playback=null; }
    };
    private AudioFocusRequest focus;
    private AudioManager audio;
    private int verse;
    private int page;
    private boolean pages = true;
    private boolean allowNetwork;
    private boolean audioMode;
    private String language = "";
    private PublishedTranslation translation;
    private final Map<String, PublishedTranslation> translations = new HashMap<>();
    private TextView studyMode;
    private TextView edition;
    private android.speech.tts.TextToSpeech voice;
    private Boolean voiceReady;
    private Runnable pendingNarration;
    private String speaking;
    private long narrationCount;
    private QuranAudioDownload download;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LanguageManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        repeat = state != null && state.getBoolean("repeat");
        audioMode = getIntent().getBooleanExtra(EXTRA_AUDIO, false);
        allowNetwork = Reciter.online(this);
        verse = getPreferences(MODE_PRIVATE).getInt("verse", 0);
        android.content.SharedPreferences last=getSharedPreferences("quran_playback",MODE_PRIVATE);
        if(last.getLong("last_at",0)>getPreferences(MODE_PRIVATE).getLong("reading_at",0))verse=last.getInt("last_index",verse);
        pages = getIntent().getBooleanExtra(EXTRA_PAGES, getPreferences(MODE_PRIVATE).getBoolean("pages", true));
        textSize = getPreferences(MODE_PRIVATE).getInt("textSize", 27);
        bookmark = getPreferences(MODE_PRIVATE).getInt("bookmark", -1);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(4), dp(10), dp(6));
        root.setBackgroundColor(getColor(R.color.edunoor_background));
        LinearLayout header = new LinearLayout(this);
        TextView back = label(getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? "›" : "‹", 32);
        back.setContentDescription(getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(50)));
        location = label(getString(audioMode ? R.string.nav_audio : R.string.nav_read), 19);
        location.setTypeface(null, Typeface.BOLD);
        location.setMinHeight(dp(48));
        location.setOnClickListener(v -> showIndex());
        header.addView(location, new LinearLayout.LayoutParams(0, -2, 1));
        TextView index=label(getString(R.string.quran_index),15);
        index.setTextColor(getColor(R.color.edunoor_emerald_primary));
        index.setTypeface(null,Typeface.BOLD);
        index.setPadding(dp(6),0,dp(6),0);
        index.setMinWidth(dp(48));
        index.setOnClickListener(v -> showIndex());
        header.addView(index,new LinearLayout.LayoutParams(-2,dp(48)));
        icon(header,R.drawable.ic_noor_more,R.string.quran_reader_options,this::showReaderOptions,false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header);

        LinearLayout study = new LinearLayout(this);
        study.setBaselineAligned(false);
        studyMode = button(study, R.string.quran_arabic_only, this::chooseLanguage);
        button(study, R.string.quran_tafsir, () -> {
            if (corpus != null) showTafsir(currentReadingVerse());
        });
        root.addView(study);
        if (audioMode) study.setVisibility(View.GONE);
        edition = label("", 12);
        edition.setVisibility(View.GONE);
        edition.setPadding(dp(8), 0, dp(8), dp(6));
        root.addView(edition, new LinearLayout.LayoutParams(-1, -2));

        list = new ListView(this);
        list.setDivider(null);
        list.setBackgroundResource(R.drawable.edunoor_canvas);
        list.setOnItemClickListener((parent, view, position, id) ->
                play((pages ? corpus.pages[page] : 0) + position, audioMode));
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            public void onScrollStateChanged(android.widget.AbsListView view, int state) {
                scrolling = state != SCROLL_STATE_IDLE;
            }
            public void onScroll(android.widget.AbsListView view,int first,int visible,int total) {
                if (!scrolling || corpus == null || visible < 1 || (playback != null && playback.active)) return;
                int selected = first + (pages ? corpus.pages[page] : 0);
                if (selected < corpus.verses.size()) { verse=selected; updateTitle(); }
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            int selected = (pages ? corpus.pages[page] : 0) + position;
            QuranCorpus.Surah chapter = corpus.surahByVerse[selected];
            String title = getString(R.string.quran_verse_menu,
                    chapter.name, selected - chapter.start + 1);
            new AlertDialog.Builder(this).setTitle(title)
                    .setItems(new String[]{getString(R.string.quran_play_once),
                            getString(R.string.quran_play_from),
                            getString(R.string.quran_bookmark_save), getString(R.string.quran_tafsir),
                            getString(R.string.hifz_practice), getString(R.string.player_jump)},
                            (dialog, which) -> {
                                if (which == 5) showIndex();
                                else if (which == 4) startActivity(new Intent(this, HifzPracticeActivity.class)
                                        .putExtra(HifzPracticeActivity.VERSE_INDEX, selected));
                                else if (which == 3) showTafsir(selected);
                                else if (which == 2) saveBookmark(selected);
                                else play(selected, which == 1);
                            }).setNegativeButton(R.string.dialog_cancel, null).show();
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout navigation = new LinearLayout(this);
        button(navigation, R.string.quran_previous_page, () -> turn(-1));
        mode = button(navigation, R.string.quran_scroll, () -> {
            if (corpus == null) return;
            verse = currentReadingVerse();
            pages = !pages;
            showVerse(verse);
        });
        button(navigation, R.string.quran_next_page, () -> turn(1));
        root.addView(navigation);
        if (audioMode) {
            navigation.setVisibility(View.GONE);
            pages = false;
        }

        LinearLayout player = new LinearLayout(this);
        player.setOrientation(LinearLayout.VERTICAL);
        player.setBackgroundResource(R.drawable.quran_study_header);
        player.setPadding(dp(6),dp(4),dp(6),dp(8));
        LinearLayout voiceRow = new LinearLayout(this);
        voiceRow.setGravity(Gravity.CENTER_VERTICAL);
        speaker = label("",14);
        speaker.setTypeface(null,Typeface.BOLD);
        speaker.setTextColor(getColor(R.color.edunoor_gold_soft));
        speaker.setMinHeight(dp(48));
        speaker.setOnClickListener(v -> chooseReciter());
        voiceRow.addView(speaker,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton folder = icon(voiceRow,R.drawable.ic_noor_folder,R.string.quran_audio_folder,this::linkFolder,false);
        folder.setColorFilter(getColor(R.color.edunoor_gold_soft));
        player.addView(voiceRow);
        updateSpeaker();
        playbackStatus = label(getString(R.string.quran_ready),13);
        playbackStatus.setTextColor(getColor(R.color.edunoor_white));
        player.addView(playbackStatus,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout timeline=new LinearLayout(this);
        timeline.setGravity(Gravity.CENTER_VERTICAL);
        timeline.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek=new android.widget.SeekBar(this);seek.setContentDescription(getString(R.string.quran_seek));seek.setEnabled(false);
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x66FFFFFF));
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.edunoor_gold_soft)));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.edunoor_gold_soft)));
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean fromUser){
                if (fromUser) elapsed.setText(time(value)+" / "+time(bar.getMax()));
            }
            public void onStartTrackingTouch(android.widget.SeekBar bar){seeking=true;}
            public void onStopTrackingTouch(android.widget.SeekBar bar){if(playbackBinder!=null)playbackBinder.seek(bar.getProgress());seeking=false;}
        });
        timeline.addView(seek,new LinearLayout.LayoutParams(0,dp(48),1));
        elapsed=label("0:00 / 0:00",12);
        elapsed.setTextDirection(View.TEXT_DIRECTION_LTR);
        elapsed.setTextColor(getColor(R.color.edunoor_white));
        timeline.addView(elapsed,new LinearLayout.LayoutParams(-2,dp(48)));
        player.addView(timeline);
        LinearLayout controls = new LinearLayout(this);
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        controls.setGravity(Gravity.CENTER);
        repeatButton=icon(controls,R.drawable.ic_noor_repeat,R.string.player_repeat_off,() -> {
            repeat=!repeat;
            if (playbackBinder!=null) playbackBinder.repeat(repeat);
            updateRepeat();
        },true);
        previousButton=icon(controls,R.drawable.ic_noor_prev,R.string.player_back,() -> skip(true),true);
        playButton=icon(controls,R.drawable.ic_noor_play,R.string.player_play,() -> {
            if (playback != null && playback.active) {
                QuranPlaybackService.control(this, playback.paused ? QuranPlaybackService.RESUME : QuranPlaybackService.PAUSE);
            } else play(currentReadingVerse(), true);
        },true);
        android.graphics.drawable.GradientDrawable disc=new android.graphics.drawable.GradientDrawable();
        disc.setColor(getColor(R.color.edunoor_gold_soft));
        disc.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        playButton.setBackground(disc);
        playButton.setColorFilter(getColor(R.color.edunoor_emerald_glass));
        nextButton=icon(controls,R.drawable.ic_noor_next,R.string.player_forward,() -> skip(false),true);
        stopButton=icon(controls,R.drawable.ic_noor_stop,R.string.media_stop,this::stop,true);
        player.addView(controls);
        updateRepeat();
        updateControls();
        root.addView(player);
        // Leave room for the verse list on short landscape windows.
        if (getResources().getConfiguration().screenHeightDp < 440) {
            study.setVisibility(View.GONE);
            navigation.setVisibility(View.GONE);
            voiceRow.setVisibility(View.GONE);
            player.setPadding(dp(4),0,dp(4),dp(2));
            pages=false;
        }
        setContentView(root);
        worker.execute(() -> {
            try {
                QuranCorpus loaded = new QuranCorpus(this);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    corpus = loaded;
                    int requestedSurah = getIntent().getIntExtra(EXTRA_SURAH, 0);
                    int requestedAyah = getIntent().getIntExtra(EXTRA_AYAH, 0);
                    if (state == null && requestedSurah > 0 && requestedSurah <= corpus.surahs.size()) {
                        QuranCorpus.Surah chapter = corpus.surahs.get(requestedSurah - 1);
                        if (requestedAyah > 0 && requestedAyah <= chapter.count) {
                            verse = chapter.start + requestedAyah - 1;
                        }
                    }
                    showVerse(Math.max(0, Math.min(verse, corpus.verses.size() - 1)));
                    if (playback != null) applyPlayback(playback);
                });
            } catch (Exception invalid) {
                runOnUiThread(() -> message(R.string.quran_unavailable));
            }
        });
        String savedFolder = getPreferences(MODE_PRIVATE).getString("audioFolder", null);
        if (savedFolder != null) scanFolder(Uri.parse(savedFolder), false);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("repeat",repeat);
        super.onSaveInstanceState(state);
    }
    private ImageButton icon(LinearLayout bar,int image,int description,Runnable action,boolean transport) {
        ImageButton item=new ImageButton(this);
        item.setBackgroundResource(android.R.color.transparent);
        item.setImageResource(image);
        item.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int inset=dp(transport ? 12 : 11);
        item.setPadding(inset,inset,inset,inset);
        item.setContentDescription(getString(description));
        item.setOnClickListener(v -> action.run());
        if (transport) item.setColorFilter(getColor(R.color.edunoor_white));
        boolean large = image == R.drawable.ic_noor_play;
        if (transport && !large) {
            bar.addView(item,new LinearLayout.LayoutParams(0,dp(52),1));
        } else {
            int size=dp(large ? 56 : 48);
            bar.addView(item,new LinearLayout.LayoutParams(size,size));
        }
        return item;
    }

    private void chooseReciter() {
        Reciter.choose(this, () -> {
            updateSpeaker();
            if (Reciter.current(this)==Reciter.LOCAL && getSharedPreferences("quran_audio_links",MODE_PRIVATE).getAll().isEmpty()) {
                linkFolder();
            }
        });
    }
    private void linkFolder() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_AUDIO);
        } catch (android.content.ActivityNotFoundException missing) { message(R.string.quran_audio_missing); }
    }
    private void updateSpeaker() {
        boolean recorded = playback!=null && playback.active && playback.recording;
        String label=recorded ? getString(R.string.player_recording) : Reciter.current(this).label(this);
        speaker.setText(label+"  ▾");
        speaker.setContentDescription(getString(R.string.voice_pick)+" · "+label);
    }
    private void updateRepeat() {
        repeatButton.setSelected(repeat);
        repeatButton.setColorFilter(getColor(repeat ? R.color.edunoor_gold_bright : R.color.edunoor_white));
        repeatButton.setAlpha(repeat ? 1f : .72f);
        repeatButton.setContentDescription(getString(repeat ? R.string.player_repeat_on : R.string.player_repeat_off));
    }
    private static void enable(View view,boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : .4f);
    }
    private void updateControls() {
        boolean active=playback!=null && playback.active;
        boolean ready=corpus!=null && (!active || playback.index>=0);
        int index=currentReadingVerse();
        boolean chapter=active && playback.recording;
        enable(playButton,active || corpus!=null);
        enable(previousButton,ready && index>0);
        enable(nextButton,ready && (chapter ? corpus.surahByVerse[index].number<corpus.surahs.size()
                : index<corpus.verses.size()-1));
        enable(stopButton,active || speaking!=null || pendingNarration!=null);
    }
    private void skip(boolean previous) {
        if (corpus==null) return;
        if (playback!=null && playback.active) {
            QuranPlaybackService.control(this, previous ? QuranPlaybackService.PREVIOUS : QuranPlaybackService.NEXT);
        } else {
            int target=currentReadingVerse()+(previous ? -1 : 1);
            if (target>=0 && target<corpus.verses.size()) showVerse(target);
        }
    }

    private void showReaderOptions() {
        if (corpus == null) return;
        String[] options = {
                getString(R.string.quran_bookmark_save),
                getString(R.string.quran_bookmark_open),
                getString(R.string.quran_text_size),
                getString(allowNetwork ? R.string.quran_online_on : R.string.quran_online_off),
                getString(R.string.quran_sources),
                getString(R.string.quran_recorded_meanings),
                getString(R.string.quran_download_surah),
                getString(R.string.quran_download_english),
                getString(R.string.voice_pick) + " · " + Reciter.current(this).label(this),
                getString(R.string.quran_audio_folder),
                getString(R.string.quran_translation),
                getString(R.string.quran_tafsir)
        };
        new AlertDialog.Builder(this).setTitle(R.string.quran_reader_options)
                .setItems(options, (dialog, choice) -> {
                    switch (choice) {
                        case 0:
                            saveBookmark(currentReadingVerse());
                            break;
                        case 1:
                            if (bookmark < 0 || bookmark >= corpus.verses.size()) {
                                message(R.string.quran_bookmark_empty);
                                break;
                            }
                            stop();
                            showVerse(bookmark);
                            break;
                        case 2:
                            chooseTextSize();
                            break;
                        case 3:
                            if (!allowNetwork) { Reciter.allow(this, () -> allowNetwork = true); break; }
                            allowNetwork = false;
                            Reciter.prefs(this).edit().putBoolean("stream", false).apply();
                            if (!allowNetwork) stop();
                            message(allowNetwork ? R.string.quran_online_on : R.string.quran_online_off);
                            break;
                        case 4:
                            showSources();
                            break;
                        case 5:
                            playChapterRecording();
                            break;
                        case 6: case 7: downloadSurah(choice == 7); break;
                        case 8: chooseReciter(); break;
                        case 9: linkFolder(); break;
                        case 10: chooseLanguage(); break;
                        case 11: showTafsir(currentReadingVerse()); break;
                    }
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void downloadSurah(boolean english) {
        if(!english && Reciter.current(this)==Reciter.LOCAL){message(R.string.voice_local_only);return;}
        if (corpus == null) return;
        QuranCorpus.Surah chapter = corpus.surahByVerse[currentReadingVerse()];
        new AlertDialog.Builder(this).setTitle(chapter.name)
                .setMessage(R.string.quran_download_notice)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_ok, (dialog, which) -> {
                    if (download != null) download.cancel();
                    download = new QuranAudioDownload(this);
                    download.start(corpus, chapter, english);
                }).show();
    }

    private void playChapterRecording() {
        if(corpus==null)return;
        new AlertDialog.Builder(this).setTitle(R.string.quran_recorded_meanings)
                .setItems(new String[]{getString(R.string.quran_translation_recording),getString(R.string.quran_sw_local)},(dialog,which)->{
                    recordedLanguage=which==0?"en":"sw";
                    QuranCorpus.Surah current=corpus.surahByVerse[currentReadingVerse()];play(current.start,true,true);
                }).setNegativeButton(R.string.dialog_cancel,null).show();
    }

    private void chooseLanguage() {
        if (corpus == null) return;
        String[] options = {getString(R.string.quran_arabic_only), "Kiswahili", "English"};
        int selected = "sw".equals(language) ? 1 : "en".equals(language) ? 2 : 0;
        new AlertDialog.Builder(this).setTitle(R.string.quran_translation)
                .setSingleChoiceItems(options, selected, (dialog, which) -> {
                    dialog.dismiss();
                    int index = currentReadingVerse();
                    stop();
                    language = which == 1 ? "sw" : which == 2 ? "en" : "";
                    translation = translations.get(language);
                    updateEdition();
                    showVerse(index);
                    if (!language.isEmpty() && translation == null) loadTranslation(language);
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void loadTranslation(String requested) {
        QuranCorpus loadedCorpus = corpus;
        worker.execute(() -> {
            try {
                PublishedTranslation loaded = PublishedTranslation.load(this, loadedCorpus, requested);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    translations.put(requested, loaded);
                    if (requested.equals(language)) {
                        translation = loaded;
                        updateEdition();
                        ((VerseAdapter) list.getAdapter()).notifyDataSetChanged();
                    }
                });
            } catch (Exception invalid) {
                runOnUiThread(() -> {
                    if (!isFinishing() && requested.equals(language)) {
                        edition.setText(R.string.quran_translation_unavailable);
                    }
                });
            }
        });
    }

    private void updateEdition() {
        studyMode.setText(language.isEmpty() ? getString(R.string.quran_arabic_only)
                : "sw".equals(language) ? "Kiswahili" : "English");
        edition.setVisibility(language.isEmpty() ? View.GONE : View.VISIBLE);
        edition.setText(translation == null ? R.string.quran_translation_loading
                : "sw".equals(language) ? R.string.quran_edition_sw : R.string.quran_edition_en);
        edition.setOnClickListener(v -> {
            if (translation == null) return;
            new AlertDialog.Builder(this).setTitle(R.string.quran_sources)
                    .setMessage(translation.metadata.replace("\\r\\n", "\n")).setPositiveButton(R.string.dialog_ok, null).show();
        });
    }

    private void showTafsir(int index) {
        QuranCorpus.Surah chapter = corpus.surahByVerse[index];
        int ayah = index - chapter.start + 1;
        String reference = "https://quran.com/" + chapter.number + "/" + ayah + "/tafsirs/";
        String notes = translation == null ? "" : translation.notes[index];
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(R.string.quran_tafsir)
                .setItems(notes.isEmpty() ? new String[]{getString(R.string.quran_tafsir_sw),
                                getString(R.string.quran_tafsir_en)}
                                : new String[]{getString(R.string.quran_tafsir_sw),
                                getString(R.string.quran_tafsir_en), getString(R.string.quran_read_notes)},
                        (view, option) -> {
                            if (option == 2) {
                                stop();
                                speakText(notes, () -> stop());
                            } else {
                                if (option == 0) {
                                    loadTafsir(chapter.number, ayah, true,
                                            "https://quranenc.com/en/browse/swahili_abubakr/" + chapter.number
                                                    + "#" + ayah);
                                } else {
                                    loadTafsir(chapter.number, ayah, false, reference + "en-tafisr-ibn-kathir");
                                }
                            }
                        })
                .setNegativeButton(R.string.dialog_cancel, null);
        if (!notes.isEmpty()) {
            dialog.setNeutralButton(R.string.quran_translation_notes, (view, option) ->
                    new AlertDialog.Builder(this).setTitle(R.string.quran_translation_notes)
                            .setMessage(notes).setPositiveButton(R.string.dialog_ok, null).show());
        }
        dialog.show();
    }

    private void loadTafsir(int surah, int ayah, boolean swahili, String source) {
        loadTafsir(surah, ayah, swahili, source, false);
    }

    private void loadTafsir(int surah, int ayah, boolean swahili, String source, boolean refresh) {
        int title = swahili ? R.string.quran_tafsir_sw : R.string.quran_tafsir_en;
        AlertDialog loading = new AlertDialog.Builder(this).setTitle(title)
                .setMessage(R.string.quran_translation_loading)
                .setNegativeButton(R.string.dialog_cancel, null).show();
        worker.execute(() -> {
            CharSequence tafsir = null;
            try {
                org.json.JSONObject payload = new TafsirStore(this).load(surah, ayah, swahili, refresh);
                if (swahili) {
                    org.json.JSONObject entry = payload.getJSONObject("result");
                    String footnotes = entry.optString("footnotes", "");
                    tafsir = entry.getString("translation") + (footnotes.isEmpty() ? "" : "\n\n" + footnotes);
                } else {
                    tafsir = android.text.Html.fromHtml(payload.getJSONObject("tafsir").getString("text"),
                            android.text.Html.FROM_HTML_MODE_LEGACY);
                }
            } catch (Exception unavailable) {
                // A saved publication remains available when refreshing fails.
            }
            CharSequence text = tafsir;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || !loading.isShowing()) return;
                loading.dismiss();
                LinearLayout panel = new LinearLayout(this);
                panel.setOrientation(LinearLayout.VERTICAL);
                TextView publication = label(text == null ? getString(R.string.quran_tafsir_online) : "", 16);
                if (text != null) publication.setText(text);
                publication.setGravity(Gravity.START);
                publication.setPadding(dp(18), dp(12), dp(18), dp(12));
                publication.setTextIsSelectable(true);
                ScrollView commentary = new ScrollView(this);
                commentary.addView(publication);
                panel.addView(commentary, new LinearLayout.LayoutParams(-1, dp(300)));
                LinearLayout actions = new LinearLayout(this);
                button(actions, R.string.quran_sources, () -> openLink(source));
                button(actions, R.string.quran_tafsir_refresh,
                        () -> loadTafsir(surah, ayah, swahili, source, true));
                panel.addView(actions);
                AlertDialog.Builder detail = new AlertDialog.Builder(this).setTitle(title)
                        .setView(panel).setNegativeButton(R.string.dialog_cancel, null);
                if (text != null) {
                    detail.setPositiveButton(R.string.quran_read_notes, (view, which) -> {
                        stop();
                        speakText(text.toString(), swahili ? "sw" : "en", this::stop);
                    });
                }
                detail.show();
            });
        });
    }

    private void saveBookmark(int index) {
        bookmark = index;
        getPreferences(MODE_PRIVATE).edit().putInt("bookmark", bookmark).apply();
        message(R.string.quran_bookmark_saved);
    }

    private void chooseTextSize() {
        int[] sizes = {23, 27, 32, 38};
        String[] labels = {"23 sp", "27 sp", "32 sp", "38 sp"};
        int selected = 1;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == textSize) selected = i;
        new AlertDialog.Builder(this).setTitle(R.string.quran_text_size)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    int current = currentReadingVerse();
                    textSize = sizes[index];
                    getPreferences(MODE_PRIVATE).edit().putInt("textSize", textSize).apply();
                    showVerse(current);
                    dialog.dismiss();
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private int currentReadingVerse() {
        if (corpus == null) return 0;
        if (playback != null && playback.active && playback.index >= 0) return playback.index;
        return verse;
    }

    private void turn(int step) {
        if (corpus == null) return;
        int currentPage = pages ? page : corpus.pageOf(list.getFirstVisiblePosition());
        int next = Math.max(0, Math.min(603, currentPage + step));
        if (next != currentPage) {
            stop();
            showVerse(corpus.pages[next]);
        }
    }

    private void showIndex() {
        if (corpus == null) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(6), dp(14), 0);
        com.zamcan.madrassa.ui.components.FloatingOutlineField search =
                new com.zamcan.madrassa.ui.components.FloatingOutlineField(this);
        search.setLabel(getString(R.string.player_index));
        search.setTextMode();
        panel.addView(search, new LinearLayout.LayoutParams(-1, -2));
        ListView chapters = new ListView(this);
        panel.addView(chapters, new LinearLayout.LayoutParams(-1, dp(330)));
        java.util.List<Integer> targets=new java.util.ArrayList<>();
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new java.util.ArrayList<>());
        chapters.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.quran_index)
                .setView(panel).setNegativeButton(R.string.dialog_cancel, null).create();
        chapters.setOnItemClickListener((parent, view, position, id) -> {
            if (position>=targets.size()) return;
            stop();
            showVerse(targets.get(position));
            dialog.dismiss();
        });
        search.getEditText().addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                String raw=s.toString().trim(), key=VerseReference.key(raw);
                targets.clear();
                adapter.setNotifyOnChange(false);
                adapter.clear();
                for (QuranCorpus.Surah chapter:corpus.surahs) {
                    int found=VerseReference.resolve(raw,chapter.number,chapter.start,chapter.count);
                    if (found<0) {
                        if (raw.contains(":") || !VerseReference.key(chapter.name+" "+chapter.transliteration).contains(key)) continue;
                        found=chapter.start;
                    }
                    String number=raw.contains(":") ? chapter.number+":"+(found-chapter.start+1) : ""+chapter.number;
                    targets.add(found);
                    adapter.add(number+"   "+chapter.name+"  ·  "+chapter.transliteration);
                }
                if (targets.isEmpty()) adapter.add(getString(R.string.study_no));
                adapter.notifyDataSetChanged();
            }
            public void afterTextChanged(android.text.Editable s) {}
        });
        search.getEditText().setText("");
        dialog.show();
    }

    private void showVerse(int index) {
        verse = index;
        int newPage = corpus.pageOf(index);
        boolean replace = list.getAdapter() == null || (pages && page != newPage)
                || ((VerseAdapter) list.getAdapter()).pageMode != pages;
        page = newPage;
        mode.setText(pages ? R.string.quran_scroll : R.string.quran_pages);
        list.setBackgroundResource(pages ? R.drawable.quran_open_page : R.drawable.edunoor_canvas);
        updateTitle();
        if (replace) list.setAdapter(new VerseAdapter(pages));
        else ((VerseAdapter) list.getAdapter()).notifyDataSetChanged();
        list.setSelection(index - (pages ? corpus.pages[page] : 0));
    }

    private void updateTitle() {
        QuranCorpus.Surah chapter=corpus.surahByVerse[verse];
        location.setText(chapter.name+"  ·  "+(pages ? page+1 : verse-chapter.start+1));
        updateControls();
    }

    private final class VerseAdapter extends BaseAdapter {
        final boolean pageMode;

        VerseAdapter(boolean pageMode) {
            this.pageMode = pageMode;
        }

        @Override public int getCount() {
            return pageMode ? corpus.pages[page + 1] - corpus.pages[page] : corpus.verses.size();
        }
        @Override public String getItem(int position) {
            return corpus.verses.get(position + (pageMode ? corpus.pages[page] : 0));
        }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            int index = position + (pageMode ? corpus.pages[page] : 0);
            QuranCorpus.Surah surah = corpus.surahByVerse[index];
            LinearLayout container = recycled instanceof LinearLayout ? (LinearLayout) recycled
                    : new LinearLayout(QuranReaderActivity.this);
            if (container.getChildCount() == 0) {
                container.setOrientation(LinearLayout.VERTICAL);
                container.addView(label("", 27));
                container.addView(label("", 16));
            }
            TextView row = (TextView) container.getChildAt(0);
            TextView meaning = (TextView) container.getChildAt(1);
            row.setTextDirection(View.TEXT_DIRECTION_RTL);
            row.setTextSize(audioMode ? 20 : textSize);
            row.setTypeface(Typeface.create("serif", Typeface.NORMAL));
            row.setPadding(dp(16), dp(10), dp(16), dp(10));
            row.setLineSpacing(dp(7), 1f);
            String number = java.text.NumberFormat.getIntegerInstance(
                    java.util.Locale.forLanguageTag("ar")).format(index - surah.start + 1);
            String heading = index == surah.start ? surah.name + "\n\n" : "";
            row.setText(heading + getItem(position) + "  " + number);
            meaning.setVisibility(translation == null ? View.GONE : View.VISIBLE);
            if (translation != null) {
                meaning.setText(translation.text[index]);
                meaning.setTextDirection(View.TEXT_DIRECTION_LTR);
                meaning.setGravity(Gravity.LEFT);
                meaning.setPadding(dp(18), 0, dp(18), dp(15));
                meaning.setLineSpacing(dp(4), 1);
            }
            container.setBackgroundColor((playback != null && playback.active ? index == playback.index : audioMode && index == verse)
                    ? getColor(R.color.edunoor_surface_warm) : android.graphics.Color.TRANSPARENT);
            return container;
        }
    }

    private void play(int index, boolean follow) {
        play(index, follow, false);
    }

    private void play(int index, boolean follow, boolean recording) {
        if (corpus == null || index < 0 || index >= corpus.verses.size()) return;
        if (!recording && !language.isEmpty() && translation == null) {
            message(R.string.quran_translation_unavailable); return;
        }
        stopNarration();
        if (recording && "en".equals(recordedLanguage) && !allowNetwork) {
            String file=String.format(java.util.Locale.ROOT,"en-%03d.mp3",corpus.surahByVerse[index].number);
            if (!getSharedPreferences("quran_audio_links",MODE_PRIVATE).contains(file)
                    && !Reciter.current(this).local(this,file).isFile()) {
                Reciter.allow(this,()->{allowNetwork=true;play(index,follow,true);});
                return;
            }
        }
        if(!recording && !Reciter.current(this).available(this,corpus.filename(index))) {
            if(Reciter.current(this)==Reciter.LOCAL){message(R.string.voice_local_only);return;}
            if(!allowNetwork){Reciter.allow(this,()->{allowNetwork=true;play(index,follow,false);});return;}
        }
        try {
            QuranPlaybackService.start(this,index,follow,recording,allowNetwork,recording ? "" : language,recordedLanguage,repeat);
            showVerse(index);
            playbackStatus.setText(R.string.quran_buffering);
        } catch (RuntimeException unavailable) { message(R.string.quran_audio_failed); }
    }

    private void applyPlayback(QuranPlaybackService.Snapshot state) {
        if (isFinishing() || isDestroyed() || playbackStatus == null) return;
        playButton.setImageResource(state.active && !state.paused ? R.drawable.ic_noor_pause : R.drawable.ic_noor_play);
        playButton.setContentDescription(getString(state.active ? state.paused ? R.string.quran_resume : R.string.quran_pause : R.string.player_play));
        if (state.active) repeat=state.repeat;
        updateRepeat();
        updateSpeaker();
        updateControls();
        if (state.error != 0 && displayedError != state.error) { displayedError=state.error; message(state.error); }
        if (state.active) displayedError=0;
        if (state.active && corpus != null && state.index >= 0 && state.index < corpus.verses.size()) {
            if (verse != state.index) showVerse(state.index);
            QuranCorpus.Surah chapter=corpus.surahByVerse[state.index];
            if (state.paused) playbackStatus.setText(R.string.quran_paused);
            else if (state.translating) playbackStatus.setText(R.string.quran_voice_reading);
            else if (state.preparing) playbackStatus.setText(R.string.quran_buffering);
            else playbackStatus.setText(getString(R.string.quran_playing,chapter.name,state.index-chapter.start+1));
        } else if (state.active) playbackStatus.setText(R.string.quran_buffering);
        else if (speaking == null && pendingNarration == null) playbackStatus.setText(state.error==0 ? R.string.quran_ready : state.error);
        if (list != null && list.getAdapter() != null) ((VerseAdapter) list.getAdapter()).notifyDataSetChanged();
    }

    private void speakText(String text, Runnable complete) {
        speakText(text, language, complete);
    }

    private void speakText(String text, String voiceLanguage, Runnable complete) {
        pendingNarration = () -> {
            if (!Boolean.TRUE.equals(voiceReady)) {
                narrationFailed();
                return;
            }
            java.util.Locale locale = java.util.Locale.forLanguageTag(voiceLanguage);
            java.util.Set<android.speech.tts.Voice> available = voice.getVoices();
            android.speech.tts.Voice installed = available == null ? null : available.stream()
                    .filter(item -> !item.isNetworkConnectionRequired()
                            && item.getLocale().getLanguage().equals(locale.getLanguage())
                            && (item.getFeatures() != null && !item.getFeatures().contains(android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
                    .max(java.util.Comparator.comparingInt(android.speech.tts.Voice::getQuality))
                    .orElse(null);
            if (installed == null || voice.setVoice(installed) != android.speech.tts.TextToSpeech.SUCCESS) {
                narrationFailed();
                return;
            }
            if (focus == null && !requestNarrationFocus()) {
                narrationFailed();
                return;
            }
            String request = Long.toString(++narrationCount);
            String[] chunks = narrationChunks(text);
            String last = request + ":" + (chunks.length - 1);
            speaking = request;
            voice.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) {
                    runOnUiThread(() -> { if (last.equals(id) && request.equals(speaking)) complete.run(); });
                }
                @Override public void onError(String id) {
                    runOnUiThread(() -> { if (request.equals(speaking)) narrationFailed(); });
                }
            });
            playbackStatus.setText(R.string.quran_voice_reading);
            updateControls();
            for (int i = 0; i < chunks.length; i++) {
                int queue = i == 0 ? android.speech.tts.TextToSpeech.QUEUE_FLUSH
                        : android.speech.tts.TextToSpeech.QUEUE_ADD;
                if (voice.speak(chunks[i], queue, null, request + ":" + i)
                        != android.speech.tts.TextToSpeech.SUCCESS) {
                    narrationFailed();
                    break;
                }
            }
        };
        if (voice == null) {
            voice = new android.speech.tts.TextToSpeech(this, status -> new android.os.Handler(getMainLooper())
                    .post(() -> {
                        if (isDestroyed()) return;
                        voiceReady = status == android.speech.tts.TextToSpeech.SUCCESS;
                        runNarration();
                    }));
        } else if (voiceReady != null) {
            runNarration();
        }
    }

    private boolean requestNarrationFocus() {
        audio = getSystemService(AudioManager.class);
        AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) stop(); })
                .build();
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private static String[] narrationChunks(String text) {
        java.util.ArrayList<String> chunks = new java.util.ArrayList<>();
        int limit = android.speech.tts.TextToSpeech.getMaxSpeechInputLength();
        for (int start = 0; start < text.length();) {
            int end = Math.min(start + limit, text.length());
            if (end < text.length()) {
                int space = text.lastIndexOf(' ', end - 1);
                if (space > start) end = space + 1;
                if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            }
            chunks.add(text.substring(start, end));
            start = end;
        }
        return chunks.toArray(new String[0]);
    }

    private void runNarration() {
        Runnable pending = pendingNarration;
        pendingNarration = null;
        if (pending != null) pending.run();
    }

    private void narrationFailed() {
        stop();
        message(R.string.quran_voice_missing);
    }

    private void stopNarration() {
        pendingNarration=null; speaking=null;
        if (voice != null) voice.stop();
        if (focus != null && audio != null) audio.abandonAudioFocusRequest(focus);
        focus=null;
    }

    private void stop() {
        stopNarration();
        QuranPlaybackService.stop(this);
        if (playbackStatus != null) playbackStatus.setText(R.string.quran_ready);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_AUDIO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri folder = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            scanFolder(folder, true);
        } catch (SecurityException denied) {
            message(R.string.quran_audio_failed);
        }
    }

    private void scanFolder(Uri folder, boolean announce) {
        worker.execute(() -> {
            Map<String, Uri> files = new HashMap<>();
            String treeId = DocumentsContract.getTreeDocumentId(folder);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, treeId);
            String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME};
            try (Cursor cursor = getContentResolver().query(children, columns, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    String name = cursor.getString(1);
                    if (name != null && name.matches("(?:[0-9]{6}|(?:en|sw)-[0-9]{3})\\.mp3")) {
                        files.put(name, DocumentsContract.buildDocumentUriUsingTree(folder, cursor.getString(0)));
                    }
                }
            } catch (RuntimeException ignored) {
                files.clear();
            }
            if (!files.isEmpty()) {
                android.content.SharedPreferences.Editor links=getSharedPreferences("quran_audio_links",MODE_PRIVATE).edit().clear();
                for (Map.Entry<String,Uri> entry:files.entrySet()) links.putString(entry.getKey(),entry.getValue().toString());
                links.apply();
            }
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (!files.isEmpty()) {
                    if (announce && files.keySet().stream().anyMatch(name -> name.matches("[0-9]{6}\\.mp3"))) {
                        stop();
                        Reciter.prefs(this).edit().putString("speaker",Reciter.LOCAL.name()).apply();
                        updateSpeaker();
                    }
                    offline = files;
                    getPreferences(MODE_PRIVATE).edit().putString("audioFolder", folder.toString()).apply();
                    if (announce) Toast.makeText(this, getString(R.string.quran_files_linked, files.size()),
                            Toast.LENGTH_LONG).show();
                } else if (announce) message(R.string.quran_audio_missing);
            });
        });
    }

    private void showSources() {
        new AlertDialog.Builder(this).setTitle(R.string.quran_sources)
                .setMessage(R.string.quran_attribution)
                .setPositiveButton("Tanzil", (dialog, which) -> openLink("https://tanzil.net/"))
                .setNeutralButton("EveryAyah", (dialog, which) ->
                        openLink(AUDIO_SOURCE + "000_versebyverse.zip"))
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException unavailable) {
            message(R.string.quran_unavailable);
        }
    }

    private void message(int string) {
        if (!isDestroyed() && !isFinishing()) Toast.makeText(this, string, Toast.LENGTH_LONG).show();
    }

    private TextView label(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(getColor(R.color.edunoor_walnut));
        return view;
    }

    private TextView button(LinearLayout row, int title, Runnable action) {
        TextView view = EduNoorButton.secondary(this, getString(title));
        view.setTextSize(12);
        view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run());
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
        return view;
    }

    private static String time(int milliseconds){int seconds=Math.max(0,milliseconds)/1000;return String.format(java.util.Locale.ROOT,"%d:%02d",seconds/60,seconds%60);}

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onStart() {
        super.onStart();
        allowNetwork=Reciter.online(this);
        updateSpeaker();
        progressHandler.post(progressTick);
        bound=bindService(new Intent(this,QuranPlaybackService.class),playbackConnection,Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        progressHandler.removeCallbacks(progressTick);
        if (download != null) download.cancel();
        if (corpus != null) {
            android.content.SharedPreferences.Editor preferences = getPreferences(MODE_PRIVATE).edit()
                    .putInt("verse", currentReadingVerse()).putLong("reading_at",System.currentTimeMillis());
            if (!audioMode) preferences.putBoolean("pages", pages);
            preferences.apply();
        }
        stopNarration();
        if (playbackBinder != null) playbackBinder.remove(playbackListener);
        playbackBinder=null;
        if (bound) { unbindService(playbackConnection); bound=false; }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        return com.zamcan.madrassa.salah.AdhanPlaybackService.handleVolumeKey(this, event)
                || super.dispatchKeyEvent(event);
    }
}
