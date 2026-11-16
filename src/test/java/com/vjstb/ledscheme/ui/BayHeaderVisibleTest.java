package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.NodeSide;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Баг-репорт 2026-11-15 (To-Do v3.0, п. 23): карту с ОДНОЙ группой гнёзд перетащили на нижнюю/верхнюю сторону блока, и её
 * название пропало (шапка единственной группы на TOP/BOTTOM не рисовалась никогда). Теперь шапка не рисуется только когда
 * на её месте стоит скобка развёрнутой группы; у одногнёздной группы название видно.
 */
class BayHeaderVisibleTest {

    private int differingPixels(BufferedImage a, BufferedImage b) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    void singleGroupCardKeepsItsNameWhenMovedToTheBottom(@TempDir Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "w.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        SchemaNode node = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "PixelHue", 20, 20, null);
        node.setWidth(420);
        node.setHeight(260);
        model.addCardToNode(node, "Выход", List.of(new CardPort("Ethernet", PortDirection.OUT, 4)));
        CardPort mvr = model.addCardToNode(node, "MVR", List.of(new CardPort("HDMI", PortDirection.OUT, 1)))
                .getPorts().get(0);
        model.setPortPlacement(node, mvr.getId(), NodeSide.BOTTOM, null);

        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "s.json")));
        SchemaCanvasPanel canvas = new SchemaCanvasPanel(model, SchemaMode.SIGNAL, settings);
        BufferedImage withName = canvas.renderImage(520, 340, false, 1.0);
        node.getCards().get(1).setName("");
        BufferedImage withoutName = canvas.renderImage(520, 340, false, 1.0);
        assertTrue(differingPixels(withName, withoutName) > 20, "название карты «MVR» нарисовано на нижней стороне");
    }
}
