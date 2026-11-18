package com.vjstb.ledscheme.api;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Cursor activity must reflect unfinished calls, tolerate concurrency and expire reported thinking.
 * Tests use only synthetic models; they never start GUI windows or talk to the engineer's running application. */
class ApiActivityTest {
    @TempDir Path dir;
    final ApiCaller caller = new ApiCaller("Agent", "private-record-id", EnumSet.allOf(ApiScope.class));
    ApiRuntime runtime(ApiRegistry registry) { return new ApiRuntime(new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())), registry); }
    @Test void reportsExpireWithoutInventingActivityAndDoNotExposeCredentialIdentity() {
        AtomicLong clock = new AtomicLong(); ApiActivity activity = new ApiActivity(clock::get);
        activity.report(caller, "THINKING", "Проверяю ограничения экрана", null, ApiActivity.Target.NONE, 90);
        assertFalse(activity.snapshot().getFirst().signal().stale());
        assertNull(activity.snapshot().getFirst().current());
        clock.set(TimeUnit.SECONDS.toNanos(91));
        assertTrue(activity.snapshot().getFirst().signal().stale());
        String json = ApiJson.MAPPER.valueToTree(activity.snapshot()).toString();
        assertFalse(json.contains(caller.tokenId())); assertFalse(json.contains("tokenId"));
        activity.report(caller, "DONE", "Проверка закончена", 100, ApiActivity.Target.NONE, 10);
        clock.addAndGet(TimeUnit.SECONDS.toNanos(60));
        assertFalse(activity.snapshot().getFirst().signal().stale(), "terminal state is not an expired connection claim");
    }
    @Test void readScopedReportsArePrivateEphemeralAndDoNotChangeRevisionUndoOrSelection() {
        ApiRuntime runtime = runtime(ExternalApi.defaultRegistry());
        ApiCaller a = new ApiCaller("Same name", "a", EnumSet.of(ApiScope.READ));
        ApiCaller b = new ApiCaller("Same name", "b", EnumSet.of(ApiScope.READ));
        long revision = runtime.revision(); int undo = runtime.model().undoDepth();
        var p = ApiJson.MAPPER.createObjectNode().put("state", "WORKING").put("summary", "Сверяю ТЗ").put("percent", 20);
        runtime.invoke(a, "agent.presence", p, null); runtime.invoke(b, "agent.presence", p, null);
        assertEquals(2, runtime.activity().snapshot().size());
        assertNotEquals(runtime.activity().snapshot(a).getFirst().id(), runtime.activity().snapshot(b).getFirst().id());
        var result = ApiJson.MAPPER.valueToTree(runtime.invoke(a, "agent.presence.get", null, null).result());
        assertEquals(1, result.size()); assertEquals(20, result.get(0).path("signal").path("percent").asInt());
        assertNull(runtime.activity().snapshot(a).getFirst().current());
        assertNull(runtime.activity().snapshot(a).getFirst().last());
        assertEquals(revision, runtime.revision()); assertEquals(undo, runtime.model().undoDepth()); assertNull(runtime.model().getCurrentProject());
        assertEquals(400, assertThrows(ApiException.class, () -> runtime.invoke(a, "agent.presence", p.deepCopy().put("ttlSeconds", 1), null)).status());
        assertEquals(400, assertThrows(ApiException.class, () -> runtime.invoke(a, "agent.presence", p.deepCopy().put("percent", Long.MAX_VALUE), null)).status());
        assertEquals(400, assertThrows(ApiException.class, () -> runtime.invoke(a, "agent.presence", p.deepCopy().put("summary", "bad\nline"), null)).status());
        assertEquals(20, runtime.activity().snapshot(a).getFirst().signal().percent());
    }
    @Test void parallelDetachedWorkIsVisibleBeforeJournalAndRetainsBothRunningCalls() throws Exception {
        CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
        ApiRegistry registry = new ApiRegistry();
        registry.register(ApiOperation.op("test.long", ApiScope.READ).title("Расчёт").description("fixture")
                .handler((c, p) -> (ApiWork) () -> { entered.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); return Map.of("done", true); }));
        ApiRuntime runtime = runtime(registry);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> a = executor.submit(() -> runtime.invoke(caller, "test.long", null, null));
            Future<?> b = executor.submit(() -> runtime.invoke(caller, "test.long", null, null));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var snapshot = runtime.activity().snapshot();
                assertEquals(1, snapshot.size()); assertEquals(2, snapshot.getFirst().activeCalls());
                assertEquals("COMPUTING", snapshot.getFirst().current().phase()); assertTrue(runtime.journal().isEmpty());
            } finally { release.countDown(); }
            a.get(5, TimeUnit.SECONDS); b.get(5, TimeUnit.SECONDS);
        }
        assertEquals(0, runtime.activity().snapshot().getFirst().activeCalls());
        assertEquals("SUCCEEDED", runtime.activity().snapshot().getFirst().last().phase()); assertEquals(2, runtime.journal().size());
    }
    @Test void queuedTimeoutRemovesCursorAndNeverRunsTheCancelledTask() throws Exception {
        AtomicInteger executions = new AtomicInteger(); ApiRegistry registry = new ApiRegistry();
        registry.register(ApiOperation.op("test.queued", ApiScope.READ).title("Очередь").description("fixture")
                .handler((c, p) -> executions.incrementAndGet()));
        ApiRuntime runtime = runtime(registry); runtime.setTimeoutMs(40);
        CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1), queued = new CountDownLatch(1);
        runtime.activity().addListener(() -> { if (runtime.activity().snapshot().stream().anyMatch(a -> a.current() != null && a.current().phase().equals("QUEUED"))) queued.countDown(); });
        SwingUtilities.invokeLater(() -> { blocked.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<ApiException> result = executor.submit(() -> assertThrows(ApiException.class, () -> runtime.invoke(caller, "test.queued", null, null)));
            try {
                assertTrue(queued.await(5, TimeUnit.SECONDS)); assertEquals(503, result.get(5, TimeUnit.SECONDS).status());
                assertNull(runtime.activity().snapshot().getFirst().current());
                assertEquals("model_busy", runtime.activity().snapshot().getFirst().last().errorCode());
            } finally { release.countDown(); }
        }
        SwingUtilities.invokeAndWait(() -> { }); assertEquals(0, executions.get());
    }
    @Test void failuresAndBrokenObserversDoNotLeaveGhostCursorsOrChangeSuccessfulResults() {
        ApiRegistry registry = new ApiRegistry();
        registry.register(ApiOperation.op("test.ok", ApiScope.READ).title("OK").description("fixture").handler((c, p) -> "ok"));
        registry.register(ApiOperation.op("test.conflict", ApiScope.READ).title("Conflict").description("fixture").handler((c, p) -> { throw ApiException.conflict("expected"); }));
        registry.register(ApiOperation.op("test.fail", ApiScope.READ).title("Fail").description("fixture").handler((c, p) -> { throw new AssertionError("fixture"); }));
        ApiRuntime runtime = runtime(registry);
        runtime.activity().addListener(() -> { throw new IllegalStateException("broken optional observer"); });
        runtime.addJournalListener(e -> { throw new IllegalStateException("broken optional journal observer"); });
        assertEquals("ok", runtime.invoke(caller, "test.ok", null, null).result());
        assertThrows(ApiException.class, () -> runtime.invoke(caller, "test.conflict", null, null));
        assertEquals("REJECTED", runtime.activity().snapshot().getFirst().last().phase());
        assertThrows(ApiException.class, () -> runtime.invoke(caller, "test.fail", null, null));
        assertEquals("FAILED", runtime.activity().snapshot().getFirst().last().phase());
        assertNull(runtime.activity().snapshot().getFirst().current());
    }
    @Test void memoryIsBoundedAndNewVisualizationCannotDelayFullCapacityWork() {
        ApiActivity activity = new ApiActivity();
        for (int i = 0; i < 80; i++) activity.report(new ApiCaller("Agent " + i, "a" + i, Set.of(ApiScope.READ)), "WAITING", "Жду", null, ApiActivity.Target.NONE, 90);
        assertEquals(64, activity.snapshot().size());
        activity = new ApiActivity();
        for (int i = 0; i < 64; i++) assertNotNull(activity.begin(new ApiCaller("Agent " + i, "b" + i, Set.of(ApiScope.READ)), "test.work", "Work", ApiActivity.Target.NONE));
        assertNull(activity.begin(caller, "test.work", "Work", ApiActivity.Target.NONE));
        assertEquals(64, activity.snapshot().size());
    }
    @Test void createdNodesAndEdgesResolveRealTargetsWithoutKeepingOtherParameters() {
        ApiRuntime runtime = runtime(ExternalApi.defaultRegistry());
        runtime.onModelThread(() -> { var m = runtime.model(); m.selectProject(m.addProject("P")); m.selectScene(m.addScene("S")); return null; });
        var model = runtime.model(); String scene = model.getCurrentScene().getId();
        String sheet = model.currentSchemaSheet(com.vjstb.ledscheme.model.SchemaMode.SIGNAL).getId();
        var p = ApiJson.MAPPER.createObjectNode().put("sceneId", scene).put("sheetId", sheet).put("type", "SERVER")
                .put("label", "Private project title").put("x", 10).put("y", 20);
        var created = ApiJson.MAPPER.valueToTree(runtime.invoke(caller, "schema.node.create", p, runtime.revision()).result());
        String id = created.path("id").asText();
        assertEquals(id, runtime.activity().snapshot().getFirst().last().target().nodeId());
        assertFalse(ApiJson.MAPPER.valueToTree(runtime.activity().snapshot()).toString().contains("Private project title"));
        String second = ApiJson.MAPPER.valueToTree(runtime.invoke(caller, "schema.node.create", p.deepCopy().put("x", 300), runtime.revision()).result()).path("id").asText();
        var link = ApiJson.MAPPER.createObjectNode().put("sceneId", scene).put("sheetId", sheet).put("fromNodeId", id).put("toNodeId", second);
        String edge = ApiJson.MAPPER.valueToTree(runtime.invoke(caller, "schema.edge.create", link, runtime.revision()).result()).path("id").asText();
        var update = ApiJson.MAPPER.createObjectNode().put("sceneId", scene).put("sheetId", sheet).put("edgeId", edge).put("color", 0x123456);
        runtime.invoke(caller, "schema.edge.update", update, runtime.revision());
        assertEquals(id, runtime.activity().snapshot().getFirst().last().target().nodeId());
        assertEquals(sheet, runtime.activity().snapshot().getFirst().last().target().sheetId());
    }

}
