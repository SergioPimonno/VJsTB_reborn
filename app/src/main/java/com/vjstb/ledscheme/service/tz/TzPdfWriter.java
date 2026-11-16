package com.vjstb.ledscheme.service.tz;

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
        File regular = findFont(doc.fontName(), false);
        if (regular == null) {
            throw new IOException("Не найден шрифт с кириллицей для PDF (искали «" + doc.fontName()
                    + "», Arial, DejaVu Sans, Liberation Sans)");
        }
        File bold = findFont(doc.fontName(), true);
        File mono = findMono();
        try (PDDocument pdf = new PDDocument()) {
            Pen pen = new Pen(pdf, PDType0Font.load(pdf, regular),
                    PDType0Font.load(pdf, bold != null ? bold : regular),
                    PDType0Font.load(pdf, mono != null ? mono : regular), hex(doc.accentColor()));
            if (doc.logoPath() != null && !doc.logoPath().isBlank()) {
                BufferedImage logo = ImageIO.read(new File(doc.logoPath()));
                if (logo != null) {
                    pen.picture(logo, 25, "");
                }
            }
            for (Element e : doc.elements()) {
                pen.element(e);
            }
            pen.close();
            pdf.save(out);
        }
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
        final Map<PDType0Font, Map<Integer, Boolean>> glyphs = new HashMap<>();

        Pen(PDDocument pdf, PDType0Font regular, PDType0Font bold, PDType0Font mono, Color accent) {
            this.pdf = pdf;
            this.regular = regular;
            this.bold = bold;
            this.mono = mono;
            this.accent = accent;
        }

        void newPage() throws IOException {
            if (cs != null) {
                cs.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);
            cs = new PDPageContentStream(pdf, page);
            y = PAGE_H - MARGIN;
        }

        void close() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
        }

        void need(float h) throws IOException {
            if (cs == null || y - h < MARGIN) {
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
                if (cs != null) {
                    y -= h.level() == 1 ? 0 : 10;
                }
                need(size * LEADING * 2); // заголовок не остаётся один в конце страницы
                paragraph(bold, h.text(), size, MARGIN, TEXT_W, accent, 5);
            } else if (e instanceof TzDocument.Paragraph p) {
                paragraph(p.monospace() ? mono : regular, p.text(), 11, MARGIN, TEXT_W, Color.BLACK, 4);
            } else if (e instanceof TzDocument.Bullets b) {
                for (String item : b.items()) {
                    List<String> lines = wrap(regular, item, 11, TEXT_W - 16);
                    for (int i = 0; i < lines.size(); i++) {
                        need(11 * LEADING);
                        if (i == 0) {
                            textLine(regular, safe(regular, "•"), 11, MARGIN + 4, Color.BLACK);
                        }
                        textLine(regular, lines.get(i), 11, MARGIN + 16, Color.BLACK);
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
                    picture(pic.image(), pic.widthPercent(), pic.caption());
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
                paragraph(bold, text, 12, MARGIN, TEXT_W, Color.BLACK, 3);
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
                w[0] = Math.min(TEXT_W * 0.3f, want[0]);
                w[1] = TEXT_W - w[0];
                return w;
            }
            float k = sum > TEXT_W ? TEXT_W / sum : 1f;
            float rest = TEXT_W - sum * k;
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
            if (cs == null || y - h < MARGIN) {
                newPage();
                if (repeatHeader != null && !head) {
                    drawRow(repeatHeader, w, true); // шапка повторяется на новой странице
                }
            }
            float x = MARGIN;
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
            y -= h;
        }

        /** Ряд картинок слева направо: ширины по долям области текста, подписи под каждой (с переносом по её ширине). */
        void pictureRow(TzDocument.PictureRow row) throws IOException {
            float gap = TEXT_W * (float) (TzPictureLayout.GAP_PERCENT / 100);
            float maxPicH = 0;
            float maxCapH = 0;
            List<float[]> sizes = new ArrayList<>();
            List<List<String>> caps = new ArrayList<>();
            for (TzDocument.Picture p : row.pictures()) {
                float w = TEXT_W * p.widthPercent() / 100f;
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
            float x = MARGIN + (TEXT_W - total) / 2;
            float top = y;
            for (int i = 0; i < sizes.size(); i++) {
                TzDocument.Picture p = row.pictures().get(i);
                float[] sz = sizes.get(i);
                PDImageXObject img = LosslessFactory.createFromImage(pdf, toRgb(p.image()));
                cs.drawImage(img, x, top - sz[1], sz[0], sz[1]);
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
            y = top - maxPicH - 4 - maxCapH - 6;
        }

        void picture(BufferedImage img, int widthPercent, String caption) throws IOException {
            float w = TEXT_W * Math.max(10, Math.min(100, widthPercent)) / 100f;
            float h = w * img.getHeight() / Math.max(1, img.getWidth());
            float maxH = PAGE_H - 2 * MARGIN - 40;
            if (h > maxH) {
                w = w * maxH / h;
                h = maxH;
            }
            need(h + 30);
            y -= 6;
            PDImageXObject x = LosslessFactory.createFromImage(pdf, toRgb(img));
            cs.drawImage(x, MARGIN + (TEXT_W - w) / 2, y - h, w, h);
            y -= h + 4;
            if (caption != null && !caption.isBlank()) {
                for (String line : wrap(regular, caption, 9, TEXT_W)) {
                    need(9 * LEADING);
                    float lw = width(regular, line, 9);
                    textLine(regular, line, 9, MARGIN + (TEXT_W - lw) / 2, Color.DARK_GRAY);
                    y -= 9 * LEADING;
                }
            }
            y -= 6;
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
    static File findFont(String family, boolean bold) {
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
