package com.zamcan.madrassa.domain.quran;

/** Converts a chapter or chapter:ayah entry (including Arabic digits) to a global index. */
public final class VerseReference {
    private VerseReference() {}
    public static int resolve(String query, int chapter, int start, int count) {
        String[] pieces = query.trim().split(":", -1);
        if (pieces.length > 2) return -1;
        try {
            if (Integer.parseInt(pieces[0].trim()) != chapter) return -1;
            int ayah = pieces.length == 1 ? 1 : Integer.parseInt(pieces[1].trim());
            return ayah < 1 || ayah > count ? -1 : start + ayah - 1;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }
    public static String key(String text) {
        return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
                .toLowerCase(java.util.Locale.ROOT).replaceAll("[\\p{M}’'ـ\\-\\s]", "");
    }
}
