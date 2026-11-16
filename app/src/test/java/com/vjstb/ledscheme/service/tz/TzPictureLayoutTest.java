package com.vjstb.ledscheme.service.tz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** To-Do v3.0, п. 4: узкие маски — в ряд по ширине страницы, широкие — на всю ширину. */
class TzPictureLayoutTest {

    private static TzDocument.Picture pic(String name, int w, int h) {
        return new TzDocument.Picture(name, new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), 100);
    }

    @Test
    void narrowMasksShareARowAndWideOnesTakeTheFullWidth() {
        List<TzDocument.Element> out = TzPictureLayout.layout(List.of(
                pic("left", 768, 1920), pic("right", 768, 1920), pic("third", 768, 1920),
                pic("center", 8064, 2496), pic("tail", 768, 1920)));
        assertEquals(3, out.size());
        TzDocument.PictureRow row = assertInstanceOf(TzDocument.PictureRow.class, out.get(0));
        assertEquals(3, row.pictures().size(), "три узкие — в один ряд");
        int sum = row.pictures().stream().mapToInt(TzDocument.Picture::widthPercent).sum();
        assertTrue(sum + 2 * TzPictureLayout.GAP_PERCENT <= 101, "ряд с зазорами влезает в страницу: " + sum);
        TzDocument.Picture wide = assertInstanceOf(TzDocument.Picture.class, out.get(1));
        assertEquals(100, wide.widthPercent(), "широкая — на всю ширину");
        TzDocument.Picture single = assertInstanceOf(TzDocument.Picture.class, out.get(2));
        assertTrue(single.widthPercent() < 100 && single.widthPercent() >= 40,
                "одиночная высокая не растягивается на всю ширину: " + single.widthPercent());
    }

    @Test
    void writersAcceptRowsWithoutErrors() throws Exception {
        TzDocument.PictureRow row = (TzDocument.PictureRow) TzPictureLayout.layout(List.of(
                pic("a", 768, 1920), pic("b", 768, 1920), pic("c", 768, 1920))).get(0);
        TzDocument doc = new TzDocument("Arial", "1F4E79", null, List.of(new TzDocument.Heading("Маски", 1), row));
        ByteArrayOutputStream docx = new ByteArrayOutputStream();
        TzDocxWriter.write(doc, docx);
        assertTrue(docx.size() > 1000);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        TzPdfWriter.write(doc, pdf);
        assertTrue(pdf.size() > 1000);
        java.io.File dir = java.nio.file.Files.createTempDirectory("tzrow").toFile();
        String html = TzHtmlPreview.toHtml(doc, dir);
        assertEquals(3, html.split("<img ", -1).length - 1, "в превью три картинки в одной таблице-ряду");
    }
}
