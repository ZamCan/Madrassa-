import com.zamcan.madrassa.backup.BackupCipher;
import com.zamcan.madrassa.domain.quran.RecitationQueue;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;

public final class MediaAndBackupChecks {
    private static int passed;
    private static void check(boolean condition,String reason) { if (!condition) throw new AssertionError(reason); ++passed; }
    private static void rejects(Runnable action,String reason) { try { action.run(); } catch (IllegalArgumentException expected) { ++passed; return; } throw new AssertionError(reason); }
    public static void main(String[] args) throws Exception {
        int[] starts={0,7,293}, counts={7,286,200};
        RecitationQueue verses=new RecitationQueue(starts,counts,6,false,true);
        check(verses.advance(false) && verses.index()==7 && verses.chapter()==1,"Ayah boundary skips nothing");
        check(verses.previous() && verses.index()==6,"Previous ayah crosses boundary");
        RecitationQueue chapters=new RecitationQueue(starts,counts,100,true,true);
        check(chapters.index()==7,"Chapter recording starts at chapter boundary");
        check(chapters.advance(false) && chapters.index()==293,"Recording advances a full chapter");
        check(!chapters.advance(false) && chapters.index()==293,"Last chapter stops without wrapping");
        check(chapters.previous() && chapters.index()==7,"Previous chapter");
        RecitationQueue single=new RecitationQueue(starts,counts,0,false,false);
        check(!single.advance(false) && single.index()==0,"Single ayah does not autoplay");
        check(single.advance(true) && single.index()==1,"Explicit next works in single mode");
        RecitationQueue last=new RecitationQueue(starts,counts,492,false,true);
        check(!last.advance(false) && last.index()==492,"Corpus end never increments out of bounds");
        RecitationQueue first=new RecitationQueue(starts,counts,0,true,true);
        check(!first.previous(),"No previous before corpus");
        counts[0]=99; starts[0]=3;
        check(first.advance(false) && first.index()==7,"Queue owns immutable boundaries");
        rejects(() -> new RecitationQueue(new int[]{0,2},new int[]{3,4},0,false,true),"Corrupt chapter metadata rejected");
        rejects(() -> new RecitationQueue(new int[]{0},new int[]{7},7,false,true),"Invalid ayah rejected");
        byte[] plain="School records · مدرستي · بيانات صحيحة".getBytes(StandardCharsets.UTF_8);
        char[] password="Madrassa backup passphrase 2026".toCharArray();
        byte[] packet=BackupCipher.encrypt(plain,password);
        check(Arrays.equals(plain,BackupCipher.decrypt(packet,password)),"Unicode backup round trip");
        check(!Arrays.equals(packet,BackupCipher.encrypt(plain,password)),"Independent random salt and nonce");
        boolean wrong=false; try { BackupCipher.decrypt(packet,"incorrect secret passphrase".toCharArray()); } catch (java.security.GeneralSecurityException expected) { wrong=true; }
        check(wrong,"Wrong key rejected");
        byte[] tampered=packet.clone(); tampered[tampered.length-1]^=1;
        boolean changed=false; try { BackupCipher.decrypt(tampered,password); } catch (java.security.GeneralSecurityException expected) { changed=true; }
        check(changed,"Ciphertext tampering rejected");
        byte[] header=packet.clone(); header[9]^=1;
        boolean badHeader=false; try { BackupCipher.decrypt(header,password); } catch (java.security.GeneralSecurityException expected) { badHeader=true; }
        check(badHeader,"Header/salt tampering rejected");
        boolean shortFile=false; try { BackupCipher.decrypt(Arrays.copyOf(packet,20),password); } catch (java.security.GeneralSecurityException expected) { shortFile=true; }
        check(shortFile,"Truncated packet rejected");
        boolean weak=false; try { BackupCipher.encrypt(plain,"short".toCharArray()); } catch (java.security.GeneralSecurityException expected) { weak=true; }
        check(weak,"Short passphrase rejected");
        Arrays.fill(password,'\0');
        System.out.println(passed+" media/backup checks passed.");
    }
}
