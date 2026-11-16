package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** To-Do v3.0, п. 1: подгонка блока под гнёзда раньше всегда считала группы развёрнутыми и растягивала блок, даже когда
 *  в профиле группы свёрнуты. Теперь берётся режим профиля: при «всегда свёрнуто» блок не выше, чем при «развёрнуто». */
class AutoFitCollapseModeTest {

    private static int heightFor(Path dir, Boolean collapsed) {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "w" + collapsed + ".json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        m.setGroupCollapseDefault(mode -> collapsed);
        SchemaNode n = m.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Блок", 0, 0, null);
        n.setHeight(10);
        n.setWidth(10);
        m.addCardToNode(n, "Карта", List.of(new CardPort("HDMI", PortDirection.OUT, 8)));
        m.autoFitNodeToPorts(n);
        return (int) n.getHeight();
    }

    @Test
    void collapsedProfileGivesShorterBlockThanExpanded(@TempDir Path dir) {
        int expanded = heightFor(dir, Boolean.FALSE);
        int collapsed = heightFor(dir, Boolean.TRUE);
        assertTrue(collapsed < expanded, "свёрнутые группы: " + collapsed + " < развёрнутые: " + expanded);
    }
}
