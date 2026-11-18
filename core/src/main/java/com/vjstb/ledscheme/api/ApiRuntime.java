package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.service.AppModel;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Исполнитель операций внешнего API — общий для всех транспортов (HTTP, MCP, headless).
 *
 * <p><b>Поток модели.</b> {@link AppModel} рассчитан на вызовы из потока интерфейса (EDT): слушатели — Swing-панели,
 * отложенное сохранение — {@code javax.swing.Timer}. Поэтому доступ к модели выполняется на EDT (в headless-режиме
 * очередь событий AWT тоже есть). Если EDT занят дольше {@link #timeoutMs}, клиент получает 503, а ещё не начатая задача
 * помечается отменённой и не выполнится позже — иначе правка «прошла бы» после ответа об ошибке. Уже начатая операция
 * возвращает фактический результат: нельзя сообщить о тайм-ауте, а затем незаметно применить правку. {@link ApiWork}
 * обрабатывает отдельный снимок на потоке транспорта; тяжёлый рендер/экспорт не занимает EDT.
 *
 * <p><b>Правки.</b> Операция с правом WRITE выполняется внутри одного атомарного пакета AppModel: одна запись отмены с
 * подписью «API: …», одно сохранение, одно оповещение окна. При исключении восстанавливаются снимок и прежний стек
 * отмены, в том числе при заполненном лимите в 200 записей. Операция атомарна в пределах текущей сцены. Отмена в
 * приложении снимает только ТЕКУЩУЮ сцену (так устроен {@code AppModel.pushUndo}); операции, правящие другие сцены или
 * проект целиком, должны учитывать это сами (PLAN.md, фаза 2).
 *
 * <p><b>Ревизия.</b> Счётчик растёт при каждом оповещении модели — и от API, и от правок пользователя в окне. Клиент
 * передаёт {@code baseRevision}; правка при несовпадении получает 409 — как {@code baseRevision} облачных проектов.
 */
public final class ApiRuntime {

    /** Запись журнала вызовов (окно «Внешний API», {@code GET /api/v1/journal}). */
    public record JournalEntry(String at, String caller, String operation, int status, long millis, long revision,
                               String message) {
    }

    /** Итог вызова: результат операции и ревизия модели после неё. */
    public record Result(Object result, long revision) {
    }

    private static final int JOURNAL_LIMIT = 200;

    private final AppModel model;
    private final ApiRegistry registry;
    private final ApiSettings settings;
    private final AtomicLong revision = new AtomicLong(1);
    private final ApiActivity activity = new ApiActivity();
    private final Deque<JournalEntry> journal = new ArrayDeque<>();
    private final List<Consumer<JournalEntry>> journalListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Long>> revisionListeners = new CopyOnWriteArrayList<>();
    private volatile long timeoutMs = 120_000;

    public ApiRuntime(AppModel model, ApiRegistry registry) {
        this(model, registry, new ApiSettings());
    }

    public ApiRuntime(AppModel model, ApiRegistry registry, ApiSettings settings) {
        this.model = model;
        this.registry = registry;
        this.settings = settings;
        onModelThread(() -> {
            AppModel.Listener revisionChanged = () -> {
                long r = revision.incrementAndGet();
                for (Consumer<Long> l : revisionListeners) {
                    l.accept(r);
                }
            };
            model.addListener(revisionChanged);
            model.addLayoutListener(revisionChanged);
            return null;
        });
    }

    public AppModel model() {
        return model;
    }

    public ApiRegistry registry() {
        return registry;
    }

    public ApiSettings settings() { return settings; }

    public ApiActivity activity() { return activity; }

    public long revision() {
        return revision.get();
    }

    void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    /**
     * Выполнить операцию.
     *
     * @param baseRevision ревизия, от которой клиент строил правку; {@code null} — без проверки
     * @throws ApiException с HTTP-статусом и кодом (нет операции, нет права, конфликт ревизии, ошибка тела)
     */
    public Result invoke(ApiCaller caller, String operation, JsonNode params, Long baseRevision) {
        long started = System.nanoTime();
        ApiActivity.Ticket ticket = null;
        int status = 500;
        String errorCode = "internal_error";
        try {
            ApiOperation op = registry.require(operation);
            if (!caller.can(op.scope())) {
                throw new ApiException(403, "missing_scope",
                        "У токена «" + caller.name() + "» нет права «" + op.scope().id() + "» для операции " + op.name());
            }
            JsonNode p = params == null || params.isNull() ? ApiJson.MAPPER.createObjectNode() : params;
            if (!p.isObject()) {
                throw ApiException.badRequest("Параметры операции — JSON-объект");
            }
            // The addon bridge validates its richer nullable/nested schema before calling the provider.
            if (!op.independentState()) ApiSchemaValidator.validate(p, op.inputSchema(), "params");
            if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.AGENT_VISUALIZER)
                    && !operation.startsWith("agent.presence")) {
                ticket = activity.begin(caller, operation, op.title(), activityTarget(p));
            }
            ApiActivity.Ticket currentTicket = ticket;
            Result r;
            if (op.independentState()) {
                if (baseRevision != null) throw ApiException.badRequest(
                        "Операция надстройки использует собственную ревизию в params, не baseRevision модели");
                if (SwingUtilities.isEventDispatchThread()) throw new ApiException(503, "worker_required",
                        "Операцию надстройки нужно вызывать вне потока интерфейса");
                activity.phase(currentTicket, "RUNNING", null);
                r = new Result(call(op, new ApiContext(this, caller), p), revision.get());
            } else {
                r = onModelThread(() -> {
                    activity.phase(currentTicket, "RUNNING", resolvedActivityTarget(p));
                    Result result = execute(op, caller, p, baseRevision);
                    // Only small create results are inspected; never retain arbitrary input/output or exports.
                    if (operation.equals("screen.create") || operation.equals("screen.duplicate") || operation.equals("schema.node.create")) {
                        JsonNode node = ApiJson.MAPPER.valueToTree(result.result());
                        String id = activityId(node, "id");
                        ApiActivity.Target target = activityTarget(p);
                        if (id != null) activity.phase(currentTicket, "RUNNING", operation.startsWith("screen.")
                                ? new ApiActivity.Target(target.sceneId(), id, null, null)
                                : new ApiActivity.Target(target.sceneId(), target.screenId(), target.sheetId(), id));
                    }
                    return result;
                });
            }
            if (r.result() instanceof ApiWork work) {
                activity.phase(ticket, "COMPUTING", null);
                try { r = new Result(work.complete(), r.revision()); }
                catch (ApiException e) { throw e; }
                catch (Exception e) { throw new ApiException(500, "export_failed", e.getMessage()); }
            }
            status = 200; errorCode = null;
            record(caller, operation, 200, started, r.revision(), null);
            return r;
        } catch (ApiException e) {
            status = e.status(); errorCode = e.code();
            record(caller, operation, e.status(), started, revision.get(), e.getMessage());
            throw e;
        } finally {
            activity.finish(ticket, status, errorCode);
        }
    }

    public static ApiActivity.Target activityTarget(JsonNode p) {
        String screen = activityId(p, "screenId"), node = activityId(p, "nodeId");
        if (screen == null && p != null && p.path("screenIds").isArray() && !p.path("screenIds").isEmpty())
            screen = activityId(ApiJson.MAPPER.createObjectNode().set("id", p.path("screenIds").get(0)), "id");
        if (node == null) node = activityId(p, "fromNodeId");
        if (node == null && p != null && p.path("nodeIds").isArray() && !p.path("nodeIds").isEmpty())
            node = activityId(ApiJson.MAPPER.createObjectNode().set("id", p.path("nodeIds").get(0)), "id");
        return new ApiActivity.Target(activityId(p, "sceneId"), screen, activityId(p, "sheetId"), node);
    }

    /** Resolve a link's source node on the EDT before deletion; no selection or layout changes. */
    private ApiActivity.Target resolvedActivityTarget(JsonNode p) {
        ApiActivity.Target target = activityTarget(p);
        String edgeId = activityId(p, "edgeId");
        if (edgeId == null || target.nodeId() != null || target.sceneId() == null || target.sheetId() == null) return target;
        for (var project : model.getProjects()) for (var scene : project.getScenes()) {
            if (!scene.getId().equals(target.sceneId())) continue;
            for (var edge : model.schemaEdgesOfSheet(scene, target.sheetId())) if (edge.getId().equals(edgeId))
                return new ApiActivity.Target(target.sceneId(), target.screenId(), target.sheetId(), edge.getFromNodeId());
        }
        return target;
    }

    private static String activityId(JsonNode p, String key) {
        JsonNode n = p == null ? null : p.get(key);
        return n != null && n.isTextual() && !n.asText().isBlank() && n.asText().length() <= 128 ? n.asText() : null;
    }

    private Result execute(ApiOperation op, ApiCaller caller, JsonNode params, Long baseRevision) {
        ApiContext ctx = new ApiContext(this, caller);
        if (!op.mutating()) {
            return new Result(call(op, ctx, params), revision.get());
        }
        if (op.requiresRevision() && baseRevision == null) {
            throw new ApiException(400, "revision_required", "Для " + op.name() + " обязательна baseRevision из последнего чтения");
        }
        if (baseRevision != null && baseRevision != revision.get()) {
            throw ApiException.conflict("Проект изменился: ревизия " + revision.get() + ", правка строилась от "
                    + baseRevision + ". Перечитайте состояние и повторите");
        }
        if (op.sceneGuard()) {
            String sceneId = ApiJson.requireText(params, "sceneId");
            if (model.getCurrentScene() == null || !sceneId.equals(model.getCurrentScene().getId())) {
                throw new ApiException(409, "scene_not_current", "Сцена " + sceneId + " сейчас не выбрана"
                        + (model.getCurrentScene() == null ? "" : " (выбрана «" + model.getCurrentScene().getName() + "»)")
                        + " — вызовите scene.select и повторите");
            }
        }
        if (op.ownUndo()) {
            Object out = call(op, ctx, params);
            return new Result(out, revision.get());
        }
        List<com.vjstb.ledscheme.model.Screen> screens = op.undoScreens() == null ? List.of()
                : op.undoScreens().select(ctx, params);
        Object out = model.runAtomicBatch("API: " + op.title(), op.structural(), screens,
                op.prepare() == null ? null : () -> call(op.prepare(), ctx, params), () -> call(op, ctx, params));
        return new Result(out, revision.get());
    }

    private static Object call(ApiOperation op, ApiContext ctx, JsonNode params) {
        return call(op.handler(), ctx, params);
    }

    private static Object call(ApiOperation.Handler handler, ApiContext ctx, JsonNode params) {
        try {
            return handler.handle(ctx, params);
        } catch (ApiException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new ApiException(400, "invalid_argument", e.getMessage());
        } catch (IllegalStateException e) {
            throw new ApiException(409, "invalid_state", e.getMessage());
        } catch (Exception e) {
            throw new ApiException(500, "internal_error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Выполнить в потоке модели (EDT) и дождаться; уже на EDT — сразу. */
    <T> T onModelThread(Callable<T> body) {
        if (SwingUtilities.isEventDispatchThread()) {
            try {
                return body.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new ApiException(500, "internal_error", e.toString());
            }
        }
        CompletableFuture<T> f = new CompletableFuture<>();
        // One CAS owns the queued -> running/cancelled transition; a timeout cannot race the start of a write.
        AtomicInteger state = new AtomicInteger(); // 0 queued, 1 running, 2 cancelled
        SwingUtilities.invokeLater(() -> {
            if (!state.compareAndSet(0, 1)) {
                return;
            }
            try {
                f.complete(body.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return f.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (!state.compareAndSet(0, 2)) return awaitStarted(f);
            throw new ApiException(503, "model_busy",
                    "Приложение занято (открыто окно или идёт долгая операция) — повторите позже");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (!state.compareAndSet(0, 2)) return awaitStarted(f);
            throw new ApiException(503, "interrupted", "Вызов прерван");
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof ApiException ae) {
                throw ae;
            }
            if (c instanceof RuntimeException re) {
                throw re;
            }
            throw new ApiException(500, "internal_error", String.valueOf(c));
        }
    }

    private static <T> T awaitStarted(CompletableFuture<T> future) {
        try { return future.join(); }
        catch (CompletionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) throw re;
            throw new ApiException(500, "internal_error", String.valueOf(cause));
        }
    }

    // ---- журнал ----

    private void record(ApiCaller caller, String op, int status, long startedNanos, long rev, String message) {
        JournalEntry e = new JournalEntry(Instant.now().toString(), caller.name(), op, status,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos), rev, message);
        synchronized (journal) {
            journal.addFirst(e);
            while (journal.size() > JOURNAL_LIMIT) {
                journal.removeLast();
            }
        }
        for (Consumer<JournalEntry> l : journalListeners) {
            try { l.accept(e); } catch (RuntimeException ignored) { /* Optional observers cannot fail completed work. */ }
        }
    }

    /** Журнал вызовов, свежие сверху. */
    public List<JournalEntry> journal() {
        synchronized (journal) {
            return new ArrayList<>(journal);
        }
    }

    public void addJournalListener(Consumer<JournalEntry> l) {
        journalListeners.add(l);
    }

    public void removeJournalListener(Consumer<JournalEntry> l) {
        journalListeners.remove(l);
    }

    /** Подписка на смену ревизии (события SSE, вебхуки — фаза 5). Вызывается в потоке модели. */
    public void addRevisionListener(Consumer<Long> l) {
        revisionListeners.add(l);
    }
}
