package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;
import static org.junit.jupiter.api.Assertions.*;

class BindingStoreTest {
    @TempDir Path temporary;
    private static ProjectReadView.DeviceReference ref(String kind, String id) {
        return new ProjectReadView.DeviceReference(kind, id, "same-linked-node", "controller", null, "sheet", "Same name", "CONTROLLER",
                List.of(new ProjectReadView.PortGroup("led", null, null, "RJ45", "OUT", "LED_DATA", 16)),
                List.of(new ProjectReadView.NetworkBinding("nic", "management", "192.168.1.12", null, null, List.of(), true)));
    }
    private static ProjectReadView.Snapshot snapshot(String project, String scene, long generation, ProjectReadView.DeviceReference... refs) {
        return new ProjectReadView.Snapshot(new ProjectReadView.Context("session", generation), 1,
                new AddonHost.ProjectContext(project, "Project", scene, "Scene"), List.of(), Arrays.asList(refs));
    }
    private static Binding binding(ProjectReadView.DeviceReference ref, String id) { return new Binding(Reference.of(ref), id, "fixture-adapter"); }
    private static Document bind(BindingStore store, ProjectReadView.Snapshot snapshot, long revision, Binding binding) throws IOException {
        return store.bind(snapshot, snapshot.context(), revision, binding);
    }
    private static Path file(Path root) throws IOException {
        try (var files = Files.list(root)) { return files.filter(p -> p.toString().endsWith(".bindings.json")).findFirst().orElseThrow(); }
    }

    @Test void constructionAndAbsentReadsHaveNoFilesystemEffects() throws Exception {
        Path absent = temporary.resolve("absent"); var store = new BindingStore(absent);
        assertEquals(Document.empty(new Scope("p", "s")), store.read(new Scope("p", "s")));
        assertFalse(Files.exists(absent));
    }
    @Test void explicitBindingSurvivesRestartWithoutCopyingAddressesOrProjectObjects() throws Exception {
        Path root = temporary.resolve("bindings"); var store = new BindingStore(root);
        var source = ref("schemaNode", "node-1"); var current = snapshot("p", "s", 1, source);
        var bound = bind(store, current, 0, binding(source, "local:one"));
        assertEquals(bound, new BindingStore(root).read(new Scope("p", "s")));
        assertEquals("local:one", resolve(current, bound).rows().getFirst().binding().deviceId());
        assertEquals(1, bound.revision());
        String data = Files.readString(file(root));
        assertFalse(data.contains("192.168.1.12")); assertFalse(data.contains("Same name")); assertFalse(data.contains("session"));
        assertThrows(UnsupportedOperationException.class, () -> bound.bindings().clear());
    }
    @Test void equalNamesIpsAndLinkedNodesNeverCreateOrMergeBindings() throws Exception {
        var a = ref("schemaNode", "same-id"); var b = ref("networkPlacement", "same-id");
        var current = snapshot("p", "s", 1, a, b); var store = new BindingStore(temporary);
        var document = bind(store, current, 0, binding(a, "local:a"));
        var rows = resolve(current, document).rows(); assertNotNull(rows.get(0).binding()); assertNull(rows.get(1).binding());
        document = bind(store, current, 1, binding(b, "local:b"));
        assertEquals(List.of("local:a", "local:b"), resolve(current, document).rows().stream().map(r -> r.binding().deviceId()).toList());
        // The user may explicitly associate both representations with one physical identity.
        document = bind(store, current, 2, binding(b, "local:a"));
        assertEquals(List.of("local:a", "local:a"), resolve(current, document).rows().stream().map(r -> r.binding().deviceId()).toList());
    }
    @Test void scopesAndAbaGenerationsRejectWrongContextBeforeCreatingFiles() throws Exception {
        Path root = temporary.resolve("context"); var store = new BindingStore(root); var source = ref("schemaNode", "n");
        var before = snapshot("p", "s", 1, source); var returned = snapshot("p", "s", 3, source);
        assertEquals("context_changed", assertThrows(AddonException.class,
                () -> store.bind(returned, before.context(), 0, binding(source, "device"))).code());
        assertFalse(Files.exists(root));
        var document = bind(store, returned, 0, binding(source, "device"));
        assertThrows(AddonException.class, () -> resolve(snapshot("other", "s", 3, source), document));
        assertThrows(AddonException.class, () -> resolve(snapshot("p", "other", 3, source), document));
        assertTrue(store.read(new Scope("other", "s")).bindings().isEmpty());
        assertEquals(document, store.read(new Scope("p", "s")));
    }
    @Test void sourceRemovalIsVisibleAndDoesNotDeleteOrRetargetSavedBinding() throws Exception {
        var source = ref("schemaNode", "old"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        var document = bind(store, current, 0, binding(source, "device"));
        var next = snapshot("p", "s", 1, ref("schemaNode", "new"));
        var resolution = resolve(next, document);
        assertNull(resolution.rows().getFirst().binding()); assertEquals(document.bindings(), resolution.missingReferences());
        assertEquals(document, store.read(new Scope("p", "s")));
        var removed = store.unbind(next, next.context(), 1, Reference.of(source));
        assertTrue(removed.bindings().isEmpty()); assertEquals(2, removed.revision());
    }
    @Test void missingAndDuplicateSourceIdsCannotBeBound() throws Exception {
        var source = ref("schemaNode", "same"); var current = snapshot("p", "s", 1, source, source); var store = new BindingStore(temporary);
        assertEquals("ambiguous_reference", assertThrows(AddonException.class, () -> bind(store, current, 0, binding(source, "device"))).code());
        var resolution = resolve(current, new Document(2, new Scope("p", "s"), 1, List.of(binding(source, "old-device"))));
        assertTrue(resolution.rows().stream().allMatch(row -> row.ambiguous() && row.binding() == null));
        assertEquals("reference_missing", assertThrows(AddonException.class,
                () -> bind(store, snapshot("p", "s", 1), 0, binding(source, "device"))).code());
    }
    @Test void concurrentEditorMustRefreshInsteadOfOverwriting() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source);
        var first = new BindingStore(temporary); var second = new BindingStore(temporary);
        assertEquals(0, second.read(new Scope("p", "s")).revision());
        var saved = bind(first, current, 0, binding(source, "first"));
        assertEquals("binding_changed", assertThrows(AddonException.class, () -> bind(second, current, 0, binding(source, "second"))).code());
        assertEquals(saved, first.read(new Scope("p", "s")));
        var updated = bind(second, current, 1, binding(source, "second")); assertEquals(2, updated.revision());
    }
    @Test void competingWriterLockReturnsBusyWithoutReplacingData() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        var document = bind(store, current, 0, binding(source, "first"));
        try (var channel = FileChannel.open(temporary.resolve(".bindings.lock"), StandardOpenOption.WRITE); var lock = channel.lock()) {
            assertEquals("binding_busy", assertThrows(AddonException.class, () -> bind(store, current, 1, binding(source, "second"))).code());
        }
        assertEquals(document, store.read(new Scope("p", "s")));
    }
    @Test void corruptUnknownAndDuplicateJsonArePreservedOnAttemptedWrite() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        bind(store, current, 0, binding(source, "first")); Path path = file(temporary); String valid = Files.readString(path);
        for (String invalid : List.of("{bad", valid.replace("\"schemaVersion\" : 2", "\"schemaVersion\" : 3"),
                valid.replaceFirst("\\{", "{\"unexpected\":true,"), valid.replaceFirst("\\{", "{\"schemaVersion\":1,"),
                valid.replace("\"revision\" : 1,", ""), valid.replace("\"revision\" : 1", "\"revision\" : null"),
                valid + "{}", " ".repeat(2_000_001))) {
            Files.writeString(path, invalid);
            assertThrows(IOException.class, () -> store.read(new Scope("p", "s")));
            assertThrows(IOException.class, () -> bind(store, current, 1, binding(source, "replacement")));
            assertEquals(invalid, Files.readString(path));
        }
    }
    @Test void adapterConflictDoesNotAlterExistingFile() throws Exception {
        var a = ref("schemaNode", "a"); var b = ref("schemaNode", "b"); var current = snapshot("p", "s", 1, a, b);
        var store = new BindingStore(temporary); var original = bind(store, current, 0, binding(a, "same-device"));
        assertEquals("adapter_conflict", assertThrows(AddonException.class,
                () -> bind(store, current, 1, new Binding(Reference.of(b), "same-device", "different-adapter"))).code());
        assertEquals(original, store.read(new Scope("p", "s")));
    }
    @Test void idsCannotEscapeDirectoryAndScopeTupleDoesNotCollide() throws Exception {
        Path root = temporary.resolve("bindings"); var store = new BindingStore(root); var source = ref("schemaNode", "../reference");
        var a = snapshot("../p", "s/x", 1, source); var b = snapshot("../p/s", "x", 1, source);
        bind(store, a, 0, binding(source, "first")); bind(store, b, 0, binding(source, "second"));
        assertEquals("first", store.read(Scope.of(a)).bindings().getFirst().deviceId());
        assertEquals("second", store.read(Scope.of(b)).bindings().getFirst().deviceId());
        try (var files = Files.list(root)) { assertEquals(2, files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.bindings\\.json")).count()); }
    }
    @Test void noProjectAndInvalidIdentityAreRejected() {
        assertEquals("project_required", assertThrows(AddonException.class, () -> Scope.of(snapshot(null, null, 1))).code());
        assertThrows(AddonException.class, () -> new Binding(new Reference("schemaNode", "n"), "", "fixture-adapter"));
        assertThrows(AddonException.class, () -> new Binding(new Reference("schemaNode", "n"), "device", "../adapter"));
        var a = newLocalDeviceId(); var b = newLocalDeviceId(); assertNotEquals(a, b); assertTrue(a.startsWith("local:"));
    }
    @Test void legacyVersionOneIsReadWithoutRewritingAndOnlyExplicitWriteUpgrades() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        bind(store, current, 0, binding(source, "device")); var path = file(temporary);
        String old = "{\"schemaVersion\":1,\"scope\":{\"projectId\":\"p\",\"sceneId\":\"s\"},\"revision\":7,\"bindings\":[{\"reference\":{\"sourceKind\":\"schemaNode\",\"sourceId\":\"n\"},\"deviceId\":\"device\",\"adapterId\":\"fixture-adapter\"}]}";
        Files.writeString(path, old); var loaded = store.read(new Scope("p", "s"));
        assertEquals(2, loaded.schemaVersion()); assertEquals(7, loaded.revision()); assertTrue(loaded.bindings().getFirst().ports().isEmpty());
        assertEquals(old, Files.readString(path));
        bind(store, current, 7, loaded.bindings().getFirst()); assertEquals(8, store.read(new Scope("p", "s")).revision());
        assertTrue(Files.readString(path).contains("\"schemaVersion\" : 2"));
        try (var files = Files.list(temporary)) { assertEquals(old, Files.readString(files.filter(p -> p.toString().endsWith(".bak")).findFirst().orElseThrow())); }
    }
    @Test void explicitPortMappingPersistsAndRejectsDuplicateSlotsAndRoles() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        var link = new PortLink("led", 1, "led-1", "LED_DATA", "LED_DATA");
        var mapped = new Binding(Reference.of(source), "device", "fixture-adapter", List.of(link));
        bind(store, current, 0, mapped); assertEquals(mapped, store.read(new Scope("p", "s")).bindings().getFirst());
        assertThrows(AddonException.class, () -> new Binding(Reference.of(source), "device", "fixture-adapter", List.of(link, new PortLink("led", 1, "other", "LED_DATA", "LED_DATA"))));
        var wrong = new Binding(Reference.of(source), "device", "fixture-adapter", List.of(new PortLink("led", 1, "control", "LED_DATA", "CONTROL")));
        assertEquals("port_role_mismatch", assertThrows(AddonException.class, () -> bind(store, current, 1, wrong)).code());
        assertEquals(mapped, store.read(new Scope("p", "s")).bindings().getFirst());
    }
    @Test void removedRenumberedOrChangedGroupsDoNotAcceptOldMappings() throws Exception {
        var source = ref("schemaNode", "n"); var current = snapshot("p", "s", 1, source); var store = new BindingStore(temporary);
        for (var link : List.of(new PortLink("missing", 1, "led-1", "LED_DATA", "LED_DATA"), new PortLink("led", 17, "led-1", "LED_DATA", "LED_DATA"),
                new PortLink("led", 1, "led-1", "CONTROL", "CONTROL"))) {
            var bad = new Binding(Reference.of(source), "device", "fixture-adapter", List.of(link));
            assertEquals("port_changed", assertThrows(AddonException.class, () -> bind(store, current, 0, bad)).code());
        }
        assertEquals(0, store.read(new Scope("p", "s")).revision());
    }
}
