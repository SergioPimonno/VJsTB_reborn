package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import javax.swing.JList;
import javax.swing.JScrollPane;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * To-Do v3.0, п. 22: в редакторе ТЗ текст не сворачивался и обрезался — форма блока вылезала за край с горизонтальной
 * прокруткой, длинные названия блоков уходили в «…». Теперь формы идут по ширине окна, названия блоков переносятся.
 */
class TzEditorLayoutTest {

    private static void collect(Container c, java.util.List<Component> out) {
        for (Component ch : c.getComponents()) {
            out.add(ch);
            if (ch instanceof Container cc) {
                collect(cc, out);
            }
        }
    }

    @Test
    void formsFollowTheWindowWidthAndBlockRowsAreUniform(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        System.setProperty("ave.data", dir.toString());
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            TzEditorDialog d = new TzEditorDialog(null, m, null);
            d.setSize(1000, 700);
            d.validate();
            java.util.List<Component> all = new java.util.ArrayList<>();
            collect(d, all);
            boolean listChecked = false;
            for (Component c : all) {
                if (c instanceof JScrollPane sp && sp.getWidth() > 0 && sp.getViewport().getView() instanceof javax.swing.JPanel) {
                    assertFalse(sp.getHorizontalScrollBar().isVisible(),
                            "форма в окне прокрутки не должна требовать горизонтальной прокрутки: "
                                    + sp.getViewport().getView().getClass().getName() + " " + sp.getSize()
                                    + " pref=" + sp.getViewport().getView().getPreferredSize());
                }
                if (c instanceof JList<?> list && list.getModel().getSize() > 3) {
                    // самая длинная подпись блока шаблона по умолчанию переносится на 2+ строки
                    int maxH = 0;
                    int minH = Integer.MAX_VALUE;
                    for (int i = 0; i < list.getModel().getSize(); i++) {
                        java.awt.Rectangle r = list.getCellBounds(i, i);
                        maxH = Math.max(maxH, r.height);
                        minH = Math.min(minH, r.height);
                    }
                    assertEquals(minH, maxH, "строки списка блоков одной высоты (без пустых полей от переносов)");
                    assertTrue(maxH <= 40, "строка списка блоков компактна: " + maxH);
                    listChecked = true;
                }
            }
            assertTrue(listChecked, "список блоков найден");
            d.dispose();
        });
    }
}
