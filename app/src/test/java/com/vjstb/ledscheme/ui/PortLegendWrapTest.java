package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;

/** To-Do v3.0, пп. 11 и 17: значение ячейки «Легенды портов» переносится по ширине колонки (раньше обрезалось «…»). */
class PortLegendWrapTest {

    private static FontMetrics fm() {
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        return img.createGraphics().getFontMetrics(new Font(Font.SERIF, Font.PLAIN, 12));
    }

    @Test
    void entriesStayWholeAndNoLineIsWiderThanTheColumn() {
        FontMetrics fm = fm();
        int width = fm.stringWidth("Контроллер 2 P1-13,") + 6;
        List<String> lines = SchemaNodeContent.wrapCell(fm, "Контроллер 2 P1-13, Контроллер 3 P1-13", width);
        assertEquals(2, lines.size(), "две записи — две строки");
        assertEquals("Контроллер 2 P1-13,", lines.get(0));
        assertEquals("Контроллер 3 P1-13", lines.get(1));
        for (String l : lines) {
            assertTrue(fm.stringWidth(l) <= width);
        }
    }

    @Test
    void aSingleVeryLongEntryIsBrokenByWordsAndThenByCharacters() {
        FontMetrics fm = fm();
        int width = 60;
        List<String> lines = SchemaNodeContent.wrapCell(fm, "Контроллер_очень_длинное_название P1-13", width);
        assertTrue(lines.size() >= 3);
        for (String l : lines) {
            assertTrue(fm.stringWidth(l) <= width, "строка влезает: " + l);
        }
        assertEquals(List.of(""), SchemaNodeContent.wrapCell(fm, "", 100));
        assertEquals(List.of("—"), SchemaNodeContent.wrapCell(fm, "—", 100));
    }
}
