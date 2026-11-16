package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.EdgeRouteMode;
import com.vjstb.ledscheme.model.EdgeWaypoint;
import com.vjstb.ledscheme.model.InterfaceRole;
import com.vjstb.ledscheme.model.NodeOrientation;
import com.vjstb.ledscheme.model.NodeSide;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.PortPlacement;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.PowerConnectorType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.ui.SchemaHitTester.SegmentHit;
import com.vjstb.ledscheme.ui.SchemaHitTester.WaypointHit;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.settings.ArrowPlacement;
import com.vjstb.ledscheme.settings.ConnectorDisplayMode;
import com.vjstb.ledscheme.settings.SchemaRenderMode;
import com.vjstb.ledscheme.settings.SchemaStylePreset;
import com.vjstb.ledscheme.settings.WireHopStyle;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Экспорт общей схемы в изображение (этап Р5 плана docs/next-version/CANVAS_VIEWPORT.md, вынесено из {@code SchemaCanvasPanel}):
 * рендер заданного размера независимо от размера и видимости компонента, габарит содержимого для экспорта пакета
 * документации и рендер с полями. К экранному виду холста (масштаб, прокрутка) не привязан.
 */
final class SchemaExporter {

    private final SchemaCanvasPanel panel;

    SchemaExporter(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    /** Рендерит схему в изображение заданного размера — не зависит от реального
     *  размера/видимости компонента (используется при экспорте пакета документации,
     *  см. OutputStagePanel, где панель никогда не добавляется в контейнер).
     *  renderScreenWiring — false: обычный блок экрана (имя + краткая статистика),
     *  как в редакторе; true — "тестовая" версия, где в ТОМ ЖЕ прямоугольнике узла
     *  вместо текста рисуется уменьшенная схема расключения этого экрана (см.
     *  drawScreenWiringThumbnail) — геометрия схемы (позиции/размеры узлов, линии
     *  связей) в обоих вариантах одна и та же, отличается только содержимое внутри
     *  блоков экранов. */
    public BufferedImage renderImage(int width, int height, boolean renderScreenWiring) {
        return renderImage(width, height, renderScreenWiring, 1.0);
    }

    /** {@code dpiScale} — множитель качества экспорта (см. {@code UserProfile#getDocExportDpi},
     *  1.0 = прежнее поведение) — весь рисунок равномерно увеличивается через
     *  {@link Graphics2D#scale}, планировка (позиции/размеры узлов) считается всё
     *  так же в логических {@code width}×{@code height}, просто на бОльшее число
     *  физических пикселей итоговой картинки. */
    public BufferedImage renderImage(int width, int height, boolean renderScreenWiring, double dpiScale) {
        return render(width, height, renderScreenWiring, dpiScale, width, height, 0, 0);
    }

    /** Доля размера схемы, которая добавляется полями с каждой стороны при экспорте (запрос 2026-10-24: «схема
     *  режется по крайнему элементу, часто это мешает — поля примерно 5%»). */
    public static final double EXPORT_MARGIN_FRACTION = 0.05;

    /** Запас под толщину линий и стрелки у самой границы содержимого, px. */
    static final double EXPORT_BOUNDS_SLACK = 6;

    /** Реальные границы содержимого схемы в модельных координатах {@code {minX, minY, maxX, maxY}}: прямоугольник
     *  {@code 0,0,width,height} (размер по блокам из {@link #getPreferredSize}) плюс блоки, ВСЕ точки маршрутов связей
     *  и чипы подписей линий. Раньше размер считался только по блокам, и линии с подписями, уходящие за крайний блок,
     *  обрезались по краю картинки (отзыв 2026-10-24: «размер схемы не учитывает линии с подписями»). */
    double[] exportContentBounds(int width, int height) {
        double minX = 0;
        double minY = 0;
        double maxX = width;
        double maxY = height;
        for (SchemaNode n : panel.nodes()) {
            minX = Math.min(minX, n.getX());
            minY = Math.min(minY, n.getY());
            maxX = Math.max(maxX, n.getX() + n.getWidth());
            maxY = Math.max(maxY, n.getY() + n.getHeight());
        }
        for (SchemaEdge edge : panel.edges()) {
            List<double[]> pts = panel.routePoints(edge);
            if (pts != null) {
                for (double[] p : pts) {
                    minX = Math.min(minX, p[0] - EXPORT_BOUNDS_SLACK);
                    minY = Math.min(minY, p[1] - EXPORT_BOUNDS_SLACK);
                    maxX = Math.max(maxX, p[0] + EXPORT_BOUNDS_SLACK);
                    maxY = Math.max(maxY, p[1] + EXPORT_BOUNDS_SLACK);
                }
            }
            String display = edge.displayLabel();
            if (display != null && !display.isEmpty()) {
                java.awt.Rectangle chip = panel.labelChipBounds(edge);
                if (chip != null) {
                    minX = Math.min(minX, chip.x - EXPORT_BOUNDS_SLACK);
                    minY = Math.min(minY, chip.y - EXPORT_BOUNDS_SLACK);
                    maxX = Math.max(maxX, chip.x + chip.width + EXPORT_BOUNDS_SLACK);
                    maxY = Math.max(maxY, chip.y + chip.height + EXPORT_BOUNDS_SLACK);
                }
            }
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    /** Рендер ДЛЯ ЭКСПОРТА: как {@link #renderImage(int, int, boolean, double)}, но картинка охватывает ВСЁ
     *  содержимое ({@link #exportContentBounds}: блоки, линии, подписи — в том числе левее/выше нуля) и ещё поля
     *  {@link #EXPORT_MARGIN_FRACTION} со всех сторон. Фон полей — фон оформления схемы. */
    public BufferedImage renderImageWithMargin(int width, int height, boolean renderScreenWiring, double dpiScale) {
        double[] b = exportContentBounds(width, height);
        int minX = (int) Math.floor(b[0]);
        int minY = (int) Math.floor(b[1]);
        int contentW = (int) Math.ceil(b[2]) - minX;
        int contentH = (int) Math.ceil(b[3]) - minY;
        int mx = (int) Math.round(contentW * EXPORT_MARGIN_FRACTION);
        int my = (int) Math.round(contentH * EXPORT_MARGIN_FRACTION);
        return render(width, height, renderScreenWiring, dpiScale, contentW + 2 * mx, contentH + 2 * my,
                mx - minX, my - minY);
    }

    BufferedImage render(int width, int height, boolean renderScreenWiring, double dpiScale, int imageW,
            int imageH, int offsetX, int offsetY) {
        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(imageW * dpiScale)),
                Math.max(1, (int) Math.round(imageH * dpiScale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.scale(dpiScale, dpiScale);
        panel.exporting = true;
        try {
            if (offsetX != 0 || offsetY != 0 || imageW != width || imageH != height) {
                g2.setColor(SchemaStyle.forPreset(panel.activePreset()).background);
                g2.fillRect(0, 0, imageW, imageH);
                g2.translate(offsetX, offsetY);
            }
            panel.paint(g2, width, height, renderScreenWiring);
        } finally {
            panel.exporting = false;
        }
        g2.dispose();
        return img;
    }
}
