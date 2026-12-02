import com.vjstb.ledscheme.devicecoexadapter.CoexAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation;
import com.vjstb.ledscheme.devicesnmp.SnmpGetClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.snmp4j.smi.SMIConstants;

/** Packaged-classpath probe with synthetic data only. Real UDP coverage belongs to CoexLoopbackTest. */
public class CoexAdapterProbe {
    public static void main(String[] args) throws Exception {
        var responses = new LinkedHashMap<String, SnmpGetClient.Value>();
        responses.put(CoexAdapterFactory.OID_VERSION, string("fixture-mib-1"));
        responses.put(CoexAdapterFactory.MODEL, string("MX40 Pro"));
        responses.put(CoexAdapterFactory.FIRMWARE, string("V1.5.0"));
        responses.put(CoexAdapterFactory.SERIAL, string("synthetic-serial"));
        responses.put(CoexAdapterFactory.SLOT_COUNT, number("1", false));
        responses.put(CoexAdapterFactory.SLOT_LINK, number("0", true));
        String out = "1.3.6.1.4.1.319.10.10.30.5.1";
        responses.put(out + ".1", number("1", false)); responses.put(out + ".2", number("0", false));
        responses.put(out + ".3", number("18446744073709551615", true));
        responses.put(out + ".4.1.1", number("12", false)); responses.put(out + ".4.1.3.1", number("0", false));
        responses.put(out + ".4.1.3.2", number("0", false)); responses.put(out + ".4.1.3.3", number("1", false));
        var gets = new AtomicInteger(); var closes = new AtomicInteger();
        var factory = new CoexAdapterFactory(new CoexAdapterFactory.Configuration("fixture:probe", "MX40 Pro", "V1.5.0", "fixture-mib-1", "synthetic-serial", true),
                allowed -> new CoexAdapterFactory.Client() {
                    public Map<String, SnmpGetClient.Value> get(List<String> oids) {
                        if (!allowed.containsAll(oids) || oids.size() > 32) throw new AssertionError("Outside GET boundary");
                        gets.incrementAndGet(); var result = new LinkedHashMap<String, SnmpGetClient.Value>();
                        for (String oid : oids) result.put(oid, responses.get(oid)); return result;
                    }
                    public void close() { closes.incrementAndGet(); }
                });
        if (gets.get() != 0) throw new AssertionError("Eager request");
        try (var adapter = factory.connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            if (!"down".equals(sample.fields().get("slot.1.port.1.link").value())
                    || !"unknown".equals(sample.fields().get("slot.1.port.1.backupReady").quality())) throw new AssertionError("Incorrect decode");
            int before = gets.get(); responses.put(CoexAdapterFactory.FIRMWARE, string("other-version"));
            var gated = adapter.poll(new Cancellation());
            if (!Boolean.FALSE.equals(gated.fields().get("qualification.telemetryAllowed").value())
                    || gets.get() != before + 1 || gated.fields().containsKey("slot.1.port.1.link")) throw new AssertionError("Identity gate bypassed");
        }
        if (closes.get() != 1) throw new AssertionError("Client not closed");
        System.out.println("{\"packagedBridgePassed\":true,\"identityGate\":true,\"unsigned64\":true,\"hardwareVerified\":false}");
    }
    static SnmpGetClient.Value string(String value) { return new SnmpGetClient.Value(SMIConstants.SYNTAX_OCTET_STRING, value, ""); }
    static SnmpGetClient.Value number(String value, boolean counter) { return new SnmpGetClient.Value(counter ? SMIConstants.SYNTAX_COUNTER64 : SMIConstants.SYNTAX_INTEGER, value, ""); }
}
