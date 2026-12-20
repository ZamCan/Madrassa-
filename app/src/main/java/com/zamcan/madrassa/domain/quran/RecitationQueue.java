package com.zamcan.madrassa.domain.quran;

/** Exact global ayah indexes; chapter recordings advance by chapter, never by ayah. */
public final class RecitationQueue {
    private final int[] starts, counts;
    private final int total;
    private final boolean chapters, continuous;
    private int index;
    public RecitationQueue(int[] starts, int[] counts, int index, boolean chapters, boolean continuous) {
        if (starts == null || counts == null || starts.length == 0 || starts.length != counts.length) throw new IllegalArgumentException();
        int end = 0;
        for (int i = 0; i < starts.length; i++) {
            if (starts[i] != end || counts[i] < 1) throw new IllegalArgumentException("Chapter boundaries");
            end += counts[i];
        }
        if (index < 0 || index >= end) throw new IllegalArgumentException("Ayah index");
        this.starts = starts.clone(); this.counts = counts.clone(); this.total = end;
        this.chapters = chapters; this.continuous = continuous;
        this.index = chapters ? starts[chapterOf(index)] : index;
    }
    public int index() { return index; }
    public int chapter() { return chapterOf(index); }
    public boolean completed(boolean repeat) {
        return repeat || advance(false);
    }
    public boolean advance(boolean userRequested) {
        if (!userRequested && !continuous) return false;
        int next = chapters ? starts[chapter()] + counts[chapter()] : index + 1;
        if (next >= total) return false;
        index = next; return true;
    }
    public boolean previous() {
        if (chapters) { if (chapter() == 0) return false; index = starts[chapter() - 1]; }
        else { if (index == 0) return false; --index; }
        return true;
    }
    private int chapterOf(int verse) {
        int at = java.util.Arrays.binarySearch(starts, verse);
        return at >= 0 ? at : -at - 2;
    }
}
