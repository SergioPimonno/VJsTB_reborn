package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.service.tz.TzDocument.Element;
import com.vjstb.ledscheme.model.TzLayout;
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
            if (doc.pageNumbers()) {
                var footer = d.createFooter(org.apache.poi.wp.usermodel.HeaderFooterType.DEFAULT);
                var p = footer.createParagraph(); p.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
                p.getCTP().addNewFldSimple().setInstr("PAGE");
                p.createRun().setText(" / ");
                p.getCTP().addNewFldSimple().setInstr("NUMPAGES");
            }
            if (doc.sections().isEmpty() && doc.logoPath() != null && !doc.logoPath().isBlank()) {
                try {
                    BufferedImage logo = ImageIO.read(new File(doc.logoPath()));
                    if (logo != null) picture(d, new TzDocument.Picture("", logo, 25, "logo", doc.logoLayout()), TEXT_WIDTH_CM);
                } catch (IOException ex) { add(d, doc, new TzDocument.Paragraph(com.vjstb.ledscheme.i18n.UiText.get("sceneMediaUi", "brief.logoReadFailed"), false), TEXT_WIDTH_CM); }
            }
            if (doc.sections().isEmpty()) for (Element e : doc.elements()) add(d, doc, e, TEXT_WIDTH_CM);
            else for (var row : TzRows.arrange(doc.sections())) {
                if (row.size() == 1) section(d, doc, row.getFirst());
                else row(d, doc, row);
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

    /** A borderless cell preserves block width/offset/minimum height while keeping text editable in Word. */
    private static void section(XWPFDocument d, TzDocument doc, TzRows.Column column) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        var section = column.section();
        TzLayout layout = section.layout();
        double width = TEXT_WIDTH_CM * column.widthPercent() / 100;
        int start = d.getBodyElements().size();
        for (Element e : section.elements()) add(d, doc, e, width);
        int end = d.getBodyElements().size();
        if (layout.isDefault() || start == end) return;
        XWPFParagraph before = d.createParagraph(); before.setSpacingBefore(0); before.setSpacingAfter((int) Math.round(layout.getBeforePt() * 20));
        before.createRun().setFontSize(1);
        XWPFTable box = d.createTable(1, 1);
        box.setWidth((int) Math.round(width / 2.54 * 1440));
        box.removeBorders();
        box.setCellMargins(0, 0, 0, 0);
        var indent = box.getCTTbl().getTblPr().addNewTblInd();
        indent.setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA);
        indent.setW(BigInteger.valueOf(Math.round(column.leftPercent() * TEXT_WIDTH_CM / 100 / 2.54 * 1440)));
        box.getRow(0).setHeight((int) Math.round(layout.getHeightPt() * 20));
        XWPFTableCell cell = box.getRow(0).getCell(0);
        cell.removeParagraph(0);
        for (var element : List.copyOf(d.getBodyElements().subList(start, end))) {
            if (element instanceof XWPFParagraph p) cell.getCTTc().addNewP().set(p.getCTP());
            else if (element instanceof XWPFTable table) cell.getCTTc().addNewTbl().set(table.getCTTbl());
        }
        if (cell.getCTTc().sizeOfPArray() == 0) cell.getCTTc().addNewP();
        for (int i = end - 1; i >= start; i--) d.removeBodyElement(i);
        XWPFParagraph after = d.createParagraph(); after.setSpacingAfter((int) Math.round(layout.getAfterPt() * 20));
        after.createRun().setFontSize(1);
    }

    /** A row can contain any block type, including a logo, without flattening editable text to an image. */
    private static void row(XWPFDocument d, TzDocument doc, List<TzRows.Column> columns) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        int start = d.getBodyElements().size();
        List<List<org.apache.poi.xwpf.usermodel.IBodyElement>> contents = new java.util.ArrayList<>();
        for (var column : columns) {
            int first = d.getBodyElements().size();
            var layout = column.section().layout();
            if (layout.getBeforePt() > 0) {
                var p = d.createParagraph(); p.setSpacingAfter((int) Math.round(layout.getBeforePt() * 20)); p.createRun().setFontSize(1);
            }
            for (Element e : column.section().elements()) add(d, doc, e, TEXT_WIDTH_CM * column.widthPercent() / 100);
            if (layout.getAfterPt() > 0) {
                var p = d.createParagraph(); p.setSpacingAfter((int) Math.round(layout.getAfterPt() * 20)); p.createRun().setFontSize(1);
            }
            contents.add(List.copyOf(d.getBodyElements().subList(first, d.getBodyElements().size())));
        }
        int end = d.getBodyElements().size();
        List<Double> widths = new java.util.ArrayList<>(); List<Integer> owners = new java.util.ArrayList<>();
        double cursor = 0;
        for (int i = 0; i < columns.size(); i++) {
            var column = columns.get(i); double gap = column.leftPercent() - cursor;
            if (gap > .001) { widths.add(gap); owners.add(-1); }
            widths.add(column.widthPercent()); owners.add(i); cursor = column.leftPercent() + column.widthPercent();
        }
        if (cursor < 99.999) { widths.add(100 - cursor); owners.add(-1); }
        XWPFTable table = d.createTable(1, widths.size()); table.removeBorders(); table.setCellMargins(0, 0, 0, 0);
        table.setWidth((int) Math.round(TEXT_WIDTH_CM / 2.54 * 1440));
        table.getCTTbl().getTblPr().addNewTblLayout().setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType.FIXED);
        var grid = table.getCTTbl().getTblGrid();
        if (grid == null) grid = table.getCTTbl().addNewTblGrid();
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0);
        double minHeight = columns.stream().mapToDouble(c -> c.section().layout().getHeightPt()).max().orElse(0);
        table.getRow(0).setHeight((int) Math.round(minHeight * 20));
        for (int i = 0; i < widths.size(); i++) {
            long twips = Math.max(1, Math.round(TEXT_WIDTH_CM / 2.54 * 1440 * widths.get(i) / 100));
            grid.addNewGridCol().setW(BigInteger.valueOf(twips));
            var cell = table.getRow(0).getCell(i); cell.setWidth(Long.toString(twips));
            int owner = owners.get(i); if (owner < 0) continue;
            cell.setVerticalAlignment(switch (columns.get(owner).section().layout().getVerticalAlign()) {
                case TOP -> XWPFTableCell.XWPFVertAlign.TOP;
                case CENTER -> XWPFTableCell.XWPFVertAlign.CENTER;
                case BOTTOM -> XWPFTableCell.XWPFVertAlign.BOTTOM;
            });
            cell.removeParagraph(0);
            for (var element : contents.get(owner)) {
                if (element instanceof XWPFParagraph p) cell.getCTTc().addNewP().set(p.getCTP());
                else if (element instanceof XWPFTable t) cell.getCTTc().addNewTbl().set(t.getCTTbl());
            }
            if (cell.getCTTc().sizeOfPArray() == 0) cell.getCTTc().addNewP();
        }
        for (int i = end - 1; i >= start; i--) d.removeBodyElement(i);
        d.createParagraph().setSpacingAfter(0);
    }

    private static void style(XWPFRun r, TzDocument doc, int size, boolean bold, String color) {
        r.setFontFamily(doc.fontName());
        r.setFontSize(size);
        r.setBold(bold);
        if (color != null) {
            r.setColor(color);
        }
    }

    private static void add(XWPFDocument d, TzDocument doc, Element e, double parentWidthCm) throws IOException,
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
                picture(d, pic, parentWidthCm);
            }
        } else if (e instanceof TzDocument.PictureRow row) {
            pictureRow(d, row, parentWidthCm);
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
    private static void pictureRow(XWPFDocument d, TzDocument.PictureRow row, double parentWidthCm) throws IOException,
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
                    Math.round(parentWidthCm / 2.54 * 1440 * p.widthPercent() / 100.0)));
            double wCm = parentWidthCm * p.widthPercent() / 100.0;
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

    private static void picture(XWPFDocument d, TzDocument.Picture pic, double parentWidthCm) throws IOException,
            org.apache.poi.openxml4j.exceptions.InvalidFormatException {
        BufferedImage img = pic.image();
        TzLayout layout = pic.layout();
        String caption = layout != null && !layout.isCaptionVisible() ? "" : pic.caption();
        double wCm = parentWidthCm * (layout == null ? pic.widthPercent() : layout.getWidthPercent()) / 100.0;
        double hCm = wCm * img.getHeight() / Math.max(1, img.getWidth());
        if (layout != null && layout.getHeightPt() > 0) {
            hCm = layout.getHeightPt() / 72 * 2.54;
            img = TzImageFrames.fit(img, wCm / hCm, layout.isCrop());
        }
        double maxH = 22.0; // выше области текста A4 не растягиваем
        if (hCm > maxH) {
            wCm = wCm * maxH / hCm;
            hCm = maxH;
        }
        XWPFParagraph p = d.createParagraph();
        p.setAlignment(layout == null || layout.getLeftPercent() < 0 ? ParagraphAlignment.CENTER : ParagraphAlignment.LEFT);
        if (layout != null && layout.getLeftPercent() >= 0) p.setIndentationLeft((int) Math.round(Math.min(parentWidthCm - wCm, parentWidthCm * layout.getLeftPercent() / 100) / 2.54 * 1440));
        p.setSpacingBefore(120 + (layout == null ? 0 : (int) Math.round(layout.getBeforePt() * 20)));
        p.setSpacingAfter(layout == null ? 0 : (int) Math.round(layout.getAfterPt() * 20));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(toRgb(img), "png", png);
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
