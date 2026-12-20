package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;

public final class LocalBookActivity extends Activity {
    private PdfRenderer renderer;
    private ParcelFileDescriptor descriptor;
    private Bitmap rendered;
    private ImageView image;
    private TextView position;
    private int page;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LanguageManager.wrap(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            descriptor = getContentResolver().openFileDescriptor(getIntent().getData(), "r");
            renderer = new PdfRenderer(descriptor);
            descriptor = null; // PdfRenderer owns it from here.
            if (renderer.getPageCount() == 0) throw new IllegalArgumentException("Empty PDF");
        } catch (Exception unavailable) {
            Toast.makeText(this, R.string.solo_book_unavailable, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.edunoor_background));
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        root.addView(back);
        image = new ZoomPageView(this);
        root.addView(image, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout nav = new LinearLayout(this);
        button(nav, R.string.quran_previous_page, -1);
        position = new TextView(this);
        position.setGravity(android.view.Gravity.CENTER);
        position.setTextColor(getColor(R.color.edunoor_ink));
        position.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        position.setOnClickListener(v -> {
            com.zamcan.madrassa.ui.components.FloatingOutlineField number =
                    new com.zamcan.madrassa.ui.components.FloatingOutlineField(this);
            number.setLabel(getString(R.string.books_page)); number.setNumberMode();
            number.setValue(Integer.toString(page + 1));
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.books_page).setView(number)
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .setPositiveButton(R.string.dialog_ok, null).create();
            dialog.setOnShowListener(ignored -> dialog.getButton(-1).setOnClickListener(button -> {
                try {
                    int chosen = Integer.parseInt(number.getValue());
                    if (chosen < 1 || chosen > renderer.getPageCount()) throw new NumberFormatException();
                    showPage(chosen - 1); dialog.dismiss();
                } catch (NumberFormatException invalid) { number.setErrorMessage("1 – " + renderer.getPageCount()); }
            })); dialog.show();
        });
        nav.addView(position, new LinearLayout.LayoutParams(0, -1, 1));
        button(nav, R.string.quran_next_page, 1);
        root.addView(nav);
        setContentView(root);
        int remembered = getPreferences(MODE_PRIVATE).getInt(getIntent().getDataString(), 0);
        int requested = state == null ? remembered : state.getInt("page");
        showPage(Math.max(0, Math.min(renderer.getPageCount() - 1, requested)));
    }

    private void button(LinearLayout nav, int label, int delta) {
        TextView button = EduNoorButton.secondary(this, getString(label));
        button.setOnClickListener(v -> showPage(page + delta));
        nav.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void showPage(int requested) {
        if (requested < 0 || requested >= renderer.getPageCount()) return;
        try (PdfRenderer.Page source = renderer.openPage(requested)) {
            int edge = Math.max(source.getWidth(), source.getHeight());
            int width = Math.max(1, (int) (source.getWidth() * (1600.0 / edge)));
            int height = Math.max(1, (int) (source.getHeight() * (1600.0 / edge)));
            Bitmap next = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            next.eraseColor(Color.WHITE);
            source.render(next, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            image.setImageBitmap(next);
            if (rendered != null) rendered.recycle();
            rendered = next;
            page = requested;
            position.setText((page + 1) + " / " + renderer.getPageCount());
            position.setContentDescription(getString(R.string.books_page) + " " + (page + 1));
            image.setContentDescription(getString(R.string.books_page) + " " + (page + 1));
        } catch (RuntimeException invalidPage) {
            Toast.makeText(this, R.string.solo_book_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("page", page);
        super.onSaveInstanceState(state);
    }

    @Override protected void onStop() {
        if (renderer != null) getPreferences(MODE_PRIVATE).edit()
                .putInt(getIntent().getDataString(), page).apply();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (image != null) image.setImageDrawable(null);
        if (rendered != null) rendered.recycle();
        if (renderer != null) renderer.close();
        if (descriptor != null) {
            try { descriptor.close(); } catch (java.io.IOException ignored) { }
        }
        super.onDestroy();
    }
}
