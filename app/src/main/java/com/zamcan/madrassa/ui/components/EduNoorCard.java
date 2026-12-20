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

    public static LinearLayout gateway(Context context, int artwork, String title, String subtitle) {
        LinearLayout card = new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(dp(context, 10), dp(context, 9), dp(context, 12), dp(context, 9));

        GradientDrawable background = new GradientDrawable();
        background.setColor(context.getColor(R.color.edunoor_surface));
        background.setCornerRadius(dp(context, 16));
        background.setStroke(dp(context, 1), context.getColor(R.color.edunoor_border));
        card.setBackground(background);

        ImageView image = new ImageView(context);
        image.setImageResource(artwork);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable imageShape = new GradientDrawable();
        imageShape.setColor(context.getColor(R.color.edunoor_surface_warm));
        imageShape.setCornerRadius(dp(context, 10));
        image.setBackground(imageShape);
        image.setClipToOutline(true);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(image, new LinearLayout.LayoutParams(dp(context, 74), dp(context, 60)));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPaddingRelative(dp(context, 12), 0, dp(context, 7), 0);
        words.addView(text(context, title, 16, context.getColor(R.color.edunoor_walnut), true),
                wrapContent());
        words.addView(text(context, subtitle, 13, context.getColor(R.color.edunoor_muted), false),
                wrapContent());
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_chevron_end);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(arrow, new LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)));
        pressEffect(card);
        return card;
    }

    private static LinearLayout.LayoutParams wrapContent() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
    }

    public static LinearLayout create(
            Context context,
            String eyebrow,
            String title,
            String description,
            String trailing
    ) {

        int surface =
                context.getColor(
                        R.color.edunoor_surface
                );

        int walnut =
                context.getColor(
                        R.color.edunoor_walnut
                );

        int muted =
                context.getColor(
                        R.color.edunoor_muted
                );

        int gold =
                context.getColor(
                        R.color.edunoor_gold
                );

        int border =
                context.getColor(
                        R.color.edunoor_border
                );

        LinearLayout card =
                new LinearLayout(context);

        card.setOrientation(
                LinearLayout.HORIZONTAL
        );

        card.setGravity(
                Gravity.CENTER_VERTICAL
        );

        card.setPadding(
                dp(context, 16),
                dp(context, 11),
                dp(context, 11),
                dp(context, 11)
        );

        GradientDrawable background =
                new GradientDrawable();

        background.setColor(surface);
        background.setCornerRadius(
                context.getResources()
                        .getDimensionPixelSize(
                                R.dimen.card_radius
                        )
        );
        background.setStroke(
                dp(context, 1),
                border
        );

        card.setBackground(background);

        LinearLayout words =
                new LinearLayout(context);

        words.setOrientation(
                LinearLayout.VERTICAL
        );

        words.setGravity(
                Gravity.CENTER_VERTICAL
        );

        if (eyebrow != null &&
                !eyebrow.trim().isEmpty()) {

            TextView eyebrowView =
                    text(
                            context,
                            eyebrow,
                            9.5f,
                            gold,
                            true
                    );

            LinearLayout.LayoutParams eyebrowParams =
                    new LinearLayout.LayoutParams(
                            -1,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            eyebrowParams.bottomMargin = dp(context, 2);

            words.addView(
                    eyebrowView,
                    eyebrowParams
            );
        }

        TextView titleView =
                text(
                        context,
                        title,
                        15,
                        walnut,
                        true
                );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        -1,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        titleParams.topMargin = dp(context, 1);

        words.addView(
                titleView,
                titleParams
        );

        if (description != null &&
                !description.trim().isEmpty()) {

            TextView descriptionView =
                    text(
                            context,
                            description,
                            10.5f,
                            muted,
                            false
                    );

            descriptionView.setMaxLines(3);

            LinearLayout.LayoutParams descriptionParams =
                    new LinearLayout.LayoutParams(
                            -1,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            descriptionParams.topMargin = dp(context, 3);

            words.addView(
                    descriptionView,
                    descriptionParams
            );
        }

        card.addView(
                words,
                new LinearLayout.LayoutParams(
                        0,
                        -1,
                        1
                )
        );

        if (trailing == null || "›".equals(trailing)) {
            ImageView arrow = new ImageView(context);
            arrow.setImageResource(R.drawable.ic_chevron_end);
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(arrow, new LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)));
        } else {
            TextView action = text(context, trailing, 11, gold, true);
            action.setGravity(Gravity.CENTER);
            card.addView(action, new LinearLayout.LayoutParams(dp(context, 38), -1));
        }

        pressEffect(card);

        return card;
    }
}
