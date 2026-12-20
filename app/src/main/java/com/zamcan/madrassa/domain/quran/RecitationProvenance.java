package com.zamcan.madrassa.domain.quran;

import java.util.Locale;

/** A pinned cinematic pack is distinct from the educational lesson-audio directory.
 * An integrity check cannot establish speaker identity or permission by itself. */
public final class RecitationProvenance {
    private RecitationProvenance() {}

    public static boolean humanPack(String kind, String source, String license,
                                    String reciter, String riwayah) {
        return "human-recitation".equals(kind) && present(source) && present(license)
                && present(reciter) && present(riwayah);
    }

    private static boolean present(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public static String cinematicAsset(int surah, int ayah) {
        if (surah < 1 || surah > 114 || ayah < 1 || ayah > 286)
            throw new IllegalArgumentException("Invalid verse reference");
        return String.format(Locale.ROOT, "quran/cinematic/audio/%03d%03d.mp3", surah, ayah);
    }

    public static boolean validTrack(int surah, int ayah, String path, String sha256) {
        if (surah < 1 || surah > 114 || ayah < 1 || ayah > 286) return false;
        return cinematicAsset(surah, ayah).equals(path)
                && sha256 != null && sha256.matches("[a-fA-F0-9]{64}");
    }
}
