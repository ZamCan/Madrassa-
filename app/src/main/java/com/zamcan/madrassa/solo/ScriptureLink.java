package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Paint;
import android.widget.TextView;
import com.zamcan.madrassa.auth.parent.ParentLoginActivity;
import com.zamcan.madrassa.auth.ustadh.UstadhLoginActivity;

/** Private in-app references. A protected origin puts its credential screen beneath the reader. */
public final class ScriptureLink {
    public static final String IDENTIFIER = "reference_identifier";
    public static final String CHAPTER = "reference_surah";
    public static final String VERSE = "reference_ayah";
    public static final int UNLOCK_REQUEST = 4805;

    private ScriptureLink() {}

    public static void bind(Activity source, TextView label, int surah, int ayah) {
        label.setPaintFlags(label.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        label.setFocusable(true);
        label.setOnClickListener(v -> open(source, surah, ayah));
    }

    private static final java.util.regex.Pattern CITATION =
            java.util.regex.Pattern.compile("(?<![\\p{Nd}:])([\\p{Nd}]{1,3}):([\\p{Nd}]{1,3})(?![\\p{Nd}:])");

    public static void inline(Activity source, TextView label) {
        android.text.SpannableString text = new android.text.SpannableString(label.getText());
        java.util.regex.Matcher citations = CITATION.matcher(text);
        boolean found = false;
        while (citations.find()) {
            int chapter = Integer.parseInt(citations.group(1));
            int verse = Integer.parseInt(citations.group(2));
            if (chapter < 1 || chapter > 114 || verse < 1 || verse >
                    com.zamcan.madrassa.domain.quran.QuranCorpusValidator.expectedVerses(chapter)) continue;
            text.setSpan(new android.text.style.ClickableSpan() {
                @Override public void onClick(android.view.View view) { open(source, chapter, verse); }
            }, citations.start(), citations.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            found = true;
        }
        if (found) {
            label.setText(text);
            label.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        }
    }

    public static void open(Activity source, int surah, int ayah) {
        Intent origin = source.getIntent();
        String role = origin.getStringExtra("edunoor_role");
        if (role == null) {
            source.startActivity(reader(source, surah, ayah));
            return;
        }
        Intent unlock = new Intent(source, "parent".equals(role)
                ? ParentLoginActivity.class : UstadhLoginActivity.class);
        unlock.putExtras(origin);
        unlock.putExtra(CHAPTER, surah).putExtra(VERSE, ayah);
        source.startActivityForResult(unlock, UNLOCK_REQUEST);
    }

    public static Intent reader(Activity source, int surah, int ayah) {
        return new Intent(source,com.zamcan.madrassa.quran.QuranReaderActivity.class)
                .putExtra(com.zamcan.madrassa.quran.QuranReaderActivity.EXTRA_SURAH,surah)
                .putExtra(com.zamcan.madrassa.quran.QuranReaderActivity.EXTRA_AYAH,ayah);
    }
}
