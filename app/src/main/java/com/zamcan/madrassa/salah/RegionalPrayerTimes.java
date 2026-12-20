package com.zamcan.madrassa.salah;

import android.content.Context;
import android.content.SharedPreferences;

import com.zamcan.madrassa.domain.geography.LocationProfile;
import com.zamcan.madrassa.domain.salah.PrayerCalculationSettings;
import com.zamcan.madrassa.domain.salah.PrayerTime;
import com.zamcan.madrassa.domain.salah.PrayerTimesCalculator;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class RegionalPrayerTimes {
    public static final int MAX_ADJUSTMENT = 60;
    private final SharedPreferences preferences;

    public RegionalPrayerTimes(Context context) {
        preferences = context.getSharedPreferences("edunoor_regional_prayer_offsets", Context.MODE_PRIVATE);
    }

    public int offset(LocationProfile location, PrayerTime.Prayer prayer) {
        return preferences.getInt(key(location, prayer), 0);
    }

    public void save(LocationProfile location, int[] offsets) {
        SharedPreferences.Editor editor = preferences.edit();
        for (PrayerTime.Prayer prayer : PrayerTime.Prayer.values()) {
            int value = offsets[prayer.ordinal()];
            if (Math.abs((long) value) > MAX_ADJUSTMENT) throw new IllegalArgumentException("Invalid offset");
            editor.putInt(key(location, prayer), value);
        }
        editor.apply();
    }

    public List<PrayerTime> calculate(LocalDate day, LocationProfile location,
            PrayerCalculationSettings settings) {
        List<PrayerTime> adjusted = new ArrayList<>();
        for (PrayerTime base : PrayerTimesCalculator.calculate(day, location, settings)) {
            int minute = base.time.toSecondOfDay() / 60 + offset(location, base.prayer);
            int withinDay = Math.max(0, Math.min(1439, minute));
            adjusted.add(new PrayerTime(base.prayer, LocalTime.ofSecondOfDay(withinDay * 60L), base.available));
        }
        adjusted.sort(Comparator.comparing((PrayerTime time) -> !time.available)
                .thenComparing(time -> time.time));
        return adjusted;
    }

    private static String key(LocationProfile location, PrayerTime.Prayer prayer) {
        return Float.floatToIntBits((float) location.latitude) + ":"
                + Float.floatToIntBits((float) location.longitude) + ":"
                + Float.floatToIntBits((float) location.utcOffsetHours) + ":" + prayer.name();
    }
}
