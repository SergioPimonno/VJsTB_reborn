package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Подпись блока-конвертера (CVT): режим подключённого контроллера «Main»/«Backup» дописывается в скобках, а у смешанного
 * контроллера (и основные, и резервные порты) подпись не меняется (запрос 2026-11-16). Имя блока при этом не правится —
 * это вычисляемая надпись.
 */
class ConverterModeLabelTest {

    @Test
    void mainOnlyBackupOnlyAndMixedControllers(@TempDir Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        model.selectProject(model.addProject("P"));
        var scene = model.addScene("S");
        model.selectScene(scene);
        CabinetType ct = new CabinetType();
        ct.setName("T");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setResolutionWidth(128);
        ct.setResolutionHeight(128);
        CabinetType type = model.addCabinetType(ct);
        Screen screen = model.addScreen("A", type.getId(), 2, 2, 0, 0);
        model.selectScreen(screen);
        EquipmentPreset preset = model.addControllerPreset("VX", "", 4, 1000, 0, false, List.of());
        ControllerInstance ci = model.addControllerToScreen(screen, preset.getId(), null);

        SchemaNode controller = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "VX", 0, 0, null);
        model.linkSchemaNodeToController(controller, ci.getId());
        SchemaNode cvt = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONVERTER, "CVT-1", 300, 0, null);
        assertNull(model.converterModeLabel(scene, cvt), "без связи с контроллером подпись не меняется");
        model.addSchemaEdge(SchemaMode.SIGNAL, cvt.getId(), null, controller.getId(), null, null);
        List<String> ids = screen.getCabinets().stream().map(CabinetInstance::getId).limit(1).toList();
        model.addSignalChain(1, false, ids);
        assertEquals("Main", model.converterModeLabel(scene, cvt));
        model.setSignalBackupPortLink(1, 2); // тот же контроллер занят и как основной, и как резервный
        assertNull(model.converterModeLabel(scene, cvt), "смешанный контроллер — подпись не меняем");
    }
}
