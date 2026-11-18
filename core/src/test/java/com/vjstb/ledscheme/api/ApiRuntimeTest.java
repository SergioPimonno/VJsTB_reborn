package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.api.ops.CoreOps;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Рантайм внешнего API (фаза 0, {@code docs/external-api/PLAN.md}): права токена, одна правка API = один шаг отмены с
 * подписью «API: …», откат правки при ошибке, конфликт ревизии. На этих гарантиях держится доверие пользователя к
 * правкам ИИ-агента: всё, что тот сделал, видно и отменяется Ctrl+Z, а частично применённых правок не бывает.
 */
class ApiRuntimeTest {

    @TempDir
    Path dir;

    private AppModel model;
    private ApiRuntime runtime;
    private final ApiCaller reader = new ApiCaller("reader", "r", EnumSet.of(ApiScope.READ));
    private final ApiCaller writer = new ApiCaller("writer", "w", EnumSet.of(ApiScope.READ, ApiScope.WRITE));

    @BeforeEach
    void setUp() {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        Project p = model.addProject("P");
        model.selectProject(p);
        Scene s = model.addScene("S");
        model.selectScene(s);
        ApiRegistry reg = ExternalApi.defaultRegistry();
        reg.register(ApiOperation.op("test.addCanvas", ApiScope.WRITE).title("Добавить канвас")
                .description("тест").handler((ctx, prm) -> ctx.model().addCanvas("C", 100, 50).getId()));
        reg.register(ApiOperation.op("test.addCanvasThenFail", ApiScope.WRITE).title("Канвас и сбой")
                .description("тест").handler((ctx, prm) -> {
                    ctx.model().addCanvas("C", 100, 50);
                    throw new IllegalArgumentException("сбой после правки");
                }));
        runtime = new ApiRuntime(model, reg);
    }

    @Test
    void readOperationReturnsCurrentSelectionAndRevision() {
        ApiRuntime.Result r = runtime.invoke(reader, "model.state", null, null);
        CoreOps.State st = (CoreOps.State) r.result();
        assertEquals("S", st.currentScene().name());
        assertEquals(runtime.revision(), r.revision());
    }

    @Test
    void writeWithoutScopeIsForbiddenAndChangesNothing() {
        ApiException e = assertThrows(ApiException.class,
                () -> runtime.invoke(reader, "test.addCanvas", null, null));
        assertEquals(403, e.status());
        assertEquals(0, model.getCurrentScene().getCanvases().size());
    }

    @Test
    void writeIsOneUndoStepLabelledWithApiPrefix() {
        long before = runtime.revision();
        ApiRuntime.Result r = runtime.invoke(writer, "test.addCanvas", null, null);
        assertTrue(r.revision() > before, "правка двигает ревизию");
        assertEquals(1, model.getCurrentScene().getCanvases().size());
        assertEquals("API: Добавить канвас", model.undoLabels().get(0));

        runtime.invoke(writer, "model.undo", null, null);
        assertEquals(0, model.getCurrentScene().getCanvases().size());
        assertEquals(0, model.undoDepth(), "отмена через API не добавляет своей записи отмены");
    }

    @Test
    void failedWriteIsRolledBack() {
        int depth = model.undoDepth();
        ApiException e = assertThrows(ApiException.class,
                () -> runtime.invoke(writer, "test.addCanvasThenFail", null, null));
        assertEquals(400, e.status());
        assertEquals(0, model.getCurrentScene().getCanvases().size(), "частичная правка откачена");
        assertEquals(depth, model.undoDepth());
    }

    @Test
    void staleBaseRevisionIsConflict() {
        long rev = runtime.revision();
        runtime.invoke(writer, "test.addCanvas", null, rev); // совпадает — проходит
        ApiException e = assertThrows(ApiException.class,
                () -> runtime.invoke(writer, "test.addCanvas", null, rev)); // ревизия уже другая
        assertEquals(409, e.status());
        assertEquals(1, model.getCurrentScene().getCanvases().size());
    }

    @Test
    void unknownOperationIs404AndJournalled() {
        ApiException e = assertThrows(ApiException.class, () -> runtime.invoke(reader, "nope.nothing", null, null));
        assertEquals(404, e.status());
        assertEquals("nope.nothing", runtime.journal().get(0).operation());
        assertEquals(404, runtime.journal().get(0).status());
    }

    @Test
    void userEditsInTheWindowAlsoMoveRevision() {
        long before = runtime.revision();
        model.addCanvas("из окна", 10, 10);
        assertTrue(runtime.revision() > before);
    }
}
