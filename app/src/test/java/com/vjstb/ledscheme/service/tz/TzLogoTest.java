package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** A valid logo path was silently ignored by the preview although Word/PDF already supported it. */
class TzLogoTest {
    @Test
    void previewAndBothExportsIncludeTheLogoFromACyrillicPath(@TempDir Path dir) throws Exception {
        Path logo = dir.resolve("ТЗ с пробелами/лого.png");
        Files.createDirectories(logo.getParent());
        BufferedImage image = new BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB);
        for (int y = 10; y < 30; y++) for (int x = 20; x < 60; x++) image.setRGB(x, y, 0xffff0000);
        ImageIO.write(image, "png", logo.toFile());
        TzDocument doc = new TzDocument("Arial", "1F4E79", logo.toString(), List.of(new TzDocument.Heading("Content brief", 1)));
        Path images = Files.createDirectory(dir.resolve("preview"));
        String html = TzHtmlPreview.toHtml(doc, images.toFile());
        assertTrue(html.contains("<img "));
        assertTrue(html.indexOf("<img ") < html.indexOf("Content brief"));
        BufferedImage preview = ImageIO.read(images.resolve("p1.png").toFile());
        assertEquals(140, preview.getWidth());
        assertEquals(70, preview.getHeight());
        assertEquals(0, preview.getRGB(0, 0) >>> 24, "PNG transparency must survive preview scaling");
        assertEquals(0xffff0000, preview.getRGB(70, 35));
        ByteArrayOutputStream word = new ByteArrayOutputStream();
        TzDocxWriter.write(doc, word);
        try (XWPFDocument parsed = new XWPFDocument(new ByteArrayInputStream(word.toByteArray()))) {
            assertEquals(1, parsed.getAllPictures().size());
            assertEquals(1, parsed.getParagraphs().get(0).getRuns().get(0).getEmbeddedPictures().size());
        }
        ByteArrayOutputStream pdfBytes = new ByteArrayOutputStream();
        TzPdfWriter.write(doc, pdfBytes);
        try (var pdf = Loader.loadPDF(pdfBytes.toByteArray())) {
            assertEquals(1, pdf.getNumberOfPages());
            int pictures = 0;
            for (var name : pdf.getPage(0).getResources().getXObjectNames()) {
                if (pdf.getPage(0).getResources().getXObject(name) instanceof PDImageXObject) pictures++;
            }
            assertEquals(1, pictures);
        }
    }

    @Test
    void unreadableLogoIsReportedWithoutHidingTheDocument(@TempDir Path dir) {
        TzDocument doc = new TzDocument("Arial", "1F4E79", dir.resolve("missing.png").toString(),
                List.of(new TzDocument.Heading("Still visible", 1)));
        String html = TzHtmlPreview.toHtml(doc, dir.toFile());
        assertTrue(html.contains(UiText.get("sceneMediaUi", "brief.logoReadFailed")));
        assertTrue(html.contains("Still visible"));
        assertFalse(html.contains("<img "));
    }
}
