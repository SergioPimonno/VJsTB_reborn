package com.vjstb.ledscheme.service.tz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Editing one mask must survive save/copy and change the same frame in PDF preview and Word. */
class TzVisualLayoutTest {
    private static final TzDataSource DATA = new TzDataSource() {
        public List<Item> items(TzBlock.Source source) { return List.of(new Item("one", "First", "First", 100, 200, ""), new Item("two", "Second", "Second", 100, 200, "")); }
        public BufferedImage mask(TzBlock.Source source, Item item, int max) { return new BufferedImage(100, 200, BufferedImage.TYPE_INT_RGB); }
        public BufferedImage canvasPlan(int max) { return null; }
        public Map<String, String> builtinVariables() { return Map.of(); }
    };

    @Test void perMaskLayoutsRoundTripAndCopiesRemainIndependent() throws Exception {
        TzTemplate template = new TzTemplate(); TzBlock b = new TzBlock(TzBlock.Type.IMAGE); template.getBlocks().add(b);
        TzLayout image = new TzLayout(); image.setWidthPercent(30); image.setLeftPercent(20); image.setHeightPt(150); image.setCrop(true);
        b.getImageLayouts().put("SCREENS:one", image); template.getLogoLayout().setWidthPercent(42);
        ObjectMapper mapper = new ObjectMapper();
        TzTemplate restored = mapper.readValue(mapper.writeValueAsBytes(template), TzTemplate.class);
        assertEquals(30, restored.getBlocks().get(0).getImageLayouts().get("SCREENS:one").getWidthPercent());
        assertFalse(restored.getBlocks().get(0).getImageLayouts().containsKey("SCREENS:two"));
        assertEquals(42, restored.getLogoLayout().getWidthPercent());
        var copy = restored.copy(); copy.getBlocks().get(0).getImageLayouts().get("SCREENS:one").setWidthPercent(60);
        assertEquals(30, restored.getBlocks().get(0).getImageLayouts().get("SCREENS:one").getWidthPercent());
        assertEquals(restored.getBlocks().get(0).getId(), restored.snapshot().getBlocks().get(0).getId());
        assertNotEquals(restored.getBlocks().get(0).getId(), restored.copy().getBlocks().get(0).getId());
    }

    @Test void manualImageKeepsItsOwnSizeWhileOtherMasksStillUseAutomaticLayout() throws Exception {
        TzTemplate t = new TzTemplate(); TzBlock b = new TzBlock(TzBlock.Type.IMAGE); t.getBlocks().add(b);
        TzLayout image = new TzLayout(); image.setWidthPercent(30); image.setLeftPercent(10); image.setHeightPt(90); image.setCaptionVisible(false);
        b.getImageLayouts().put("SCREENS:one", image);
        TzDocument doc = TzDocumentBuilder.build(t, DATA);
        TzDocument.Picture first = (TzDocument.Picture) doc.elements().get(0);
        assertEquals("SCREENS:one", first.key()); assertEquals(30, first.layout().getWidthPercent());
        var preview = TzPdfWriter.preview(doc);
        var frame = preview.hits().stream().filter(h -> h.imageKey().equals("SCREENS:one")).findFirst().orElseThrow();
        assertEquals(frame.parentWidth() * .30, frame.width(), .02); assertEquals(90, frame.height(), .02);
        assertEquals(56.7 + frame.parentWidth() * .10, frame.x(), .02);
        assertTrue(preview.hits().stream().anyMatch(h -> h.blockId().equals(b.getId()) && h.imageKey().equals("SCREENS:two")));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); TzDocxWriter.write(doc, bytes);
        try (XWPFDocument word = new XWPFDocument(new ByteArrayInputStream(bytes.toByteArray()))) {
            var drawing = word.getParagraphs().get(0).getRuns().get(0).getCTR().getDrawingArray(0).getInlineArray(0);
            assertEquals(90 * 12700, drawing.getExtent().getCy());
            assertFalse(word.getParagraphs().stream().anyMatch(p -> p.getText().contains("First")), "Hidden caption must not leak into export");
            assertTrue(word.getParagraphs().get(0).getIndentationLeft() > 0);
        }
    }

    @Test void blockWidthAndHeightAffectPdfHitBoxAndEditableWordContainer() throws Exception {
        TzTemplate t = new TzTemplate(); TzBlock b = new TzBlock(TzBlock.Type.TEXT); b.setText("Editable text in a resized block"); t.getBlocks().add(b);
        b.getLayout().setWidthPercent(60); b.getLayout().setLeftPercent(20); b.getLayout().setHeightPt(110);
        TzDocument doc = TzDocumentBuilder.build(t, DATA); var preview = TzPdfWriter.preview(doc);
        var frame = preview.hits().stream().filter(h -> h.blockId().equals(b.getId())).findFirst().orElseThrow();
        assertEquals(110, frame.height(), .02); assertEquals(frame.parentWidth() * .6, frame.width(), .02);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); TzDocxWriter.write(doc, bytes);
        try (XWPFDocument word = new XWPFDocument(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(1, word.getTables().size());
            assertTrue(word.getTables().get(0).getText().contains("Editable text"));
            assertEquals(2200, word.getTables().get(0).getRow(0).getHeight());
        }
    }
}
