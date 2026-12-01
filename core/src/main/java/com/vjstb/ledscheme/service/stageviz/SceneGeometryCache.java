package com.vjstb.ledscheme.service.stageviz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.ScreenLogic;
import java.util.*;

/** Per-model bounded cache shared by the two views. A pose/camera/selection change never rebuilds cabinet meshes.
 * Value signatures catch in-place cabinet edits and undo replacing Screen instances, without serializing an
 * entire Screen (controllers, wiring and other unrelated data) on every lookup. */
public final class SceneGeometryCache {
    private final ObjectMapper mapper = new ObjectMapper();
    private record TypeKey(double width, double height, Double depth, Object shape, double rotation, Double concave, Double convex) {
        static TypeKey of(CabinetType t) { return t == null ? null : new TypeKey(t.getWidthMm(), t.getHeightMm(), t.getDepthMm(),
                t.getShape(), t.getRotationDeg(), t.getMaxConcaveAngleDeg(), t.getMaxConvexAngleDeg()); }
    }
    private record CabinetKey(int row, int col, double x, double y, boolean hidden, Object shape, Integer rotation, TypeKey type) { }
    private record FloorCell(int row, int col, boolean hidden, boolean manual) { }
    private record Key(int rows, int cols, ScreenMountType mount, ScreenPath path, Object curve, double radius,
            TypeKey type, List<CabinetKey> cabinets, JsonNode frame, JsonNode cup, List<FloorCell> floor, int teeth) { }
    private record Entry(Key key, StageVizCabinetLayout.Layout geometry) { }
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);

    public synchronized StageVizCabinetLayout.Layout get(Screen screen, CabinetType type, Workspace workspace) {
        Map<CabinetType, TypeKey> types = new IdentityHashMap<>();
        List<CabinetKey> cabinets = new ArrayList<>(screen.getCabinets().size());
        for (CabinetInstance c : screen.getCabinets()) {
            var effective = ScreenLogic.effectiveType(c, type, workspace);
            cabinets.add(new CabinetKey(c.getRowIndex(), c.getColIndex(), c.getOffsetXMm(), c.getOffsetYMm(), c.isHidden(),
                    c.getShapeOverride(), c.getRotationOverride(), types.computeIfAbsent(effective, TypeKey::of)));
        }
        boolean floor = screen.getMountType() == ScreenMountType.FLOOR;
        Key key = new Key(screen.getRows(), screen.getCols(), screen.getMountType(), screen.getScreenPath(),
                screen.getStructureCurveType(), screen.getStructureCurveRadiusMm(), types.computeIfAbsent(type, TypeKey::of), cabinets,
                floor ? mapper.valueToTree(workspace.structureFrameTypeById(screen.getStructureFrameTypeId())) : null,
                floor ? mapper.valueToTree(workspace.structureFrameTypeById(screen.getStructureCupTypeId())) : null,
                floor ? screen.getFloorFrameCells().stream().map(c -> new FloorCell(c.getRow(),c.getCol(),c.isHidden(),c.isManual())).toList() : List.of(),
                floor ? screen.getFloorTeethPerCabinet() : 0);
        Entry entry = entries.get(screen.getId());
        if (entry != null && key.equals(entry.key())) return entry.geometry();
        var geometry = StageVizCabinetLayout.of(screen, type, workspace);
        entries.put(screen.getId(), new Entry(key, geometry));
        while (entries.size() > 128) entries.remove(entries.keySet().iterator().next());
        return geometry;
    }
    public synchronized void clear() { entries.clear(); }
}
