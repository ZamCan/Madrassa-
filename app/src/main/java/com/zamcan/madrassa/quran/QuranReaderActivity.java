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
    private TextView playButton,elapsed;
    private android.widget.SeekBar seek;
    private boolean seeking;
    private String recordedLanguage="en";
    private final android.os.Handler progressHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable progressTick=new Runnable(){public void run(){
        if(playbackBinder!=null && seek!=null){QuranPlaybackService.Snapshot state=playbackBinder.state();
            seek.setEnabled(state.active && !state.translating && !state.preparing && state.duration>0);
            if(!seeking){seek.setMax(Math.max(1,state.duration));seek.setProgress(state.position);}
            elapsed.setText(time(state.position)+" / "+time(state.duration));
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
        root.setPadding(dp(12), dp(6), dp(12), dp(8));
        root.setBackgroundColor(getColor(R.color.edunoor_background));
        LinearLayout header = new LinearLayout(this);
        button(header, R.string.navigation_back, this::finish);
        location = label(audioMode ? getString(R.string.quran_mp3) : "القرآن الكريم", 20);
        header.addView(location, new LinearLayout.LayoutParams(0, -1, 2));
        button(header, R.string.quran_index, this::showIndex);
        header.setPadding(dp(5), dp(5), dp(5), dp(5));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundResource(R.drawable.quran_study_header);
        location.setTextColor(getColor(R.color.edunoor_white));
        root.addView(header);

        LinearLayout study = new LinearLayout(this);
        study.setPadding(0, dp(5), 0, dp(4));
        studyMode = button(study, R.string.quran_arabic_only, this::chooseLanguage);
        button(study, R.string.quran_tafsir, () -> {
            if (corpus != null) showTafsir(currentReadingVerse());
        });
        root.addView(study);
        if (audioMode) {
            TextView recording = EduNoorButton.secondary(this,
                    getString(R.string.quran_recorded_meanings));
            recording.setOnClickListener(v -> playChapterRecording());
            root.addView(recording, new LinearLayout.LayoutParams(-1, -2));
        }
        edition = label("", 12);
        edition.setVisibility(View.GONE);
        edition.setPadding(dp(8), 0, dp(8), dp(6));
        root.addView(edition, new LinearLayout.LayoutParams(-1, -2));

        list = new ListView(this);
        list.setDivider(null);
        list.setBackgroundResource(R.drawable.edunoor_canvas);
        list.setOnItemClickListener((parent, view, position, id) ->
                play((pages ? corpus.pages[page] : 0) + position, false));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            int selected = (pages ? corpus.pages[page] : 0) + position;
            QuranCorpus.Surah chapter = corpus.surahByVerse[selected];
            String title = getString(R.string.quran_verse_menu,
                    chapter.name, selected - chapter.start + 1);
            new AlertDialog.Builder(this).setTitle(title)
                    .setItems(new String[]{getString(R.string.quran_play_once),
                            getString(R.string.quran_play_from),
                            getString(R.string.quran_bookmark_save), getString(R.string.quran_tafsir),
                            getString(R.string.hifz_practice), getString(R.string.related)},
                            (dialog, which) -> {
                                if (which == 5) related(selected);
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

        LinearLayout timeline=new LinearLayout(this);timeline.setGravity(Gravity.CENTER_VERTICAL);
        seek=new android.widget.SeekBar(this);seek.setContentDescription(getString(R.string.quran_seek));seek.setEnabled(false);
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.edunoor_emerald_primary)));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.edunoor_emerald_primary)));
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean fromUser){}
            public void onStartTrackingTouch(android.widget.SeekBar bar){seeking=true;}
            public void onStopTrackingTouch(android.widget.SeekBar bar){if(playbackBinder!=null)playbackBinder.seek(bar.getProgress());seeking=false;}
        });
        timeline.addView(seek,new LinearLayout.LayoutParams(0,dp(48),1));
        elapsed=label("0:00 / 0:00",12);timeline.addView(elapsed,new LinearLayout.LayoutParams(-2,dp(48)));root.addView(timeline);
        LinearLayout controls = new LinearLayout(this);
        playButton = button(controls, R.string.quran_play, () -> {
            if (playback != null && playback.active) {
                QuranPlaybackService.control(this, playback.paused ? QuranPlaybackService.RESUME : QuranPlaybackService.PAUSE);
            } else play(currentReadingVerse(), true);
        });
        playButton.setBackgroundResource(R.drawable.quran_study_primary);
        playButton.setTextColor(getColor(R.color.edunoor_walnut));
        button(controls, R.string.media_stop, this::stop);
        button(controls, R.string.quran_audio_folder,
                () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_AUDIO));
        controls.setPadding(dp(4), dp(4), dp(4), dp(2));
        controls.setBackgroundResource(R.drawable.quran_study_header);
        root.addView(controls);

        LinearLayout source = new LinearLayout(this);
        playbackStatus = label(getString(R.string.quran_ready), 12);
        source.addView(playbackStatus, new LinearLayout.LayoutParams(0, -1, 2));
        button(source, R.string.quran_reader_options, this::showReaderOptions);
        root.addView(source);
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
                getString(R.string.voice_pick) + " · " + Reciter.current(this).label(this)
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
                        default:
                            if (choice == 8) Reciter.choose(this, () -> playbackStatus.setText(Reciter.current(this).label(this)));
                            else downloadSurah(choice == 7);
                    }
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void related(int index) {
        worker.execute(() -> {
            java.util.List<String> names=new java.util.ArrayList<>();
            java.util.List<Integer> ids=new java.util.ArrayList<>();
            try {
                Pack.verify(this,"quran/related.bin");
                try(java.io.DataInputStream in=new java.io.DataInputStream(getAssets().open("quran/related.bin"))) {
                    if(in.readInt()!=0x454e5231)throw new java.io.IOException();
                    int bytes=index*6;
                    while(bytes>0){ int n=in.skipBytes(bytes); if(n<=0)throw new java.io.IOException(); bytes-=n; }
                    for(int k=0;k<3;k++){
                        int id=in.readUnsignedShort()-1;
                        if(id<0) continue;
                        QuranCorpus.Surah surah=corpus.surahByVerse[id];
                        ids.add(id);
                        names.add(surah.name+"   "+surah.number+":"+(id-surah.start+1));
                    }
                }
            } catch(Exception invalid){ ids.clear(); }
            runOnUiThread(() -> {
                if(isDestroyed() || isFinishing())return;
                if(ids.isEmpty()) {message(R.string.similar_none);return;}
                new AlertDialog.Builder(this).setTitle(R.string.similar_note)
                   .setItems(names.toArray(new String[0]),(d,i)->{
                       int id=ids.get(i);
                       QuranCorpus.Surah surah=corpus.surahByVerse[id];
                       startActivity(new Intent(this,QuranReaderActivity.class)
                           .putExtra(EXTRA_SURAH,surah.number).putExtra(EXTRA_AYAH,id-surah.start+1));
                   }).setNegativeButton(R.string.dialog_cancel,null).show();
            });
        });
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
        return (pages ? corpus.pages[page] : 0) + list.getFirstVisiblePosition();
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
        search.setLabel(getString(R.string.quran_index_search));
        search.setTextMode();
        panel.addView(search, new LinearLayout.LayoutParams(-1, -2));
        ListView chapters = new ListView(this);
        panel.addView(chapters, new LinearLayout.LayoutParams(-1, dp(330)));
        Map<String, QuranCorpus.Surah> choices = new java.util.LinkedHashMap<>();
        for (QuranCorpus.Surah surah : corpus.surahs) {
            choices.put(surah.number + "  " + surah.name + "  ·  " + surah.transliteration, surah);
        }
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, new java.util.ArrayList<>(choices.keySet()));
        chapters.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.quran_index)
                .setView(panel).setNegativeButton(R.string.dialog_cancel, null).create();
        chapters.setOnItemClickListener((parent, view, position, id) -> {
            QuranCorpus.Surah selected = choices.get(adapter.getItem(position));
            if (selected == null) return;
            stop();
            showVerse(selected.start);
            dialog.dismiss();
        });
        search.getEditText().addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.getFilter().filter(s);
            }
            @Override public void afterTextChanged(android.text.Editable value) { }
        });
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
        location.setText(audioMode ? corpus.surahByVerse[index].name
                : corpus.surahByVerse[index].name + "  ·  " + (page + 1));
        if (replace) list.setAdapter(new VerseAdapter(pages));
        else ((VerseAdapter) list.getAdapter()).notifyDataSetChanged();
        list.setSelection(index - (pages ? corpus.pages[page] : 0));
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
            row.setText(audioMode ? surah.name + "  ·  " + number : heading + getItem(position) + "  " + number);
            meaning.setVisibility(translation == null ? View.GONE : View.VISIBLE);
            if (translation != null) {
                meaning.setText(translation.text[index]);
                meaning.setTextDirection(View.TEXT_DIRECTION_LTR);
                meaning.setGravity(Gravity.LEFT);
                meaning.setPadding(dp(18), 0, dp(18), dp(15));
                meaning.setLineSpacing(dp(4), 1);
            }
            container.setBackgroundColor(playback != null && playback.active && index == playback.index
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
        if(!recording && !Reciter.current(this).available(this,corpus.filename(index))) {
            if(Reciter.current(this)==Reciter.LOCAL){message(R.string.voice_local_only);return;}
            if(!allowNetwork){Reciter.allow(this,()->{allowNetwork=true;play(index,follow,false);});return;}
        }
        try {
            QuranPlaybackService.start(this,index,follow,recording,allowNetwork,recording ? "" : language,recordedLanguage);
            showVerse(index);
            playbackStatus.setText(R.string.quran_buffering);
        } catch (RuntimeException unavailable) { message(R.string.quran_audio_failed); }
    }

    private void applyPlayback(QuranPlaybackService.Snapshot state) {
        if (isFinishing() || isDestroyed() || playbackStatus == null) return;
        playButton.setText(state.active ? state.paused ? R.string.quran_resume : R.string.quran_pause : R.string.quran_play);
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
        else if (speaking == null && pendingNarration == null) playbackStatus.setText(R.string.quran_ready);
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
