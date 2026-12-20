package com.zamcan.madrassa.salah;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.salah.AdhanVoiceEngine;
import android.content.Context;
import android.content.Intent;

import com.zamcan.madrassa.domain.geography.LocationCatalog;
import com.zamcan.madrassa.domain.geography.LocationProfile;
import com.zamcan.madrassa.domain.salah.AdhanSettings;
import com.zamcan.madrassa.domain.salah.PrayerTime;
import com.zamcan.madrassa.domain.salah.SalahReminderEngine;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Validates scheduled local prayer alarms before playing the recorded opening. */
public final class AdhanAlarmReceiver extends BroadcastReceiver {

    public static final String EXTRA_PRAYER = "prayer";
    public static final String EXTRA_DATE = "date";
    public static final String EXTRA_COUNTRY = "country";
    public static final String EXTRA_CITY = "city";
    public static final String EXTRA_LATITUDE = "latitude";
    public static final String EXTRA_LONGITUDE = "longitude";
    public static final String EXTRA_OFFSET = "offset";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }

        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            rescheduleAfterBoot(context);
            return;
        }

        AdhanSettings settings = new AdhanSettingsStore(context).load();
        if (!settings.enabled) {
            return;
        }

        String prayerName = intent.getStringExtra(EXTRA_PRAYER);
        String dateValue = intent.getStringExtra(EXTRA_DATE);

        if (prayerName == null || dateValue == null) {
            return;
        }

        PrayerTime.Prayer prayer;
        LocalDate date;
        try {
            prayer = PrayerTime.Prayer.valueOf(prayerName);
            date = LocalDate.parse(dateValue);
        } catch (RuntimeException invalid) {
            return;
        }

        if (prayer == PrayerTime.Prayer.SUNRISE) {
            return;
        }

        try {
            LocationProfile location = new LocationProfile(
                    intent.getStringExtra(EXTRA_COUNTRY),
                    intent.getStringExtra(EXTRA_CITY),
                    intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN),
                    intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN),
                    intent.getDoubleExtra(EXTRA_OFFSET, Double.NaN)
            );
            LocationProfile saved = new LocationProfileStore(context).load();
            if (saved != null && ((float) saved.latitude != (float) location.latitude
                    || (float) saved.longitude != (float) location.longitude
                    || (float) saved.utcOffsetHours != (float) location.utcOffsetHours)) return;
            int offsetSeconds = (int) Math.round(
                    location.utcOffsetHours * 3600.0
            );
            ZoneOffset offset = ZoneOffset.ofTotalSeconds(offsetSeconds);

            if (!LocalDate.now(offset).equals(date)) {
                return;
            }

            List<PrayerTime> schedule =
                    new RegionalPrayerTimes(context).calculate(date, location, settings.calculationSettings);
            PrayerTime target = null;
            for (PrayerTime value : schedule) {
                if (value.prayer == prayer) {
                    target = value;
                    break;
                }
            }

            if (target != null) {
                SalahAlarmScheduler.scheduleDay(context, date.plusDays(7), location);
            }

            if (target == null
                    || !SalahReminderEngine.mayPlayAdhan(
                    LocalDateTime.now(offset),
                    target
            )) {
                return;
            }

            notifyReminder(context, prayer);
            if (settings.spokenReminder) {
                AdhanPlaybackService.play(context);
            }
        } catch (RuntimeException ignored) {
            // A bad/stale location must never crash the receiver.
        }
    }

    /** Neutral text remains available even if Android denies foreground media playback. */
    private static void notifyReminder(Context context, PrayerTime.Prayer prayer) {
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return;
            String language = LanguageManager.getLanguage(context);
            String name = "ar".equals(language) ? "تذكير الصلاة"
                    : "en".equals(language) ? "Prayer reminders" : "Vikumbusho vya swala";
            String[] names = LanguageManager.wrap(context).getResources()
                    .getStringArray(com.zamcan.madrassa.R.array.prayer_names);
            String prayerName = prayer.ordinal() < names.length ? names[prayer.ordinal()] : prayer.name();
            String text = AdhanVoiceEngine.reminderText(language, prayer, prayerName);
            String id = "edunoor_prayer_reminders";
            manager.createNotificationChannel(new NotificationChannel(id, name,
                    NotificationManager.IMPORTANCE_LOW));
            manager.notify(70 + prayer.ordinal(), new Notification.Builder(context, id)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(name).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).build());
        } catch (RuntimeException ignored) {
            // The user's notification settings and platform restrictions are respected.
        }
    }

    private void rescheduleAfterBoot(Context context) {
        try {
            if (!new AdhanSettingsStore(context).load().enabled) {
                return;
            }

            LocationProfile location = new LocationProfileStore(context)
                    .load();
            if (location == null) {
                location = LocationCatalog.defaultProfile();
            }

            ZoneOffset offset = ZoneOffset.ofTotalSeconds((int) Math.round(
                    location.utcOffsetHours * 3600.0
            ));
            for (int i = 0; i < 7; i++) {
                SalahAlarmScheduler.scheduleDay(
                        context,
                        LocalDate.now(offset).plusDays(i),
                        location
                );
            }
        } catch (RuntimeException ignored) {
            // Boot scheduling is best effort; the app remains usable when
            // the platform denies alarms or the saved location is invalid.
        }
    }

}
