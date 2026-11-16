package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaEdge;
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
 * Баг-репорт 2026-11-15: сначала на схему вставили контроллеры и нарисовали связи, потом связали блоки с контроллерами в
 * расключении — связи «сломались». Причина: привязка пересобирает карты блока, и новые гнёзда получали свежие id, а связи
 * продолжали указывать на старые. Теперь id гнёзд переносятся на одноимённые новые, а связи на гнёзда без пары уходят на
 * сам блок.
 */
class LinkControllerKeepsEdgesTest {

    @Test
    void edgesDrawnBeforeLinkingStillPointAtRealPortsAfterwards(@TempDir Path dir) {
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

        SchemaNode src = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "Src", 0, 0, null);
        CardPort out = model.addCardToNode(src, "Out", List.of(new CardPort("Ethernet", PortDirection.OUT, 1))).getPorts().get(0);
        SchemaNode ctrl = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "VX", 300, 0, null);
        CardPort eth = model.addCardToNode(ctrl, "In", List.of(new CardPort("Ethernet", PortDirection.IN, 1))).getPorts().get(0);
        CardPort hdmi = model.addCardToNode(ctrl, "Video", List.of(new CardPort("HDMI 2.0", PortDirection.IN, 1))).getPorts().get(0);
        SchemaEdge viaEthernet = model.addSchemaEdge(SchemaMode.SIGNAL, src.getId(), out.getId(), ctrl.getId(), eth.getId(), null);
        SchemaEdge viaHdmi = model.addSchemaEdge(SchemaMode.SIGNAL, src.getId(), null, ctrl.getId(), hdmi.getId(), null);

        String ethId = eth.getId();
        model.linkSchemaNodeToController(ctrl, ci.getId());

        List<String> realIds = ctrl.getCards().stream().flatMap(c -> c.getPorts().stream()).map(CardPort::getId).toList();
        assertTrue(realIds.contains(viaEthernet.getToPortId()), "связь указывает на реальное гнездо пересобранного блока");
        assertEquals(ethId, viaEthernet.getToPortId(), "id гнезда с тем же разъёмом сохранён");
        assertNull(viaHdmi.getToPortId(), "у реального контроллера нет такого разъёма — связь идёт на сам блок");
    }
}
