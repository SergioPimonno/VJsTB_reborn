package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Project/scene metadata is addressed by id; no hidden selectProject/selectScene and no scene undo promise. */
public final class ProjectLifecycleOps {
    private ProjectLifecycleOps() { }
    public record SceneEntry(String id, String name, int orderIndex, int screenCount, boolean current) { }
    public record Details(String id, String name, String description, long createdAt, long updatedAt,
                          boolean current, boolean linkedToCloud, List<SceneEntry> scenes) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("project.get", ApiScope.READ).title("Свойства проекта")
                .description("Имя, описание, createdAt/updatedAt (Unix миллисекунды), признак облачной привязки, "
                        + "сцены в порядке отображения с orderIndex. Чтение не открывает проект.")
                .params(ApiJson.object().string("projectId", "id проекта", true).build())
                .handler((c,p)->details(c.model(),ProjectOps.project(c.model(),ApiJson.requireText(p,"projectId")))));
        r.register(ApiOperation.op("project.update", ApiScope.WRITE).title("Переименовать/описать проект")
                .description("Изменяет переданные name/description (пустое описание разрешено). Выбор сохраняется. "
                        + "Свойства проекта не входят в сценовый Ctrl+Z. Ответ как project.get.")
                .params(ApiJson.object().string("projectId", "id проекта", true).string("name", "Имя, 1–200 символов", false)
                        .string("description", "Описание, до 10000 символов", false).build()).ownUndo()
                .handler((c,p)->{
                    Project project=ProjectOps.project(c.model(),ApiJson.requireText(p,"projectId"));
                    String name=p.has("name")?name(p.path("name").asText()):project.getName();
                    String description=p.has("description")?p.path("description").asText():project.getDescription();
                    if(description!=null&&description.length()>10000)throw ApiException.badRequest("Описание длиннее 10000 символов");
                    c.model().updateProject(project,name,description);return details(c.model(),project);
                }));
        r.register(ApiOperation.op("project.delete", ApiScope.WRITE).title("Удалить локальный проект")
                .description("Удаляет локальный проект целиком, облачную копию не меняет. Если он открыт, сбрасывает "
                        + "выбор проекта/сцены/экрана и undo; другой открытый проект сохраняется. НЕ отменяется сценовым Ctrl+Z.")
                .params(ApiJson.object().string("projectId", "id удаляемого проекта", true).build()).ownUndo()
                .handler((c,p)->{Project project=ProjectOps.project(c.model(),ApiJson.requireText(p,"projectId"));
                    c.model().deleteProject(project);return Map.of("deletedProjectId",project.getId());}));
        r.register(ApiOperation.op("scene.duplicate", ApiScope.WRITE).title("Полная копия сцены")
                .description("Копирует все разделы сцены с новыми внутренними id. По умолчанию в тот же проект, "
                        + "targetProjectId задаёт другой. Добавляет в конец; библиотека и медиафайлы остаются общими ссылками. "
                        + "Выбор/undo инженера сохраняются, создание сцены не отменяется сценовым Ctrl+Z. Ответ — SceneEntry.")
                .params(ApiJson.object().string("sceneId", "id исходной сцены", true).string("name", "Имя копии", true)
                        .string("targetProjectId", "Целевой проект; по умолчанию исходный", false).build()).ownUndo()
                .handler((c,p)->{Scene source=ProjectOps.scene(c.model(),ApiJson.requireText(p,"sceneId"));
                    Project target=p.has("targetProjectId")?ProjectOps.project(c.model(),ApiJson.requireText(p,"targetProjectId")):ProjectOps.projectOf(c.model(),source);
                    return entry(c.model(),c.model().duplicateScene(source,target,name(ApiJson.requireText(p,"name"))));}));
        r.register(ApiOperation.op("scene.update", ApiScope.WRITE).title("Имя и порядок сцены")
                .description("Переименовывает и/или перемещает сцену в списке её проекта (orderIndex от 0). "
                        + "Не переключает текущую сцену. Это свойства проекта, не входят в сценовый Ctrl+Z. Ответ — SceneEntry.")
                .params(ApiJson.object().string("sceneId", "id сцены", true).string("name", "Новое имя", false)
                        .integer("orderIndex", "Позиция в списке от 0", false).build()).ownUndo()
                .handler((c,p)->{Scene scene=ProjectOps.scene(c.model(),ApiJson.requireText(p,"sceneId"));
                    c.model().updateScene(ProjectOps.projectOf(c.model(),scene),scene,p.has("name")?name(p.path("name").asText()):scene.getName(),
                            p.has("orderIndex")?Integer.valueOf(p.path("orderIndex").asInt()):null);return entry(c.model(),scene);}));
        r.register(ApiOperation.op("scene.delete", ApiScope.WRITE).title("Удалить сцену")
                .description("Удаляет сцену из её проекта и выбранного набора сцен калькулятора транспорта. "
                        + "Удаление текущей сцены сбрасывает выбор экрана и undo; другая текущая сцена сохраняется. "
                        + "Не отменяется сценовым Ctrl+Z.")
                .params(ApiJson.object().string("sceneId", "id удаляемой сцены", true).build()).ownUndo()
                .handler((c,p)->{Scene scene=ProjectOps.scene(c.model(),ApiJson.requireText(p,"sceneId"));
                    c.model().deleteScene(ProjectOps.projectOf(c.model(),scene),scene);return Map.of("deletedSceneId",scene.getId());}));
    }
    static String name(String value) {String name=value.trim();if(name.isEmpty()||name.length()>200)throw ApiException.badRequest("Имя: 1–200 символов");return name;}
    static SceneEntry entry(AppModel m,Scene s){return new SceneEntry(s.getId(),s.getName(),s.getOrderIndex(),s.getScreens().size(),s==m.getCurrentScene());}
    static Details details(AppModel m,Project p){return new Details(p.getId(),p.getName(),p.getDescription(),p.getCreatedAt(),p.getUpdatedAt(),p==m.getCurrentProject(),
            p.getCloudId()!=null,p.getScenes().stream().sorted(Comparator.comparingInt(Scene::getOrderIndex)).map(s->entry(m,s)).toList());}
}
