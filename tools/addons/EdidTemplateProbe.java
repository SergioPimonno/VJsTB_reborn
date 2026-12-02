import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceedid.EdidFiles;
import com.vjstb.ledscheme.edidui.EdidTemplateStore;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import java.nio.file.*;
import java.util.*;

/** Execute against the JARs unpacked by the host-only package probe. No UI, network, or user-library access. */
public final class EdidTemplateProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        Path run = Path.of(args[0]); Files.createDirectories(run);
        var source = EdidFiles.read(Path.of(args[1]));
        var author = new EdidTemplateStore(run.resolve("author"));
        var metadata = new Metadata("Synthetic 1080p60 — не устройство", Scope.TEAM, "Fixture team", "ABC", "Fixture", "Synthetic input",
                "1920x1080p60", "fixture-1", Origin.SYNTHETIC, "Repository synthetic fixture", Claim.UNVERIFIED, "");
        var saved = author.save(metadata, source); Path portable = run.resolve("portable" + EXTENSION); author.exportFile(saved.id(), portable);
        var receiver = new EdidTemplateStore(run.resolve("receiver")); var imported = receiver.importFile(portable);
        require(Arrays.equals(source.bytes(), imported.document().bytes()), "EDID round-trip failed");
        require(imported.metadata().equals(metadata) && imported.id().equals(saved.id()), "Provenance or ID changed");
        require(imported.metadata().claim() == Claim.UNVERIFIED, "Import upgraded verification");
        try { receiver.importFile(portable); throw new AssertionError("Duplicate replaced"); } catch (FileAlreadyExistsException expected) { }
        var catalog = receiver.list(); require(catalog.entries().size() == 1 && catalog.problems().isEmpty(), "Catalog mismatch");
        Map<String, Object> report = Map.of("byteExactRoundTrip", true, "provenancePreserved", true, "duplicatePreserved", true,
                "sha256", imported.sha256(), "declaredClaim", imported.metadata().claim(), "declaredScope", imported.metadata().scope(),
                "hardwareVerified", false, "cloudSync", false, "templateBytes", Files.size(portable));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
