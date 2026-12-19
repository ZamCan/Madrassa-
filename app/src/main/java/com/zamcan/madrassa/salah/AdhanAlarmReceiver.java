package com.zamcan.madrassa.salah;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import com.zamcan.madrassa.domain.voice.OfflineVoicePolicy;
import com.zamcan.madrassa.voice.VoiceAudioFocus;

import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.domain.geography.LocationCatalog;
import com.zamcan.madrassa.domain.geography.LocationProfile;
import com.zamcan.madrassa.domain.salah.AdhanVoiceEngine;
import com.zamcan.madrassa.domain.salah.AdhanSettings;
import com.zamcan.madrassa.domain.salah.PrayerTime;
import com.zamcan.madrassa.domain.salah.PrayerTimesCalculator;
import com.zamcan.madrassa.domain.salah.SalahReminderEngine;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Comparator;
import java.util.Set;

/**
 * Receives a local alarm and speaks a neutral calculated-time reminder.
 *
 * <p>No adhān recording is bundled or synthesized. The receiver is
 * deliberately defensive about stale alarms, invalid coordinates and
 * permission/security failures.</p>
 */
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
            int offsetSeconds = (int) Math.round(
                    location.utcOffsetHours * 3600.0
            );
            ZoneOffset offset = ZoneOffset.ofTotalSeconds(offsetSeconds);

            if (!LocalDate.now(offset).equals(date)) {
                return;
            }

            List<PrayerTime> schedule =
                    PrayerTimesCalculator.calculate(date, location, settings.calculationSettings);
            PrayerTime target = null;
            for (PrayerTime value : schedule) {
                if (value.prayer == prayer) {
                    target = value;
                    break;
                }
            }

            if (target == null
                    || !SalahReminderEngine.mayPlayAdhan(
                    LocalDateTime.now(offset),
                    target
            )) {
                return;
            }

            deliverReminder(context, prayer, settings.spokenReminder);
        } catch (RuntimeException ignored) {
            // A bad/stale location must never crash the receiver.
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

    private void deliverReminder(
            Context context,
            PrayerTime.Prayer prayer,
            boolean spoken
    ) {
        final Context appContext = context.getApplicationContext();
        final String language = LanguageManager.getLanguage(appContext);
        Context localizedContext = LanguageManager.wrap(appContext);
        String[] prayerNames = localizedContext.getResources().getStringArray(
                com.zamcan.madrassa.R.array.prayer_names
        );
        String prayerName = prayer.ordinal() < prayerNames.length
                ? prayerNames[prayer.ordinal()]
                : prayer.name();
        final String text = AdhanVoiceEngine.reminderText(
                language,
                prayer,
                prayerName
        );
        notifyReminder(appContext, language, prayer, text);
        if (!spoken) return;
        PendingResult pendingResult = goAsync();
        try {
            new ReminderSession(appContext, language, text, pendingResult).start();
        } catch (RuntimeException failure) {
            pendingResult.finish();
        }
    }

    private static void notifyReminder(Context context, String language,
                                       PrayerTime.Prayer prayer, String text) {
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return;
            String name = "ar".equals(language) ? "تذكير الصلاة"
                    : "en".equals(language) ? "Prayer reminders" : "Vikumbusho vya swala";
            String id = "edunoor_prayer_reminders";
            NotificationChannel channel = new NotificationChannel(id, name,
                    NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
            manager.notify(70 + prayer.ordinal(), new Notification.Builder(context, id)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(name).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).build());
        } catch (RuntimeException ignored) {
            // Permission or channel may be denied; keep the app local and safe.
        }
    }

    /**
     * One bounded receiver session. Never send reminder text to a network voice,
     * fall back to a mismatched language, or present it as authentic adhan.
     */
    private static final class ReminderSession {
        private static final String UTTERANCE = "edunoor_prayer_reminder";
        private final Context context;
        private final String language, text;
        private final PendingResult pending;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable timeout = this::close;
        private final VoiceAudioFocus focus;
        private TextToSpeech tts;
        private boolean closed;

        ReminderSession(Context context, String language, String text, PendingResult pending) {
            this.context = context;
            this.language = language;
            this.text = text;
            this.pending = pending;
            this.focus = new VoiceAudioFocus(context);
        }

        void start() {
            // Includes initialization; never hold a broadcast indefinitely.
            handler.postDelayed(timeout, 8_000L);
            try {
                tts = new TextToSpeech(context,
                        status -> handler.post(() -> initialized(status)));
            } catch (RuntimeException failure) {
                close();
            }
        }

        private void initialized(int status) {
            if (closed) return;
            try {
                if (tts == null || status != TextToSpeech.SUCCESS || text.isEmpty()) {
                    close();
                    return;
                }
                Set<Voice> voices = tts.getVoices();
                Voice chosen = voices == null ? null : voices.stream()
                        .filter(v -> v != null && OfflineVoicePolicy.usableReminderVoice(
                                language, v.getLocale(), v.isNetworkConnectionRequired(),
                                v.getFeatures() == null || v.getFeatures().contains(
                                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
                        .sorted(Comparator.comparingInt(Voice::getQuality).reversed()
                                .thenComparing(Voice::getName))
                        .findFirst().orElse(null);
                if (chosen == null || tts.setVoice(chosen) != TextToSpeech.SUCCESS) {
                    close();
                    return;
                }
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
                // Android may deny background focus. Silence is safer than overlap.
                if (!focus.acquire(attrs, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, this::close)) {
                    close();
                    return;
                }
                if (tts.setAudioAttributes(attrs) != TextToSpeech.SUCCESS
                        || tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                            @Override public void onStart(String id) {}
                            @Override public void onDone(String id) { finished(id); }
                            @Override public void onError(String id) { finished(id); }
                            @Override public void onStop(String id, boolean interrupted) { finished(id); }
                        }) != TextToSpeech.SUCCESS
                        || tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
                            != TextToSpeech.SUCCESS) {
                    close();
                }
            } catch (RuntimeException failure) {
                close();
            }
        }

        private void finished(String id) {
            if (UTTERANCE.equals(id)) handler.post(this::close);
        }

        private void close() {
            if (closed) return;
            closed = true;
            handler.removeCallbacks(timeout);
            focus.release();
            try {
                if (tts != null) {
                    try { tts.stop(); } finally { tts.shutdown(); }
                }
            } catch (RuntimeException ignored) {
                // Always finish the pending broadcast, even on engine failure.
            } finally {
                tts = null;
                pending.finish();
            }
        }
    }
}
