package com.zamcan.madrassa;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.geography.LocationCatalog;
import com.zamcan.madrassa.domain.geography.LocationProfile;
import com.zamcan.madrassa.domain.salah.AdhanSettings;
import com.zamcan.madrassa.domain.salah.PrayerTime;
import com.zamcan.madrassa.domain.salah.QiblaCalculator;
import com.zamcan.madrassa.salah.AdhanSettingsStore;
import com.zamcan.madrassa.salah.DeviceLocationProfileProvider;
import com.zamcan.madrassa.salah.LocationProfileStore;
import com.zamcan.madrassa.salah.AdhanPlaybackService;
import com.zamcan.madrassa.salah.TrueNorthCompass;
import com.zamcan.madrassa.salah.RegionalPrayerTimes;
import com.zamcan.madrassa.domain.salah.PrayerCalculationSettings;
import com.zamcan.madrassa.ui.components.FloatingOutlineField;
import com.zamcan.madrassa.salah.SalahAlarmScheduler;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import com.zamcan.madrassa.ui.components.EduNoorCard;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;

/**
 * Offline Qibla, prayer timetable, local reminder and calendar hub.
 *
 * <p>Calculations are explicitly labelled as estimates and use the
 * selected location/method. Location permission is optional: denial keeps
 * the bundled fallback profile and never blocks the rest of the screen.</p>
 */
public final class IslamicToolsActivity extends Activity {

    public static final int SECTION_QIBLA = 0;
    public static final int SECTION_SALAH = 1;
    public static final int SECTION_REMINDERS = 2;
    private static final String EXTRA_SECTION = "edunoor_tools_section";

    public static Intent openAt(Activity activity, int section) {
        return new Intent(activity, IslamicToolsActivity.class).putExtra(EXTRA_SECTION, section);
    }

    private static final int REQUEST_LOCATION = 71;

    private LocationProfile location;
    private AdhanSettingsStore settingsStore;
    private LocationProfileStore locationStore;
    private AdhanSettings settings;
    private TextView locationValue;
    private TextView qiblaValue;

    private TextView prayerValue;
    private TextView adhanButton;
    private TextView methodValue;
    private TrueNorthCompass compassSensor;
    private com.zamcan.madrassa.ui.components.QiblaCompassView compassDial;
    private TextView compassStatus;
    private float bearing;
    private boolean resumed, manual, missing;
    private int section;
    private final View[] panels = new View[4];
    private final TextView[] tabs = new TextView[4];
    private ScrollView scroll;
    private TextView city, modeButton;
    private android.widget.SeekBar manualHeading;
    private boolean exactAlarmAllowed;

    private int dp(float value) {
        return Math.round(
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    private TextView text(
            CharSequence value,
            float size,
            int color,
            boolean bold
    ) {
        TextView view = new TextView(this);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setTypeface(Typeface.create(
                "sans",
                bold ? Typeface.BOLD : Typeface.NORMAL
        ));
        view.setIncludeFontPadding(true);
        return view;
    }

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(LanguageManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        location = LocationCatalog.defaultProfile();
        settingsStore = new AdhanSettingsStore(this);
        locationStore = new LocationProfileStore(this);
        LocationProfile savedLocation = locationStore.load();
        if (savedLocation != null) {
            location = savedLocation;
        }
        settings = settingsStore.load();

        int background = getColor(R.color.edunoor_background);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(background);
        root.setPadding(dp(16), dp(10), dp(16), dp(18));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = text("‹", 30,
                getColor(R.color.edunoor_clay), false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(getString(R.string.islamic_tools_back));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));

        TextView title = text(
                getString(R.string.islamic_tools_title),
                21,
                getColor(R.color.edunoor_walnut),
                true
        );
        header.addView(title, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1
        ));
        root.addView(header, new LinearLayout.LayoutParams(
                -1,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        city = EduNoorButton.secondary(this, location.city);
        city.setOnClickListener(v -> selectSection(3));
        header.addView(city, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout bar = new LinearLayout(this);
        bar.setBaselineAligned(false);
        int[] names = {R.string.solo_qibla, R.string.solo_salah, R.string.nav_adhan, R.string.islamic_location_title};
        for (int i = 0; i < tabs.length; i++) {
            int target = i;
            TextView tab = tabs[i] = EduNoorButton.secondary(this, getString(names[i]));
            tab.setPadding(dp(2), dp(6), dp(2), dp(6));
            tab.setMinHeight(dp(48));
            tab.setOnClickListener(v -> selectSection(target));
            bar.addView(tab, new LinearLayout.LayoutParams(0,-2,1));
        }
        root.addView(bar);
        scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0,dp(10),0,0);
        scroll.addView(content, new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        panels[0] = buildQiblaCard(content);
        panels[1] = buildPrayerCard(content);
        panels[2] = buildAdhanCard(content);
        panels[3] = buildLocationCard(content);
        buildCalendarCard(content);
        setContentView(root);
        refreshCalculations();
        int initial = getIntent().getIntExtra(EXTRA_SECTION, SECTION_QIBLA);
        if (savedInstanceState != null) {
            initial = savedInstanceState.getInt(EXTRA_SECTION, initial);
            if (savedInstanceState.getBoolean("manual")) {
                missing = savedInstanceState.getBoolean("missing");
                rotateManually(savedInstanceState.getFloat("heading"));
            }
        }
        selectSection(initial);

        exactAlarmAllowed = canScheduleExactAlarms();
        if (settings.enabled && !rescheduleReminders() && !canScheduleExactAlarms()) {
            Toast.makeText(
                    this,
                    getString(R.string.islamic_adhan_inexact),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean allowed = canScheduleExactAlarms();
        if (settings.enabled && allowed != exactAlarmAllowed) rescheduleReminders();
        exactAlarmAllowed = allowed;
        resumed = true;
        updateCompass();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(EXTRA_SECTION, section);
        out.putBoolean("manual", manual);
        out.putBoolean("missing", missing);
        out.putFloat("heading", compassDial.heading());
    }

    private void selectSection(int which) {
        section = which >= 0 && which < panels.length ? which : SECTION_QIBLA;
        for (int i=0; i<panels.length; i++) {
            boolean active = section == i;
            panels[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabs[i].setSelected(active);
            tabs[i].setTextColor(getColor(active ? R.color.edunoor_white : R.color.edunoor_walnut));
            tabs[i].setBackgroundResource(active ? R.drawable.quran_study_header : android.R.color.transparent);
        }
        scroll.scrollTo(0,0);
        updateCompass();
    }

    private void updateCompass() {
        compassSensor.stop();
        if (!resumed || section != SECTION_QIBLA || manual) return;
        missing = false;
        manualHeading.setVisibility(View.GONE);
        modeButton.setText(R.string.compass_manual_action);
        compassDial.setHeading(compassDial.heading(), false);
        compassStatus.setText(R.string.compass_wait);
        if (!compassSensor.start()) sensorUnavailable();
    }

    private void sensorUnavailable() {
        missing = true;
        rotateManually(compassDial.heading());
    }

    private void rotateManually(float angle) {
        if (!manual) compassSensor.stop();
        manual = true;
        compassDial.setHeading(angle, false);
        int degrees = Math.round(angle) % 360;
        manualHeading.setProgress(degrees);
        manualHeading.setVisibility(View.VISIBLE);
        modeButton.setText(R.string.compass_live_action);
        compassStatus.setText(getString(missing ? R.string.compass_missing_manual : R.string.compass_manual, degrees));
    }

    private boolean canScheduleExactAlarms() {
        return android.os.Build.VERSION.SDK_INT < 31
                || getSystemService(android.app.AlarmManager.class).canScheduleExactAlarms();
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (compassSensor != null) compassSensor.stop();
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        return AdhanPlaybackService.handleVolumeKey(this, event) || super.dispatchKeyEvent(event);
    }

    private View buildLocationCard(LinearLayout content) {
        LinearLayout card = card();
        card.addView(sectionTitle(
                getString(R.string.islamic_location_title),
                getString(R.string.islamic_location_subtitle)
        ));

        locationValue = text(
                "",
                12,
                getColor(R.color.edunoor_ink_soft),
                false
        );
        locationValue.setPadding(0, dp(6), 0, dp(8));
        card.addView(locationValue);
        TextView mosque = EduNoorButton.secondary(this, getString(R.string.mosque_title));
        mosque.setOnClickListener(v -> startActivity(new Intent(this, com.zamcan.madrassa.salah.MosqueActivity.class)
                .putExtra(com.zamcan.madrassa.salah.MosqueActivity.LATITUDE, location.latitude)
                .putExtra(com.zamcan.madrassa.salah.MosqueActivity.LONGITUDE, location.longitude)));
        card.addView(mosque);


        TextView choose = EduNoorButton.secondary(
                this,
                getString(DeviceLocationProfileProvider.hasPermission(this)
                        ? R.string.islamic_location_use_device
                        : R.string.islamic_location_allow_device)
        );
        choose.setOnClickListener(v -> {
            if (DeviceLocationProfileProvider.hasPermission(this)) {
                applyDeviceLocation();
            } else {
                requestPermissions(
                        new String[]{
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION
                        },
                        REQUEST_LOCATION
                );
            }
        });
        card.addView(choose, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView region = EduNoorButton.secondary(this, getString(R.string.prayer_choose_region));
        region.setOnClickListener(v -> chooseRegion());
        card.addView(region, new LinearLayout.LayoutParams(-1, -2));

        content.addView(card, cardParams());
        return card;
    }

    private View buildQiblaCard(LinearLayout content) {
        LinearLayout card = card();
        compassDial = new com.zamcan.madrassa.ui.components.QiblaCompassView(this);
        LinearLayout.LayoutParams compassParams = new LinearLayout.LayoutParams(-1, dp(268));
        compassParams.gravity = Gravity.CENTER_HORIZONTAL;
        compassParams.topMargin = dp(2);
        card.addView(compassDial, compassParams);

        qiblaValue = text("", 18,
                getColor(R.color.edunoor_walnut), true);
        qiblaValue.setGravity(Gravity.CENTER);
        qiblaValue.setPadding(0, dp(10), 0, dp(4));
        card.addView(qiblaValue);
        compassStatus = text("", 13, getColor(R.color.edunoor_muted), false);
        compassStatus.setGravity(Gravity.CENTER);
        card.addView(compassStatus);
        manualHeading = new android.widget.SeekBar(this);
        manualHeading.setMax(359);
        manualHeading.setContentDescription(getString(R.string.compass_manual_action));
        manualHeading.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        manualHeading.setVisibility(View.GONE);
        manualHeading.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar bar, int degrees, boolean user) {
                if (user) rotateManually(degrees);
            }
            public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            public void onStopTrackingTouch(android.widget.SeekBar bar) {}
        });
        card.addView(manualHeading, new LinearLayout.LayoutParams(-1,dp(48)));
        modeButton = EduNoorButton.secondary(this, getString(R.string.compass_manual_action));
        modeButton.setOnClickListener(v -> {
            if (manual) { manual = false; updateCompass(); }
            else rotateManually(compassDial.heading());
        });
        card.addView(modeButton, new LinearLayout.LayoutParams(-1,-2));
        compassDial.setOnRotate(this::rotateManually);
        compassSensor = new TrueNorthCompass(this, (heading, reliable) -> {
            compassDial.setHeading(heading, reliable);
            int degrees = Math.round(heading) % 360;
            String status = getString(reliable ? R.string.compass_live : R.string.compass_low, degrees);
            if (!status.contentEquals(compassStatus.getText())) compassStatus.setText(status);
        }, this::sensorUnavailable);
        content.addView(card, cardParams());
        return card;
    }

    private View buildPrayerCard(LinearLayout content) {
        LinearLayout card = card();
        card.addView(sectionTitle(
                getString(R.string.islamic_salah_title),
                getString(R.string.islamic_salah_subtitle)
        ));
        methodValue = text(
                getString(R.string.islamic_method_default),
                13,
                getColor(R.color.edunoor_muted),
                false
        );
        methodValue.setPadding(0, dp(5), 0, dp(6));
        card.addView(methodValue);
        prayerValue = text("", 16,
                getColor(R.color.edunoor_ink_soft), false);
        prayerValue.setPadding(0, dp(4), 0, dp(8));
        card.addView(prayerValue);
        TextView adjust = EduNoorButton.secondary(this, getString(R.string.prayer_adjust));
        adjust.setOnClickListener(v -> chooseMethod());
        card.addView(adjust, new LinearLayout.LayoutParams(-1, -2));
        TextView offsets = EduNoorButton.secondary(this, getString(R.string.prayer_offset_title));
        offsets.setOnClickListener(v -> editPrayerOffsets());
        card.addView(offsets, new LinearLayout.LayoutParams(-1, -2));
        content.addView(card, cardParams());
        return card;
    }

    private View buildAdhanCard(LinearLayout content) {
        LinearLayout card = card();
        card.addView(sectionTitle(
                getString(R.string.islamic_adhan_title),
                getString(R.string.islamic_adhan_subtitle)
        ));

        adhanButton = EduNoorButton.primary(
                this,
                getString(settings.enabled
                        ? R.string.islamic_adhan_disable
                        : R.string.islamic_adhan_enable)
        );
        adhanButton.setOnClickListener(v -> toggleAdhan());
        card.addView(adhanButton, new LinearLayout.LayoutParams(-1, dp(50)));

        TextView preview = EduNoorButton.secondary(this, getString(R.string.islamic_voice_preview));
        preview.setOnClickListener(v -> {
            AdhanPlaybackService.play(this);
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 72);
            }
        });
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, -2);
        preview.setMinHeight(dp(48));
        previewParams.topMargin = dp(8);
        card.addView(preview, previewParams);
        TextView stop = EduNoorButton.secondary(this, getString(R.string.media_stop));
        stop.setOnClickListener(v -> stopService(new Intent(this, AdhanPlaybackService.class)));
        card.addView(stop, new LinearLayout.LayoutParams(-1, -2));
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            TextView exact = EduNoorButton.secondary(this, getString(R.string.prayer_exact_permission));
            exact.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            android.net.Uri.parse("package:" + getPackageName())));
                } catch (android.content.ActivityNotFoundException ignored) { }
            });
            card.addView(exact, new LinearLayout.LayoutParams(-1, -2));
        }

        content.addView(card, cardParams());
        return card;
    }

    private void buildCalendarCard(LinearLayout content) {
        LinearLayout card = EduNoorCard.create(
                this,
                "", getString(R.string.calendar_title), "",
                "›"
        );
        card.setOnClickListener(v -> startActivity(new Intent(
                this,
                com.zamcan.madrassa.core.calendar.CalendarActivity.class
        )));
        content.addView(card, cardParams());
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackgroundResource(R.drawable.edunoor_canvas);
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        return params;
    }

    private LinearLayout sectionTitle(String title, String subtitle) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.addView(text(title, 16,
                getColor(R.color.edunoor_walnut), true));
        if (title.equals(getString(R.string.islamic_adhan_title))) {
            group.addView(text(subtitle, 13, getColor(R.color.edunoor_muted), false));
        }
        return group;
    }

    private void refreshCalculations() {
        city.setText(location.city);
        if (locationValue != null) {
            locationValue.setText(getString(
                    R.string.islamic_location_value,
                    location.city,
                    location.latitude,
                    location.longitude
            ));
        }

        try {
            bearing = (float) QiblaCalculator.bearingDegrees(
                    location.latitude,
                    location.longitude
            );
            compassSensor.useLocation(location);
            compassDial.setBearing(bearing);
            qiblaValue.setText(getString(R.string.solo_qibla) + "  ·  " + getString(R.string.islamic_qibla_value,
                    bearing, QiblaCalculator.cardinal(bearing)));
        } catch (IllegalArgumentException error) {
            compassDial.setBearing(Double.NaN);
            qiblaValue.setText(R.string.islamic_not_available);
        }

        try {
            List<PrayerTime> times = new RegionalPrayerTimes(this).calculate(
                    localDate(),
                    location,
                    settings.calculationSettings
            );
            if (prayerValue != null) {
                prayerValue.setText(formatPrayerTimes(times));
            }
            if (methodValue != null) {
                methodValue.setText(getString(
                        R.string.islamic_method_value,
                        methodLabel(
                                settings.calculationSettings.method.name()
                        ),
                        asrLabel(
                                settings.calculationSettings.asrMadhhab.name()
                        )
                ));
            }
        } catch (RuntimeException error) {
            if (prayerValue != null) {
                prayerValue.setText(
                        getString(R.string.islamic_calculation_unavailable)
                );
            }
        }
    }

    private String methodLabel(String value) {
        if ("ISNA".equals(value)) {
            return getString(R.string.method_isna);
        }
        if ("EGYPT".equals(value)) {
            return getString(R.string.method_egypt);
        }
        if ("KARACHI".equals(value)) {
            return getString(R.string.method_karachi);
        }
        return getString(R.string.method_mwl);
    }

    private String asrLabel(String value) {
        return "HANAFI".equals(value)
                ? getString(R.string.asr_hanafi)
                : getString(R.string.asr_standard);
    }

    private String formatPrayerTimes(List<PrayerTime> times) {
        StringBuilder result = new StringBuilder();
        String[] names = getResources().getStringArray(
                R.array.prayer_names
        );
        DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedTime(
                FormatStyle.SHORT
        ).withLocale(Locale.getDefault());

        for (PrayerTime value : times) {
            if (result.length() > 0) {
                result.append("\n");
            }
            String name = value.prayer.ordinal() < names.length
                    ? names[value.prayer.ordinal()]
                    : value.prayer.name();
            result.append(String.format(
                    Locale.getDefault(),
                    "%s  ·  %s",
                    name,
                    value.available ? formatter.format(value.time) : "—"
            ));
        }
        return result.toString();
    }

    private void applyDeviceLocation() {
        LocationProfile device =
                DeviceLocationProfileProvider.lastKnown(this);

        if (device == null) {
            Toast.makeText(
                    this,
                    getString(R.string.islamic_location_unavailable),
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        useLocation(device);
    }

    private void useLocation(LocationProfile selected) {
        for (int i = 0; i < 7; i++) SalahAlarmScheduler.cancelDay(this, localDate().plusDays(i));
        location = selected;
        locationStore.save(location);
        refreshCalculations();

        if (settings.enabled && !rescheduleReminders() && !canScheduleExactAlarms()) {
            Toast.makeText(
                    this,
                    getString(R.string.islamic_adhan_inexact),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void chooseRegion() {
        List<LocationProfile> regions = new java.util.ArrayList<>(LocationCatalog.priorityLocations());
        regions.add(new LocationProfile("TZ", "Dodoma", -6.173, 35.741, 3));
        regions.add(new LocationProfile("TZ", "Arusha", -3.386, 36.683, 3));
        regions.add(new LocationProfile("TZ", "Mwanza", -2.516, 32.918, 3));
        regions.add(new LocationProfile("TZ", "Mbeya", -8.909, 33.460, 3));
        regions.add(new LocationProfile("TZ", "Tanga", -5.069, 39.098, 3));
        regions.add(new LocationProfile("TZ", "Zanzibar", -6.166, 39.203, 3));
        String[] names = new String[regions.size() + 1];
        for (int i = 0; i < regions.size(); i++) names[i] = regions.get(i).city;
        names[regions.size()] = getString(R.string.prayer_custom_region);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.prayer_choose_region)
                .setItems(names, (dialog, which) -> {
                    if (which == regions.size()) editLocation();
                    else useLocation(regions.get(which));
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void editLocation() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(14), dp(8), dp(14), 0);
        FloatingOutlineField city = field(form, R.string.prayer_custom_city, location.city, false);
        FloatingOutlineField latitude = field(form, R.string.prayer_latitude,
                Double.toString(location.latitude), true);
        FloatingOutlineField longitude = field(form, R.string.prayer_longitude,
                Double.toString(location.longitude), true);
        FloatingOutlineField offset = field(form, R.string.prayer_utc_offset,
                Double.toString(location.utcOffsetHours), true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.prayer_custom_region).setView(scroll)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dashboard_save_class, null).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                if (city.getTypedValue().trim().isEmpty()) throw new IllegalArgumentException();
                useLocation(new LocationProfile("", city.getTypedValue().trim(),
                        parseNumber(latitude.getTypedValue()), parseNumber(longitude.getTypedValue()),
                        parseNumber(offset.getTypedValue())));
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                offset.setErrorMessage(getString(R.string.prayer_coordinates_error));
            }
        });
    }

    private double parseNumber(String value) {
        StringBuilder normalized = new StringBuilder();
        for (char character : value.trim().toCharArray()) {
            int digit = Character.digit(character, 10);
            normalized.append(digit >= 0 ? (char) ('0' + digit)
                    : (character == ',' || character == '٫' ? '.' : character));
        }
        return Double.parseDouble(normalized.toString());
    }

    private FloatingOutlineField field(LinearLayout form, int label, String value, boolean numeric) {
        FloatingOutlineField field = new FloatingOutlineField(this);
        field.setLabel(getString(label));
        field.setTextMode();
        if (numeric) field.getEditText().setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setValue(value);
        form.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private void editPrayerOffsets() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(14), dp(8), dp(14), 0);
        RegionalPrayerTimes times = new RegionalPrayerTimes(this);
        PrayerTime.Prayer[] prayers = PrayerTime.Prayer.values();
        String[] names = getResources().getStringArray(R.array.prayer_names);
        FloatingOutlineField[] fields = new FloatingOutlineField[prayers.length];
        for (PrayerTime.Prayer prayer : prayers) {
            if (prayer == PrayerTime.Prayer.SUNRISE) continue;
            int i = prayer.ordinal();
            FloatingOutlineField entry = new FloatingOutlineField(this);
            entry.setLabel(names[i]);
            entry.setNumberMode();
            entry.getEditText().setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            entry.setValue(Integer.toString(times.offset(location, prayer)));
            form.addView(entry, new LinearLayout.LayoutParams(-1, -2));
            fields[i] = entry;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.prayer_offset_title).setView(scroll)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dashboard_save_class, null).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] adjustments = new int[prayers.length];
            for (int i = 0; i < fields.length; i++) {
                if (fields[i] == null) continue;
                try {
                    String raw = fields[i].getTypedValue().trim();
                    adjustments[i] = raw.isEmpty() ? 0 : Integer.parseInt(raw);
                    if (Math.abs((long) adjustments[i]) > RegionalPrayerTimes.MAX_ADJUSTMENT) {
                        throw new IllegalArgumentException();
                    }
                } catch (IllegalArgumentException invalid) {
                    fields[i].setErrorMessage(getString(R.string.prayer_offset_error));
                    return;
                }
            }
            times.save(location, adjustments);
            refreshCalculations();
            if (settings.enabled) rescheduleReminders();
            dialog.dismiss();
        });
    }

    private void chooseMethod() {
        PrayerCalculationSettings.Method[] methods = PrayerCalculationSettings.Method.values();
        String[] names = new String[methods.length];
        for (int i = 0; i < methods.length; i++) names[i] = methodLabel(methods[i].name());
        new android.app.AlertDialog.Builder(this).setTitle(R.string.prayer_adjust)
                .setSingleChoiceItems(names, settings.calculationSettings.method.ordinal(), (dialog, which) -> {
                    dialog.dismiss();
                    new android.app.AlertDialog.Builder(this).setTitle(R.string.prayer_asr_method)
                            .setSingleChoiceItems(new String[]{getString(R.string.asr_standard),
                                            getString(R.string.asr_hanafi)},
                                    settings.calculationSettings.asrMadhhab.ordinal(), (choice, asr) -> {
                                        settings = new AdhanSettings(settings.enabled, settings.spokenReminder,
                                                new PrayerCalculationSettings(methods[which],
                                                        PrayerCalculationSettings.AsrMadhhab.values()[asr], true));
                                        settingsStore.save(settings);
                                        refreshCalculations();
                                        if (settings.enabled) rescheduleReminders();
                                        choice.dismiss();
                                    }).setNegativeButton(R.string.dialog_cancel, null).show();
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private LocalDate localDate() {
        return LocalDate.now(java.time.ZoneOffset.ofTotalSeconds(
                (int) Math.round(location.utcOffsetHours * 3600)));
    }

    private boolean rescheduleReminders() {
        boolean exact = true;
        for (int i = 0; i < 7; i++) {
            exact &= SalahAlarmScheduler.scheduleDay(
                    this,
                    localDate().plusDays(i),
                    location
            );
        }
        return exact;
    }

    private void toggleAdhan() {
        boolean enabled = !settings.enabled;
        settings = new AdhanSettings(
                enabled,
                enabled,
                settings.calculationSettings
        );
        settingsStore.save(settings);
        if (enabled) {
            locationStore.save(location);
        }

        if (!enabled) {
            stopService(new Intent(this, AdhanPlaybackService.class));
            for (int i = 0; i < 7; i++) {
                SalahAlarmScheduler.cancelDay(
                        this,
                        localDate().plusDays(i)
                );
            }
        } else {
            if (!rescheduleReminders() && !canScheduleExactAlarms()) {
                Toast.makeText(
                        this,
                        getString(R.string.islamic_adhan_inexact),
                        Toast.LENGTH_LONG
                ).show();
            }
        }

        adhanButton.setText(getString(enabled
                ? R.string.islamic_adhan_disable
                : R.string.islamic_adhan_enable));
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode != REQUEST_LOCATION) {
            return;
        }

        if (grantResults.length > 0
                && (grantResults[0] == PackageManager.PERMISSION_GRANTED
                || (grantResults.length > 1
                && grantResults[1] == PackageManager.PERMISSION_GRANTED))) {
            applyDeviceLocation();
        } else {
            Toast.makeText(
                    this,
                    getString(R.string.islamic_location_denied),
                    Toast.LENGTH_LONG
            ).show();
        }
    }
}
