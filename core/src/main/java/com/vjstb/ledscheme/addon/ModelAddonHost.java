package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.OneCSceneDemand;
import com.vjstb.ledscheme.service.SceneSpecCalc;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

/** App-specific adapter; the separately distributed addon only sees SDK records. */
final class ModelAddonHost implements AddonHost {
    private final WeakReference<AppModel> model;
    private final Path dataDirectory;

    ModelAddonHost(AppModel model, Path dataDirectory) {
        this.model = new WeakReference<>(model);
        this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
    }

    @Override public String equipmentChecklistJson() { return onUiThread(() -> model().getWorkspace().getLibrary().getEquipmentChecklistJson()); }

    @Override public Path dataDirectory() { return dataDirectory; }
    @Override public java.util.Optional<ProjectReadView> projectReadView() {
        return java.util.Optional.of(new ModelProjectReadView(model()));
    }

    private AppModel model() {
        AppModel result = model.get();
        if (result == null) throw new AddonException("host_closed", UiText.get("equipmentDemand", "project.closed"));
        return result;
    }

    @Override public ProjectContext currentProject() {
        return onUiThread(() -> {
            AppModel app = model();
            Project project = app.getCurrentProject();
            Scene scene = app.getCurrentScene();
            return new ProjectContext(project == null ? null : project.getId(), project == null ? null : project.getName(),
                    scene == null ? null : scene.getId(), scene == null ? null : scene.getName());
        });
    }

    @Override public List<DemandSource> demandSources() {
        return onUiThread(() -> {
            AppModel app = model();
            Project project = app.getCurrentProject();
            Scene scene = app.getCurrentScene();
            if (project == null || scene == null) return List.of();
            return SceneSpecCalc.sheetsOf(app, scene).stream()
                    .map(sheet -> new DemandSource(project.getId() + "/" + scene.getId() + "/" + sheet.sheetId(),
                            sheet.mode() == SchemaMode.POWER
                                    ? UiText.get("equipmentDemand", "sheet.power", sheet.name())
                                    : UiText.get("equipmentDemand", "sheet.signal", sheet.name()), project.getId(), scene.getId()))
                    .toList();
        });
    }

    @Override public DemandSnapshot readDemand(String sourceId) {
        return onUiThread(() -> {
            AppModel app = model();
            Project project = app.getCurrentProject();
            Scene scene = app.getCurrentScene();
            if (project == null || scene == null)
                throw new AddonException("invalid_state", UiText.get("equipmentDemand", "project.select"));
            String prefix = project.getId() + "/" + scene.getId() + "/";
            if (sourceId == null || !sourceId.startsWith(prefix))
                throw new AddonException("source_changed", UiText.get("equipmentDemand", "project.changed"));
            String sheetId = sourceId.substring(prefix.length());
            var source = SceneSpecCalc.sheetsOf(app, scene).stream()
                    .filter(sheet -> sheet.sheetId().equals(sheetId)).findFirst()
                    .orElseThrow(() -> new AddonException("not_found", UiText.get("equipmentDemand", "sheet.deleted")));
            var demand = OneCSceneDemand.extract(app, scene, sheetId);
            return new DemandSnapshot(project.getId(), scene.getId(), scene.getName() + " / " + source.name(),
                    demand.lines(), demand.warnings());
        });
    }

    private static <T> T onUiThread(Callable<T> action) {
        try {
            if (SwingUtilities.isEventDispatchThread()) return action.call();
            FutureTask<T> task = new FutureTask<>(action);
            SwingUtilities.invokeAndWait(task);
            return task.get();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AddonException("interrupted", UiText.get("equipmentDemand", "project.interrupted"));
        } catch (Exception failure) {
            Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AddonException("host_error", UiText.get("equipmentDemand", "project.readError", cause.getMessage()));
        }
    }
}
