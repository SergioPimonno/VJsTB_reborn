package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.api.ops.CoreOps;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Фоновый рендер/экспорт API (2026-11-17) не должен удерживать EDT, читать изменяющуюся живую модель
 * или выдавать новую ревизию для картинки старого снимка. Ошибка фоновой работы не является правкой
 * проекта и не должна добавлять шаг отмены. Все данные и настройки здесь синтетические, в {@code @TempDir}.
 *
 * <p>Заодно проверяется граница тайм-аута: запрос, оставшийся в очереди EDT, отменяется без поздней записи;
 * уже начавшаяся правка возвращает свой настоящий результат. Latch фиксирует порядок событий без sleep,
 * ожидания ограничены, окна и HTTP-сервер не создаются.
 */
class ApiBackgroundWorkTest {

    @TempDir
    Path dir;

    private AppModel model;
    private Screen screen;
    private CabinetType cabinet;
    private ApiRegistry registry;
    private ApiRuntime runtime;
    private final ApiCaller caller = new ApiCaller("background-test", "test",
            EnumSet.of(ApiScope.READ, ApiScope.WRITE, ApiScope.EXPORT));

    private record View(String projectId, String sceneId, String screenId, String screenName,
                        double x, double y, String cabinetTypeName, int canvases) {
    }

    private record State(View view, String selectedScreenId, List<String> undoLabels, long revision) {
    }

    @BeforeEach
    void setUp() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            cabinet = new CabinetType();
            cabinet.setName("Synthetic cabinet");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("Synthetic project"));
            model.selectScene(model.addScene("Synthetic scene"));
            screen = model.addScreen("Original screen", cabinet.getId(), 2, 3, 10, 20);
            model.selectScreen(screen);
            model.addCanvas("Original canvas", 1920, 1080);
            model.updateScreenPosition(screen, 50, 60); // непустая история, которую нельзя потерять
        });
        registry = new ApiRegistry();
        CoreOps.register(registry);
        runtime = new ApiRuntime(model, registry, new ApiSettings(dir.resolve("api-config.json").toFile()));
    }

    @Test
    void preparesOnEdtAndCompletesOnTheInvokingTransportThread() {
        Thread transport = Thread.currentThread();
        assertFalse(SwingUtilities.isEventDispatchThread());
        State before = state();
        registry.register(ApiOperation.op("test.backgroundRead", ApiScope.READ)
                .title("Фоновое чтение").description("Проверка потоков снимка")
                .handler((ctx, params) -> {
                    assertTrue(SwingUtilities.isEventDispatchThread(), "снимок готовится на EDT");
                    AppModel detached = ctx.model().snapshotForScene(ctx.model().getCurrentScene());
                    return (ApiWork) () -> {
                        assertFalse(SwingUtilities.isEventDispatchThread(), "тяжёлая работа уходит с EDT");
                        assertSame(transport, Thread.currentThread(), "complete исполняет вызывающий поток");
                        return view(detached);
                    };
                }));

        ApiRuntime.Result result = invoke("test.backgroundRead");

        assertEquals(before.view(), result.result());
        assertEquals(before.revision(), result.revision());
        assertEquals(before, state(), "чтение не меняет проект, выбор, ревизию и историю отмены");
    }

    @Test
    void pendingWorkLeavesEdtAvailableAndReturnsTheSnapshotRevisionAfterConcurrentEdits() throws Exception {
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch finishWork = new CountDownLatch(1);
        AtomicLong snapshotRevision = new AtomicLong();
        State before = state();
        registry.register(ApiOperation.op("test.slowExport", ApiScope.EXPORT)
                .title("Фоновый экспорт").description("Снимок переживает конкурентную правку")
                .handler((ctx, params) -> {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    AppModel detached = ctx.model().snapshotForScene(ctx.model().getCurrentScene());
                    snapshotRevision.set(ctx.runtime().revision());
                    return (ApiWork) () -> {
                        workStarted.countDown();
                        await(finishWork);
                        return view(detached); // читаем копию ПОСЛЕ изменения живой сцены и библиотеки
                    };
                }));

        ExecutorService transport = transportExecutor();
        try {
            CompletableFuture<ApiRuntime.Result> pending = CompletableFuture.supplyAsync(
                    () -> invoke("test.slowExport"), transport);
            assertTrue(workStarted.await(5, TimeUnit.SECONDS), "complete должен начаться");
            CompletableFuture<Void> edited = onEdt(() -> {
                screen.setName("Changed in live model");
                cabinet.setName("Changed library type");
                model.updateScreenPosition(screen, 700, 900);
                model.addCanvas("Concurrent canvas", 1280, 720);
            });
            edited.get(5, TimeUnit.SECONDS); // завершение правки доказывает, что тяжёлая работа не держит EDT
            assertFalse(pending.isDone(), "экспорт ещё удерживается latch");
            long liveRevision = runtime.revision();
            assertTrue(liveRevision > snapshotRevision.get());

            finishWork.countDown();
            ApiRuntime.Result result = pending.get(5, TimeUnit.SECONDS);

            assertEquals(before.view(), result.result(), "геометрия, библиотека и канвасы остались в снимке");
            assertEquals(snapshotRevision.get(), result.revision(), "ответ описывает ревизию снимка");
            assertTrue(result.revision() < runtime.revision());
            assertEquals(liveRevision, runtime.revision(), "сам экспорт не двигает ревизию");
            assertEquals(before.undoLabels().size() + 2, state().undoLabels().size(),
                    "новые шаги относятся только к двум живым правкам");
            ApiRuntime.JournalEntry entry = runtime.journal().get(0);
            assertEquals("test.slowExport", entry.operation());
            assertEquals(200, entry.status());
            assertEquals(snapshotRevision.get(), entry.revision());
        } finally {
            finishWork.countDown();
            stop(transport);
        }
    }

    @Test
    void checkedWorkFailureBecomesAnExportErrorWithoutChangingTheLiveModelOrUndo() throws Exception {
        State before = state();
        String workspaceBefore = Files.readString(dir.resolve("workspace.json"));
        String libraryBefore = Files.readString(dir.resolve("library.json"));
        registry.register(ApiOperation.op("test.failedExport", ApiScope.EXPORT)
                .title("Ошибка экспорта").description("Ошибка после обработки независимого снимка")
                .handler((ctx, params) -> {
                    AppModel detached = ctx.model().snapshotForScene(ctx.model().getCurrentScene());
                    return (ApiWork) () -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());
                        Screen copy = detached.getCurrentScene().getScreens().getFirst();
                        copy.setPosXMm(9999);
                        detached.typeOf(copy).setName("Modified only in failed work");
                        throw new IOException("Synthetic output failure");
                    };
                }));

        ApiException error = assertThrows(ApiException.class, () -> invoke("test.failedExport"));

        assertEquals(500, error.status());
        assertEquals("export_failed", error.code());
        assertEquals("Synthetic output failure", error.getMessage());
        assertEquals(before, state());
        assertEquals(workspaceBefore, Files.readString(dir.resolve("workspace.json")));
        assertEquals(libraryBefore, Files.readString(dir.resolve("library.json")));
        assertEquals(500, runtime.journal().get(0).status());
        assertEquals("Synthetic output failure", runtime.journal().get(0).message());
    }

    @Test
    void anApiErrorFromBackgroundWorkKeepsItsStatusAndCodeWithoutAddingUndo() {
        State before = state();
        ApiException expected = new ApiException(409, "render_unavailable", "Synthetic renderer unavailable");
        registry.register(ApiOperation.op("test.rejectedExport", ApiScope.EXPORT)
                .title("Недоступный рендер").description("Прикладная ошибка фоновой работы")
                .handler((ctx, params) -> (ApiWork) () -> {
                    throw expected;
                }));

        ApiException error = assertThrows(ApiException.class, () -> invoke("test.rejectedExport"));

        assertSame(expected, error);
        assertEquals(409, error.status());
        assertEquals("render_unavailable", error.code());
        assertEquals(before, state());
        assertEquals(409, runtime.journal().get(0).status());
    }

    @Test
    void aTimedOutQueuedWriteIsCancelledAndNeverRunsWhenEdtBecomesAvailable() throws Exception {
        CountDownLatch edtBlocked = new CountDownLatch(1);
        CountDownLatch releaseEdt = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        State before = state();
        registry.register(ApiOperation.op("test.queuedWrite", ApiScope.WRITE)
                .title("Отложенная правка").description("Отменённый запрос не выполняется позже")
                .handler((ctx, params) -> {
                    writes.incrementAndGet();
                    return ctx.model().addCanvas("Must not appear", 100, 50).getId();
                }));
        CompletableFuture<Void> blocker = onEdt(() -> {
            edtBlocked.countDown();
            await(releaseEdt);
        });
        try {
            assertTrue(edtBlocked.await(5, TimeUnit.SECONDS));
            runtime.setTimeoutMs(50);
            ApiException error = assertThrows(ApiException.class, () -> invoke("test.queuedWrite"));
            assertEquals(503, error.status());
            assertEquals("model_busy", error.code());
        } finally {
            runtime.setTimeoutMs(120_000);
            releaseEdt.countDown();
        }
        blocker.get(5, TimeUnit.SECONDS);
        onEdt(() -> { }).get(5, TimeUnit.SECONDS); // очередь прошла и через отменённый запрос
        assertEquals(0, writes.get());
        assertEquals(before, state(), "после 503 нет ни поздней записи, ни лишнего undo");
    }

    @Test
    void aStartedWriteReturnsItsActualResultEvenWhenItOutlastsTheQueueTimeout() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finishWrite = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        State before = state();
        registry.register(ApiOperation.op("test.startedWrite", ApiScope.WRITE)
                .title("Начатая правка").description("Тайм-аут не превращает начатую правку в ложную ошибку")
                .handler((ctx, params) -> {
                    started.countDown();
                    await(finishWrite);
                    writes.incrementAndGet();
                    return ctx.model().addCanvas("Completed once", 100, 50).getId();
                }));
        ExecutorService transport = transportExecutor();
        try {
            runtime.setTimeoutMs(250);
            CompletableFuture<ApiRuntime.Result> pending = CompletableFuture.supplyAsync(
                    () -> invoke("test.startedWrite"), transport);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            // Ждём дольше тайм-аута runtime: ответ ещё не готов, а не завершён ложным model_busy.
            assertThrows(TimeoutException.class, () -> pending.get(750, TimeUnit.MILLISECONDS));
            finishWrite.countDown();
            ApiRuntime.Result result = pending.get(5, TimeUnit.SECONDS);
            assertTrue(result.result() instanceof String);
            String canvasId = (String) result.result();
            assertFalse(canvasId.isBlank());
            runtime.setTimeoutMs(120_000);
            assertTrue(runtime.onModelThread(() -> model.getCurrentScene().getCanvases().stream()
                    .anyMatch(c -> c.getId().equals(canvasId))));
            assertEquals(1, writes.get());
            State after = state();
            assertEquals(before.view().canvases() + 1, after.view().canvases());
            assertEquals(before.undoLabels().size() + 1, after.undoLabels().size());
            assertTrue(result.revision() > before.revision());
            assertEquals(result.revision(), runtime.revision());
            assertEquals(200, runtime.journal().get(0).status());
        } finally {
            runtime.setTimeoutMs(120_000);
            finishWrite.countDown();
            stop(transport);
        }
    }

    private ApiRuntime.Result invoke(String operation) {
        return runtime.invoke(caller, operation, null, null);
    }

    private State state() {
        return runtime.onModelThread(() -> new State(view(model), model.getCurrentScreen().getId(),
                List.copyOf(model.undoLabels()), runtime.revision()));
    }

    private static View view(AppModel model) {
        Screen screen = model.getCurrentScene().getScreens().getFirst();
        return new View(model.getCurrentProject().getId(), model.getCurrentScene().getId(), screen.getId(),
                screen.getName(), screen.getPosXMm(), screen.getPosYMm(), model.typeOf(screen).getName(),
                model.getCurrentScene().getCanvases().size());
    }

    private static CompletableFuture<Void> onEdt(Runnable action) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable e) {
                done.completeExceptionally(e);
            }
        });
        return done;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("Test latch was not released");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Test wait interrupted", e);
        }
    }

    private static ExecutorService transportExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "api-background-work-test");
            thread.setDaemon(true);
            return thread;
        });
    }

    private static void stop(ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS), "тестовый transport должен завершиться");
        }
    }
}
