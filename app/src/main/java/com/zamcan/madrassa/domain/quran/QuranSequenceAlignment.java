package com.zamcan.madrassa.domain.quran;
import java.util.*;
/** Aligns recognized tokens to a trusted expected sequence; not an acoustic classifier. */
public final class QuranSequenceAlignment {
 public enum Kind { MATCH, MISSING, EXTRA, SUBSTITUTE }
 public record Step(Kind kind, int expectedIndex, int observedIndex) {}
 public static List<Step> align(List<String> expected,List<String> observed) {
  Objects.requireNonNull(expected); Objects.requireNonNull(observed);
  int n=expected.size(),m=observed.size();
  if(n>512||m>512) throw new IllegalArgumentException("Use bounded recitation windows");
  int[][] d=new int[n+1][m+1];
  for(int i=0;i<=n;i++)d[i][0]=i;
  for(int j=0;j<=m;j++)d[0][j]=j;
  for(int i=1;i<=n;i++)for(int j=1;j<=m;j++)
   d[i][j]=Math.min(d[i-1][j-1]+(expected.get(i-1).equals(observed.get(j-1))?0:1),Math.min(d[i-1][j]+1,d[i][j-1]+1));
  List<Step> out=new ArrayList<>();
  int i=n,j=m;
  while(i>0||j>0){
   if(i>0&&j>0&&expected.get(i-1).equals(observed.get(j-1))&&d[i][j]==d[i-1][j-1]){out.add(new Step(Kind.MATCH,--i,--j));}
   else if(i>0&&j>0&&d[i][j]==d[i-1][j-1]+1){out.add(new Step(Kind.SUBSTITUTE,--i,--j));}
   else if(i>0&&d[i][j]==d[i-1][j]+1){out.add(new Step(Kind.MISSING,--i,-1));}
   else {out.add(new Step(Kind.EXTRA,-1,--j));}
  }
  Collections.reverse(out);return Collections.unmodifiableList(out);
 }
 private QuranSequenceAlignment(){}
}
