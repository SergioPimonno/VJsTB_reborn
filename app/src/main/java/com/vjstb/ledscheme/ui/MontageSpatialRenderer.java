package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Installation sources use the existing rigid meshes, placements, cameras and detached GL renderer.
 * This adapter adds print captions/keys only; it never edits the scene or synthesizes missing geometry. */
final class MontageSpatialRenderer {
    static final int WIDTH = 1600, VIEW_HEIGHT = 900;
    record Mark(double[] world, double angleDeg) { }
    record Prepared(StageVizLayout layout, List<StageViz3DPanel.Item> items, StageVizCamera camera,
                    String title, List<Mark> marks, List<WorldMesh> worldMeshes) { }
    private MontageSpatialRenderer() { }

    static Prepared prepare(AppModel model, Block block) throws IOException {
        Scene scene = model.getCurrentScene();
        if (scene == null) throw new IOException("Сцена отсутствует");
        if (block.kind == Kind.STRUCTURE_PREVIEW) return prepareStructure(model, block);
        StageVizLayout layout = new StageVizLayout();
        List<Screen> screens = new ArrayList<>();
        String title;
        if (block.kind == Kind.SCENE_PREVIEW) {
            StageVizLayout saved = scene.getStageVizLayouts().stream()
                    .filter(l -> Objects.equals(l.getId(), block.stageVizLayoutId)).findFirst()
                    .orElseThrow(() -> new IOException("3D-раскладка удалена или не выбрана"));
            // Installation preview uses actual cabinets; media/mask mode and the user's last camera stay untouched.
            layout.setFloorWidthMm(saved.getFloorWidthMm()); layout.setFloorDepthMm(saved.getFloorDepthMm());
            List<Screen> available = model.screensWithSurfaces(scene);
            for (StageVizPlacement placement : saved.getPlacements()) {
                if (!placement.isVisible()) continue;
                Screen screen = available.stream().filter(s -> Objects.equals(s.getId(), placement.getScreenId()))
                        .findFirst().orElseThrow(() -> new IOException("Экран 3D-раскладки удалён"));
                screens.add(screen);
                layout.getPlacements().add(new StageVizPlacement(screen.getId(), placement.getXMm(), placement.getYMm(),
                        placement.getZMm(), placement.getYawDeg()));
            }
            title = DocumentText.get("legend.spatial.scene", saved.getName());
        } else {
            if (block.kind == Kind.PRERIG) screens.addAll(scene.getScreens());
            else if (block.kind == Kind.SCREEN_PREVIEW || block.kind == Kind.JOINT_ANGLES)
                screens.add(scene.getScreens().stream().filter(s -> Objects.equals(s.getId(), block.screenId)).findFirst()
                        .orElseThrow(() -> new IOException("Экран удалён")));
            else throw new IOException("Неизвестный пространственный источник");
            title = switch (block.kind) {
                case PRERIG -> DocumentText.get("legend.spatial.prerig");
                case JOINT_ANGLES -> DocumentText.get("legend.spatial.angles", screens.getFirst().getName());
                default -> DocumentText.get("legend.spatial.screen", screens.getFirst().getName());
            };
        }
        if (screens.isEmpty() && !(block.kind == Kind.SCENE_PREVIEW && block.freeStructureAssemblyId != null)) throw new IOException("Нет видимых экранов для источника");
        List<Mark> marks = new ArrayList<>();
        for (Screen screen : screens) {
            CabinetType type = model.typeOf(screen);
            if (type == null) throw new IOException("Для экрана «" + screen.getName() + "» не выбран тип кабинета");
            if (screen.getScreenPath() != null) {
                var columns = ScreenGeometryLayout.columns(screen, type, model.getWorkspace());
                if (!columns.compatible() || screen.getScreenPath().jointAnglesDeg().size() != Math.max(0, screen.getCols() - 1))
                    throw new IOException("Геометрия экрана «" + screen.getName() + "» требует подтверждения формы");
            }
            var geometry = StageVizCabinetLayout.of(screen, type, model.getWorkspace());
            if (geometry.isEmpty()) throw new IOException("У экрана «" + screen.getName() + "» нет видимых кабинетов");
            if (block.kind != Kind.SCENE_PREVIEW)
                layout.getPlacements().add(PrerigLayouts.placement(screen, type, model.getWorkspace()));
            if (block.kind == Kind.JOINT_ANGLES) {
                for (var joint : StageVizJointAngles.of(geometry)) {
                    // Reuse the mesh's local-to-world transform, including Y inversion and screen yaw.
                    double[] point = new CabinetMesh(new double[0][], new double[][]{{joint.x(), joint.y(), joint.z()}})
                            .world(layout.placementFor(screen.getId()), geometry.widthMm(), geometry.heightMm())[0];
                    marks.add(new Mark(point, joint.angleDeg()));
                }
                if (marks.isEmpty()) throw new IOException("Нет общих видимых стыков кабинетов");
            }
        }
        layout.setShowLabels(block.kind != Kind.JOINT_ANGLES);
        var items = StageVizSceneItems.build(model, scene, layout, 0, 2048, 2048);
        if (items.size() != screens.size()) throw new IOException("Не удалось получить геометрию всех экранов");
        List<WorldMesh> structures = new ArrayList<>();
        if (block.kind == Kind.SCENE_PREVIEW) {
            if (block.includeFrameStructure) {
                Structure3DPanel legacy = new Structure3DPanel(model, false);
                for (Screen screen : screens) {
                    var from = PrerigLayouts.placement(screen, model.typeOf(screen), model.getWorkspace());
                    var to = layout.placementFor(screen.getId());
                    for (WorldMesh mesh : legacy.worldMeshes(screen)) structures.add(relocate(mesh, from, to));
                    for(var a:scene.getFreeStructureAssemblies())if(screen.getId().equals(a.screenId())&&!Objects.equals(a.id(),block.freeStructureAssemblyId))
                        structures.addAll(assemblyMeshes(model,a.id(),layout));
                }
                if (structures.isEmpty() && block.freeStructureAssemblyId == null)
                    throw new IOException(DocumentText.get("montage.structure.empty"));
            }
            if (block.freeStructureAssemblyId != null) structures.addAll(requiredAssemblyMeshes(model, block.freeStructureAssemblyId, layout));
        }
        List<double[][]> meshes = new ArrayList<>();
        for (WorldMesh mesh : structures) {
            for (double[] point : mesh.points()) for (double value : point)
                if (!Double.isFinite(value)) throw new IOException(DocumentText.get("montage.structure.invalid"));
            meshes.add(mesh.points());
        }
        for (var item : items) for (var box : item.cabinets) {
            var world = box.mesh.world(item.placement, item.widthMm, item.heightMm);
            for (var point : world) for (double value : point)
                if (!Double.isFinite(value)) throw new IOException("Геометрия содержит неверные координаты");
            meshes.add(world);
        }
        double[] bounds = StageVizMath.bounds(meshes);
        StageVizCamera camera;
        if (block.kind == Kind.PRERIG || block.kind == Kind.JOINT_ANGLES) {
            // Same standard top view as Prerig3DPanel.frameTop; bounds come from the actual rigid meshes.
            double[] centre = {(bounds[0] + bounds[3]) / 2, (bounds[1] + bounds[4]) / 2, (bounds[2] + bounds[5]) / 2};
            double distance = Math.max(bounds[3] - bounds[0], bounds[5] - bounds[2]) * 1.4 + 2000;
            camera = StageVizMath.lookAt("Сверху", centre, 0, -80, distance);
        } else camera = structures.isEmpty() ? StageVizMath.frameBounds(bounds, WIDTH / (double) VIEW_HEIGHT, 60) : structureCamera(bounds);
        return new Prepared(layout, List.copyOf(items), camera, title, List.copyOf(marks), List.copyOf(structures));
    }

    /** Aggregates may contain unfinished or fully hidden assemblies. Evaluate before accepting an
     * empty result, so broken references, joints and geometry still fail the export. */
    private static List<WorldMesh> assemblyMeshes(AppModel model, String id,StageVizLayout layout) throws IOException {
        Scene scene=model.getCurrentScene();
        var assembly = scene.getFreeStructureAssemblies().stream().filter(a -> Objects.equals(a.id(), id)).findFirst()
                .orElseThrow(() -> new IOException(DocumentText.get("montage.structure.missing")));
        try {
            return FreeStructureGeometry.evaluate(assembly,scene,layout,model::typeOf,model.getWorkspace()).worldMeshes();
        } catch (IllegalArgumentException e) { throw new IOException(e.getMessage(), e); }
    }

    /** A saved explicit source must not silently disappear, even if other structures are visible. */
    private static List<WorldMesh> requiredAssemblyMeshes(AppModel model, String id, StageVizLayout layout) throws IOException {
        var meshes = assemblyMeshes(model, id, layout);
        if (meshes.isEmpty()) throw new IOException(DocumentText.get("montage.structure.empty"));
        return meshes;
    }

    private static Prepared prepareStructure(AppModel model, Block block) throws IOException {
        Scene scene = model.getCurrentScene();
        if ((block.freeStructureAssemblyId == null) == (block.screenId == null))
            throw new IOException(DocumentText.get("montage.structure.ambiguous"));
        List<WorldMesh> meshes; String name;
        if (block.freeStructureAssemblyId != null) {
            meshes = requiredAssemblyMeshes(model, block.freeStructureAssemblyId,null);
            name = scene.getFreeStructureAssemblies().stream().filter(a -> a.id().equals(block.freeStructureAssemblyId)).findFirst().orElseThrow().name();
        } else {
            Screen screen = scene.getScreens().stream().filter(s -> Objects.equals(s.getId(), block.screenId)).findFirst()
                    .orElseThrow(() -> new IOException(DocumentText.get("montage.structure.missing")));
            meshes = new ArrayList<>(new Structure3DPanel(model, false).worldMeshes(screen)); name = screen.getName();
            for(var a:scene.getFreeStructureAssemblies())if(screen.getId().equals(a.screenId()))meshes.addAll(assemblyMeshes(model,a.id(),null));
        }
        if (meshes.isEmpty()) throw new IOException(DocumentText.get("montage.structure.empty"));
        for (WorldMesh mesh : meshes) for (double[] point : mesh.points()) for (double value : point)
            if (!Double.isFinite(value)) throw new IOException(DocumentText.get("montage.structure.invalid"));
        double[] bounds = StageVizMath.bounds(meshes.stream().map(WorldMesh::points).toList());
        StageVizLayout layout = new StageVizLayout(); layout.setShowLabels(false);
        return new Prepared(layout, List.of(), structureCamera(bounds), DocumentText.get("montage.structure.title", name), List.of(), meshes);
    }

    /** Transform between two placements of the same screen, including visible cabinet origin/height.
     * Free assemblies already have scene-world coordinates and never pass through this transform. */
    static WorldMesh relocate(WorldMesh mesh, StageVizPlacement from, StageVizPlacement to) {
        double angle = Math.toRadians(to.getYawDeg() - from.getYawDeg()), c = Math.cos(angle), s = Math.sin(angle);
        return new WorldMesh(mesh.ownerId(), mesh.partIndex(), mesh.vertices().stream().map(p -> {
            double x = p.x() - from.getXMm(), z = p.z() - from.getZMm();
            return new WorldMesh.Point(to.getXMm() + c*x + s*z, to.getYMm() + p.y() - from.getYMm(), to.getZMm() - s*x + c*z);
        }).toList(), mesh.faces());
    }

    /** Oblique view exposes frames behind the screen; the whole world-space bounding sphere fits. */
    private static StageVizCamera structureCamera(double[] b) {
        double radius = Math.sqrt(Math.pow(b[3]-b[0],2)+Math.pow(b[4]-b[1],2)+Math.pow(b[5]-b[2],2))/2;
        return StageVizMath.lookAt("Structure", new double[]{(b[0]+b[3])/2,(b[1]+b[4])/2,(b[2]+b[5])/2}, -35, -20,
                Math.max(1000, radius / Math.sin(Math.toRadians(30)) * 1.15));
    }

    @FunctionalInterface interface FrameRenderer {
        BufferedImage render(StageVizLayout layout, List<StageViz3DPanel.Item> items, List<WorldMesh> meshes, StageVizCamera camera, int width, int height);
    }
    static BufferedImage render(AppModel model, Block block) throws IOException {
        return render(model, block, StageViz3DPanel::renderDetached);
    }
    static BufferedImage render(AppModel model, Block block, FrameRenderer renderer) throws IOException {
        Prepared source = prepare(model, block);
        BufferedImage frame;
        try {
            frame = renderer.render(source.layout(), source.items(), source.worldMeshes(), source.camera(), WIDTH, VIEW_HEIGHT);
        } catch (RuntimeException | LinkageError e) {
            throw new IOException("3D-рендер недоступен: " + e.getMessage(), e);
        }
        if (frame == null) throw new IOException("3D-рендер не вернул изображение");
        return annotate(source, frame);
    }

    /** Keys occupy their own white bands. Angle values never sit over cabinets or screen names;
     * leaders end in hollow circles and remain intelligible on a monochrome print. */
    static BufferedImage annotate(Prepared source, BufferedImage frame) {
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D measure = probe.createGraphics();
        Font titleFont = new Font("Arial", Font.BOLD, 28), keyFont = new Font("Arial", Font.PLAIN, 24);
        measure.setFont(titleFont);
        List<String> titleLines = wrap(source.title(), measure.getFontMetrics(), WIDTH - 64);
        int header = 28 + titleLines.size() * 36;
        boolean angles = !source.marks().isEmpty();
        int columns = 10, rows = (source.marks().size() + columns - 1) / columns;
        int callouts = angles ? rows * 54 + 24 : 0;
        measure.setFont(keyFont);
        List<String> keys = new ArrayList<>();
        if (!source.items().isEmpty()) keys.addAll(wrap(DocumentText.get(angles ? "legend.spatial.joints" : "legend.spatial.cabinets"),
                measure.getFontMetrics(), WIDTH - 64));
        if (!source.worldMeshes().isEmpty()) keys.addAll(wrap(DocumentText.get("montage.structure.key"), measure.getFontMetrics(), WIDTH - 64));
        if (angles) keys.addAll(wrap(DocumentText.get("legend.spatial.sign"), measure.getFontMetrics(), WIDTH - 64));
        measure.dispose();
        BufferedImage result = new BufferedImage(WIDTH, header + VIEW_HEIGHT + callouts + 32 + keys.size() * 32,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.WHITE); g.fillRect(0, 0, result.getWidth(), result.getHeight());
            g.setColor(Color.BLACK); g.setFont(titleFont);
            for (int i = 0; i < titleLines.size(); i++) g.drawString(titleLines.get(i), 32, 34 + i * 36);
            g.drawImage(frame, 0, header, null);
            g.setFont(keyFont);
            // Leaders first, opaque value labels second: no line can obscure a number/sign.
            for (int i = 0; i < source.marks().size(); i++) {
                double[] p = StageVizMath.project(source.camera(), WIDTH / (double) VIEW_HEIGHT, source.marks().get(i).world());
                double px = (p[0] + 1) * WIDTH / 2, py = header + (1 - p[1]) * VIEW_HEIGHT / 2;
                int x = 80 + (i % columns) * 156, y = header + VIEW_HEIGHT + 32 + (i / columns) * 54;
                g.setStroke(new BasicStroke(3)); g.setColor(Color.BLACK);
                g.drawLine((int) px, (int) py, x, y - 10);
                g.setStroke(new BasicStroke(1)); g.setColor(Color.WHITE);
                g.drawLine((int) px, (int) py, x, y - 10);
                g.setColor(Color.WHITE); g.fill(new Ellipse2D.Double(px - 5, py - 5, 10, 10));
                g.setColor(Color.BLACK); g.draw(new Ellipse2D.Double(px - 5, py - 5, 10, 10));
            }
            for (int i = 0; i < source.marks().size(); i++) {
                int x = 80 + (i % columns) * 156, y = header + VIEW_HEIGHT + 32 + (i / columns) * 54;
                String value = (i + 1) + ": " + angleText(source.marks().get(i).angleDeg());
                int width = g.getFontMetrics().stringWidth(value);
                g.setColor(Color.WHITE); g.fillRect(x - width / 2 - 7, y - 28, width + 14, 38);
                g.setColor(Color.BLACK); g.drawString(value, x - width / 2, y);
            }
            g.setColor(Color.BLACK);
            for (int i = 0; i < keys.size(); i++)
                g.drawString(keys.get(i), 32, header + VIEW_HEIGHT + callouts + 28 + i * 32);
        } finally { g.dispose(); }
        return result;
    }

    static String angleText(double value) {
        return Math.abs(value) < .0005 ? "0°" : String.format(Locale.ROOT, "%+.2f°", value);
    }
    private static List<String> wrap(String text, FontMetrics fm, int width) {
        List<String> lines = new ArrayList<>(); StringBuilder line = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (!line.isEmpty() && fm.stringWidth(line + " " + word) > width) { lines.add(line.toString()); line.setLength(0); }
            if (!line.isEmpty()) line.append(' ');
            for (int cp : word.codePoints().toArray()) {
                String character = new String(Character.toChars(cp));
                if (!line.isEmpty() && fm.stringWidth(line + character) > width) { lines.add(line.toString()); line.setLength(0); }
                line.append(character);
            }
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }
}
