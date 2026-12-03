import com.vjstb.ledscheme.addon.PackageDescriptor;
import java.nio.file.*;
import java.util.zip.ZipFile;

/** Run separately against an old/current host JAR; no installation or optional class loading. */
public final class SignalHostCompatibilityProbe {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[1]); Files.createDirectory(output);
        Path descriptor = output.resolve("package.json");
        try (var zip = new ZipFile(args[0]); var in = zip.getInputStream(zip.getEntry("package.json"))) { Files.copy(in, descriptor); }
        var parsed = PackageDescriptor.read(descriptor);
        if (!parsed.host().requiredCapabilities().contains("project-signal-topology.v1")) throw new AssertionError("Missing topology requirement");
        boolean rejected = false;
        try { parsed.checkHost(); } catch (IllegalArgumentException ex) {
            if (!ex.getMessage().equals("Missing host capability: signal-inspector")) throw ex;
            rejected = true;
        }
        if (rejected != Boolean.parseBoolean(args[2])) throw new AssertionError("Unexpected capability result");
        String report = "{\"missingCapabilityRejected\":" + rejected + ",\"expected\":true,\"installationChanged\":false}";
        Files.writeString(output.resolve("verification.json"), report + "\n"); System.out.println(report);
    }
}
