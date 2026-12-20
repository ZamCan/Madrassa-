package com.zamcan.madrassa.quran;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.MediaMetadataRetriever;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Downloads one chosen surah while the reader is visible and retains complete files on cancellation. */
final class QuranAudioDownload {
    private final Reciter reciter;
    private static final String ENGLISH = "https://d.quranenc.com/data/audio/english_rwwad_merged/";
    private final Activity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private AlertDialog dialog;

    QuranAudioDownload(Activity activity) {
        this.activity = activity;
        reciter=Reciter.current(activity);
    }

    static boolean intact(File file) {
        if(!file.isFile() || file.length()<128) return false;
        File digest=new File(file.getPath()+".sha256");
        if(digest.length()!=64)return false;
        try(InputStream in=new java.io.BufferedInputStream(new java.io.FileInputStream(file))) {
            String expected=new String(java.nio.file.Files.readAllBytes(digest.toPath()),java.nio.charset.StandardCharsets.US_ASCII);
            com.zamcan.madrassa.domain.quran.QuranAssetIntegrity.verify(in,expected);
            return true;
        } catch(Exception invalid){return false;}
    }

    void start(QuranCorpus corpus, QuranCorpus.Surah surah, boolean english) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding, padding, padding);
        TextView status = new TextView(activity);
        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        int total = english ? 1 : surah.count;
        progress.setMax(total);
        panel.addView(status);
        panel.addView(progress);
        dialog = new AlertDialog.Builder(activity).setTitle(surah.name)
                .setView(panel).setNegativeButton(R.string.dialog_cancel, (view, which) -> cancel())
                .setOnCancelListener(view -> cancel()).create();
        dialog.show();
        worker.execute(() -> {
            boolean complete = false;
            try {
                for (int i = 0; i < total; i++) {
                    if (cancelled.get()) return;
                    String name = english ? String.format(java.util.Locale.ROOT, "en-%03d.mp3", surah.number)
                            : corpus.filename(surah.start + i);
                    File target = reciter.local(activity,name);
                    int done = i;
                    post(() -> {
                        progress.setProgress(done);
                        status.setText(activity.getString(R.string.quran_download_progress, done, total));
                    });
                    if (!intact(target)) {
                        fetch((english ? ENGLISH + name : reciter.url(name)), target, english ? 160_000_000 : 12_000_000);
                    }
                }
                complete = !cancelled.get();
            } catch (Exception unavailable) {
                complete = false;
            } finally {
                boolean success = complete;
                post(() -> {
                    dialog.dismiss();
                    if (!cancelled.get()) Toast.makeText(activity,
                            success ? R.string.quran_download_complete : R.string.quran_download_failed,
                            Toast.LENGTH_LONG).show();
                });
                worker.shutdown();
            }
        });
    }

    private void fetch(String url, File target, int maximum) throws Exception {
        File directory = target.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new java.io.IOException("Storage unavailable");
        File temporary = File.createTempFile(target.getName(), ".part", directory);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(12000);
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > maximum) {
                throw new java.io.IOException("Audio response rejected");
            }
            long length = 0;
            try (InputStream stream = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (cancelled.get() || Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException();
                    }
                    length += count;
                    if (length > maximum) throw new java.io.IOException("Audio too large");
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if(connection.getContentLengthLong()>=0 && length!=connection.getContentLengthLong()) throw new java.io.IOException("Truncated track");
            if (length < 128) throw new java.io.IOException("Audio empty");
            MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            try {
                metadata.setDataSource(temporary.getPath());
                String duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (duration == null || Long.parseLong(duration) <= 0) {
                    throw new java.io.IOException("Audio invalid");
                }
            } finally {
                metadata.release();
            }
            try(InputStream audio=new java.io.FileInputStream(temporary)) {
                String digest=com.zamcan.madrassa.domain.quran.QuranAssetIntegrity.sha256(audio);
                if(cancelled.get() || !temporary.renameTo(target)) throw new java.io.IOException("Download interrupted");
                java.nio.file.Files.write(new File(target.getPath()+".sha256").toPath(),
                        digest.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
        } finally {
            if (connection != null) connection.disconnect();
            temporary.delete();
        }
    }

    private void post(Runnable action) {
        activity.runOnUiThread(() -> {
            if (!activity.isDestroyed() && !activity.isFinishing() && dialog.isShowing()) action.run();
        });
    }

    void cancel() {
        cancelled.set(true);
        worker.shutdownNow();
        if (dialog != null) dialog.dismiss();
    }
}
