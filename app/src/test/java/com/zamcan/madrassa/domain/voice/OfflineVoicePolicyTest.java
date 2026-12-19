package com.zamcan.madrassa.domain.voice;

import org.junit.Test;
import java.util.Locale;
import static org.junit.Assert.*;

public final class OfflineVoicePolicyTest {
    @Test public void languagesMatchWithoutEnglishFallback() {
        assertEquals("sw", OfflineVoicePolicy.reminderLocale("sw").getLanguage());
        assertEquals("ar", OfflineVoicePolicy.reminderLocale("ar").getLanguage());
        assertEquals("en", OfflineVoicePolicy.reminderLocale("en").getLanguage());
        assertEquals("sw", OfflineVoicePolicy.reminderLocale(null).getLanguage());
        assertTrue(OfflineVoicePolicy.usableReminderVoice("sw", Locale.forLanguageTag("sw-TZ"), false, false));
        assertFalse(OfflineVoicePolicy.usableReminderVoice("sw", Locale.ENGLISH, false, false));
        assertFalse(OfflineVoicePolicy.usableReminderVoice("ar", Locale.ENGLISH, false, false));
    }

    @Test public void rejectsCloudAndMissingVoices() {
        assertFalse(OfflineVoicePolicy.usableReminderVoice("en", Locale.ENGLISH, true, false));
        assertFalse(OfflineVoicePolicy.usableReminderVoice("en", Locale.ENGLISH, false, true));
        assertFalse(OfflineVoicePolicy.usableReminderVoice("en", null, false, false));
        assertTrue(OfflineVoicePolicy.usableReminderVoice("en", Locale.US, false, false));
    }

    @Test public void clipNamesCannotEscapeEducationalAudioDirectory() {
        assertTrue(OfflineVoicePolicy.isLessonClip("001001.mp3"));
        assertFalse(OfflineVoicePolicy.isLessonClip("../001001.mp3"));
        assertFalse(OfflineVoicePolicy.isLessonClip("quran/cinematic/audio/001001.mp3"));
        assertFalse(OfflineVoicePolicy.isLessonClip("https://example.com/001001.mp3"));
        assertFalse(OfflineVoicePolicy.isLessonClip(null));
    }
}
