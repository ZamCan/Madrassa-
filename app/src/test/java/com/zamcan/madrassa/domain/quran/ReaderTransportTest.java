package com.zamcan.madrassa.domain.quran;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReaderTransportTest {
    private static RecitationQueue queue(int at, boolean chapters, boolean continuous) {
        return new RecitationQueue(new int[]{0,7,293},new int[]{7,286,200},at,chapters,continuous);
    }
    @Test public void verseRepeatAndExplicitSkipAreIndependent() {
        RecitationQueue q=queue(6,false,true);
        assertTrue(q.completed(true));
        assertEquals(6,q.index());
        assertTrue(q.advance(true));
        assertEquals(7,q.index());
        assertTrue(q.previous());
        assertEquals(6,q.index());
        assertTrue(q.completed(false));
        assertEquals(7,q.index());
    }
    @Test public void chapterRecordingsStayOnChapterBoundaries() {
        RecitationQueue q=queue(261,true,true);
        assertEquals(7,q.index());
        assertTrue(q.completed(true));
        assertEquals(7,q.index());
        assertTrue(q.advance(true));
        assertEquals(293,q.index());
        assertFalse(q.advance(true));
        assertEquals(293,q.index());
        assertTrue(q.previous());
        assertEquals(7,q.index());
    }
    @Test public void singlePlayAndEndpointsDoNotWrap() {
        RecitationQueue q=queue(0,false,false);
        assertFalse(q.previous());
        assertFalse(q.completed(false));
        assertTrue(q.advance(true));
        assertEquals(1,q.index());
        assertFalse(queue(492,false,true).completed(false));
    }
    @Test public void verseLookupValidatesBothNumbersIncludingArabicDigits() {
        for (String valid:new String[]{"2:255","٢:٢٥٥"," 2 : 255 "})
            assertEquals(261,VerseReference.resolve(valid,2,7,286));
        assertEquals(7,VerseReference.resolve("٢",2,7,286));
        for (String invalid:new String[]{"2:","2:0","2:287","1:2","2:1:2","2:-1","foo","999999999999999999"})
            assertEquals(-1,VerseReference.resolve(invalid,2,7,286));
        assertEquals(VerseReference.key("Al-Fātiḥah"),VerseReference.key("al fatihah"));
        assertEquals(VerseReference.key("الفَاتِحَة"),VerseReference.key("الفاتحة"));
    }
}
