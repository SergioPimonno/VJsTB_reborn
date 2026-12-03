import com.vjstb.ledscheme.devicelightact.LightActSystem;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;

/** Execute the packaged pure contract against fixtures; no LightAct or socket. */
public final class LightActSystemProbe {
    private static byte[] reply(String raw){return ("{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":"+raw+"}").getBytes(StandardCharsets.UTF_8);}
    public static void main(String[] args)throws Exception {
        if(!LightActSystem.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        var hello=LightActSystem.hello(3,reply("{\"apiVersion\":1,\"supportedApiVersions\":[1],\"lightactVersion\":\"4.18.0\",\"sessionId\":\"fixture-session\"}"));
        if(hello.apiVersion()!=1||!hello.sessionId().equals("fixture-session"))throw new AssertionError("Negotiation");
        var stats=LightActSystem.performance(3,reply("{\"fps\":59.94,\"frameTimeMs\":17,\"ramUsedMb\":512.4}"));
        if(stats.get(LightActSystem.Field.FPS).value().compareTo(new BigDecimal("59.94"))!=0||stats.get(LightActSystem.Field.FRAME_TIME).value().compareTo(new BigDecimal("17"))!=0)throw new AssertionError("Independent metrics");
        if(stats.get(LightActSystem.Field.PEAK_PROCESS_RAM).value()!=null||stats.get(LightActSystem.Field.PROCESS_RAM).unit()!=null)throw new AssertionError("Invented value / RAM conversion");
        LightActSystem.ping(3,reply("{}"));
        System.out.println("{\"packagedSystemPassed\":true,\"apiVersion\":1,\"fps\":59.94,\"frameTimeMs\":17,\"missingIsUnknown\":true,\"ramNotConvertedToBytes\":true,\"networkRequests\":0}");
    }
}
