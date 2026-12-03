import com.vjstb.ledscheme.devicepixelhue.PixelhueData;
import java.nio.charset.StandardCharsets;

/** Execute packaged data projection only, no HTTP envelope, authentication or socket. */
public final class PixelhueDataProbe {
    public static void main(String[] args)throws Exception {
        if(!PixelhueData.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        var inputs=PixelhueData.interfacesData("{\"totalCount\":1,\"list\":[{\"interfaceId\":100,\"state\":11}]}".getBytes(StandardCharsets.UTF_8));
        if(inputs.entries().getFirst().signal()!=PixelhueData.Signal.UNSTABLE||!inputs.countMatches())throw new AssertionError("Signal projection");
        String backup="{\"sourceBackup\":{\"enable\":1,\"backup\":[{\"id\":0,\"primarySourceId\":100,\"primarySourceType\":2,\"backupSourceId\":200,\"backupSourceType\":2,\"usingSourceId\":200,\"usingSourceType\":2}]}}";
        if(PixelhueData.backupsData(backup.getBytes(StandardCharsets.UTF_8)).entries().getFirst().selection()!=PixelhueData.Selection.BACKUP)throw new AssertionError("Backup pair");
        if(PixelhueData.backupsData(backup.replace("\"usingSourceType\":2","\"usingSourceType\":3").getBytes(StandardCharsets.UTF_8)).entries().getFirst().selection()!=PixelhueData.Selection.OTHER)throw new AssertionError("Type correlation");
        System.out.println("{\"packagedDataPassed\":true,\"unstableSignalPreserved\":true,\"selectedBackupByIdAndType\":true,\"wrongTypeNotBackup\":true,\"networkRequests\":0}");
    }
}
