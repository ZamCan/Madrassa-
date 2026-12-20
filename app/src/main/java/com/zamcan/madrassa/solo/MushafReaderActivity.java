package com.zamcan.madrassa.solo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import com.zamcan.madrassa.quran.QuranReaderActivity;

/** Legacy entry point. Open the complete bundled Tanzil corpus in page mode. */
public final class MushafReaderActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(new Intent(this, QuranReaderActivity.class).putExtra(QuranReaderActivity.EXTRA_PAGES, true));
        finish();
    }
}
