package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.model.MontageDocument;
import com.vjstb.ledscheme.model.MontageDocument.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Preview and export share the actual PDF layout. Text, frames and annotations remain vector objects. */
public final class MontagePdfWriter {
    public static final float PT = 72f / 25.4f;
    @FunctionalInterface public interface Images { BufferedImage get(Block b) throws IOException; }
    public record CaptionBounds(double x, double y, double width, double height) {
        public boolean contains(double px, double py) { return px >= x && px <= x + width && py >= y && py <= y + height; }
    }
    public record Preview(BufferedImage image, List<String> problems, Map<String, CaptionBounds> captions) { }
    private MontagePdfWriter() { }

    public static Preview preview(Page page, int number, int total, Images images) throws IOException {
        return preview(page, number, total, images, 1.15);
    }

    /** Re-rasterize text and lines for the editor zoom, bounded independently of the PDF export. */
    public static Preview preview(Page page, int number, int total, Images images, double pixelsPerPoint) throws IOException {
        List<String> problems = new ArrayList<>();
        Map<String, CaptionBounds> captions = new HashMap<>();
        try (PDDocument pdf = new PDDocument()) {
            draw(pdf, page, number, total, images, problems, captions);
            double limit = Math.sqrt(12_000_000d / (page.widthMm() * PT * page.heightMm() * PT));
            float scale = (float) Math.min(limit, Math.max(1.15, Double.isFinite(pixelsPerPoint) ? pixelsPerPoint : 1.15));
            return new Preview(new PDFRenderer(pdf).renderImage(0, scale), List.copyOf(problems), Map.copyOf(captions));
        }
    }

    /** Build first, replace the destination only after all pages validate and the PDF closes successfully. */
    public static void write(MontageDocument doc, Path target, Images images) throws IOException {
        if (doc.pages.isEmpty()) throw new IOException("Добавьте хотя бы одну страницу");
        doc = doc.copy();
        doc.showStamps(doc.stampsVisible(), "");
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), "montage-", ".pdf");
        try {
            List<String> problems = new ArrayList<>();
            try (PDDocument pdf = new PDDocument()) {
                for (int i = 0; i < doc.pages.size(); i++) draw(pdf, doc.pages.get(i), i + 1, doc.pages.size(), images, problems, new HashMap<>());
                if (!problems.isEmpty()) throw new IOException(String.join("\n", problems));
                pdf.getDocumentInformation().setTitle("ТЗ на монтаж");
                pdf.save(temp.toFile());
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }

    private static void draw(PDDocument pdf, Page page, int number, int total, Images images, List<String> problems,
                             Map<String, CaptionBounds> captions) throws IOException {
        File fontFile = TzPdfWriter.findFont("Arial", false);
        if (fontFile == null) throw new IOException("Не найден шрифт для PDF");
        File boldFile = TzPdfWriter.findFont("Arial", true);
        PDType0Font font = PDType0Font.load(pdf, fontFile);
        PDType0Font bold = PDType0Font.load(pdf, boldFile == null ? fontFile : boldFile);
        float w = (float) page.widthMm() * PT, h = (float) page.heightMm() * PT;
        PDPage sheet = new PDPage(new PDRectangle(w, h)); pdf.addPage(sheet);
        try (PDPageContentStream c = new PDPageContentStream(pdf, sheet)) {
            var m = page.margins;
            if (m.header) {
                float line = h - (float) (m.contentTop() - 4) * PT;
                text(c, bold, page.title, 17, (float) m.left * PT, line + 5 * PT, Color.BLACK);
                c.setStrokingColor(new Color(150, 160, 170)); c.setLineWidth(.5f);
                c.moveTo((float) m.left * PT, line); c.lineTo(w - (float) m.right * PT, line); c.stroke();
            }
            // The title block has its own page/format row and may occupy the ordinary footer margin.
            if (m.footer && page.stamp() == null)
                text(c, font, page.paper + "  ·  " + number + " / " + total, 8, (float) m.left * PT, (float) m.contentBottom() / 2 * PT, Color.DARK_GRAY);
            for (Block b : page.blocks) {
                float x = (float) b.x * PT, top = h - (float) b.y * PT;
                float bw = (float) b.width * PT, bh = (float) b.height * PT;
                if (!Double.isFinite(b.x + b.y + b.width + b.height + b.fontSize)
                        || bw <= 0 || bh <= 0 || b.fontSize < 6 || b.fontSize > 96)
                    throw new IOException("Страница " + number + ": неверный размер блока");
                if (b.x < 0 || b.y < 0 || b.x + b.width > page.widthMm() + .01 || b.y + b.height > page.heightMm() + .01)
                    problems.add("Страница " + number + ": блок выходит за край листа");
                Color ink;
                try { ink = Color.decode(b.color); } catch (RuntimeException e) { ink = Color.BLACK; }
                if (b.kind == Kind.ARROW) {
                    float ax = x, ay = b.rising ? top - bh : top, bx = x + bw, by = b.rising ? top : top - bh;
                    if (b.reverse) { float t = ax; ax = bx; bx = t; t = ay; ay = by; by = t; }
                    c.setStrokingColor(ink); c.setNonStrokingColor(ink); c.setLineWidth(1.7f);
                    c.moveTo(ax, ay); c.lineTo(bx, by); c.stroke();
                    double angle = Math.atan2(by - ay, bx - ax);
                    c.moveTo(bx, by);
                    c.lineTo(bx - (float) Math.cos(angle - .45) * 10, by - (float) Math.sin(angle - .45) * 10);
                    c.lineTo(bx - (float) Math.cos(angle + .45) * 10, by - (float) Math.sin(angle + .45) * 10);
                    c.closePath(); c.fill(); continue;
                }
                if (b.kind == Kind.FRAME) {
                    c.setStrokingColor(ink); c.setLineWidth(1); c.addRect(x, top - bh, bw, bh); c.stroke(); continue;
                }
                if (b.kind == Kind.STAMP) {
                    stamp(c, b.bold ? bold : font, b, x, top, bw, bh, ink, number, total, page.paper, problems);
                    continue;
                }
                c.saveGraphicsState();
                if (b.kind == Kind.TEXT || b.kind == Kind.NOTE) {
                    c.addRect(x, top - bh, bw, bh); c.clip();
                    float pad = b.kind == Kind.NOTE ? 8 : 1;
                    if (b.kind == Kind.NOTE) {
                        c.setNonStrokingColor(new Color(235, 241, 249)); c.addRect(x, top - bh, bw, bh); c.fill();
                        // Keep the entire stroke inside the clipping rectangle, including at low preview DPI.
                        c.setStrokingColor(ink); c.setLineWidth(.6f); c.addRect(x + .3f, top - bh + .3f, bw - .6f, bh - .6f); c.stroke();
                    }
                    PDType0Font f = b.bold ? bold : font;
                    List<String> lines = wrap(f, b.text, (float) b.fontSize, Math.max(1, bw - 2 * pad));
                    if (lines.size() * b.fontSize * 1.3 > bh - 2 * pad)
                        problems.add("Страница " + number + ": текст не помещается — увеличьте блок или уменьшите шрифт");
                    float y = top - pad - (float) b.fontSize;
                    for (String line : lines) { text(c, f, line, (float) b.fontSize, x + pad, y, ink); y -= (float) b.fontSize * 1.3f; }
                } else {
                    try {
                        BufferedImage image = images.get(b);
                        if (image == null) throw new IOException("Нет изображения");
                        PDType0Font captionFont = b.bold ? bold : font;
                        List<String> caption = b.text == null || b.text.isBlank() ? List.of()
                                : wrap(captionFont, b.text, (float) b.fontSize, bw);
                        float capH = caption.isEmpty() ? 0 : caption.size() * (float) b.fontSize * 1.3f + 2;
                        float scale = Math.min(bw / image.getWidth(), (bh - capH) / image.getHeight());
                        if (scale <= 0) throw new IOException("Увеличьте высоту блока изображения");
                        float iw = image.getWidth() * scale, ih = image.getHeight() * scale;
                        c.drawImage(LosslessFactory.createFromImage(pdf, image), x + (bw - iw) / 2,
                                top - (bh - capH + ih) / 2, iw, ih);
                        if (capH > 0) {
                            float capWidth = 0;
                            for (String line : caption) capWidth = Math.max(capWidth, captionFont.getStringWidth(safe(captionFont, line)) * (float) b.fontSize / 1000);
                            double cw = Math.max(2, capWidth / PT), ch = capH / PT;
                            if (b.captionX != null && !Double.isFinite(b.captionX) || b.captionY != null && !Double.isFinite(b.captionY))
                                throw new IOException("Неверное положение подписи");
                            double cx = Math.max(m.left, Math.min(page.widthMm() - m.right - cw, b.x + (b.captionX == null ? 0 : b.captionX)));
                            double cy = Math.max(m.contentTop(), Math.min(page.heightMm() - m.contentBottom() - ch, b.y + (b.captionY == null ? b.height - ch : b.captionY)));
                            captions.put(b.id, new CaptionBounds(cx, cy, cw, ch));
                            float baseline = h - (float) cy * PT - (float) b.fontSize;
                            for (String line : caption) {
                                text(c, captionFont, line, (float) b.fontSize, (float) cx * PT, baseline, ink);
                                baseline -= (float) b.fontSize * 1.3f;
                            }
                        }
                    } catch (IOException | IllegalArgumentException e) {
                        String message = "Страница " + number + ": " + e.getMessage(); problems.add(message);
                        text(c, font, message, 10, x + 5, top - 15, new Color(170, 35, 35));
                    }
                }
                c.restoreGraphicsState();
            }
        }
    }

    /** Rows share spare height, while long values receive extra lines instead of crossing cells. */
    private static void stamp(PDPageContentStream c, PDType0Font font, Block b, float x, float top,
                              float width, float height, Color ink, int number, int total, Paper paper,
                              List<String> problems) throws IOException {
        float size = (float) b.fontSize, leading = size * 1.25f, split = Math.min(42 * PT, width * .32f);
        List<List<String>> labels = new ArrayList<>(), values = new ArrayList<>();
        List<Float> heights = new ArrayList<>();
        float required = leading + 4;
        if (b.text != null && !b.text.isEmpty()) for (String row : b.text.split("\\R", -1)) {
            String[] pair = row.split("=", 2);
            List<String> label = wrap(font, pair[0], size, Math.max(1, split - 8));
            List<String> value = wrap(font, pair.length > 1 ? pair[1] : "", size, Math.max(1, width - split - 8));
            labels.add(label); values.add(value);
            float rowHeight = Math.max(label.size(), value.size()) * leading + 4;
            heights.add(rowHeight); required += rowHeight;
        }
        String[] footer = {"Лист " + number, "Листов " + total, "Формат " + paper};
        boolean tooWide = false;
        for (String s : footer) tooWide |= font.getStringWidth(safe(font, s)) * size / 1000 > width / 3 - 8;
        if (required > height + .01 || tooWide)
            problems.add("Страница " + number + ": текст штампа не помещается — увеличьте таблицу или уменьшите шрифт");
        float spare = Math.max(0, height - required) / (heights.size() + 1);
        c.saveGraphicsState(); c.addRect(x, top - height, width, height); c.clip();
        c.setNonStrokingColor(Color.WHITE); c.addRect(x, top - height, width, height); c.fill();
        c.setStrokingColor(ink); c.setLineWidth(.7f); c.addRect(x + .35f, top - height + .35f, width - .7f, height - .7f); c.stroke();
        float y = top;
        for (int i = 0; i < heights.size(); i++) {
            float rowHeight = heights.get(i) + spare;
            c.moveTo(x + split, y); c.lineTo(x + split, y - rowHeight); c.stroke();
            cell(c, font, labels.get(i), size, x, y, split, rowHeight, ink);
            cell(c, font, values.get(i), size, x + split, y, width - split, rowHeight, ink);
            y -= rowHeight; c.moveTo(x, y); c.lineTo(x + width, y); c.stroke();
        }
        float footerHeight = leading + 4 + spare;
        for (int i = 0; i < footer.length; i++) {
            float fx = x + width * i / 3;
            if (i > 0) { c.moveTo(fx, y); c.lineTo(fx, y - footerHeight); c.stroke(); }
            cell(c, font, List.of(footer[i]), size, fx, y, width / 3, footerHeight, ink);
        }
        c.restoreGraphicsState();
    }
    private static void cell(PDPageContentStream c, PDType0Font font, List<String> lines, float size,
                             float x, float top, float width, float height, Color ink) throws IOException {
        c.saveGraphicsState(); c.addRect(x, top - height, width, height); c.clip();
        float leading = size * 1.25f, y = top - (height - lines.size() * leading) / 2 - size;
        for (String line : lines) { text(c, font, line, size, x + 4, y, ink); y -= leading; }
        c.restoreGraphicsState();
    }

    private static void text(PDPageContentStream c, PDType0Font f, String value, float size, float x, float y, Color color) throws IOException {
        c.setNonStrokingColor(color); c.beginText(); c.setFont(f, size); c.newLineAtOffset(x, y);
        c.showText(safe(f, value)); c.endText();
    }
    private static String safe(PDType0Font font, String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        value.codePoints().forEach(cp -> {
            if (Character.isISOControl(cp)) { out.append(' '); return; }
            String s = new String(Character.toChars(cp));
            try { font.encode(s); out.append(s); } catch (IOException | IllegalArgumentException e) { out.append('?'); }
        }); return out.toString();
    }
    private static List<String> wrap(PDType0Font font, String value, float size, float width) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String paragraph : (value == null ? "" : value).split("\\R", -1)) {
            String remaining = safe(font, paragraph);
            if (remaining.isEmpty()) { lines.add(""); continue; }
            while (!remaining.isEmpty()) {
                int end = 0, space = -1;
                while (end < remaining.length()) {
                    int next = end + Character.charCount(remaining.codePointAt(end));
                    if (font.getStringWidth(remaining.substring(0, next)) * size / 1000 > width && end > 0) break;
                    if (Character.isWhitespace(remaining.charAt(end))) space = end;
                    end = next;
                }
                if (end < remaining.length() && space > 0) end = space;
                lines.add(remaining.substring(0, end).stripTrailing());
                remaining = remaining.substring(end).stripLeading();
            }
        }
        return lines;
    }
}
