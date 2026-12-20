package com.zamcan.madrassa.domain.quran;

import java.util.ArrayList;
import java.util.List;

/** Word-order practice. Never infer articulation, Tajwid correctness or religious meaning. */
public final class RecitationReview {
    public enum Result { UNCERTAIN, MATCH, REVIEW }
    public final Result result;
    public final String phrase;
    private RecitationReview(Result result, String phrase) { this.result=result; this.phrase=phrase; }

    private static List<String> words(String input, List<Integer> starts) {
        List<String> out=new ArrayList<>();
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("[ء-غف-يٱٰ\\p{M}ـ]+").matcher(input);
        while(m.find()) {
            String w=m.group().replaceAll("[\\p{M}ـ]","").replaceAll("[أإآٱ]","ا").replace('ى','ي');
            if(w.isEmpty())continue;
            starts.add(m.start());
            out.add(w);
        }
        return out;
    }
    private static boolean boundary(char c) {
        // Restrict restarts to an explicit stop sign, never the forbidden stop or paired marks.
        return c=='\u06d7' || c=='\u06d8' || c=='\u06da';
    }
    public static RecitationReview compare(String verse,String transcript,float confidence) {
        RecitationReview unknown=new RecitationReview(Result.UNCERTAIN,"");
        if(verse==null||transcript==null||transcript.length()>6000||verse.length()>6000 ||
                !Float.isFinite(confidence)||confidence<.70f||confidence>1)return unknown;
        List<Integer> starts=new ArrayList<>();
        List<String> expected=words(verse,starts), heard=words(transcript,new ArrayList<>());
        if(expected.isEmpty()||heard.isEmpty()||expected.size()>512||heard.size()>512)return unknown;
        int matches=0, first=-1, cursor=0;
        for(QuranSequenceAlignment.Step s:QuranSequenceAlignment.align(expected,heard)) {
            if(s.kind()==QuranSequenceAlignment.Kind.MATCH) matches++;
            else if(first<0) first=Math.min(cursor,expected.size()-1);
            if(s.expectedIndex()>=0)cursor++;
        }
        if(matches*2<Math.max(expected.size(),heard.size())) return unknown;
        if(first<0) return new RecitationReview(Result.MATCH,"");
        int left=0,right=verse.length(),at=starts.get(first);
        for(int i=0;i<verse.length();i++) if(boundary(verse.charAt(i))) {
            if(i<at)left=i+1;
            else {right=i+1;break;}
        }
        return new RecitationReview(Result.REVIEW,verse.substring(left,right).trim());
    }

    public static int interval(int previous,boolean remembered) {
        if(!remembered)return 0;
        int[] steps={1,3,7,14,30,60,90};
        for(int step:steps) if(step>previous)return step;
        return 90;
    }
    private RecitationReview() {throw new AssertionError();}
}
