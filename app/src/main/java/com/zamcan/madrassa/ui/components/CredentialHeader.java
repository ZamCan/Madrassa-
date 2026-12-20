package com.zamcan.madrassa.ui.components;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.zamcan.madrassa.R;

/** Restrained brand and clear form hierarchy, shared by both account roles. */
public final class CredentialHeader {
    private CredentialHeader() { }
    public static void add(Activity activity, LinearLayout root, int title, int subtitle) {
        LinearLayout masthead = new LinearLayout(activity);
        masthead.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = EduNoorButton.secondary(activity, activity.getString(R.string.navigation_back));
        back.setOnClickListener(v -> activity.finish());
        masthead.addView(back, new LinearLayout.LayoutParams(-2, -2));
        TextView brand = new TextView(activity);
        brand.setText(activity.getString(R.string.brand_title));
        brand.setTextSize(13); brand.setLetterSpacing(.12f);
        brand.setTextColor(activity.getColor(R.color.edunoor_muted));
        brand.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        masthead.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(masthead, new LinearLayout.LayoutParams(-1, -2));
        ImageView mark = new ImageView(activity);
        mark.setImageResource(R.drawable.edunoor_icon);
        mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 64));
        icon.gravity = Gravity.START; icon.topMargin = dp(activity, 28); icon.bottomMargin = dp(activity, 18);
        root.addView(mark, icon);
        TextView heading = new TextView(activity);
        heading.setText(title); heading.setTextSize(29);
        heading.setTypeface(Typeface.create("sans-serif-medium", 0));
        heading.setTextColor(activity.getColor(R.color.edunoor_walnut));
        heading.setGravity(Gravity.START); if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView detail = new TextView(activity);
        detail.setText(subtitle); detail.setTextSize(15);
        detail.setTextColor(activity.getColor(R.color.edunoor_muted));
        detail.setLineSpacing(dp(activity, 3), 1);
        detail.setPadding(0, dp(activity, 10), 0, dp(activity, 28));
        root.addView(detail, new LinearLayout.LayoutParams(-1, -2));
    }
    private static int dp(Activity a, int n) { return Math.round(n * a.getResources().getDisplayMetrics().density); }
}
