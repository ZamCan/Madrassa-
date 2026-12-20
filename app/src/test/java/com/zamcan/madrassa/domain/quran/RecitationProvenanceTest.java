package com.zamcan.madrassa.domain.quran;

import org.junit.Test;
import static org.junit.Assert.*;

public final class RecitationProvenanceTest {
    @Test public void onlyExplicitHumanRecitationManifestsQualify() {
        assertTrue(RecitationProvenance.humanPack("human-recitation", "source", "license", "reciter", "riwayah"));
        assertFalse(RecitationProvenance.humanPack("synthetic", "source", "license", "reciter", "riwayah"));
        assertFalse(RecitationProvenance.humanPack("human-recitation", "source", "", "reciter", "riwayah"));
        assertFalse(RecitationProvenance.humanPack("human-recitation", "source", "license", null, "riwayah"));
    }

    @Test public void canonicalPathAndDigestMustBothMatch() {
        String hash = "a".repeat(64);
        assertTrue(RecitationProvenance.validTrack(1, 1, "quran/cinematic/audio/001001.mp3", hash));
        assertFalse(RecitationProvenance.validTrack(1, 1, "solo/audio/001001.mp3", hash));
        assertFalse(RecitationProvenance.validTrack(1, 1, "quran/cinematic/audio/001002.mp3", hash));
        assertFalse(RecitationProvenance.validTrack(1, 1, "quran/cinematic/audio/001001.mp3", "bogus"));
        assertFalse(RecitationProvenance.validTrack(115, 1, "quran/cinematic/audio/115001.mp3", hash));
    }
}
