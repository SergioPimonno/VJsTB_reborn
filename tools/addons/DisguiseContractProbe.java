import com.vjstb.ledscheme.devicedisguise.DisguiseContract;
import com.vjstb.ledscheme.devicedisguise.DisguiseHealthDecoder;
import java.nio.file.*;
import java.math.BigDecimal;

/** Packaged decoder + provided host, no test classes or hardware requests. */
public final class DisguiseContractProbe {
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Synthetic fixture path required");
        DisguiseContract.requireHealthRead("GET",DisguiseContract.HEALTH,0);
        var result=DisguiseHealthDecoder.decode(200,Files.readAllBytes(Path.of(args[0])));
        if(!result.status().success() || result.machines().size()!=1) throw new AssertionError("Envelope");
        var machine=result.machines().getFirst();
        if(!BigDecimal.ZERO.equals(machine.averageFPS().value()) || !new BigDecimal("0.5").equals(machine.videoDroppedFrames().value())) throw new AssertionError("Numbers");
        if(machine.machine().uid().equals(machine.runningAsMachine().uid())) throw new AssertionError("Identity merge");
        if(!machine.states().values().get(1).severity().value().equals("ok") || machine.states().values().get(1).severity().quality()!=DisguiseHealthDecoder.Quality.UNKNOWN) throw new AssertionError("Severity alias");
        if(DisguiseHealthDecoder.decode(503,Files.readAllBytes(Path.of(args[0]))).status().success()) throw new AssertionError("HTTP ignored");
        System.out.println("{\"packagedContractPassed\":true,\"uidSeparation\":true,\"zeroAndFloatPreserved\":true,\"unknownSeverityPreserved\":true,\"httpFailureRejected\":true,\"hardwareRequests\":0}");
    }
}
