package com.vjstb.ledscheme.service.tz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** The logo must move like other blocks, and mixed rows must paginate and remain editable in Word. */
class TzRowsTest {
    private static final TzDataSource EMPTY = new TzDataSource() {
        public List<Item> items(TzBlock.Source s) { return List.of(); }
        public BufferedImage mask(TzBlock.Source s, Item i, int size) { return null; }
        public BufferedImage canvasPlan(int size) { return null; }
        public Map<String, String> builtinVariables() { return Map.of(); }
    };
    private TzTemplate header(Path dir) throws Exception {
        var image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); g.setColor(java.awt.Color.WHITE); g.fillRect(0,0,200,100); g.setColor(java.awt.Color.BLACK);
        g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 48)); g.drawString("LOGO", 12, 65); g.dispose();
        Path logo = dir.resolve("logo.png"); ImageIO.write(image, "png", logo.toFile());
        TzTemplate t = new TzTemplate(); t.setLogoPath(logo.toString());
        var heading = new TzBlock(TzBlock.Type.HEADING); heading.setTitle("Техническое задание на производство видеоконтента"); heading.setLevel(1);
        heading.getLayout().setWidthPercent(70); heading.getLayout().setVerticalAlign(TzLayout.VerticalAlign.CENTER); t.getBlocks().add(heading);
        t.setLogoIndex(1); t.getLogoLayout().setWidthPercent(25); t.getLogoLayout().setBesidePrevious(true); t.getLogoLayout().setVerticalAlign(TzLayout.VerticalAlign.CENTER);
        var text = new TzBlock(TzBlock.Type.TEXT); text.setText("Текст документа после заголовка и логотипа."); t.getBlocks().add(text);
        return t;
    }

    @Test void logoOrderAndRowSettingsSurviveCopyAndJson(@TempDir Path dir) throws Exception {
        TzTemplate t = header(dir);
        assertTrue(t.moveSection("logo", 1)); assertEquals(2, t.getLogoIndex());
        assertFalse(t.moveSection("logo", 1));
        assertTrue(t.moveSection(t.getBlocks().getLast().getId(), 1)); assertEquals(1, t.getLogoIndex());
        var mapper = new ObjectMapper(); var restored = mapper.readValue(mapper.writeValueAsBytes(t), TzTemplate.class);
        assertEquals(1, restored.getLogoIndex()); assertEquals(1, restored.copy().getLogoIndex());
        assertTrue(restored.getLogoLayout().isBesidePrevious()); assertEquals(TzLayout.VerticalAlign.CENTER, restored.getLogoLayout().getVerticalAlign());
        assertEquals(List.of(t.getBlocks().getFirst().getId(), "logo", t.getBlocks().getLast().getId()),
                TzDocumentBuilder.build(restored, EMPTY).sections().stream().map(TzDocument.Section::id).toList());
    }

    @Test void headingAndLogoShareAHorizontalRowInPdfAndEditableWord(@TempDir Path dir) throws Exception {
        var t = header(dir); var doc = TzDocumentBuilder.build(t, EMPTY); var preview = TzPdfWriter.preview(doc);
        var title = preview.hits().stream().filter(h -> h.blockId().equals(t.getBlocks().getFirst().getId())).findFirst().orElseThrow();
        var logo = preview.hits().stream().filter(h -> h.blockId().equals("logo")).findFirst().orElseThrow();
        assertEquals(title.page(), logo.page()); assertTrue(title.x() + title.width() < logo.x());
        assertEquals(title.y() + title.height()/2, logo.y() + logo.height()/2, 5);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); TzDocxWriter.write(doc, bytes);
        try (XWPFDocument word = new XWPFDocument(new ByteArrayInputStream(bytes.toByteArray()))) {
            var row = word.getTables().getFirst().getRow(0);
            assertTrue(row.getCell(0).getText().contains("Техническое задание"));
            assertEquals(org.apache.poi.xwpf.usermodel.XWPFTableCell.XWPFVertAlign.CENTER, row.getCell(0).getVerticalAlignment());
            assertEquals(1, word.getAllPictures().size());
            assertTrue(word.getParagraphs().stream().anyMatch(p -> p.getText().contains("после заголовка")));
        }
        String artifacts = System.getProperty("tz.row.artifacts");
        if (artifacts != null) {
            Path out = Path.of(artifacts); Files.createDirectories(out);
            Files.write(out.resolve("row-check.docx"), bytes.toByteArray()); TzPdfWriter.write(doc, out.resolve("row-check.pdf").toFile());
            ImageIO.write(preview.pages().getFirst(), "png", out.resolve("row-check.png").toFile());
        }
    }

    @Test void longTextColumnsReusePagesAndTheFollowingBlockStartsAfterBothColumns() throws Exception {
        var t = new TzTemplate();
        for (String side : List.of("LEFT", "RIGHT")) {
            var b = new TzBlock(TzBlock.Type.TEXT); b.getLayout().setWidthPercent(48); b.getLayout().setBesidePrevious(side.equals("RIGHT"));
            b.setText((side + " line\n").repeat(100) + side + " LAST"); t.getBlocks().add(b);
        }
        var tail = new TzBlock(TzBlock.Type.TEXT); tail.setText("FOLLOWING BLOCK"); t.getBlocks().add(tail);
        var doc = TzDocumentBuilder.build(t, EMPTY); ByteArrayOutputStream bytes = new ByteArrayOutputStream(); TzPdfWriter.write(doc, bytes);
        try (var pdf = Loader.loadPDF(bytes.toByteArray())) {
            assertTrue(pdf.getNumberOfPages() >= 3); assertTrue(pdf.getNumberOfPages() <= 4, "Columns must share overflow pages");
            String text = new PDFTextStripper().getText(pdf);
            assertTrue(text.contains("LEFT LAST")); assertTrue(text.contains("RIGHT LAST"));
            assertTrue(text.indexOf("FOLLOWING BLOCK") > text.indexOf("LEFT LAST"));
            assertTrue(text.indexOf("FOLLOWING BLOCK") > text.indexOf("RIGHT LAST"));
        }
    }

    @Test void aRowMovesTogetherWhenThereIsNotEnoughRoom(@TempDir Path dir) throws Exception {
        var t = header(dir); var filler = new TzBlock(TzBlock.Type.TEXT); filler.setText("Previous content"); filler.getLayout().setHeightPt(650);
        t.getBlocks().addFirst(filler); t.setLogoIndex(2); t.getLogoLayout().setHeightPt(100);
        var preview = TzPdfWriter.preview(TzDocumentBuilder.build(t, EMPTY));
        var title = preview.hits().stream().filter(h -> h.blockId().equals(t.getBlocks().get(1).getId())).findFirst().orElseThrow();
        var logo = preview.hits().stream().filter(h -> h.blockId().equals("logo")).findFirst().orElseThrow();
        assertEquals(1, title.page()); assertEquals(title.page(), logo.page());
    }
}
