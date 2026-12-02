import com.vjstb.ledscheme.devicecoex.CoexDecoder;
import java.util.Map;

/** Exercises the built research JAR, without an app, network, or vendor SDK. */
class CoexDecoderProbe {
    public static void main(String[] args) {
        String oid = "1.3.6.1.4.1.319.10.10.30.5.1";
        var readings = CoexDecoder.decode(1, Map.of(oid + ".1", "64", oid + ".3", "9223372036854775809",
                oid + ".4.1.3.2", "0", oid + ".4.1.3.3", "1"));
        check(readings.get("slot.1.port.1.link").value().equals("down"), "first bit");
        check(readings.get("slot.1.port.2.link").value().equals("up"), "neighbor bit");
        check(readings.get("slot.1.port.64.link").value().equals("down"), "high bit");
        check(readings.get("slot.1.port.1.backupOperatingState").value().equals("normal"), "documented backup severity");
        var ready = readings.get("slot.1.port.1.backupReady");
        check(ready.value() == null && ready.quality() == CoexDecoder.Quality.UNKNOWN, "no invented readiness");
        var missing = CoexDecoder.decode(1, Map.of(oid + ".1", "1")).get("slot.1.port.1.link");
        check(missing.value() == null && missing.quality() == CoexDecoder.Quality.UNKNOWN, "no false green on missing data");
        System.out.println("{\"synthetic\":true,\"packagedJarProbePassed\":true,\"port1\":\"down\",\"port2\":\"up\",\"port64\":\"down\",\"backupReady\":null,\"networkUsed\":false}");
    }
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
}
