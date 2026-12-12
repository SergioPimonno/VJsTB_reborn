package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.service.tz.TzDocument.Element;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * HTML-превью {@link TzDocument} для окна редактора (Swing {@code JEditorPane}: HTML 3.2 + немного CSS). Картинки
 * сохраняются во временный каталог и подключаются по {@code file:}-ссылке (data-URI Swing не понимает). Это превью, а не
 * точный макет Word: порядок, заголовки, таблицы и картинки те же, шрифты и поля приблизительные.
 */
public final class TzHtmlPreview {

    private TzHtmlPreview() {
    }

    /** Ширина области «страницы» в превью, px. */
    public static final int PAGE_WIDTH = 560;

    public static String toHtml(TzDocument doc, File imageDir) {
        StringBuilder sb = new StringBuilder("<html><body style='font-family:" + esc(doc.fontName())
                + ";font-size:11px;margin:8px'>");
        String accent = "#" + doc.accentColor();
        int imgNo = 0;
        // The writers already include the logo before the body; show the same image in the editor.
        if (doc.logoPath() != null && !doc.logoPath().isBlank()) {
            try {
                BufferedImage logo = ImageIO.read(new File(doc.logoPath()));
                if (logo == null) throw new IOException("Unsupported image");
                File f = saveImage(logo, 25, imageDir, ++imgNo);
                if (f == null) throw new IOException("Cannot prepare logo preview");
                sb.append("<p align='center'><img src='").append(f.toURI()).append("' width='")
                        .append(PAGE_WIDTH / 4).append("'></p>");
            } catch (IOException | RuntimeException ex) {
                sb.append("<p>").append(esc(com.vjstb.ledscheme.i18n.UiText.get(
                        "sceneMediaUi", "brief.logoReadFailed"))).append("</p>");
            }
        }
        for (Element e : doc.elements()) {
            if (e instanceof TzDocument.Heading h) {
                int size = h.level() == 1 ? 18 : h.level() == 2 ? 14 : 12;
                sb.append("<p style='color:").append(accent).append(";font-size:").append(size)
                        .append("px;margin-top:10px'><b>").append(esc(h.text())).append("</b></p>");
            } else if (e instanceof TzDocument.Paragraph p) {
                sb.append(p.monospace() ? "<p><font face='Consolas'><b>" + esc(p.text()) + "</b></font></p>"
                        : "<p>" + esc(p.text()) + "</p>");
            } else if (e instanceof TzDocument.Bullets b) {
                sb.append("<ul>");
                for (String i : b.items()) {
                    sb.append("<li>").append(esc(i)).append("</li>");
                }
                sb.append("</ul>");
            } else if (e instanceof TzDocument.Table t) {
                caption(sb, t.caption());
                sb.append("<table border='1' cellpadding='3' cellspacing='0' width='100%'><tr bgcolor='").append(accent).append("'>");
                for (String hd : t.header()) {
                    sb.append("<td><font color='#ffffff'><b>").append(esc(hd)).append("</b></font></td>");
                }
                sb.append("</tr>");
                for (var row : t.rows()) {
                    sb.append("<tr>");
                    for (String c : row) {
                        sb.append("<td>").append(esc(c)).append("</td>");
                    }
                    sb.append("</tr>");
                }
                sb.append("</table>");
            } else if (e instanceof TzDocument.KeyValue kv) {
                caption(sb, kv.caption());
                sb.append("<table border='1' cellpadding='3' cellspacing='0' width='100%'>");
                for (String[] r : kv.rows()) {
                    sb.append("<tr><td width='30%'><b>").append(esc(r[0])).append("</b></td><td>").append(esc(r[1]))
                            .append("</td></tr>");
                }
                sb.append("</table>");
            } else if (e instanceof TzDocument.Picture pic && pic.image() != null) {
                File f = saveImage(pic.image(), pic.widthPercent(), imageDir, ++imgNo);
                if (f != null) {
                    int w = PAGE_WIDTH * pic.widthPercent() / 100;
                    sb.append("<p align='center'><img src='").append(f.toURI()).append("' width='").append(w)
                            .append("'><br><i>").append(esc(pic.caption())).append("</i></p>");
                }
            } else if (e instanceof TzDocument.PictureRow row) {
                sb.append("<table width='100%' cellpadding='2' cellspacing='0'><tr>");
                for (TzDocument.Picture pic : row.pictures()) {
                    File f = saveImage(pic.image(), pic.widthPercent(), imageDir, ++imgNo);
                    if (f != null) {
                        int w = PAGE_WIDTH * pic.widthPercent() / 100;
                        sb.append("<td align='center' valign='top'><img src='").append(f.toURI()).append("' width='").append(w)
                                .append("'><br><i>").append(esc(pic.caption())).append("</i></td>");
                    }
                }
                sb.append("</tr></table>");
            } else if (e instanceof TzDocument.PageBreak) {
                sb.append("<hr>");
            }
        }
        return sb.append("</body></html>").toString();
    }

    private static void caption(StringBuilder sb, String caption) {
        if (caption != null && !caption.isBlank()) {
            sb.append("<p><b>").append(esc(caption)).append("</b></p>");
        }
    }

    private static File saveImage(BufferedImage src, int widthPercent, File dir, int no) {
        try {
            int w = PAGE_WIDTH * widthPercent / 100;
            int h = Math.max(1, (int) Math.round((double) src.getHeight() * w / Math.max(1, src.getWidth())));
            BufferedImage small = new BufferedImage(w, h,
                    src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D g = small.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            File f = new File(dir, "p" + no + ".png");
            ImageIO.write(small, "png", f);
            return f;
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
