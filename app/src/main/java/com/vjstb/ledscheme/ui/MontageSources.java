package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Resolves project references using a detached scene. UI renderers run on EDT to keep Palette scopes atomic. */
public final class MontageSources {
    private final AppModel snapshot;
    private final SettingsManager settings;
    private final Map<String, BufferedImage> cache = new HashMap<>();
    public MontageSources(AppModel snapshot, SettingsManager settings) { this.snapshot = snapshot; this.settings = settings; }
    public record Choice(String name, Block block) {
        @Override public String toString() { return name; }
    }
    /** Same source inventory for the picker and its persistence/rendering regression fixture. */
    public static List<Choice> spatialChoices(Scene scene) {
        if (!Modules.isEnabled(Modules.SCENE_3D)) return List.of();
        List<Choice> choices = new ArrayList<>();
        for (StageVizLayout layout : scene.getStageVizLayouts()) {
            Block b = new Block(); b.kind = Kind.SCENE_PREVIEW; b.stageVizLayoutId = layout.getId();
            choices.add(new Choice(text("montage.scene.choice", layout.getName()), b));
            boolean structures = scene.getScreens().stream().anyMatch(screen -> hasScreenStructure(scene, screen)
                    && layout.placementFor(screen.getId()) != null && layout.placementFor(screen.getId()).isVisible());
            // Preserve the existing composition of explicit assembly choices, including unbound ones.
            boolean frames = scene.getScreens().stream().anyMatch(screen -> screen.getMountType() == ScreenMountType.STRUCTURE
                    && layout.placementFor(screen.getId()) != null && layout.placementFor(screen.getId()).isVisible());
            if (structures) {
                Block withFrames = b.copy(); withFrames.includeFrameStructure = true;
                choices.add(new Choice(text("montage.scene.frames", layout.getName()), withFrames));
            }
            for (var assembly : scene.getFreeStructureAssemblies()) {
                if (assembly.screenId() != null && (scene.getScreens().stream().noneMatch(s -> s.getId().equals(assembly.screenId()))
                        || layout.placementFor(assembly.screenId()) == null || !layout.placementFor(assembly.screenId()).isVisible())) continue;
                Block mixed = b.copy(); mixed.freeStructureAssemblyId = assembly.id(); mixed.includeFrameStructure = frames;
                choices.add(new Choice(text("montage.scene.mixed", layout.getName(), assembly.name()), mixed));
            }
        }
        for (var assembly : scene.getFreeStructureAssemblies()) {
            Block b = new Block(); b.kind = Kind.STRUCTURE_PREVIEW; b.freeStructureAssemblyId = assembly.id();
            choices.add(new Choice(text("montage.free.choice", assembly.name()), b));
        }
        for (Screen screen : scene.getScreens()) if (hasScreenStructure(scene, screen)) {
            Block b = new Block(); b.kind = Kind.STRUCTURE_PREVIEW; b.screenId = screen.getId();
            choices.add(new Choice(text("montage.frame.choice", screen.getName()), b));
        }
        if (!scene.getScreens().isEmpty()) {
            Block b = new Block(); b.kind = Kind.PRERIG;
            choices.add(new Choice("Прериг сцены · вид сверху", b));
        }
        for (Screen screen : scene.getScreens()) {
            for (Kind kind : new Kind[]{Kind.SCREEN_PREVIEW, Kind.JOINT_ANGLES}) {
                Block b = new Block(); b.kind = kind; b.screenId = screen.getId();
                choices.add(new Choice(screen.getName() + " · " + (kind == Kind.SCREEN_PREVIEW
                        ? "3D-превью экрана" : "Углы стыков кабинетов"), b));
            }
        }
        return List.copyOf(choices);
    }
    /** Inventory only: actual references and geometry are validated by the renderer, not hidden
     * from the user on failure. Symbols also support screens without legacy frame towers. */
    private static boolean hasScreenStructure(Scene scene, Screen screen) {
        if (screen.getMountType() == ScreenMountType.STRUCTURE) return true;
        return scene.getFreeStructureAssemblies().stream().filter(a -> screen.getId().equals(a.screenId()))
                .flatMap(a -> a.instances().stream()).anyMatch(i -> {
                    var template = i.templateSnapshot();
                    int count = template.parts().size();
                    for (int p = 0; p < count; p++) if (!template.hiddenParts().contains(p)) return true;
                    return false;
                });
    }
    static String text(String key, Object... args) { return com.vjstb.ledscheme.i18n.UiText.get("documentOutput", key, args); }
    static String spatialHint(Scene scene) {
        if (!Modules.isEnabled(Modules.SCENE_3D)) return text("montage.module.hint");
        return scene.getStageVizLayouts().isEmpty() ? text("montage.layout.hint") : text("montage.source.hint");
    }
    public BufferedImage image(Block b) throws IOException {
        String language = settings.getSettings().getExportTextLanguage();
        String key = language + ":" + b.kind + ":" + b.screenId + ":" + b.sheetId + ":" + b.stageVizLayoutId + ":" + b.freeStructureAssemblyId + ":" + b.includeFrameStructure
                + ":" + b.showLegend + ":" + b.showWiring + ":" + b.printSchema + ":" + (b.imageData == null ? "" : b.id);
        if (cache.containsKey(key)) return cache.get(key);
        BufferedImage[] result = new BufferedImage[1]; Exception[] error = new Exception[1];
        Runnable task = () -> { try { result[0] = com.vjstb.ledscheme.i18n.UiText.withExportLanguage(language,
                    () -> b.kind == Kind.SCHEMA && !b.printSchema
                            && settings.activeProfile().getSchemaStylePreset() != SchemaStylePreset.PRINT
                            ? render(b) : ExportRendering.print(() -> render(b))); }
            catch (Exception e) { error[0] = e; }
            catch (LinkageError e) { error[0] = new IOException("3D-рендер недоступен: " + e.getMessage(), e); } };
        try { if (SwingUtilities.isEventDispatchThread()) task.run(); else SwingUtilities.invokeAndWait(task); }
        catch (Exception e) { throw new IOException(e); }
        if (error[0] != null) throw new IOException(error[0].getMessage(), error[0]);
        if (result[0] == null) throw new IOException("Источник не вернул изображение");
        // Keep only a few full-sized sources; a large document must not retain every bitmap during PDF export.
        if (cache.size() >= 4) cache.clear();
        cache.put(key, result[0]); return result[0];
    }
    private BufferedImage render(Block b) throws IOException {
        Scene scene = snapshot.getCurrentScene();
        if (b.kind == Kind.STRUCTURE_PREVIEW || b.kind == Kind.SCENE_PREVIEW || b.kind == Kind.SCREEN_PREVIEW || b.kind == Kind.PRERIG || b.kind == Kind.JOINT_ANGLES) {
            if (!Modules.isEnabled(Modules.SCENE_3D)) throw new IOException("Модуль 3D-сцены недоступен");
            return MontageSpatialRenderer.render(snapshot, b);
        }
        if (b.kind == Kind.IMAGE) {
            if (b.imageData == null) throw new IOException("Изображение отсутствует");
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(b.imageData)));
            if (image == null) throw new IOException("Не удалось прочитать изображение");
            return image;
        }
        if (b.kind == Kind.OVERVIEW)
            return SchemeRenderer.renderScreensOverviewImage(scene.getName(), snapshot, scene.getScreens(), 1, b.showLegend, true);
        if (b.kind == Kind.SCHEMA) {
            SchemaSheet sheet = snapshot.schemaSheetById(scene, b.sheetId);
            if (sheet == null) throw new IOException("Лист схемы удалён");
            snapshot.selectSchemaSheet(sheet);
            // Independent settings avoid registering transient panels on the live application's listeners.
            UserProfile profile = settings.activeProfile().copy();
            profile.setExportSchemaStyle(b.printSchema ? ExportSchemaStyle.PRINT : ExportSchemaStyle.FOLLOW);
            SettingsManager local = new SettingsManager(new SettingsStore() {
                @Override public AppSettings load() {
                    AppSettings copy = new AppSettings();
                    copy.setProfiles(List.of(profile)); copy.setActiveProfileId(profile.getId());
                    return copy;
                }
                @Override public void save(AppSettings ignored) { }
            });
            SchemaCanvasPanel[] canvas = new SchemaCanvasPanel[1];
            Runnable release = snapshot.captureListeners(() -> canvas[0] = new SchemaCanvasPanel(snapshot, sheet.getMode(), local));
            // Installation sheets need the cabinet chains inside screen nodes as well as external cables.
            try { return canvas[0].renderThumbnail(3600, 2600, b.showWiring, b.showLegend); }
            finally { release.run(); }
        }
        if (b.kind != Kind.POWER && b.kind != Kind.SIGNAL) throw new IOException("Неизвестный источник изображения: " + b.kind);
        Screen screen = scene.getScreens().stream().filter(s -> Objects.equals(s.getId(), b.screenId)).findFirst()
                .orElseThrow(() -> new IOException("Экран удалён"));
        CabinetType type = snapshot.typeOf(screen);
        if (type == null) throw new IOException("Для экрана не выбран тип кабинета");
        var natural = SchemeRenderer.wiringImageSize(screen, type, b.kind == Kind.POWER, 120, b.showLegend);
        double scale = Math.min(1.5, Math.min(3600.0 / natural.width, 2600.0 / natural.height));
        return SchemeRenderer.renderImage(screen, type, b.kind == Kind.POWER, 120, snapshot.getWorkspace(),
                snapshot.powerChainsTouchingScreen(screen), snapshot.signalChainsTouchingScreen(screen),
                snapshot.controllersInScene(scene), settings.activeProfile().isPowerUnitKw(), scale, b.showLegend);
    }
}
