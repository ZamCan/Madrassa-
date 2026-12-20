package com.zamcan.madrassa.sources;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.*;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.ui.components.EduNoorButton;

/** Displays the publisher's actual page without replacing or paraphrasing its text. */
public final class SourcePageActivity extends Activity {
    private WebView page;
    private TextView status;
    private String original;
    public static boolean allowed(String value) {
        if (value == null) return false;
        Uri uri = Uri.parse(value);
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && uri.getUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && ("sunnah.com".equals(host) || "hadeethenc.com".equals(host)
                    || "quran.com".equals(host) || "quranenc.com".equals(host)
                    || "tanzil.net".equals(host) || "islamhouse.com".equals(host)
                    || "qurancomplex.gov.sa".equals(host) || "dm.qurancomplex.gov.sa".equals(host));
    }
    public static void open(Activity activity, String url) {
        if (allowed(url)) activity.startActivity(new Intent(activity, SourcePageActivity.class).setData(Uri.parse(url)));
    }
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LanguageManager.wrap(base)); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        original = getIntent().getDataString();
        if (!allowed(original)) { finish(); return; }
        LinearLayout root = new LinearLayout(this); root.setOrientation(1);
        root.setBackgroundColor(getColor(R.color.edunoor_surface));
        LinearLayout toolbar = new LinearLayout(this);
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish()); toolbar.addView(back);
        TextView retry = EduNoorButton.secondary(this, getString(R.string.source_reload));
        retry.setOnClickListener(v -> page.reload()); toolbar.addView(retry);
        TextView zoom = EduNoorButton.secondary(this, "A+");
        zoom.setContentDescription(getString(R.string.source_text_size));
        zoom.setOnClickListener(v -> page.getSettings().setTextZoom(page.getSettings().getTextZoom() >= 160
                ? 100 : page.getSettings().getTextZoom() + 20)); toolbar.addView(zoom);
        root.addView(toolbar);
        TextView host = new TextView(this);
        host.setText(getString(R.string.source_original, Uri.parse(original).getHost()));
        host.setTextColor(getColor(R.color.edunoor_ink)); host.setTextSize(13);
        host.setPadding(16, 8, 16, 8); root.addView(host);
        status = new TextView(this); status.setTextColor(getColor(R.color.edunoor_clay));
        status.setPadding(16, 8, 16, 8); root.addView(status);
        try { page = new WebView(this); }
        catch (RuntimeException missing) { status.setText(R.string.source_webview_missing); setContentView(root); return; }
        WebSettings settings = page.getSettings();
        settings.setJavaScriptEnabled(false); settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false); settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setBuiltInZoomControls(true); settings.setDisplayZoomControls(false);
        settings.setSupportMultipleWindows(false); settings.setDomStorageEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, false);
        page.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !allowed(request.getUrl().toString());
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                status.setText(R.string.source_connecting); status.setVisibility(View.VISIBLE);
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (status.getText().equals(getString(R.string.source_connecting))) status.setVisibility(View.GONE);
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) { status.setText(R.string.source_online_required); status.setVisibility(View.VISIBLE); }
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) { status.setText(R.string.source_online_required); status.setVisibility(View.VISIBLE); }
            }
            // TLS errors retain WebView's default cancellation behaviour.
        });
        root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1)); setContentView(root);
        page.loadUrl(original);
    }
    @Override public void onBackPressed() { if (page != null && page.canGoBack()) page.goBack(); else super.onBackPressed(); }
    @Override protected void onPause() { if (page != null) page.onPause(); super.onPause(); }
    @Override protected void onResume() { super.onResume(); if (page != null) page.onResume(); }
    @Override protected void onDestroy() {
        if (page != null) { page.stopLoading(); ((android.view.ViewGroup) page.getParent()).removeView(page); page.destroy(); }
        super.onDestroy();
    }
}
