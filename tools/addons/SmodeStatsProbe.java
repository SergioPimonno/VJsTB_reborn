import com.vjstb.ledscheme.devicesmode.SmodeStats;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;

/** Fixture execution from the packaged library. No network or Smode instance. */
public final class SmodeStatsProbe {
    public static void main(String[] args)throws Exception {
        if(!SmodeStats.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        var sample=SmodeStats.decode(200,"{\"fps\":59.94,\"vram\":4,\"vramMax\":8}".getBytes(StandardCharsets.UTF_8));
        if(!new BigDecimal("59.94").equals(sample.fps().value())||sample.vramRaw().unit()!=null||sample.vramPercent().value().compareTo(new BigDecimal("50"))!=0)throw new AssertionError("Stats projection");
        var empty=SmodeStats.decode(200,"{}".getBytes(StandardCharsets.UTF_8));if(empty.fps().value()!=null||empty.vramPercent().value()!=null)throw new AssertionError("Invented zero");
        System.out.println("{\"packagedStatsPassed\":true,\"fps\":59.94,\"vramUnitUnknown\":true,\"locallyDerivedPercent\":50,\"missingIsUnknown\":true,\"networkRequests\":0}");
    }
}
