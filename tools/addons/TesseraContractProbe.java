import com.vjstb.ledscheme.devicetessera.TesseraContract;
import com.vjstb.ledscheme.devicetessera.TesseraDecoder;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.Field.*;
import static com.vjstb.ledscheme.devicetessera.TesseraDecoder.*;
import java.nio.charset.StandardCharsets;

/** Run against packaged research JAR + provided host, no test classes or hardware. */
public final class TesseraContractProbe {
    public static void main(String[] args) {
        var boot = TesseraContract.identity();
        var type = TesseraDecoder.decode(boot.requireRead("GET", PROCESSOR_TYPE.target(), 0), 200,
                "{\"processor-type\":\"sx40\"}".getBytes(StandardCharsets.UTF_8));
        var software = TesseraDecoder.decode(boot.requireRead("GET", SOFTWARE.target(), 0), 200,
                "{\"software-version\":\"3.5.2\"}".getBytes(StandardCharsets.UTF_8));
        var profile = TesseraContract.forProfile((String) type.value(), (String) software.value());
        var fan = TesseraDecoder.decode(profile.requireRead("GET", CASE_ONE_ACTIVE.target(), 0), 200,
                "{\"status\":false}".getBytes(StandardCharsets.UTF_8));
        if (fan.quality() != Quality.OBSERVED || !Boolean.FALSE.equals(fan.value())) throw new AssertionError("false");
        try { profile.requireRead("GET", CASE_ONE_ACTIVE.target() + "?set=1", 0); throw new AssertionError("write"); }
        catch (IllegalArgumentException expected) { }
        var denied = TesseraDecoder.decode(CPU_C, 403, "{\"response-code\":\"Access denied\"}".getBytes(StandardCharsets.UTF_8));
        if (denied.protocolError() != ProtocolError.ACCESS_DENIED || denied.value() != null) throw new AssertionError("denied");
        System.out.println("{\"packagedContractPassed\":true,\"profile\":\"sx40/3.5.2\",\"writeRejected\":true,\"falsePreserved\":true,\"accessDeniedPreserved\":true,\"hardwareRequests\":0}");
    }
}
