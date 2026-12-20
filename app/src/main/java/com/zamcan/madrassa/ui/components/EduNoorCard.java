package com.zamcan.madrassa.ui.components;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zamcan.madrassa.R;

public final class EduNoorCard {

    private EduNoorCard() {
    }

    private static int dp(Context context, float value) {
        return (int) (
                value * context.getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    private static TextView text(
            Context context,
            String value,
            float size,
            int color,
            boolean bold
    ) {
        TextView view = new TextView(context);

        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(
                Gravity.CENTER_VERTICAL |
                Gravity.START
        );
        view.setTypeface(
                Typeface.create(
                        "sans",
                        bold
                                ? Typeface.BOLD
                                : Typeface.NORMAL
                )
        );
        view.setIncludeFontPadding(true);

        return view;
    }

    private static void pressEffect(View view) {
        view.setClickable(true);
        view.setFocusable(true);

        view.setOnTouchListener(
                (v, event) -> {
                    if (event.getAction() ==
                            MotionEvent.ACTION_DOWN) {

                        v.animate()
                                .scaleX(0.985f)
                                .scaleY(0.985f)
                                .setDuration(70)
                                .start();

                    } else if (
                            event.getAction() ==
                                    MotionEvent.ACTION_UP ||
                            event.getAction() ==
                                    MotionEvent.ACTION_CANCEL
                    ) {

                        v.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(120)
                                .start();
                    }

                    return false;
                }
        );
    }

    /** Compact navigation rows leave lesson art and explanations inside the destination. */
    public static LinearLayout gateway(Context c, int artwork, String title, String subtitle) {
        return row(c, artwork, "", title, "", null);
    }

    public static LinearLayout create(Context c, String eyebrow, String title, String description, String trailing) {
        return row(c, 0, eyebrow, title, description, trailing);
    }

    public static void section(LinearLayout parent, int label) {
        Context c = parent.getContext();
        TextView heading = text(c, c.getString(label), 14, c.getColor(R.color.edunoor_emerald_primary), true);
        heading.setPaddingRelative(dp(c, 8), dp(c, 18), dp(c, 8), dp(c, 6));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        parent.addView(heading);
    }

    private static LinearLayout row(Context c, int art, String eyebrow, String title, String detail, String trailing) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(c,56));
        row.setPaddingRelative(dp(c,10), dp(c,10), dp(c,8), dp(c,10));
        GradientDrawable line = new GradientDrawable();
        line.setColor(c.getColor(R.color.edunoor_border));
        android.graphics.drawable.InsetDrawable divider = new android.graphics.drawable.InsetDrawable(
                line, 0f, .989f, 0f, 0f);
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x18155941), divider,
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
        if (art != 0) {
            ImageView icon = new ImageView(c);
            icon.setImageResource(art);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(icon,new LinearLayout.LayoutParams(dp(c,30),dp(c,30)));
        }
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPaddingRelative(art == 0 ? 0 : dp(c,14),0,dp(c,8),0);
        if (eyebrow != null && !eyebrow.isEmpty()) {
            words.addView(text(c,eyebrow,12,c.getColor(R.color.edunoor_gold_deep),true));
        }
        words.addView(text(c,title,16,c.getColor(R.color.edunoor_walnut),true));
        if (detail != null && !detail.isEmpty()) {
            words.addView(text(c,detail,14,c.getColor(R.color.edunoor_muted),false));
        }
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if (trailing == null || "›".equals(trailing)) {
            ImageView arrow = new ImageView(c);
            arrow.setImageResource(R.drawable.ic_chevron_end);
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(arrow,new LinearLayout.LayoutParams(dp(c,18),dp(c,18)));
        } else if (!trailing.isEmpty()) {
            TextView action = text(c,trailing,13,c.getColor(R.color.edunoor_emerald_primary),true);
            action.setMaxWidth(dp(c,100));
            row.addView(action,new LinearLayout.LayoutParams(-2,-2));
        }
        if (!"".equals(trailing)) pressEffect(row);
        return row;
    }
}
