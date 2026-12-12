package com.vjstb.ledscheme.service.tz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import java.io.*;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Optional numbering must survive template copies and affect both export formats without adding footers to old templates. */
class TzPageNumbersTest {
    @Test void flagSurvivesJsonAndCopiesAndIsOffForOldTemplates() throws Exception {
        ObjectMapper json = new ObjectMapper(); TzTemplate t = new TzTemplate();
        assertFalse(json.readValue("{}", TzTemplate.class).isPageNumbers());
        t.setPageNumbers(true); assertTrue(t.copy().isPageNumbers()); assertTrue(t.snapshot().isPageNumbers());
        assertTrue(json.readValue(json.writeValueAsString(t), TzTemplate.class).isPageNumbers());
    }
    @Test void pdfNumbersEveryPageAndWordUsesDynamicFields() throws Exception {
        for (boolean enabled : new boolean[]{false, true}) {
            TzDocument doc = new TzDocument("Arial", "1F4E79", null,
                    List.of(new TzDocument.Paragraph("Первый лист", false), new TzDocument.PageBreak(),
                            new TzDocument.Paragraph("Второй лист", false)), List.of(), new TzLayout(), enabled);
            ByteArrayOutputStream out = new ByteArrayOutputStream(); TzPdfWriter.write(doc, out);
            try (var pdf = Loader.loadPDF(out.toByteArray())) {
                assertEquals(2, pdf.getNumberOfPages()); String text = new PDFTextStripper().getText(pdf);
                assertEquals(enabled, text.contains("1 / 2")); assertEquals(enabled, text.contains("2 / 2"));
            }
            out.reset(); TzDocxWriter.write(doc, out);
            try (XWPFDocument word = new XWPFDocument(new ByteArrayInputStream(out.toByteArray()))) {
                assertEquals(enabled ? 1 : 0, word.getFooterList().size());
                if (enabled) { String xml = word.getFooterList().get(0)._getHdrFtr().xmlText(); assertTrue(xml.contains("PAGE")); assertTrue(xml.contains("NUMPAGES")); }
            }
            assertEquals(2, TzPdfWriter.preview(doc).pages().size());
        }
    }
}
