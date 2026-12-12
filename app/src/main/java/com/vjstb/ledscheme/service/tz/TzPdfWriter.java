package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.TzLayout;
import com.vjstb.ledscheme.service.tz.TzDocument.Element;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Пишет {@link TzDocument} в векторный {@code .pdf} (Apache PDFBox): A4, поля 2 см, перенос строк и таблиц по страницам,
 * картинки по ширине области текста. Шрифт — TrueType с кириллицей из системы по имени из шаблона (Arial и т.п.), при
 * отсутствии — DejaVu/Liberation; встраивается подмножеством, поэтому PDF читается на любой машине.
 */
public final class TzPdfWriter {

    private static final float MARGIN = 56.7f; // 2 см
    private static final float PAGE_W = PDRectangle.A4.getWidth();
    private static final float PAGE_H = PDRectangle.A4.getHeight();
    private static final float TEXT_W = PAGE_W - 2 * MARGIN;
    private static final float LEADING = 1.3f;

    private TzPdfWriter() {
    }

    /** Coordinates use PDF points with a top-left origin, also used by the interactive editor. */
    public record Hit(String blockId, String imageKey, int page, float x, float y, float width, float height, float parentWidth) { }
    public record Preview(List<BufferedImage> pages, List<Hit> hits) { }

    public static Preview preview(TzDocument doc) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            Pen pen = draw(doc, pdf);
            var renderer = new org.apache.pdfbox.rendering.PDFRenderer(pdf);
            List<BufferedImage> pages = new ArrayList<>();
            for (int i = 0; i < pdf.getNumberOfPages(); i++) pages.add(renderer.renderImage(i, 1.25f));
            return new Preview(pages, List.copyOf(pen.hits));
        }
    }

    /** Есть ли в системе шрифт для вывода (для тестов и сообщений пользователю). */
    public static boolean fontAvailable(String family) {
        return findFont(family, false) != null;
    }

    public static void write(TzDocument doc, File target) throws IOException {
        try (OutputStream out = Files.newOutputStream(target.toPath())) {
            write(doc, out);
        }
    }

    public static void write(TzDocument doc, OutputStream out) throws IOException {
        try (PDDocument pdf = new PDDocument()) { draw(doc, pdf); pdf.save(out); }
    }

    private static Pen draw(TzDocument doc, PDDocument pdf) throws IOException {
        File regular = findFont(doc.fontName(), false);
        if (regular == null) {
            throw new IOException(UiText.get("sceneMediaUi", "briefPdf.fontMissing", doc.fontName()));
        }
        File bold = findFont(doc.fontName(), true);
        File mono = findMono();
        Pen pen = new Pen(pdf, PDType0Font.load(pdf, regular),
                PDType0Font.load(pdf, bold != null ? bold : regular),
                PDType0Font.load(pdf, mono != null ? mono : regular), hex(doc.accentColor()));
        if (doc.sections().isEmpty() && doc.logoPath() != null && !doc.logoPath().isBlank()) {
            try {
                BufferedImage logo = ImageIO.read(new File(doc.logoPath()));
                if (logo != null) {
                    pen.blockId = "logo";
                    pen.picture(new TzDocument.Picture("", logo, 25, "logo", doc.logoLayout()));
                }
            } catch (IOException ex) { pen.element(new TzDocument.Paragraph(UiText.get("sceneMediaUi", "brief.logoReadFailed"), false)); }
        }
        if (doc.sections().isEmpty()) for (Element e : doc.elements()) pen.element(e);
        else for (var row : TzRows.arrange(doc.sections())) pen.row(row);
        if (pdf.getNumberOfPages() == 0) pen.newPage();
        pen.close();
        if (doc.pageNumbers()) {
            int total = pdf.getNumberOfPages();
            for (int i = 0; i < total; i++) {
                try (PDPageContentStream footer = new PDPageContentStream(pdf, pdf.getPage(i),
                        PDPageContentStream.AppendMode.APPEND, true, true)) {
                    String label = (i + 1) + " / " + total;
                    float width = pen.regular.getStringWidth(label) * 9 / 1000;
                    footer.setNonStrokingColor(Color.DARK_GRAY); footer.beginText(); footer.setFont(pen.regular, 9);
                    footer.newLineAtOffset((PAGE_W - width) / 2, MARGIN / 2); footer.showText(label); footer.endText();
                }
            }
        }
        return pen;
    }

    // ---- рисование ----

    private static final class Pen {
        final PDDocument pdf;
        final PDType0Font regular;
        final PDType0Font bold;
        final PDType0Font mono;
        final Color accent;
        PDPageContentStream cs;
        float y;
        int page = -1;
        boolean measuring;
        float firstPageNeed;
        float left = MARGIN, areaWidth = TEXT_W;
        String blockId = "";
        final List<Hit> hits = new ArrayList<>();

        void hit(String key, float x, float top, float w, float h, float parentWidth) {
            if (!measuring) hits.add(new Hit(blockId, key, page, x, PAGE_H - top, w, Math.max(8, h), parentWidth));
        }

        void section(TzRows.Column column) throws IOException {
            TzDocument.Section section = column.section();
            blockId = section.id();
            TzLayout layout = section.layout();
            areaWidth = TEXT_W * (float) column.widthPercent() / 100;
            left = MARGIN + TEXT_W * (float) column.leftPercent() / 100;
            need((float) layout.getBeforePt() + 16);
            y -= (float) layout.getBeforePt();
            int first = page;
            float top = y;
            for (Element e : section.elements()) element(e);
            if (first == page) y = Math.max(MARGIN, Math.min(y, top - (float) layout.getHeightPt()));
            int last = page;
            boolean logoImage = blockId.equals("logo") && section.elements().stream().anyMatch(TzDocument.Picture.class::isInstance);
            if (!measuring && !logoImage) for (int p = first; p <= last; p++) {
                float t = p == first ? top : PAGE_H - MARGIN;
                float bottom = p == last ? y : MARGIN;
                hits.add(new Hit(blockId, blockId.equals("logo") ? "logo" : "", p, left, PAGE_H - t, areaWidth, Math.max(10, t - bottom), TEXT_W));
            }
            y -= (float) layout.getAfterPt();
            left = MARGIN; areaWidth = TEXT_W;
        }

        /** Measure with the same wrapping and page-break code, but without producing PDF operators. */
        record Size(float height, float reserve) { }
        Size measure(TzRows.Column column) throws IOException {
            int savedPage = page; float savedY = y;
            measuring = true; page = 0; y = PAGE_H - MARGIN; firstPageNeed = 0;
            try { section(column); return new Size(page * (PAGE_H - 2 * MARGIN) + PAGE_H - MARGIN - y, firstPageNeed); }
            finally { measuring = false; page = savedPage; y = savedY; }
        }

        void row(List<TzRows.Column> columns) throws IOException {
            if (columns.size() == 1) { section(columns.getFirst()); return; }
            List<Float> heights = new ArrayList<>(); float max = 0, reserve = 0;
            for (var column : columns) { Size size = measure(column); heights.add(size.height()); max = Math.max(max, size.height()); reserve = Math.max(reserve, size.reserve()); }
            need(Math.min(Math.max(max, reserve), PAGE_H - 2 * MARGIN));
            int startPage = page, endPage = page; float top = y, bottom = y;
            for (int i = 0; i < columns.size(); i++) {
                var column = columns.get(i); float extra = max <= PAGE_H - 2 * MARGIN ? Math.max(0, max - heights.get(i)) : 0;
                float offset = switch (column.section().layout().getVerticalAlign()) { case TOP -> 0; case CENTER -> extra / 2; case BOTTOM -> extra; };
                goTo(startPage, top - offset);
                section(column);
                if (page > endPage) { endPage = page; bottom = y; } else if (page == endPage) bottom = Math.min(bottom, y);
            }
            goTo(endPage, bottom);
        }

        void goTo(int target, float top) throws IOException {
            if (cs != null) cs.close();
            while (pdf.getNumberOfPages() <= target) pdf.addPage(new PDPage(PDRectangle.A4));
            page = target; cs = new PDPageContentStream(pdf, pdf.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true); y = top;
        }
        final Map<PDType0Font, Map<Integer, Boolean>> glyphs = new HashMap<>();

        Pen(PDDocument pdf, PDType0Font regular, PDType0Font bold, PDType0Font mono, Color accent) {
            this.pdf = pdf;
            this.regular = regular;
            this.bold = bold;
            this.mono = mono;
            this.accent = accent;
        }

        void newPage() throws IOException {
            if (measuring) { page++; y = PAGE_H - MARGIN; }
            else goTo(page + 1, PAGE_H - MARGIN);
        }

        void close() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
        }

        void need(float h) throws IOException {
            if (measuring && page == 0) firstPageNeed = Math.max(firstPageNeed, PAGE_H - MARGIN - y + h);
            if (page < 0 || y - h < MARGIN) {
                newPage();
            }
        }

        // замена символов, которых нет в шрифте (иначе PDFBox бросает IllegalArgumentException)
        String safe(PDType0Font f, String s) {
            StringBuilder sb = new StringBuilder();
            Map<Integer, Boolean> cache = glyphs.computeIfAbsent(f, k -> new HashMap<>());
            s.codePoints().forEach(cp -> {
                if (cp == '\t') {
                    sb.append(' ');
                    return;
                }
                boolean ok = cache.computeIfAbsent(cp, c -> {
                    try {
                        f.encode(new String(Character.toChars(c)));
                        return true;
                    } catch (IOException | IllegalArgumentException ex) {
                        return false;
                    }
                });
                sb.appendCodePoint(ok ? cp : '?');
            });
            return sb.toString();
        }

        float width(PDType0Font f, String s, float size) throws IOException {
            return f.getStringWidth(s) / 1000f * size;
        }

        List<String> wrap(PDType0Font f, String text, float size, float maxW) throws IOException {
            List<String> lines = new ArrayList<>();
            String t = safe(f, text);
            StringBuilder cur = new StringBuilder();
            for (String word : t.split(" ")) {
                String cand = cur.length() == 0 ? word : cur + " " + word;
                if (width(f, cand, size) <= maxW) {
                    cur = new StringBuilder(cand);
                    continue;
                }
                if (cur.length() > 0) {
                    lines.add(cur.toString());
                    cur = new StringBuilder();
                }
                // слово длиннее строки (например, шаблон имени файла) — режем по символам
                String w = word;
                while (width(f, w, size) > maxW && w.length() > 1) {
                    int n = w.length();
                    while (n > 1 && width(f, w.substring(0, n), size) > maxW) {
                        n--;
                    }
                    lines.add(w.substring(0, n));
                    w = w.substring(n);
                }
                cur = new StringBuilder(w);
            }
            lines.add(cur.toString());
            return lines;
        }

        void textLine(PDType0Font f, String s, float size, float x, Color color) throws IOException {
            if (measuring) return;
            cs.beginText();
            cs.setFont(f, size);
            cs.setNonStrokingColor(color);
            cs.newLineAtOffset(x, y - size);
            cs.showText(s);
            cs.endText();
        }

        /** Абзац текста с переносом; возвращает использованную высоту. */
        void paragraph(PDType0Font f, String text, float size, float x, float maxW, Color color, float after)
                throws IOException {
            for (String line : wrap(f, text, size, maxW)) {
                need(size * LEADING);
                textLine(f, line, size, x, color);
                y -= size * LEADING;
            }
            y -= after;
        }

        void element(Element e) throws IOException {
            if (e instanceof TzDocument.Heading h) {
                float size = h.level() == 1 ? 20 : h.level() == 2 ? 15 : 12;
                if (page >= 0) {
                    y -= h.level() == 1 ? 0 : 10;
                }
                need(size * LEADING * 2); // заголовок не остаётся один в конце страницы
                paragraph(bold, h.text(), size, left, areaWidth, accent, 5);
            } else if (e instanceof TzDocument.Paragraph p) {
                paragraph(p.monospace() ? mono : regular, p.text(), 11, left, areaWidth, Color.BLACK, 4);
            } else if (e instanceof TzDocument.Bullets b) {
                for (String item : b.items()) {
                    List<String> lines = wrap(regular, item, 11, areaWidth - 16);
                    for (int i = 0; i < lines.size(); i++) {
                        need(11 * LEADING);
                        if (i == 0) {
                            textLine(regular, safe(regular, "•"), 11, left + 4, Color.BLACK);
                        }
                        textLine(regular, lines.get(i), 11, left + 16, Color.BLACK);
                        y -= 11 * LEADING;
                    }
                    y -= 2;
                }
                y -= 4;
            } else if (e instanceof TzDocument.Table t) {
                caption(t.caption());
                table(t.header(), t.rows());
            } else if (e instanceof TzDocument.KeyValue kv) {
                caption(kv.caption());
                List<List<String>> rows = new ArrayList<>();
                for (String[] r : kv.rows()) {
                    rows.add(List.of(r[0], r[1]));
                }
                table(null, rows);
            } else if (e instanceof TzDocument.Picture pic) {
                if (pic.image() != null) {
                    picture(pic);
                }
            } else if (e instanceof TzDocument.PictureRow row) {
                pictureRow(row);
            } else if (e instanceof TzDocument.PageBreak) {
                newPage();
            }
        }

        void caption(String text) throws IOException {
            if (text != null && !text.isBlank()) {
                need(12 * LEADING * 3);
                y -= 6;
                paragraph(bold, text, 12, left, areaWidth, Color.BLACK, 3);
            }
        }

        void table(List<String> header, List<List<String>> rows) throws IOException {
            int cols = header != null ? header.size() : rows.get(0).size();
            float[] w = columnWidths(header, rows, cols);
            if (header != null) {
                drawRow(header, w, true);
            }
            for (List<String> r : rows) {
                drawRow(r, w, false, header);
            }
            y -= 8;
        }

        float[] columnWidths(List<String> header, List<List<String>> rows, int cols) throws IOException {
            float[] want = new float[cols];
            for (int c = 0; c < cols; c++) {
                float m = header != null ? width(bold, safe(bold, header.get(c)), 10) : 0;
                for (List<String> r : rows) {
                    if (c < r.size()) {
                        m = Math.max(m, width(regular, safe(regular, r.get(c)), 10));
                    }
                }
                want[c] = Math.max(40, m + 12);
            }
            float sum = 0;
            for (float v : want) {
                sum += v;
            }
            float[] w = new float[cols];
            // таблица «параметр — значение»: узкий ключ, широкое значение
            if (header == null && cols == 2) {
                w[0] = Math.min(areaWidth * 0.3f, want[0]);
                w[1] = areaWidth - w[0];
                return w;
            }
            float k = sum > areaWidth ? areaWidth / sum : 1f;
            float rest = areaWidth - sum * k;
            for (int c = 0; c < cols; c++) {
                w[c] = want[c] * k + rest / cols; // свободное место делим поровну, чтобы таблица была во всю ширину
            }
            return w;
        }

        void drawRow(List<String> cells, float[] w, boolean head) throws IOException {
            drawRow(cells, w, head, null);
        }

        void drawRow(List<String> cells, float[] w, boolean head, List<String> repeatHeader) throws IOException {
            PDType0Font f = head ? bold : regular;
            List<List<String>> wrapped = new ArrayList<>();
            int maxLines = 1;
            for (int c = 0; c < w.length; c++) {
                List<String> l = wrap(f, c < cells.size() ? cells.get(c) : "", 10, w[c] - 8);
                wrapped.add(l);
                maxLines = Math.max(maxLines, l.size());
            }
            float h = maxLines * 10 * LEADING + 6;
            if (page < 0 || y - h < MARGIN) {
                newPage();
                if (repeatHeader != null && !head) {
                    drawRow(repeatHeader, w, true); // шапка повторяется на новой странице
                }
            }
            float x = left;
            if (!measuring) {
            for (int c = 0; c < w.length; c++) {
                if (head) {
                    cs.setNonStrokingColor(accent);
                    cs.addRect(x, y - h, w[c], h);
                    cs.fill();
                }
                cs.setStrokingColor(new Color(0x99, 0x99, 0x99));
                cs.setLineWidth(0.5f);
                cs.addRect(x, y - h, w[c], h);
                cs.stroke();
                float ty = y - 3;
                for (String line : wrapped.get(c)) {
                    cs.beginText();
                    cs.setFont(f, 10);
                    cs.setNonStrokingColor(head ? Color.WHITE : Color.BLACK);
                    cs.newLineAtOffset(x + 4, ty - 10);
                    cs.showText(line);
                    cs.endText();
                    ty -= 10 * LEADING;
                }
                x += w[c];
            }
            }
            y -= h;
        }

        /** Ряд картинок слева направо: ширины по долям области текста, подписи под каждой (с переносом по её ширине). */
        void pictureRow(TzDocument.PictureRow row) throws IOException {
            float gap = areaWidth * (float) (TzPictureLayout.GAP_PERCENT / 100);
            float maxPicH = 0;
            float maxCapH = 0;
            List<float[]> sizes = new ArrayList<>();
            List<List<String>> caps = new ArrayList<>();
            for (TzDocument.Picture p : row.pictures()) {
                float w = areaWidth * p.widthPercent() / 100f;
                float h = w * p.image().getHeight() / Math.max(1, p.image().getWidth());
                sizes.add(new float[]{w, h});
                maxPicH = Math.max(maxPicH, h);
                List<String> lines = p.caption() == null || p.caption().isBlank() ? List.of()
                        : wrap(regular, p.caption(), 8, w);
                caps.add(lines);
                maxCapH = Math.max(maxCapH, lines.size() * 8 * LEADING);
            }
            need(maxPicH + maxCapH + 16);
            y -= 6;
            float total = -gap;
            for (float[] sz : sizes) {
                total += sz[0] + gap;
            }
            float x = left + (areaWidth - total) / 2;
            float top = y;
            if (!measuring) {
            for (int i = 0; i < sizes.size(); i++) {
                TzDocument.Picture p = row.pictures().get(i);
                float[] sz = sizes.get(i);
                PDImageXObject img = LosslessFactory.createFromImage(pdf, toRgb(p.image()));
                cs.drawImage(img, x, top - sz[1], sz[0], sz[1]);
                hit(p.key(), x, top, sz[0], sz[1], areaWidth);
                float cy = top - sz[1] - 4;
                for (String line : caps.get(i)) {
                    float lw = width(regular, line, 8);
                    cy -= 8 * LEADING;
                    cs.beginText();
                    cs.setFont(regular, 8);
                    cs.setNonStrokingColor(Color.DARK_GRAY);
                    cs.newLineAtOffset(x + (sz[0] - lw) / 2, cy + 8 * (LEADING - 1));
                    cs.showText(line);
                    cs.endText();
                }
                x += sz[0] + gap;
            }
            }
            y = top - maxPicH - 4 - maxCapH - 6;
        }

        void picture(TzDocument.Picture pic) throws IOException {
            BufferedImage img = pic.image();
            TzLayout style = pic.layout();
            String caption = style != null && !style.isCaptionVisible() ? "" : pic.caption();
            float w = areaWidth * (float) (style == null ? pic.widthPercent() : style.getWidthPercent()) / 100f;
            float h = w * img.getHeight() / Math.max(1, img.getWidth());
            if (style != null && style.getHeightPt() > 0) h = (float) style.getHeightPt();
            float maxH = PAGE_H - 2 * MARGIN - 40;
            if (h > maxH) {
                w = w * maxH / h;
                h = maxH;
            }
            float before = style == null ? 0 : (float) style.getBeforePt();
            need(Math.min(PAGE_H - 2 * MARGIN, h + 30 + before));
            y -= Math.min(before, Math.max(0, y - MARGIN - h - 30)) + 6;
            float px = left + (style == null || style.getLeftPercent() < 0 ? (areaWidth - w) / 2
                    : Math.min(areaWidth - w, areaWidth * (float) style.getLeftPercent() / 100));
            if (!measuring) {
                if (style != null && style.getHeightPt() > 0) img = TzImageFrames.fit(img, w / h, style.isCrop());
                PDImageXObject x = LosslessFactory.createFromImage(pdf, toRgb(img));
                cs.drawImage(x, px, y - h, w, h);
                hit(pic.key(), px, y, w, h, blockId.equals("logo") ? TEXT_W : areaWidth);
            }
            y -= h + 4;
            if (caption != null && !caption.isBlank()) {
                for (String line : wrap(regular, caption, 9, areaWidth)) {
                    need(9 * LEADING);
                    float lw = width(regular, line, 9);
                    textLine(regular, line, 9, left + (areaWidth - lw) / 2, Color.DARK_GRAY);
                    y -= 9 * LEADING;
                }
            }
            y -= 6 + (style == null ? 0 : (float) style.getAfterPt());
        }
    }

    private static BufferedImage toRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB || src.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return src;
        }
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static Color hex(String h) {
        try {
            return new Color(Integer.parseInt(h, 16));
        } catch (NumberFormatException e) {
            return new Color(0x1F4E79);
        }
    }

    // ---- поиск шрифтов ----

    private static List<File> fontDirs() {
        List<File> dirs = new ArrayList<>();
        String win = System.getenv("WINDIR");
        if (win != null) {
            dirs.add(new File(win, "Fonts"));
        }
        for (String d : new String[]{"/usr/share/fonts", "/usr/share/fonts/truetype", "/usr/local/share/fonts",
                "/Library/Fonts", "/System/Library/Fonts", "/System/Library/Fonts/Supplemental",
                System.getProperty("user.home") + "/Library/Fonts", System.getProperty("user.home") + "/.fonts"}) {
            dirs.add(new File(d));
        }
        return dirs;
    }

    private static File locate(String... names) {
        for (File dir : fontDirs()) {
            if (!dir.isDirectory()) {
                continue;
            }
            for (String n : names) {
                File f = new File(dir, n);
                if (f.isFile()) {
                    return f;
                }
            }
            // подкаталоги Linux: truetype/dejavu, truetype/liberation…
            File[] sub = dir.listFiles(File::isDirectory);
            if (sub != null) {
                for (File s : sub) {
                    for (String n : names) {
                        File f = new File(s, n);
                        if (f.isFile()) {
                            return f;
                        }
                        File[] deeper = s.listFiles(File::isDirectory);
                        if (deeper != null) {
                            for (File dd : deeper) {
                                File g = new File(dd, n);
                                if (g.isFile()) {
                                    return g;
                                }
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Файл шрифта по семейству из шаблона; запасные — Arial, DejaVu Sans, Liberation Sans. */
    public static File findFont(String family, boolean bold) {
        String base = family == null ? "arial" : family.toLowerCase(Locale.ROOT).replace(" ", "");
        List<String> names = new ArrayList<>();
        if (bold) {
            names.addAll(List.of(base + "bd.ttf", base + "b.ttf", base + "-bold.ttf", base + "-Bold.ttf"));
            names.addAll(List.of("arialbd.ttf", "Arial Bold.ttf", "DejaVuSans-Bold.ttf", "LiberationSans-Bold.ttf"));
        } else {
            names.addAll(List.of(base + ".ttf", base + "-regular.ttf", base + "-Regular.ttf"));
            names.addAll(List.of("arial.ttf", "Arial.ttf", "DejaVuSans.ttf", "LiberationSans-Regular.ttf"));
        }
        return locate(names.toArray(new String[0]));
    }

    private static File findMono() {
        return locate("consolab.ttf", "consola.ttf", "DejaVuSansMono-Bold.ttf", "DejaVuSansMono.ttf",
                "LiberationMono-Bold.ttf", "LiberationMono-Regular.ttf", "cour.ttf");
    }
}
