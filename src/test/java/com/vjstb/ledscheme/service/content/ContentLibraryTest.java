package com.vjstb.ledscheme.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** «Маппинг»: открытие файлов контента — PNG с альфой сохраняет прозрачность, GIF собирается в кадры с задержками и
 *  зацикливанием, битый/отсутствующий/неподдержанный файл не роняет приложение, а объясняется текстом. */
class ContentLibraryTest {

    private static BufferedImage solid(int w, int h, int argb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Src);
        g.setColor(new Color(argb, true));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return img;
    }

    @Test
    void pngKeepsItsAlphaChannel(@TempDir Path dir) throws Exception {
        File f = dir.resolve("a.png").toFile();
        BufferedImage img = solid(4, 4, 0x80FF0000);
        ImageIO.write(img, "png", f);
        ContentLibrary lib = new ContentLibrary();
        ContentSource src = lib.get(f.getPath());
        assertNotNull(src);
        assertEquals(4, src.width());
        assertEquals(0, src.durationSec());
        assertEquals(0x80, src.frame(0, true).getRGB(1, 1) >>> 24);
    }

    @Test
    void missingBrokenAndUnsupportedFilesAreReportedNotThrown(@TempDir Path dir) throws Exception {
        ContentLibrary lib = new ContentLibrary();
        assertNull(lib.get(dir.resolve("nope.png").toString()));
        assertTrue(lib.errorFor(dir.resolve("nope.png").toString()).contains("не найден"));
        File bad = dir.resolve("bad.png").toFile();
        java.nio.file.Files.writeString(bad.toPath(), "not an image");
        assertNull(lib.get(bad.getPath()));
        assertNotNull(lib.errorFor(bad.getPath()));
        File video = dir.resolve("clip.mp4").toFile();
        java.nio.file.Files.writeString(video.toPath(), "x");
        assertNull(lib.get(video.getPath()));
        assertTrue(lib.errorFor(video.getPath()).contains("не поддерживается"));
        assertNull(lib.get(""));
    }

    @Test
    void changedFileIsReloaded(@TempDir Path dir) throws Exception {
        File f = dir.resolve("a.png").toFile();
        ImageIO.write(solid(4, 4, 0xFFFF0000), "png", f);
        ContentLibrary lib = new ContentLibrary();
        assertEquals(4, lib.get(f.getPath()).width());
        ImageIO.write(solid(8, 8, 0xFF00FF00), "png", f);
        f.setLastModified(f.lastModified() + 5000);
        assertEquals(8, lib.get(f.getPath()).width());
    }

    /** Двухкадровый GIF: красный 0,5 с, затем синий 0,5 с. */
    private static File twoFrameGif(Path dir) throws Exception {
        File f = dir.resolve("anim.gif").toFile();
        ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(f)) {
            w.setOutput(out);
            w.prepareWriteSequence(null);
            int[] colors = {0xFFFF0000, 0xFF0000FF};
            for (int c : colors) {
                BufferedImage frame = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = frame.createGraphics();
                g.setColor(new Color(c));
                g.fillRect(0, 0, 8, 8);
                g.dispose();
                ImageWriteParam param = w.getDefaultWriteParam();
                IIOMetadata md = w.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame), param);
                String fmt = md.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) md.getAsTree(fmt);
                IIOMetadataNode gce = new IIOMetadataNode("GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", "50");
                gce.setAttribute("transparentColorIndex", "0");
                root.appendChild(gce);
                md.setFromTree(fmt, root);
                w.writeToSequence(new IIOImage(frame, null, md), param);
            }
            w.endWriteSequence();
        } finally {
            w.dispose();
        }
        return f;
    }

    @Test
    void animatedGifPicksTheFrameByTimeAndLoops(@TempDir Path dir) throws Exception {
        ContentLibrary lib = new ContentLibrary();
        ContentSource src = lib.get(twoFrameGif(dir).getPath());
        assertNotNull(src, lib.errorFor(twoFrameGif(dir).getPath()));
        assertEquals(1.0, src.durationSec(), 1e-6);
        assertTrue((src.frame(0.1, true).getRGB(2, 2) & 0xFF0000) != 0, "первый кадр красный");
        assertTrue((src.frame(0.7, true).getRGB(2, 2) & 0xFF) != 0, "второй кадр синий");
        assertTrue((src.frame(1.1, true).getRGB(2, 2) & 0xFF0000) != 0, "после конца зациклено на первый");
        assertTrue((src.frame(5, false).getRGB(2, 2) & 0xFF) != 0, "без цикла остаётся последний кадр");
    }
}
