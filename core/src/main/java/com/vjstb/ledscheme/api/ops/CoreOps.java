package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import java.util.List;

/**
 * Служебные операции фазы 0: состояние модели (что открыто, ревизия, стек отмены) и отмена. Операции чтения и правки
 * проекта — фазы 1–2 (отдельные группы в этом пакете).
 */
public final class CoreOps {

    private CoreOps() {
    }

    /** Ссылка на объект проекта: id и имя. */
    public record Ref(String id, String name) {
    }

    /** Ответ {@code model.state}. */
    public record State(long revision, Ref currentProject, Ref currentScene, Ref currentScreen, int undoDepth,
                        List<String> undoLabels) {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("model.state", ApiScope.READ)
                .title("Состояние")
                .description("Что сейчас открыто в приложении (проект, сцена, экран), ревизия модели и стек отмены "
                        + "(подписи, сверху — последнее действие). Ревизию передавайте как baseRevision в правках, "
                        + "чтобы не затереть изменения, сделанные пользователем или другим клиентом.")
                .handler((ctx, p) -> state(ctx.model(), ctx.runtime().revision())));

        r.register(ApiOperation.op("model.undo", ApiScope.WRITE)
                .title("Отменить")
                .description("Отменяет последние действия в текущей сцене — как Ctrl+Z в окне (и правки пользователя, "
                        + "и правки API). Отмена действует только на текущую сцену. Возвращает состояние после отмены.")
                .params(ApiJson.object().integer("count", "Сколько действий отменить (по умолчанию 1)", false).build())
                .ownUndo()
                .handler((ctx, p) -> {
                    int count = p.has("count") ? p.get("count").asInt(1) : 1;
                    if (count < 1) {
                        throw new IllegalArgumentException("count — не меньше 1");
                    }
                    ctx.model().undo(count);
                    return state(ctx.model(), ctx.runtime().revision());
                }));
    }

    static State state(AppModel m, long revision) {
        Project p = m.getCurrentProject();
        Scene s = m.getCurrentScene();
        Screen sc = m.getCurrentScreen();
        return new State(revision,
                p == null ? null : new Ref(p.getId(), p.getName()),
                s == null ? null : new Ref(s.getId(), s.getName()),
                sc == null ? null : new Ref(sc.getId(), sc.getName()),
                m.undoDepth(), m.undoLabels());
    }
}
