package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.i18n.UiText;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/**
 * Операции со списком раскладок 3D-сцены у сцены проекта (создать, переименовать, дублировать, удалить) и
 * синхронизация размещений с экранами сцены. Образец — {@code service.room.RoomLayouts}.
 */
public final class StageVizLayouts {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Зазор между экранами при начальной расстановке, мм. */
    public static final double DEFAULT_GAP_MM = 1000;

    private StageVizLayouts() {
    }

    public static StageVizLayout create(Scene scene, String name) {
        StageVizLayout l = new StageVizLayout(
                uniqueName(scene, name, UiText.get("sceneMedia", "layout.defaultName", scene.getStageVizLayouts().size() + 1), null));
        scene.getStageVizLayouts().add(l);
        reindex(scene);
        return l;
    }

    public static void rename(Scene scene, StageVizLayout layout, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (!trimmed.isEmpty() && !trimmed.equals(layout.getName())) {
            layout.setName(uniqueName(scene, trimmed, trimmed, layout));
        }
    }

    public static StageVizLayout duplicate(Scene scene, StageVizLayout source) {
        try {
            StageVizLayout copy = MAPPER.readValue(MAPPER.writeValueAsString(source), StageVizLayout.class);
            copy.setId(UUID.randomUUID().toString());
            copy.setName(uniqueName(scene, UiText.get("sceneMedia", "layout.copyName", source.getName()), UiText.get("sceneMedia", "layout.copyName", source.getName()), null));
            List<StageVizLayout> list = scene.getStageVizLayouts();
            list.add(Math.min(Math.max(0, list.indexOf(source)) + 1, list.size()), copy);
            reindex(scene);
            return copy;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(UiText.get("sceneMedia", "layout.copyFailed"), e);
        }
    }

    public static void delete(Scene scene, StageVizLayout layout) {
        scene.getStageVizLayouts().remove(layout);
        reindex(scene);
    }

    public static void reindex(Scene scene) {
        List<StageVizLayout> list = scene.getStageVizLayouts();
        for (int i = 0; i < list.size(); i++) {
            list.get(i).setOrderIndex(i);
        }
    }

    /**
     * Приводит размещения в соответствие с экранами сцены: у новых экранов появляется размещение (в ряд правее
     * уже стоящих), у удалённых размещение пропадает. Возвращает {@code true}, если что-то изменилось.
     */
    public static boolean syncWithScreens(StageVizLayout layout, List<Screen> screens, ToDoubleFunction<Screen> widthMm) {
        boolean changed = layout.getPlacements().removeIf(p -> screens.stream().noneMatch(s -> s.getId().equals(p.getScreenId())));
        Set<String> known = new HashSet<>();
        double nextX = Double.NEGATIVE_INFINITY;
        for (StageVizPlacement p : layout.getPlacements()) {
            known.add(p.getScreenId());
        }
        List<StageVizPlacement> fresh = new ArrayList<>();
        List<Double> widths = new ArrayList<>();
        for (Screen s : screens) {
            if (!known.contains(s.getId())) {
                fresh.add(new StageVizPlacement(s.getId(), 0, 0, 0, 0));
                widths.add(widthMm.applyAsDouble(s));
            }
        }
        if (fresh.isEmpty()) {
            return changed;
        }
        if (layout.getPlacements().isEmpty()) {
            StageVizMath.arrangeRow(fresh, widths, DEFAULT_GAP_MM);
        } else {
            for (StageVizPlacement p : layout.getPlacements()) {
                Screen s = screens.stream().filter(x -> x.getId().equals(p.getScreenId())).findFirst().orElse(null);
                double w = s != null ? widthMm.applyAsDouble(s) : 0;
                nextX = Math.max(nextX, p.getXMm() + w / 2);
            }
            double x = nextX + DEFAULT_GAP_MM;
            for (int i = 0; i < fresh.size(); i++) {
                fresh.get(i).setXMm(x + widths.get(i) / 2);
                x += widths.get(i) + DEFAULT_GAP_MM;
            }
        }
        layout.getPlacements().addAll(fresh);
        return true;
    }

    private static String uniqueName(Scene scene, String requested, String fallback, StageVizLayout except) {
        String base = requested == null || requested.isBlank() ? fallback : requested.trim();
        String name = base;
        int n = 2;
        while (nameTaken(scene, name, except)) {
            name = base + " " + n++;
        }
        return name;
    }

    private static boolean nameTaken(Scene scene, String name, StageVizLayout except) {
        for (StageVizLayout l : scene.getStageVizLayouts()) {
            if (l != except && name.equalsIgnoreCase(l.getName())) {
                return true;
            }
        }
        return false;
    }
}
