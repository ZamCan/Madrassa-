package com.zamcan.madrassa.domain.quran;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;
public class QuranSequenceAlignmentTest {
 @Test public void exact(){assertTrue(QuranSequenceAlignment.align(List.of("a","b"),List.of("a","b")).stream().allMatch(s->s.kind()==QuranSequenceAlignment.Kind.MATCH));}
 @Test public void missing(){assertEquals(QuranSequenceAlignment.Kind.MISSING,QuranSequenceAlignment.align(List.of("a","b","c"),List.of("a","c")).get(1).kind());}
 @Test public void extra(){assertEquals(QuranSequenceAlignment.Kind.EXTRA,QuranSequenceAlignment.align(List.of("a","c"),List.of("a","b","c")).get(1).kind());}
 @Test public void substitution(){assertEquals(QuranSequenceAlignment.Kind.SUBSTITUTE,QuranSequenceAlignment.align(List.of("a"),List.of("b")).get(0).kind());}
 @Test public void empty(){assertTrue(QuranSequenceAlignment.align(List.of(),List.of()).isEmpty());}
}
