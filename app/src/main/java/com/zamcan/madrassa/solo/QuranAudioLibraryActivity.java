package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import com.zamcan.madrassa.quran.QuranReaderActivity;

/** Existing audio entry point opens the service-backed, complete surah catalogue. */
public final class QuranAudioLibraryActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(new Intent(this, QuranReaderActivity.class).putExtra(QuranReaderActivity.EXTRA_AUDIO, true));
        finish();
    }
}
