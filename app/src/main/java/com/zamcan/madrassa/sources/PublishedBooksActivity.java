package com.zamcan.madrassa.sources;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Original publisher PDFs: explicit downloads, OS-managed progress, native offline pages. */
public final class PublishedBooksActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Book> books = new ArrayList<>();
    private DownloadManager downloads;
    private SharedPreferences saved;
    private File directory;
    private LinearLayout shelf;
    private String language = "ar";
    private final Runnable poll = new Runnable() {
        @Override public void run() { for (Book book : books) update(book); handler.postDelayed(this, 1500); }
    };
    private static final class Book {
        String key, title, url;
        String publisher = "HadeethEnc.com";
        TextView button, status;
    }
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LanguageManager.wrap(base)); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        downloads = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        saved = getSharedPreferences("publisher_books", MODE_PRIVATE);
        directory = getExternalFilesDir("published_books");
        if (state != null) language = state.getString("language", "ar");
        LinearLayout root = new LinearLayout(this); root.setOrientation(1);
        root.setPadding(dp(18), dp(8), dp(18), dp(8)); root.setBackgroundColor(getColor(R.color.edunoor_surface));
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish()); root.addView(back);
        TextView title = text(getString(R.string.books_published), 25); root.addView(title);
        root.addView(text(getString(R.string.books_source_note), 14));
        LinearLayout languages = new LinearLayout(this);
        for (String code : new String[]{"ar", "en"}) {
            TextView choice = EduNoorButton.secondary(this, "ar".equals(code) ? "العربية" : "English");
            choice.setOnClickListener(v -> { language = code; populate(); });
            languages.addView(choice, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(languages);
        ScrollView scroll = new ScrollView(this); shelf = new LinearLayout(this); shelf.setOrientation(1);
        scroll.addView(shelf); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root); populate();
    }
    private void populate() {
        shelf.removeAllViews(); books.clear();
        if ("en".equals(language)) {
            Book tibyan = new Book();
            tibyan.key = "islamhouse-at-tibyan";
            tibyan.title = "At-Tibyan · V. Abdul Raheem";
            tibyan.publisher = "Islamhouse.com · 138 MB";
            tibyan.url = "https://d1.islamhouse.com/data/en/ih_books/single2/en_At_Tibyan.pdf";
            addBook(tibyan);
        }
        int parts = "ar".equals(language) ? 7 : 8;
        for (int part = 1; part <= parts; part++) {
            Book book = new Book(); book.key = "Hadeethenc_" + language + "_part" + part;
            book.title = "ar".equals(language) ? "موسوعة الأحاديث النبوية · " + part : "Hadeeth Encyclopedia · " + part;
            book.url = "https://hadeethenc.com/downloads/pdf/Hadeethenc_" + language + "/" + book.key + ".pdf";
            addBook(book);
        }
    }
    private void addBook(Book book) {
        shelf.addView(text(book.title, 19));
        book.status = text(book.publisher + " · PDF", 13);
        shelf.addView(book.status);
        book.button = EduNoorButton.secondary(this, getString(R.string.books_download));
        book.button.setOnClickListener(v -> act(book));
        shelf.addView(book.button);
        books.add(book);
        update(book);
    }
    private void update(Book book) {
        if (directory == null || downloads == null) {
            book.status.setText(R.string.solo_book_unavailable); book.button.setEnabled(false); return;
        }
        File file = new File(directory, book.key + ".pdf");
        long id = saved.getLong(book.key, -1);
        if (saved.getBoolean(book.key + "-complete", false) && file.isFile()) {
            book.button.setText(R.string.solo_open_book); book.status.setText(R.string.books_saved); return;
        }
        if (id < 0) { book.button.setText(R.string.books_download); return; }
        try (Cursor cursor = downloads.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) { book.status.setText(R.string.books_failed); book.button.setText(R.string.books_download); return; }
            int status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (status == DownloadManager.STATUS_SUCCESSFUL && file.isFile()) {
                saved.edit().putBoolean(book.key + "-complete", true).apply();
                book.button.setText(R.string.solo_open_book); book.status.setText(R.string.books_saved);
            } else if (status == DownloadManager.STATUS_FAILED) {
                book.status.setText(R.string.books_failed); book.button.setText(R.string.books_download);
            } else {
                long current = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                book.status.setText(total > 0 ? (current * 100 / total) + "% · " + book.publisher : getString(R.string.source_connecting));
                book.button.setText(R.string.books_cancel_download);
            }
        } catch (RuntimeException unavailable) { book.status.setText(R.string.books_failed); }
    }
    private void act(Book book) {
        if (directory == null || downloads == null) return;
        File file = new File(directory, book.key + ".pdf");
        if (saved.getBoolean(book.key + "-complete", false) && file.isFile()) {
            startActivity(new Intent(this, com.zamcan.madrassa.solo.LocalBookActivity.class).setData(Uri.fromFile(file)));
            return;
        }
        long oldId = saved.getLong(book.key, -1);
        if (book.button.getText().equals(getString(R.string.books_cancel_download))) {
            downloads.remove(oldId); saved.edit().remove(book.key).apply(); file.delete();
            book.status.setText(book.publisher + " · PDF"); update(book); return;
        }
        new AlertDialog.Builder(this).setTitle(book.title).setMessage(R.string.books_download_notice)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.books_download, (dialog, choice) -> {
                    try {
                        if (oldId >= 0) downloads.remove(oldId);
                        file.delete();
                        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(book.url));
                        request.setTitle(book.title).setDescription(book.publisher + " · PDF");
                        request.setMimeType("application/pdf"); request.setAllowedOverRoaming(false);
                        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                        request.setDestinationInExternalFilesDir(this, "published_books", book.key + ".pdf");
                        long id = downloads.enqueue(request);
                        saved.edit().putLong(book.key, id).remove(book.key + "-complete").apply(); update(book);
                    } catch (RuntimeException unavailable) { book.status.setText(R.string.books_failed); }
                }).show();
    }
    private TextView text(String value, int size) {
        TextView text = new TextView(this); text.setText(value); text.setTextSize(size);
        text.setTextColor(getColor(R.color.edunoor_ink)); text.setPadding(0, dp(12), 0, dp(10)); return text;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override protected void onResume() { super.onResume(); handler.post(poll); }
    @Override protected void onPause() { handler.removeCallbacks(poll); super.onPause(); }
    @Override protected void onSaveInstanceState(Bundle state) { state.putString("language", language); super.onSaveInstanceState(state); }
}
