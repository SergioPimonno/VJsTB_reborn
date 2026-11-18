package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.model.Screen;
import java.util.List;

/**
 * Одна операция внешнего API. Реестр ({@link ApiRegistry}) — единственный источник правды: из него строятся
 * {@code /capabilities} и список инструментов MCP, поэтому описание и схема входа обязательны и должны быть
 * понятны ИИ-агенту без чтения кода. Создаётся построителем: {@code ApiOperation.op("scene.list", ApiScope.READ)…}.
 *
 * @param name         стабильное имя вида {@code group.action} ({@code scene.list}, {@code screen.create})
 * @param title        короткая подпись по-русски; у правок она же — подпись шага отмены «API: title»
 * @param description  что делает операция, что возвращает, чем ограничена
 * @param scope        требуемое право токена
 * @param module       id модуля {@code Modules} или {@code null} — базовый комплект; операция выключенного модуля не видна
 * @param experimental результат не подтверждён на реальном оборудовании/программе (например, {@code .scr} с картами)
 * @param ownUndo      правка сама работает со стеком отмены/выбором (отмена, выбор сцены) — рантайм НЕ оборачивает её
 *                     в {@code runBatch} (иначе появилась бы лишняя запись «API: …»)
 * @param sceneGuard   правка сцены: обязателен параметр {@code sceneId}, равный текущей сцене (решение 2026-11-16:
 *                     отмена приложения снимает только текущую сцену) — иначе 409 {@code scene_not_current}
 * @param structural   снимок отмены — структурный (список экранов и групп): создание/удаление экранов
 * @param undoScreens  какие экраны снять целиком для отмены (правка не выбранного в окне экрана); {@code null} — нет
 * @param prepare      шаг после снимка, внутри атомарного пакета (например, временно выбрать экран); {@code null} — нет
 * @param independentState отдельное хранилище надстройки: вызов вне EDT, без ревизии/транзакции/отмены сцены
 * @param inputSchema  JSON Schema объекта параметров ({@code {"type":"object",…}})
 * @param handler      тело; выполняется в потоке модели (EDT), правки — внутри одного атомарного пакета;
 *                     возвращённый {@link ApiWork} выполняется отдельно на вызывающем потоке
 */
public record ApiOperation(String name, String title, String description, ApiScope scope, String module,
                           boolean experimental, boolean ownUndo, boolean sceneGuard, boolean structural, boolean requiresRevision,
                           boolean independentState,
                           ScreensSelector undoScreens, Handler prepare, JsonNode inputSchema, Handler handler) {

    /** Тело операции. Возвращаемый объект сериализуется Jackson'ом в поле {@code result}. */
    @FunctionalInterface
    public interface Handler {
        Object handle(ApiContext ctx, JsonNode params) throws Exception;
    }

    /** Экраны, которые правка меняет (их содержимое попадёт в снимок отмены). */
    @FunctionalInterface
    public interface ScreensSelector {
        List<Screen> select(ApiContext ctx, JsonNode params);
    }

    public boolean mutating() {
        return scope == ApiScope.WRITE;
    }

    public static Builder op(String name, ApiScope scope) {
        return new Builder(name, scope);
    }

    /** Построитель операции; {@link #handler} завершает описание. */
    public static final class Builder {
        private final String name;
        private final ApiScope scope;
        private String title;
        private String description;
        private String module;
        private boolean experimental;
        private boolean ownUndo;
        private boolean sceneGuard;
        private boolean structural;
        private boolean requiresRevision;
        private boolean independentState;
        private ScreensSelector undoScreens;
        private Handler prepare;
        private JsonNode schema = ApiJson.noParams();

        private Builder(String name, ApiScope scope) {
            this.name = name;
            this.scope = scope;
        }

        public Builder title(String title) {
            this.title = title;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder module(String module) {
            this.module = module;
            return this;
        }

        public Builder experimental() {
            this.experimental = true;
            return this;
        }

        public Builder ownUndo() {
            this.ownUndo = true;
            return this;
        }

        /** Правка текущей сцены: в схеме должен быть обязательный {@code sceneId}. */
        public Builder sceneGuard() {
            this.sceneGuard = true;
            return this;
        }

        public Builder structural() {
            this.structural = true;
            return this;
        }

        /** Required for indexed mutable collections: a stale index must never address a different object. */
        public Builder requiresRevision() {
            this.requiresRevision = true;
            return this;
        }

        /** The addon owns concurrency/idempotency and storage; no model transaction or scene undo is created. */
        public Builder independentState() {
            this.independentState = true;
            return this;
        }

        public Builder undoScreens(ScreensSelector undoScreens) {
            this.undoScreens = undoScreens;
            return this;
        }

        public Builder prepare(Handler prepare) {
            this.prepare = prepare;
            return this;
        }

        public Builder params(JsonNode schema) {
            this.schema = schema;
            return this;
        }

        public ApiOperation handler(Handler handler) {
            if (title == null || description == null) {
                throw new IllegalStateException("У операции " + name + " нет подписи или описания");
            }
            if (sceneGuard && !schema.path("properties").has("sceneId")) {
                throw new IllegalStateException("У операции " + name + " sceneGuard, но нет параметра sceneId");
            }
            if (independentState && (ownUndo || sceneGuard || structural || requiresRevision || undoScreens != null || prepare != null)) {
                throw new IllegalStateException("Независимая надстройка не может использовать транзакцию/ревизию сцены: " + name);
            }
            return new ApiOperation(name, title, description, scope, module, experimental, ownUndo, sceneGuard,
                    structural, requiresRevision, independentState, undoScreens, prepare, schema, handler);
        }
    }
}
