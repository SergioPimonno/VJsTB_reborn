package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.Workspace;
import com.vjstb.ledscheme.service.MaskGeometry;
import com.vjstb.ledscheme.service.ScreenLogic;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Текстуры экранов для 3D-сцены (этап «3D-сцена»): вид «кабинеты» (сетап: каждый видимый кабинет своим
 * прямоугольником, кабинеты НЕ основного типа экрана отмечены другим цветом и подписью типа) и вид «маска сверху»
 * (та же маска, что в «Генерации масок», {@link PixelGridRenderer}). Обе рисуются сразу в уменьшенном размере —
 * не больше {@code maxSidePx} по длинной стороне: маска экрана может быть в десятки тысяч пикселей, а в сцене
 * нужна только текстура под лимит видеокарты (поэтому маска пишется через {@code scale}, не полной картинкой).
 *
 * <p>Размер плоскости экрана в сцене — {@link ScreenLogic#physicalSizeMm}; текстура «кабинеты» покрывает ровно
 * описанный вокруг видимых кабинетов прямоугольник, маска — номинальную сетку (для экранов с вырезанными
 * ячейками/смещениями это приближение: маска слегка растягивается на плоскость; точная форма — этап изогнутых и
 * нестандартных экранов).
 */
public final class StageVizTextures {

    /** Цвет кабинета основного типа экрана в виде «кабинеты». */
    private static final Color MAIN_FILL = new Color(0x6b6b66);
    private static final Color MAIN_FILL_ALT = new Color(0x5a5a57);

    private StageVizTextures() {
    }

    /** Вид «кабинеты»: сетка видимых кабинетов с метками других типов кабинетов. */
    public static BufferedImage cabinets(Screen screen, CabinetType defaultType, Workspace workspace, int maxSidePx) {
        double[] size = ScreenLogic.physicalSizeMm(screen, defaultType, workspace);
        double wMm = Math.max(1, size[0]);
        double hMm = Math.max(1, size[1]);
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            double[] r = ScreenLogic.cabinetRectMm(cab, defaultType, workspace);
            minX = Math.min(minX, r[0]);
            minY = Math.min(minY, r[1]);
        }
        if (minX == Double.POSITIVE_INFINITY) {
            minX = 0;
            minY = 0;
        }
        double k = Math.min(1.0, maxSidePx / Math.max(wMm, hMm));
        int w = Math.max(2, (int) Math.round(wMm * k));
        int h = Math.max(2, (int) Math.round(hMm * k));
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(0x2a2a2a));
            g.fillRect(0, 0, w, h);
            g.setStroke(new BasicStroke(Math.max(1f, (float) (Math.min(w, h) / 600.0))));
            for (CabinetInstance cab : screen.getCabinets()) {
                if (cab.isHidden()) {
                    continue;
                }
                double[] r = ScreenLogic.cabinetRectMm(cab, defaultType, workspace);
                CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
                boolean other = eff != null && defaultType != null && !eff.getId().equals(defaultType.getId());
                int x0 = (int) Math.round((r[0] - minX) * k);
                int y0 = (int) Math.round((r[1] - minY) * k);
                int cw = Math.max(1, (int) Math.round(r[2] * k));
                int ch = Math.max(1, (int) Math.round(r[3] * k));
                g.setColor(other ? typeColor(eff) : ((cab.getRowIndex() + cab.getColIndex()) % 2 == 0 ? MAIN_FILL : MAIN_FILL_ALT));
                g.fillRect(x0, y0, cw, ch);
                g.setColor(new Color(255, 255, 255, 60));
                g.drawRect(x0, y0, cw, ch);
                if (other && cw > 36 && ch > 14) {
                    drawCentered(g, eff.getName(), x0, y0, cw, ch);
                }
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Вид «маска сверху»: маска экрана (как на этапе «Генерация масок»), уменьшенная до {@code maxSidePx}. */
    public static BufferedImage mask(Screen screen, CabinetType defaultType, Workspace workspace, int maxSidePx) {
        MaskGeometry geo = MaskGeometry.of(screen, defaultType, workspace);
        double k = Math.min(1.0, maxSidePx / (double) Math.max(1, Math.max(geo.width(), geo.height())));
        int w = Math.max(2, (int) Math.round(geo.width() * k));
        int h = Math.max(2, (int) Math.round(geo.height() * k));
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.scale(k, k);
            PixelGridRenderer.paintMask(g, screen, geo, PixelGridRenderer.GridRenderOptions.defaultForScreen(screen));
        } finally {
            g.dispose();
        }
        // Чёрный фон маски (вырезанные/отсутствующие ячейки) — это НЕ часть маски, а отсутствие контента (запрос
        // 2026-11-12): он не рисуется и в замечаниях не участвует, поэтому становится прозрачным.
        int[] px = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < px.length; i++) {
            if ((px[i] & 0xffffff) == 0) {
                px[i] = 0;
            }
        }
        return img;
    }

    /**
     * Вид «контент» («Маппинг»): кадр контента экрана поверх чёрного — чёрное означает «контента нет» (прозрачные
     * места контента и экран без слоёв дают чёрное). {@code frame == null} — просто чёрная текстура. Размер
     * {@code w × h} — в той же системе координат, что и маска экрана, поэтому UV кабинетов те же.
     */
    public static BufferedImage contentOnBlack(BufferedImage frame, int w, int h) {
        BufferedImage img = new BufferedImage(Math.max(2, w), Math.max(2, h), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            if (frame != null) {
                g.drawImage(frame, 0, 0, img.getWidth(), img.getHeight(), null);
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Стабильный цвет типа кабинета (по id): тот же тип — тот же цвет в любой раскладке. */
    static Color typeColor(CabinetType t) {
        int h = (t.getId() == null ? 0 : t.getId().hashCode()) & 0x7fffffff;
        return Color.getHSBColor((h % 360) / 360f, 0.55f, 0.62f);
    }

    private static void drawCentered(Graphics2D g, String text, int x, int y, int w, int h) {
        if (text == null || text.isBlank()) {
            return;
        }
        float size = Math.max(8f, Math.min(h * 0.32f, w * 0.18f));
        g.setFont(new Font(Font.DIALOG, Font.BOLD, 12).deriveFont(size));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.WHITE);
        g.drawString(text, x + (w - fm.stringWidth(text)) / 2, y + (h + fm.getAscent() - fm.getDescent()) / 2);
    }
}
