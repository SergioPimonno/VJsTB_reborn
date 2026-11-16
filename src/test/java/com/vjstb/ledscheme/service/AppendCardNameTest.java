package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaNode;
import java.util.List;
import org.junit.jupiter.api.Test;

/** To-Do v3.0, п. 14: карта с флагом дописывает своё название к подписи блока (один раз), без флага — ничего не меняет,
 *  а флаг переживает {@code copy()} (карты узла — копии шаблонов пресета). */
class AppendCardNameTest {

    private static SchemaCard card(String name, boolean append) {
        SchemaCard c = new SchemaCard(name, null);
        c.setAppendToNodeName(append);
        return c;
    }

    @Test
    void flaggedCardNameIsAppendedOnce() {
        SchemaNode n = new SchemaNode();
        n.setLabel("Видеопроцессор");
        AppModel.appendCardNamesToLabel(n, List.of(card("HDMI 2.0", true), card("HDMI 2.0", true), card("SDI", false)));
        assertEquals("Видеопроцессор (HDMI 2.0)", n.getLabel());
    }

    @Test
    void unflaggedCardsLeaveLabelAlone() {
        SchemaNode n = new SchemaNode();
        n.setLabel("Блок");
        AppModel.appendCardNamesToLabel(n, List.of(card("A", false)));
        assertEquals("Блок", n.getLabel());
    }

    @Test
    void flagSurvivesCopy() {
        assertTrue(card("A", true).copy().isAppendToNodeName());
    }
}
