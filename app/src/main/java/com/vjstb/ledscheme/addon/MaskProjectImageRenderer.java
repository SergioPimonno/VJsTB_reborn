package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.addon.ProjectImages.*;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.ui.MaskImage;
import com.vjstb.ledscheme.ui.PixelGridRenderer;
import com.vjstb.ledscheme.ui.SchemeRenderer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Reuses existing mask geometry, painters and streaming writer on an isolated host snapshot. */
public final class MaskProjectImageRenderer implements ProjectImageRenderer {
    private final Supplier<SettingsManager> settings;
    public MaskProjectImageRenderer() { this(() -> new SettingsManager(new SettingsStore())); }
    public List<ProjectDiagrams.Source> diagrams(AppModel snapshot) {
        return com.vjstb.ledscheme.ui.ProjectDiagramRenderer.catalog(snapshot);
    }
    public ProjectDiagrams.Rendered diagram(AppModel snapshot,ProjectDiagrams.Key key,int width,int height) {
        return com.vjstb.ledscheme.ui.ProjectDiagramRenderer.render(snapshot,key,width,height,settings.get());
    }
    MaskProjectImageRenderer(Supplier<SettingsManager> settings) { this.settings = settings; }
    public List<Source> catalog(AppModel snapshot) {
        Scene scene = scene(snapshot); var sources = new ArrayList<Source>();
        for (Screen screen : snapshot.screensWithSurfaces(scene)) sources.add(new Source(new Key(Kind.SCREEN_MASK, screen.getId()), screen.getName()));
        for (ContentCanvas canvas : scene.getCanvases()) for (Kind kind : List.of(Kind.CANVAS_MASK, Kind.CANVAS_GAPS, Kind.CANVAS_OVERLAY))
            sources.add(new Source(new Key(kind, canvas.getId()), canvas.getName()));
        for (Screen screen : scene.getScreens()) sources.add(new Source(new Key(Kind.SCREEN_WIRING, screen.getId()), screen.getName()));
        for (ContentCanvas canvas : scene.getCanvases()) sources.add(new Source(new Key(Kind.CANVAS_WIRING, canvas.getId()), canvas.getName()));
        return List.copyOf(sources);
    }
    private static Scene scene(AppModel snapshot) {
        if (snapshot.getCurrentScene() == null) throw new AddonException("project_required", "Choose a scene");
        return snapshot.getCurrentScene();
    }
    private static Screen screen(AppModel snapshot, String id) {
        var matches = snapshot.screensWithSurfaces(scene(snapshot)).stream().filter(s -> Objects.equals(s.getId(), id)).toList();
        if (matches.size() != 1) throw new AddonException("image_source_missing", "Missing or ambiguous screen");
        Screen screen = matches.getFirst(); CabinetType type = snapshot.typeOf(screen);
        if (type == null) throw new AddonException("image_type_missing", "Screen has no cabinet type");
        var geometry = MaskGeometry.of(screen, type, snapshot.getWorkspace());
        if (geometry.width() < 1 || geometry.height() < 1 || geometry.resolutionW() < 1 || geometry.resolutionH() < 1
                || (long) geometry.resolutionH() * geometry.multiplier() != geometry.height())
            throw new AddonException("invalid_image", "Invalid mask geometry");
        return screen;
    }
    public Prepared prepare(AppModel snapshot, Key key) {
        Objects.requireNonNull(key); Scene scene = scene(snapshot); MaskImage mask; Source source; boolean cropped = false;
        // Same saved-preference convention as VisualApiExtension; no settings/GUI object goes to the addon.
        SettingsManager preferences = settings.get();
        if (key.kind() == Kind.SCREEN_MASK || key.kind() == Kind.SCREEN_WIRING) {
            Screen screen = screen(snapshot, key.id()); source = new Source(key, screen.getName());
            mask = key.kind() == Kind.SCREEN_WIRING ? wiring(snapshot, screen)
                    : MaskImage.screen(screen, snapshot.typeOf(screen), snapshot.getWorkspace(), PixelGridRenderer.GridRenderOptions.defaultForScreen(screen));
        } else {
            var matches = scene.getCanvases().stream().filter(c -> Objects.equals(c.getId(), key.id())).toList();
            if (matches.size() != 1) throw new AddonException("image_source_missing", "Missing or ambiguous canvas");
            ContentCanvas canvas = matches.getFirst();
            if (canvas.getWidthPx() < 1 || canvas.getHeightPx() < 1) throw new AddonException("invalid_image", "Invalid canvas dimensions");
            // Existing painters omit dangling placements; the explicit image API must report this loss.
            for (CanvasPlacement placement : canvas.getPlacements()) {
                Screen placed = screen(snapshot, placement.getScreenId());
                var geometry = MaskGeometry.of(placed, snapshot.typeOf(placed), snapshot.getWorkspace());
                try {
                    // CanvasFit uses int coordinates; reject overflow before its existing clipping check.
                    Math.negateExact(placement.getX()); Math.negateExact(placement.getY());
                    Math.addExact(placement.getX(), geometry.width()); Math.addExact(placement.getY(), geometry.height());
                } catch (ArithmeticException invalid) { throw new AddonException("invalid_image", "Placement coordinates exceed image geometry"); }
            }
            cropped = !CanvasFit.overflows(canvas, scene, snapshot).isEmpty(); source = new Source(key, canvas.getName());
            mask = switch (key.kind()) {
                case CANVAS_MASK -> MaskImage.canvas(canvas, scene, snapshot, preferences);
                case CANVAS_GAPS -> MaskImage.canvasGap(canvas, scene, snapshot);
                case CANVAS_OVERLAY -> MaskImage.canvasOverlay(canvas, scene, snapshot);
                case CANVAS_WIRING -> canvasWiring(snapshot, canvas);
                default -> throw new AddonException("invalid_image", "Unknown mask kind");
            };
        }
        MaskImage prepared = mask; Source selected = source; boolean clipped = cropped;
        var language = preferences.getSettings().getExportTextLanguage();
        return new Prepared() {
            public Source source() { return selected; }
            public int width() { return prepared.width(); }
            public int height() { return prepared.height(); }
            public boolean alpha() { return prepared.alpha(); }
            public boolean cropped() { return clipped; }
            public BufferedImage thumbnail(int width, int height) {
                return UiText.withExportLanguage(language, () -> prepared.thumbnail(width, height));
            }
            public void writePng(Path temporary, BooleanSupplier cancelled) throws Exception {
                // Clamp below MaskImage's usual minimum of64 rows for very wide images.
                int rows = Math.max(1, Math.min(1024, 2_000_000 / prepared.width()));
                UiText.withExportLanguage(language, () -> {
                    prepared.writePng(temporary.toFile(), rows, new MaskImage.WriteProgress() {
                        public void progress(int done, int total) { }
                        public boolean cancelled() { return cancelled.getAsBoolean(); }
                    });
                    return null;
                });
            }
        };
    }
    private static MaskImage wiring(AppModel snapshot, Screen screen) {
        var type = snapshot.typeOf(screen); var geometry = MaskGeometry.of(screen, type, snapshot.getWorkspace());
        var chains = List.copyOf(snapshot.signalChainsTouchingScreen(screen));
        var controllers = List.copyOf(snapshot.controllersInScene(scene(snapshot)));
        return new MaskImage(geometry.width(), geometry.height(), false, graphics -> {
            var g = (Graphics2D) graphics.create();
            try {
                g.clipRect(0, 0, geometry.width(), geometry.height()); g.setColor(Color.BLACK); g.fillRect(0, 0, geometry.width(), geometry.height());
                SchemeRenderer.paintWiringDiagram(g, screen, type, false, geometry.cellW(), geometry.cellH(), 0, 0,
                        snapshot.getWorkspace(), List.of(), chains, controllers, false);
            } finally { g.dispose(); }
        });
    }
    private static MaskImage canvasWiring(AppModel snapshot, ContentCanvas canvas) {
        record Placed(int x, int y, MaskImage image) { }
        var placed = canvas.getPlacements().stream().map(p -> new Placed(p.getX(), p.getY(), wiring(snapshot, screen(snapshot, p.getScreenId())))).toList();
        return new MaskImage(canvas.getWidthPx(), canvas.getHeightPx(), false, graphics -> {
            graphics.setColor(Color.BLACK); graphics.fillRect(0, 0, canvas.getWidthPx(), canvas.getHeightPx());
            for (var entry : placed) {
                var g = (Graphics2D) graphics.create();
                try { g.translate(entry.x(), entry.y()); entry.image().paint(g); } finally { g.dispose(); }
            }
        });
    }
}
