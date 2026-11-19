package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.SpecificationText.specText;

import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SurfaceProjector;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Проекторы проекционных плоскостей для спецификации (запрос 2026-11-12: «список типов проекторов, которые будут на неё
 * светить, их потом добавлять в спецификацию»). Проекторы — оборудование категории «Проекторы» библиотеки (пресет с
 * категорией CUSTOM и названием категории {@link SurfaceProjector#LIBRARY_CATEGORY}), линзы — «карты» пресета. Строки
 * агрегируются по моделям (порядок — по первому появлению): отдельно проекторы и отдельно линзы. Чистая логика.
 */
public final class ProjectorSpecCalc {

    /** Режим/раздел строки в листах спецификации. */
    public static final String SECTION = "Проекция";
    public static final String PROJECTORS = "Проекторы";
    public static final String LENSES = "Линзы проекторов";

    private ProjectorSpecCalc() {
    }

    public static List<ModularSpecCalc.Row> rows(Scene scene, Function<String, EquipmentPreset> presetById) {
        Map<String, Integer> projectors = new LinkedHashMap<>();
        Map<String, Integer> lenses = new LinkedHashMap<>();
        for (ProjectionSurface surface : scene.getProjectionSurfaces()) {
            for (SurfaceProjector p : surface.getProjectors()) {
                EquipmentPreset preset = p.getPresetId() != null ? presetById.apply(p.getPresetId()) : null;
                if (preset == null) {
                    continue;
                }
                projectors.merge(preset.getName(), p.getCount(), Integer::sum);
                if (p.getLensCardId() != null) {
                    for (SchemaCard card : preset.getCards()) {
                        if (p.getLensCardId().equals(card.getId())) {
                            lenses.merge(preset.getName() + " — " + card.getName(), p.getCount(), Integer::sum);
                        }
                    }
                }
            }
        }
        List<ModularSpecCalc.Row> out = new ArrayList<>();
        projectors.forEach((label, n) -> out.add(new ModularSpecCalc.Row(specText("projection"), specText("projectors"), label, n)));
        lenses.forEach((label, n) -> out.add(new ModularSpecCalc.Row(specText("projection"), specText("projectorLenses"), label, n)));
        return out;
    }
}
