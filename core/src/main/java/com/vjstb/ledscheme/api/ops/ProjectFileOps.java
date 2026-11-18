package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.service.ProjectCopies;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Portable local project files. Import is a new independent project, never a raw workspace replacement. */
public final class ProjectFileOps {
    private ProjectFileOps() { }
    private record Input(Project project,String sha256) { }
    public static void register(ApiRegistry r){
        r.register(ApiOperation.op("project.import.preview",ApiScope.READ).title("Проверить файл проекта")
                .description("Абсолютный путь к JSON одного проекта (локальный архив или export.project.json). До 64 МиБ. Возвращает состав и SHA-256 для применения; ничего не импортирует. Библиотека и медиа остаются внешними ссылками.")
                .params(ApiJson.object().string("path","Абсолютный путь JSON",true).build())
                .handler((c,p)->{Input input=read(ApiJson.requireText(p,"path"));ObjectNode out=info(input.project());out.put("sha256",input.sha256()).put("previewRevision",c.runtime().revision());out.putArray("warnings").add("Библиотека и медиафайлы не входят в файл проекта; проверьте доступность библиотечных id и путей после импорта.");return out;}));
        r.register(ApiOperation.op("project.import",ApiScope.WRITE).title("Импортировать независимый проект")
                .description("Тот же path и sha256 из preview; требует baseRevision. Все внутренние id и ссылки перепривязываются, облачная связь сбрасывается. Не выбирает импортированный проект, Ctrl+Z нет. Повторный импорт — новая независимая копия.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("path","Путь JSON",true).string("sha256","Хэш preview",true).string("name","Новое имя; стандарт — из файла",false).build())
                .handler((c,p)->{Input input=checked(p);Project fresh=ProjectCopies.copy(input.project(),p.has("name")?ApiJson.requireText(p,"name"):input.project().getName());return info(c.model().importProject(fresh));}));
        r.register(ApiOperation.op("export.project.json",ApiScope.EXPORT).title("Сохранить переносимый проект")
                .description("Один JSON проекта со всеми сценами; библиотека/медиа не встраиваются. Новый каталог в разрешённой папке, исходник и выбор не меняются. Файл читается project.import.preview/import.")
                .params(ApiJson.object().string("projectId","Проект",true).build())
                .handler((c,p)->{Project project=ProjectOps.project(c.model(),ApiJson.requireText(p,"projectId"));byte[] bytes=ApiJson.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(project);Path root=c.runtime().settings().exportDirectory();return (ApiWork)()->ApiExports.write(root,List.of("Библиотека и медиафайлы не включены"),dir->Files.write(ApiExports.file(dir,"project.json"),bytes));}));
        r.register(ApiOperation.op("project.archive",ApiScope.WRITE).title("Переместить проект в локальный архив API")
                .description("Требует WRITE и EXPORT, baseRevision. Сначала полностью записывает и проверяет JSON в новом каталоге разрешённой папки, затем убирает проект из рабочего списка. Если проект текущий, нужен allowDeselect=true: выбор и Ctrl+Z очищаются как в UI. Возвращает манифест для восстановления. Пользовательская папка архива в настройках не меняется.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("projectId","Проект",true).bool("allowDeselect","Разрешить закрытие текущего проекта",false).build())
                .handler((c,p)->{if(!c.caller().can(ApiScope.EXPORT))throw ApiException.forbidden("Архивирование требует EXPORT");Project project=ProjectOps.project(c.model(),ApiJson.requireText(p,"projectId"));
                    if(project==c.model().getCurrentProject()&&!p.path("allowDeselect").asBoolean())throw new ApiException(409,"selection_change","Текущий проект: нужен allowDeselect=true");
                    byte[] bytes=ApiJson.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(project);
                    var manifest=ApiExports.write(c.runtime().settings().exportDirectory(),List.of("Локальный архив API; библиотека и медиафайлы не включены"),dir->{Path file=ApiExports.file(dir,"archived-project.json");Files.write(file,bytes);if(!Arrays.equals(bytes,Files.readAllBytes(file)))throw new java.io.IOException("Ошибка проверки архива");});
                    c.model().removeProjectForArchive(project);ObjectNode out=info(project);out.set("archive",ApiJson.MAPPER.valueToTree(manifest));out.put("undoSupported",false);return out;}));
        r.register(ApiOperation.op("project.archive.restore",ApiScope.WRITE).title("Восстановить локальный архив")
                .description("path и sha256 из project.import.preview, baseRevision. Сохраняет исходные id; при пересечении id проекта/сцен/экранов с рабочими проектами отказывает — используйте project.import для независимой копии. Файл архива сохраняется для резервного восстановления. Выбор и история текущей сцены не меняются.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("path","Путь архива",true).string("sha256","Хэш preview",true).build())
                .handler((c,p)->{Input input=checked(p);Set<String> incoming=new HashSet<>();ownedIds(ApiJson.MAPPER.valueToTree(input.project()),incoming);Set<String> existing=new HashSet<>();ownedIds(ApiJson.MAPPER.valueToTree(c.model().getProjects()),existing);
                    incoming.retainAll(existing);if(!incoming.isEmpty())throw new ApiException(409,"archive_id_conflict","Объекты архива уже есть в рабочих проектах; для копии используйте project.import");return info(c.model().restoreProjectFromArchive(input.project()));}));
    }
    private static Input checked(JsonNode p)throws Exception{Input input=read(ApiJson.requireText(p,"path"));if(!input.sha256().equalsIgnoreCase(ApiJson.requireText(p,"sha256")))throw new ApiException(409,"import_file_changed","Файл изменился после preview; повторите проверку");return input;}
    private static Input read(String value)throws Exception{
        Path path;try{path=Path.of(value);}catch(InvalidPathException e){throw ApiException.badRequest("Некорректный путь");}
        if(!path.isAbsolute()||!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")||!Files.isRegularFile(path))throw ApiException.badRequest("Нужен абсолютный путь к JSON-файлу проекта");
        long size=Files.size(path);if(size<=0||size>64L*1024*1024)throw ApiException.badRequest("Размер JSON: 1 байт — 64 МиБ");
        byte[] bytes;try(var in=Files.newInputStream(path)){bytes=in.readNBytes(64*1024*1024+1);}if(bytes.length>64*1024*1024)throw ApiException.badRequest("Файл слишком большой");
        JsonNode node;try{node=ApiJson.MAPPER.readTree(bytes);}catch(Exception e){throw ApiException.badRequest("Некорректный JSON проекта");}
        if(!node.isObject()||!node.path("scenes").isArray()||!node.path("name").isTextual()||node.path("name").asText().isBlank()||!node.path("id").isTextual())throw ApiException.badRequest("Файл должен содержать один проект: id, name, scenes");
        if(node.path("scenes").size()>10000)throw ApiException.badRequest("Слишком много сцен");
        Project project;try{project=ApiJson.MAPPER.treeToValue(node,Project.class);ProjectCopies.copy(project,project.getName());}catch(Exception e){throw ApiException.badRequest("Структура проекта не прошла проверку: "+e.getMessage());}
        return new Input(project,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
    private static ObjectNode info(Project p){ObjectNode out=ApiJson.MAPPER.createObjectNode().put("id",p.getId()).put("name",p.getName()).put("sceneCount",p.getScenes().size());out.put("screenCount",p.getScenes().stream().mapToInt(s->s.getScreens().size()).sum());return out;}
    private static void ownedIds(JsonNode n,Set<String> ids){if(n.isObject()){if(n.has("kind")&&n.has("id")&&n.size()==2)return;if(n.has("id"))ids.add(n.path("id").asText());}if(n.isContainerNode())n.forEach(v->ownedIds(v,ids));}
}
