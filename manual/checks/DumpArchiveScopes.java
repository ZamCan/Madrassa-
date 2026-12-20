import com.zamcan.madrassa.backup.ArchiveScope;
public final class DumpArchiveScopes {
    public static void main(String[] args) {
        for (String table:ArchiveScope.TABLES) System.out.println(table+"\t"+ArchiveScope.forTable(table));
        try { ArchiveScope.forTable("credentials; DROP TABLE madrassas"); throw new AssertionError("Unknown table accepted"); }
        catch (IllegalArgumentException expected) { }
    }
}
