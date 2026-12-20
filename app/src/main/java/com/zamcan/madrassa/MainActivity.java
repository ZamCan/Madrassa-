package com.zamcan.madrassa;

import com.zamcan.madrassa.domain.salah.PrayerTime;
import com.zamcan.madrassa.domain.salah.PrayerCalculationSettings;
import com.zamcan.madrassa.salah.AdhanSettingsStore;
import com.zamcan.madrassa.salah.RegionalPrayerTimes;
import com.zamcan.madrassa.salah.LocationProfileStore;
import com.zamcan.madrassa.domain.geography.LocationCatalog;
import com.zamcan.madrassa.domain.geography.LocationProfile;
import android.app.Activity;
import com.zamcan.madrassa.quran.QuranReaderActivity;
import android.os.Bundle;
import android.content.Intent;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.core.deen.DeenPrefs;
import com.zamcan.madrassa.ui.components.EduNoorCard;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zamcan.madrassa.core.calendar.EduNoorCalendars;
import com.zamcan.madrassa.core.calendar.EduNoorDateFormatter;


public class MainActivity extends Activity {

    private int dp(float value) {
        return (int) (
                value * getResources()
                        .getDisplayMetrics()
                        .density + 0.5f
        );
    }

    /*
     * Design-system spacing token accessor (values/dimens.xml).
     * Landing-page rhythm comes from the authored tokens instead
     * of scattered magic numbers, so the page grid has one
     * source of truth.
     */
    private int dim(int resource) {
        return getResources().getDimensionPixelSize(resource);
    }

    private TextView text(
            CharSequence value,
            float size,
            int color,
            boolean bold
    ) {
        TextView v = new TextView(this);

        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);

        v.setTypeface(
                Typeface.create(
                        "sans",
                        bold
                                ? Typeface.BOLD
                                : Typeface.NORMAL
                )
        );

        v.setIncludeFontPadding(true);

        return v;
    }

    /*
     * Professional thumb-friendly press behaviour.
     */
    private void pressEffect(View view) {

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

    private LinearLayout gateway(int artwork, int title, int subtitle, Class<?> destination) {
        LinearLayout card = EduNoorCard.gateway(this, artwork,
                getString(title), getString(subtitle));
        card.setOnClickListener(v -> startActivity(new Intent(this, destination)));
        return card;
    }

    /*
     * Small utility action.
     */
    private TextView utility(
            String value
    ) {

        TextView item =
                text(
                        value,
                        11,
                        getColor(
                                R.color.edunoor_muted
                        ),
                        false
                );

        item.setGravity(
                Gravity.CENTER
        );

        /* minimum 48dp touch target for the utility bar */
        item.setMinimumHeight(
                dp(48)
        );

        pressEffect(item);

        return item;
    }

    private void showMessage(
            String title,
            String message
    ) {

        new android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(
                        getString(R.string.dialog_ok),
                        null
                )
                .show();
    }

    /*
     * Header language toggle retired: the bare code chip ("SW")
     * was redundant with the footer language switcher and read as
     * visual noise in the identity bar. The footer item remains
     * the single, discoverable way to switch language.
     */

    private void showIslamicHub() {
        String[] items = {
                getString(R.string.landing_qibla),
                getString(R.string.landing_salah),
                getString(R.string.landing_adhan),
                getString(R.string.landing_calendar)
        };

        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.landing_islamic_hub))
                .setItems(items, (dialog, which) -> {
                    if (which == 3) {
                        startActivity(new Intent(
                                this,
                                com.zamcan.madrassa.core.calendar
                                        .CalendarActivity.class
                        ));
                    } else {
                        startActivity(IslamicToolsActivity.openAt(this, which));
                    }
                })
                .setNegativeButton(getString(R.string.dialog_cancel), null)
                .show();
    }

    private void showLanguageDialog() {
        final String[] languageNames = {
                "Kiswahili",
                "English",
                "العربية"
        };

        final String[] languageCodes = {
                "sw",
                "en",
                "ar"
        };

        String current =
                LanguageManager.getLanguage(this);

        int checked = 0;

        for (int i = 0; i < languageCodes.length; i++) {
            if (languageCodes[i].equals(current)) {
                checked = i;
                break;
            }
        }

        new android.app.AlertDialog.Builder(this)
                .setTitle(
                        getString(R.string.language)
                )
                .setSingleChoiceItems(
                        languageNames,
                        checked,
                        (dialog, which) -> {

                            String selected =
                                    languageCodes[which];

                            LanguageManager.setLanguage(
                                    this,
                                    selected
                            );

                            dialog.dismiss();

                            recreate();
                        }
                )
                .show();
    }

    /*
     * Applies the saved Swahili/English/Arabic locale to this
     * screen. Without this the language picker on the landing
     * page could not change anything here: getString() would
     * keep resolving against the device locale instead of the
     * user's EduNoor choice.
     */
    @Override
    protected void attachBaseContext(
            android.content.Context newBase
    ) {
        super.attachBaseContext(
                LanguageManager.wrap(newBase)
        );
    }

    private TextView nextPrayerTime;
    private TextView nextPrayerDetail;
    private final Runnable prayerTick = new Runnable() {
        @Override public void run() {
            refreshNextPrayer();
            nextPrayerTime.postDelayed(this, 30_000);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        prayerTick.run();
    }

    @Override protected void onPause() {
        nextPrayerTime.removeCallbacks(prayerTick);
        super.onPause();
    }

    private void refreshNextPrayer() {
        LocationProfile location =
                new LocationProfileStore(this).load();
        if (location == null) {
            location = LocationCatalog.defaultProfile();
        }
        java.time.ZoneOffset zone = java.time.ZoneOffset.ofTotalSeconds(
                (int) Math.round(location.utcOffsetHours * 3600));
        java.time.LocalDateTime now = java.time.LocalDateTime.now(zone);
        RegionalPrayerTimes times =
                new RegionalPrayerTimes(this);
        PrayerCalculationSettings settings =
                new AdhanSettingsStore(this).load().calculationSettings;
        for (int day = 0; day <= 1; day++) {
            java.time.LocalDate date = now.toLocalDate().plusDays(day);
            for (PrayerTime prayer : times.calculate(date, location, settings)) {
                java.time.LocalDateTime due = date.atTime(prayer.time);
                if (!prayer.available || prayer.prayer ==
                        PrayerTime.Prayer.SUNRISE || !due.isAfter(now)) {
                    continue;
                }
                String name = getResources().getStringArray(R.array.prayer_names)[prayer.prayer.ordinal()];
                String time = java.time.format.DateTimeFormatter.ofLocalizedTime(
                        java.time.format.FormatStyle.SHORT).format(prayer.time);
                nextPrayerTime.setText(getString(R.string.home_prayer_time, name, time));
                long minutes = Math.max(1, (java.time.Duration.between(now, due).getSeconds() + 59) / 60);
                String countdown = minutes < 60 ? getString(R.string.home_prayer_minutes, minutes)
                        : getString(R.string.home_prayer_hours, minutes / 60, minutes % 60);
                nextPrayerDetail.setText(getString(R.string.home_prayer_location, location.city, countdown));
                return;
            }
        }
        nextPrayerTime.setText(R.string.islamic_calculation_unavailable);
        nextPrayerDetail.setText(location.city);
    }

    private LinearLayout buildPrayerCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(13));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{getColor(R.color.edunoor_emerald_glass),
                        getColor(R.color.edunoor_emerald_primary)});
        background.setCornerRadius(dp(19));

        card.setBackground(background);
        TextView caption = text(getString(R.string.home_next_prayer), 13,
                getColor(R.color.edunoor_gold_soft), true);
        caption.setGravity(Gravity.START);
        card.addView(caption);
        nextPrayerTime = text("", 23, getColor(R.color.edunoor_white), true);
        nextPrayerTime.setGravity(Gravity.START);
        card.addView(nextPrayerTime);
        nextPrayerDetail = text("", 13, getColor(R.color.edunoor_gold_soft), false);
        nextPrayerDetail.setGravity(Gravity.START);
        card.addView(nextPrayerDetail);
        pressEffect(card);
        card.setOnClickListener(view -> startActivity(
                IslamicToolsActivity.openAt(this, IslamicToolsActivity.SECTION_SALAH)));
        return card;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int parchment = getColor(R.color.edunoor_background);
        int walnut = getColor(R.color.edunoor_walnut);
        int muted = getColor(R.color.edunoor_muted);
        getWindow().setStatusBarColor(parchment);
        getWindow().setNavigationBarColor(parchment);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(parchment);
        root.setPadding(dp(16), dp(8), dp(16), dp(8));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.mipmap.ic_launcher);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(mark, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout wordmark = new LinearLayout(this);
        wordmark.setOrientation(LinearLayout.VERTICAL);
        wordmark.setPaddingRelative(dp(10), 0, dp(8), 0);
        TextView name = text(getString(R.string.nav_brand), 23, walnut, true);
        name.setGravity(Gravity.START);
        wordmark.addView(name);
        TextView date = text(EduNoorDateFormatter.formatHijri(
                EduNoorCalendars.toHijri(DeenPrefs.adjustedToday(this)),
                getResources().getStringArray(R.array.calendar_hijri_months)), 13, muted, false);
        date.setGravity(Gravity.START);
        wordmark.addView(date);
        header.addView(wordmark, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView tools = new ImageView(this);
        tools.setImageResource(R.drawable.edunoor_kaaba);
        tools.setPadding(dp(9), dp(9), dp(9), dp(9));
        GradientDrawable toolsBackground = new GradientDrawable();
        toolsBackground.setColor(getColor(R.color.edunoor_soil_deep));
        toolsBackground.setCornerRadius(dp(14));
        tools.setBackground(toolsBackground);
        tools.setContentDescription(getString(R.string.landing_islamic_hub));
        pressEffect(tools);
        tools.setOnClickListener(v -> showIslamicHub());
        header.addView(tools, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(12), 0, dp(16));
        content.addView(buildPrayerCard(), new LinearLayout.LayoutParams(-1, -2));

        LinearLayout quick = new LinearLayout(this);
        quick.setBaselineAligned(false);
        quick.setPadding(0,dp(12),0,dp(4));
        shortcut(quick, R.drawable.ic_noor_book, R.string.nav_read,
                () -> startActivity(new Intent(this, QuranReaderActivity.class)));
        shortcut(quick, R.drawable.ic_noor_listen, R.string.nav_audio,
                () -> startActivity(new Intent(this, QuranReaderActivity.class)
                        .putExtra(QuranReaderActivity.EXTRA_AUDIO, true)));
        shortcut(quick, R.drawable.ic_noor_compass, R.string.solo_qibla,
                () -> startActivity(IslamicToolsActivity.openAt(this, IslamicToolsActivity.SECTION_QIBLA)));
        content.addView(quick);
        LinearLayout directory = new LinearLayout(this);
        directory.setOrientation(LinearLayout.VERTICAL);
        directory.setBackgroundResource(R.drawable.edunoor_canvas);
        directory.setPadding(dp(6), dp(2), dp(6), dp(2));
        directory.addView(gateway(R.drawable.ic_noor_hifz, R.string.hifz_practice,
                R.string.hifz_shelf, com.zamcan.madrassa.quran.HifzPracticeActivity.class));
        directory.addView(gateway(R.drawable.ic_noor_study, R.string.nav_study,
                R.string.solo_card_subtitle, SoloLearningActivity.class));
        directory.addView(gateway(R.drawable.ic_noor_calendar, R.string.calendar_title,
                R.string.islamic_calendar_subtitle, com.zamcan.madrassa.core.calendar.CalendarActivity.class));
        LinearLayout school = EduNoorCard.gateway(this, R.drawable.ic_noor_school,
                getString(R.string.study_school), "");
        school.setOnClickListener(v -> openSchool());
        directory.addView(school);
        content.addView(directory);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER);
        TextView language = utility(getString(R.string.language_switch_label));
        language.setOnClickListener(v -> showLanguageDialog());
        footer.addView(language, new LinearLayout.LayoutParams(0, -1, 1));
        addFooterLink(footer, R.string.privacy, R.string.privacy_message);
        addFooterLink(footer, R.string.terms, R.string.terms_message);
        addFooterLink(footer, R.string.help, R.string.help_message);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
    }

    private void shortcut(LinearLayout bar, int icon, int name, Runnable open) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setPadding(dp(2),dp(6),dp(2),dp(12));
        item.setContentDescription(getString(name));
        ImageView image = new ImageView(this);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setImageResource(icon);
        int inset = dp(12);
        image.setPadding(inset,inset,inset,inset);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        boolean accent = name == R.string.nav_audio;
        shape.setColor(getColor(accent ? R.color.edunoor_emerald_primary : R.color.edunoor_surface));
        if (accent) image.setColorFilter(getColor(R.color.edunoor_white));
        image.setBackground(shape);
        item.addView(image,new LinearLayout.LayoutParams(dp(52),dp(52)));
        TextView caption = text(getString(name),14,getColor(R.color.edunoor_walnut),true);
        caption.setPadding(0,dp(7),0,0);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(caption,new LinearLayout.LayoutParams(-1,-2));
        pressEffect(item);
        item.setOnClickListener(v -> open.run());
        bar.addView(item,new LinearLayout.LayoutParams(0,-2,1));
    }

    private void openSchool() {
        LinearLayout choices=new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setPadding(dp(14),dp(4),dp(14),dp(14));
        LinearLayout.LayoutParams parentParams = new LinearLayout.LayoutParams(-1, -2);
        parentParams.topMargin = dim(R.dimen.role_card_gap);
        choices.addView(gateway(R.drawable.gateway_parent, R.string.parent_title,
                R.string.parent_subtitle,
                com.zamcan.madrassa.auth.parent.ParentLoginActivity.class), parentParams);

        LinearLayout.LayoutParams teacherParams = new LinearLayout.LayoutParams(-1, -2);
        teacherParams.topMargin = dim(R.dimen.role_card_gap);
        choices.addView(gateway(R.drawable.gateway_teacher, R.string.ustadh_title,
                R.string.ustadh_subtitle,
                com.zamcan.madrassa.auth.ustadh.UstadhLoginActivity.class), teacherParams);

        TextView recovery=com.zamcan.madrassa.ui.components.EduNoorButton.secondary(this,getString(R.string.backup_restore));
        recovery.setOnClickListener(v -> startActivity(new Intent(this,com.zamcan.madrassa.backup.BackupActivity.class)));
        LinearLayout schoolTools=new LinearLayout(this);
        schoolTools.addView(recovery,new LinearLayout.LayoutParams(0,-2,1));
        TextView service=com.zamcan.madrassa.ui.components.EduNoorButton.secondary(this,getString(R.string.cloud_title));
        service.setOnClickListener(v -> startActivity(new Intent(this,com.zamcan.madrassa.cloud.CloudSchoolActivity.class)));
        schoolTools.addView(service,new LinearLayout.LayoutParams(0,-2,1));choices.addView(schoolTools);

        ScrollView scroll=new ScrollView(this);scroll.addView(choices);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.study_school).setView(scroll)
                .setNegativeButton(R.string.navigation_back,null).show();
    }

    private void addFooterLink(LinearLayout footer, int title, int message) {
        TextView item = utility(getString(title));
        item.setOnClickListener(v -> showMessage(getString(title), getString(message)));
        footer.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        return com.zamcan.madrassa.salah.AdhanPlaybackService.handleVolumeKey(this, event)
                || super.dispatchKeyEvent(event);
    }
}
