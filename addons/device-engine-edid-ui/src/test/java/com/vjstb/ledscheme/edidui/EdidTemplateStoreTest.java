package com.vjstb.ledscheme.edidui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.deviceedid.EdidReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import static org.junit.jupiter.api.Assertions.*;

class EdidTemplateStoreTest {
    @TempDir Path temp;
    static final ObjectMapper JSON = new ObjectMapper();
    static Metadata metadata() { return new Metadata("Synthetic 1080p60", Scope.PERSONAL, "Test author", "ABC", "Fixture",
            "HDMI input", "1920x1080p60", "fixture-1", Origin.SYNTHETIC, "synthetic-1080p60.hex; not a device capture", Claim.UNVERIFIED, ""); }
    EdidReader.Document document() throws Exception {
        try (var stream = getClass().getResourceAsStream("/synthetic-1080p60.hex")) { return EdidReader.readHex(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII)); }
    }
    EdidTemplateStore store() { return new EdidTemplateStore(temp.resolve("library")); }
    Path exported() throws Exception {
        var store = store(); var item = store.save(metadata(), document()); Path file = temp.resolve("portable" + EXTENSION); store.exportFile(item.id(), file); return file;
    }
    ObjectNode node(Path file) throws Exception { return (ObjectNode) JSON.readTree(file.toFile()); }
    void write(Path file, ObjectNode node) throws Exception { JSON.writeValue(file.toFile(), node); }

    @Test void absentLibraryHasNoFilesystemSideEffects() throws Exception {
        var store = store(); assertTrue(store.list().entries().isEmpty()); assertFalse(Files.exists(temp.resolve("library")));
    }
    @Test void savedTemplateRetainsProvenanceAndExactBytesAcrossInstances() throws Exception {
        var original = document(); var saved = store().save(metadata(), original); var loaded = store().load(saved.id());
        assertArrayEquals(original.bytes(), loaded.document().bytes()); assertEquals(saved.metadata(), loaded.metadata());
        assertEquals(saved.createdAt(), loaded.createdAt()); assertEquals(64, loaded.sha256().length());
        var catalog = store().list(); assertEquals(1, catalog.entries().size()); assertTrue(catalog.problems().isEmpty());
        assertEquals(Claim.UNVERIFIED, catalog.entries().getFirst().metadata().claim());
        assertThrows(UnsupportedOperationException.class, () -> catalog.entries().clear());
    }
    @Test void exportImportPreservesIdentityWithoutOverwritingDuplicates() throws Exception {
        Path file = exported(); var original = readFile(file); var receiver = new EdidTemplateStore(temp.resolve("receiver"));
        var imported = receiver.importFile(file); assertEquals(original.id(), imported.id()); assertEquals(original.metadata(), imported.metadata());
        assertArrayEquals(original.document().bytes(), imported.document().bytes());
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> receiver.importFile(file));
        byte[] before = Files.readAllBytes(file);
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> receiver.exportFile(imported.id(), file));
        assertArrayEquals(before, Files.readAllBytes(file));
        try (var files = Files.list(temp.resolve("receiver"))) { assertEquals(1, files.count()); }
    }
    @Test void damagedUnknownExtensionSurvivesWithoutBecomingVerified() throws Exception {
        byte[] raw = java.util.Arrays.copyOf(document().bytes(), 256); raw[126] = 1; raw[127]--; raw[128] = 0x7f; raw[150] = 1;
        var original = EdidReader.read(raw); assertFalse(original.checksPassed());
        var item = store().save(metadata(), original); var loaded = store().load(item.id());
        assertArrayEquals(raw, loaded.document().bytes()); assertFalse(loaded.document().checksPassed());
        assertEquals(Claim.UNVERIFIED, loaded.metadata().claim());
    }
    @Test void changingPayloadOrDigestIsRejected() throws Exception {
        Path file = exported(); ObjectNode data = node(file);
        data.put("sha256", "0".repeat(64)); write(file, data); assertThrows(IOException.class, () -> readFile(file));
        data.put("edidBase64", "invalid$"); write(file, data); assertThrows(IOException.class, () -> readFile(file));
    }
    @Test void hashDoesNotAuthenticateMetadataOrImportedClaims() throws Exception {
        Path file = exported(); ObjectNode data = node(file);
        ((ObjectNode) data.get("metadata")).put("ownerLabel", "Different declared author"); write(file, data);
        var imported = new EdidTemplateStore(temp.resolve("receiver")).importFile(file);
        assertEquals("Different declared author", imported.metadata().ownerLabel());
        assertEquals(Claim.UNVERIFIED, imported.metadata().claim()); // Digest protects EDID bytes, never authorship.
    }
    @Test void corruptEntryDoesNotHideHealthyEntries() throws Exception {
        var store = store(); var good = store.save(metadata(), document());
        Path bad = temp.resolve("library/broken" + EXTENSION); Files.writeString(bad, "not JSON");
        var catalog = store.list(); assertEquals(List.of(good.id()), catalog.entries().stream().map(Summary::id).toList());
        assertEquals(1, catalog.problems().size()); assertEquals(bad.getFileName().toString(), catalog.problems().getFirst().file());
        assertEquals("not JSON", Files.readString(bad));
    }
    @Test void wrongStoredFilenameIsReportedAndNotLoadedUnderOtherId() throws Exception {
        var store = store(); var good = store.save(metadata(), document());
        String other = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        Files.move(temp.resolve("library/" + good.id() + EXTENSION), temp.resolve("library/" + other + EXTENSION));
        assertTrue(store.list().entries().isEmpty()); assertEquals(1, store.list().problems().size());
        assertThrows(IOException.class, () -> store.load(other));
    }
    @Test void rejectsTraversalUnknownSchemaAndMissingMetadata() throws Exception {
        var store = store(); assertThrows(IllegalArgumentException.class, () -> store.load("../../source"));
        Path file = exported(); var data = node(file); data.put("schemaVersion", 2); write(file, data);
        assertThrows(IOException.class, () -> readFile(file)); data.put("schemaVersion", 1); data.remove("metadata"); write(file, data);
        assertThrows(IOException.class, () -> readFile(file));
    }
    @Test void rejectsDuplicateUnknownAndTrailingJsonFields() throws Exception {
        Path file = exported(); String original = Files.readString(file);
        Files.writeString(file, original.replaceFirst("\\{", "{\"schemaVersion\":1,")); assertThrows(IOException.class, () -> readFile(file));
        Files.writeString(file, original + " {}"); assertThrows(IOException.class, () -> readFile(file));
        var data = (ObjectNode) JSON.readTree(original); data.put("unexpected", true); write(file, data); assertThrows(IOException.class, () -> readFile(file));
    }
    @Test void rejectsOversizeFilesAndEmbeddedPayload() throws Exception {
        Path file = temp.resolve("large" + EXTENSION); Files.write(file, new byte[MAX_FILE_BYTES + 1]);
        assertThrows(IOException.class, () -> readFile(file));
        Path valid = exported(); var data = node(valid); data.put("edidBase64", Base64.getEncoder().encodeToString(new byte[EdidReader.MAX_BYTES + 128])); write(valid, data);
        assertThrows(IOException.class, () -> readFile(valid));
    }
    @Test void rejectsUnsupportedEnumAndOverlongMetadata() throws Exception {
        Path file = exported(); var data = node(file); ((ObjectNode) data.get("metadata")).put("claim", "VERIFIED_AUTOMATICALLY"); write(file, data);
        assertThrows(IOException.class, () -> readFile(file));
        ((ObjectNode) data.get("metadata")).put("claim", "UNVERIFIED").put("source", "x".repeat(2049)); write(file, data);
        assertThrows(IOException.class, () -> readFile(file));
    }
    @Test void rejectsFractionalSchemaAndOrdinalEnum() throws Exception {
        Path file = exported(); var data = node(file); data.put("schemaVersion", 1.5); write(file, data);
        assertThrows(IOException.class, () -> readFile(file)); data.put("schemaVersion", 1);
        ((ObjectNode) data.get("metadata")).put("claim", 0); write(file, data); assertThrows(IOException.class, () -> readFile(file));
    }
    @Test void nontrivialClaimsNeedEvidenceAndCoherentOrigin() {
        assertThrows(IllegalArgumentException.class, () -> new Metadata("T", Scope.TEAM, "Team", "ABC", "Model", "HDMI", "Mode", "Firmware",
                Origin.CAPTURED, "capture.bin", Claim.VERIFIED_HARDWARE, ""));
        assertThrows(IllegalArgumentException.class, () -> new Metadata("T", Scope.TEAM, "Team", "ABC", "Model", "HDMI", "Mode", "Firmware",
                Origin.SYNTHETIC, "fixture", Claim.VERIFIED_HARDWARE, "claimed"));
        assertDoesNotThrow(() -> new Metadata("T", Scope.TEAM, "Team", "ABC", "Model", "HDMI", "Mode", "Firmware",
                Origin.OFFICIAL_DOCUMENT, "vendor document revision/page", Claim.OFFICIAL_DOCUMENT, "declared reference; not authenticated"));
    }
    @Test void concurrentImportNeverReplacesAnotherWriter() throws Exception {
        Path file = exported(); var receiver = new EdidTemplateStore(temp.resolve("receiver"));
        Callable<Boolean> work = () -> { try { receiver.importFile(file); return true; } catch (java.nio.file.FileAlreadyExistsException expected) { return false; } };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = executor.invokeAll(List.of(work, work)); int successes = 0; for (var result : results) if (result.get()) successes++;
            assertEquals(1, successes);
        }
        assertEquals(1, receiver.list().entries().size());
    }
    @Test void boundedCatalogReportsFullWithoutSilentlyDroppingEntries() throws Exception {
        Path root = Files.createDirectories(temp.resolve("full")); var store = new EdidTemplateStore(root);
        for (int i = 0; i < MAX_ENTRIES; i++) Files.writeString(root.resolve(i + EXTENSION), "{}");
        assertThrows(IOException.class, () -> store.save(metadata(), document()));
        Files.writeString(root.resolve("overflow" + EXTENSION), "{}"); assertThrows(IOException.class, store::list);
    }
}
