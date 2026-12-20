package com.zamcan.madrassa.quran;

import android.app.*;
import android.content.*;
import android.os.Build;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import java.util.Calendar;

public final class StudyReminder extends BroadcastReceiver {
    private static final String PREFS = "quran_study_reminder";
    private static final String ALARM = "com.zamcan.madrassa.QURAN_STUDY";
    private static final String CHANNEL = "quran_study";

    public static int time(Context context) {
        return context.getSharedPreferences(PREFS, 0).getInt("minutes", -1);
    }

    public static void set(Context context, int minutes) {
        context.getSharedPreferences(PREFS, 0).edit().putInt("minutes", minutes).apply();
        schedule(context);
    }

    private static void schedule(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        PendingIntent pending = PendingIntent.getBroadcast(context, 830,
                new Intent(context, StudyReminder.class).setAction(ALARM),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.cancel(pending);
        int minutes = time(context);
        if (minutes < 0 || minutes >= 1440) return;
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, minutes / 60);
        next.set(Calendar.MINUTE, minutes % 60);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= System.currentTimeMillis()) next.add(Calendar.DATE, 1);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pending);
    }

    @Override public void onReceive(Context context, Intent intent) {
        schedule(context);
        if (!ALARM.equals(intent.getAction()) || time(context) < 0) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        Context localized = LanguageManager.wrap(context);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (notifications == null) return;
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                localized.getString(R.string.study_reminder), NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent reader = PendingIntent.getActivity(context, 831,
                new Intent(context, QuranReaderActivity.class), PendingIntent.FLAG_IMMUTABLE);
        notifications.notify(831, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(localized.getString(R.string.study_reminder))
                .setContentText(localized.getString(R.string.study_reminder_text))
                .setContentIntent(reader).setAutoCancel(true).build());
    }
}
