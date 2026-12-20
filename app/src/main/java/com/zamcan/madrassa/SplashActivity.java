package com.zamcan.madrassa;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.data.local.EduNoorDatabase;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SplashActivity extends Activity {

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LanguageManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.edunoor_soil_deep));
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.mipmap.ic_launcher);
        int size = Math.round(96 * getResources().getDisplayMetrics().density);
        root.addView(mark, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        getWindow().getDecorView().setSystemUiVisibility(0);
        setContentView(root);

        worker.execute(() -> {
            try (EduNoorDatabase database = new EduNoorDatabase(getApplicationContext())) {
                database.getWritableDatabase();
            } catch (RuntimeException error) {
                Log.w("EduNoor", "Local database could not be opened during startup", error);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                startActivity(new Intent(this, MainActivity.class));
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
