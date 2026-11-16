package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.service.tz.TzDocument.Element;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STShd;

/**
 * Пишет {@link TzDocument} в {@code .docx} (Apache POI XWPF): страница A4, поля 2 см, заголовки акцентным цветом,
 * таблицы с цветной шапкой, картинки по ширине области текста. Файл остаётся правимым руками — заказчики и контентщики
 * дописывают ТЗ в Word.
 */
public final class TzDocxWriter {

    /** Ширина области текста A4 при полях 2 см, см. */
    private static final double TEXT_WIDTH_CM = 17.0;

    private TzDocxWriter() {
    }

    public static void write(TzDocument doc, File target) throws IOException {
        try (OutputStream out = Files.newOutputStream(target.toPath())) {
            write(doc, out);
        }
    }

    public static void write(TzDocument doc, OutputStream out) throws IOException {
        try (XWPFDocument d = new XWPFDocument()) {
            setupPage(d);
            if (doc.logoPath() != null && !doc.logoPath().isBlank()) {
                addLogo(d, doc.logoPath());
            }
            for (Element e : doc.elements()) {
                add(d, doc, e);
            }
            d.write(out);
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException e) {
            throw new IOException(e);
        }
    }

    private static void setupPage(XWPFDocument d) {
        CTSectPr sect = d.getDocument().getBody().isSetSectPr() ? d.getDocument().getBody().getSectPr()
                : d.getDocument().getBody().addNewSectPr();
        CTPageSz sz = sect.isSetPgSz() ? sect.getPgSz() : sect.addNewPgSz();
        sz.setW(BigInteger.valueOf(11906)); // A4, twips
        sz.setH(BigInteger.valueOf(16838));
        CTPageMar mar = sect.isSetPgMar() ? sect.getPgMar() : sect.addNewPgMar();
        BigInteger m = BigInteger.valueOf(1134); // 2 см
        mar.setLeft(m);
        mar.setRight(m);
        mar.setTop(m);
        mar.setBottom(m);
    }

    private static void addLogo(XWPFDocument d, String path) throws IOException, org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        BufferedImage img = ImageIO.read(new File(path));
        if (img != null) {
            picture(d, img, 25, "");
        }
    }

    private static void style(XWPFRun r, TzDocument doc, int size, boolean bold, String color) {
        r.setFontFamily(doc.fontName());
        r.setFontSize(size);
        r.setBold(bold);
        if (color != null) {
            r.setColor(color);
        }
    }

    private static void add(XWPFDocument d, TzDocument doc, Element e) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        if (e instanceof TzDocument.Heading h) {
            XWPFParagraph p = d.createParagraph();
            p.setSpacingBefore(h.level() == 1 ? 0 : 240);
            p.setSpacingAfter(120);
            XWPFRun r = p.createRun();
            style(r, doc, h.level() == 1 ? 20 : h.level() == 2 ? 15 : 12, true, doc.accentColor());
            r.setText(h.text());
        } else if (e instanceof TzDocument.Paragraph p) {
            XWPFParagraph para = d.createParagraph();
            para.setSpacingAfter(80);
            XWPFRun r = para.createRun();
            style(r, doc, 11, false, null);
            if (p.monospace()) {
                r.setFontFamily("Consolas");
                r.setBold(true);
            }
            r.setText(p.text());
        } else if (e instanceof TzDocument.Bullets b) {
            for (String item : b.items()) {
                XWPFParagraph para = d.createParagraph();
                para.setIndentationLeft(360);
                para.setIndentationHanging(240);
                para.setSpacingAfter(40);
                XWPFRun r = para.createRun();
                style(r, doc, 11, false, null);
                r.setText("•  " + item);
            }
        } else if (e instanceof TzDocument.Table t) {
            caption(d, doc, t.caption());
            table(d, doc, t.header(), t.rows(), true);
        } else if (e instanceof TzDocument.KeyValue kv) {
            caption(d, doc, kv.caption());
            List<List<String>> rows = kv.rows().stream().map(r -> List.of(r[0], r[1])).toList();
            table(d, doc, null, rows, false);
        } else if (e instanceof TzDocument.Picture pic) {
            if (pic.image() != null) {
                picture(d, pic.image(), pic.widthPercent(), pic.caption());
            }
        } else if (e instanceof TzDocument.PictureRow row) {
            pictureRow(d, row);
        } else if (e instanceof TzDocument.PageBreak) {
            d.createParagraph().createRun().addBreak(BreakType.PAGE);
        }
    }

    private static void caption(XWPFDocument d, TzDocument doc, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        XWPFParagraph p = d.createParagraph();
        p.setSpacingBefore(160);
        p.setSpacingAfter(60);
        p.setKeepNext(true);
        XWPFRun r = p.createRun();
        style(r, doc, 12, true, null);
        r.setText(text);
    }

    private static void table(XWPFDocument d, TzDocument doc, List<String> header, List<List<String>> rows, boolean firstColumnNarrow) {
        int cols = header != null ? header.size() : rows.get(0).size();
        XWPFTable table = d.createTable(1 + (header != null ? rows.size() : rows.size() - 1), cols);
        table.setWidth("100%");
        int r = 0;
        if (header != null) {
            XWPFTableRow hr = table.getRow(0);
            for (int c = 0; c < cols; c++) {
                cell(hr.getCell(c), doc, header.get(c), true, doc.accentColor());
            }
            r = 1;
        }
        for (int i = 0; i < rows.size(); i++) {
            XWPFTableRow row = header != null ? table.getRow(r + i) : table.getRow(i);
            for (int c = 0; c < cols; c++) {
                boolean key = header == null && c == 0;
                cell(row.getCell(c), doc, c < rows.get(i).size() ? rows.get(i).get(c) : "", key, null);
            }
        }
        d.createParagraph().setSpacingAfter(60);
    }

    private static void cell(XWPFTableCell cell, TzDocument doc, String text, boolean bold, String headerFill) {
        XWPFParagraph p = cell.getParagraphs().get(0);
        XWPFRun run = p.createRun();
        style(run, doc, 10, bold, headerFill != null ? "FFFFFF" : null);
        run.setText(text);
        if (headerFill != null) {
            cell.getCTTc().addNewTcPr().addNewShd().setVal(STShd.CLEAR);
            cell.getCTTc().getTcPr().getShd().setFill(headerFill);
        }
    }

    /** Ряд картинок: таблица без границ, по ячейке на картинку; ширина ячейки — доля ширины текста картинки. */
    private static void pictureRow(XWPFDocument d, TzDocument.PictureRow row) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        int n = row.pictures().size();
        XWPFTable t = d.createTable(1, n);
        t.setInsideHBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setInsideVBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setTopBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setBottomBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setLeftBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setRightBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        for (int i = 0; i < n; i++) {
            TzDocument.Picture p = row.pictures().get(i);
            XWPFTableCell cell = t.getRow(0).getCell(i);
            cell.getCTTc().addNewTcPr().addNewTcW().setW(java.math.BigInteger.valueOf(
                    Math.round(TEXT_WIDTH_CM / 2.54 * 1440 * p.widthPercent() / 100.0)));
            double wCm = TEXT_WIDTH_CM * p.widthPercent() / 100.0;
            double hCm = wCm * p.image().getHeight() / Math.max(1, p.image().getWidth());
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(toRgb(p.image()), "png", png);
            XWPFParagraph pp = cell.getParagraphs().get(0);
            pp.setAlignment(ParagraphAlignment.CENTER);
            pp.createRun().addPicture(new ByteArrayInputStream(png.toByteArray()), XWPFDocument.PICTURE_TYPE_PNG, "image.png",
                    Units.toEMU(wCm / 2.54 * 72), Units.toEMU(hCm / 2.54 * 72));
            if (p.caption() != null && !p.caption().isBlank()) {
                XWPFParagraph c = cell.addParagraph();
                c.setAlignment(ParagraphAlignment.CENTER);
                XWPFRun cr = c.createRun();
                cr.setItalic(true);
                cr.setFontSize(8);
                cr.setText(p.caption());
            }
        }
        d.createParagraph().setSpacingAfter(120);
    }

    private static void picture(XWPFDocument d, BufferedImage img, int widthPercent, String caption) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(toRgb(img), "png", png);
        double wCm = TEXT_WIDTH_CM * Math.max(10, Math.min(100, widthPercent)) / 100.0;
        double hCm = wCm * img.getHeight() / Math.max(1, img.getWidth());
        double maxH = 22.0; // выше области текста A4 не растягиваем
        if (hCm > maxH) {
            wCm = wCm * maxH / hCm;
            hCm = maxH;
        }
        XWPFParagraph p = d.createParagraph();
        p.setAlignment(ParagraphAlignment.CENTER);
        p.setSpacingBefore(120);
        XWPFRun r = p.createRun();
        r.addPicture(new ByteArrayInputStream(png.toByteArray()), XWPFDocument.PICTURE_TYPE_PNG, "image.png",
                Units.toEMU(wCm / 2.54 * 72), Units.toEMU(hCm / 2.54 * 72));
        if (caption != null && !caption.isBlank()) {
            XWPFParagraph c = d.createParagraph();
            c.setAlignment(ParagraphAlignment.CENTER);
            c.setSpacingAfter(120);
            XWPFRun cr = c.createRun();
            cr.setItalic(true);
            cr.setFontSize(9);
            cr.setText(caption);
        }
    }

    private static BufferedImage toRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB || src.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return src;
        }
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = rgb.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return rgb;
    }
}
