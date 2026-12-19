package com.zamcan.madrassa.domain.voice;

import java.util.Locale;

/** A neutral reminder may use only an installed, matching-language offline voice. */
public final class OfflineVoicePolicy {
    private OfflineVoicePolicy() {}

    public static Locale reminderLocale(String language) {
        if ("ar".equals(language)) return Locale.forLanguageTag("ar");
        if ("en".equals(language)) return Locale.ENGLISH;
        return Locale.forLanguageTag("sw");
    }

    public static boolean usableReminderVoice(String language, Locale candidate,
                                               boolean requiresNetwork, boolean notInstalled) {
        return candidate != null && !requiresNetwork && !notInstalled
                && reminderLocale(language).getLanguage().equals(candidate.getLanguage());
    }

    /** Educational clips are separate from manifest-verified recitation tracks. */
    public static boolean isLessonClip(String name) {
        return name != null && name.matches("[0-9]{6}\\.mp3");
    }
}
