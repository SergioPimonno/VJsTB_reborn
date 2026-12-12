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

    List<String> legendKeys(boolean wiring) {
        List<String> keys = new ArrayList<>();
        if (!panel.edges().isEmpty()) {
            keys.add(DocumentText.get("legend.schema.link"));
            boolean sync = !panel.classicMode() && panel.mode == SchemaMode.SIGNAL
                    && panel.settings.activeProfile().effectiveExportSchemaStylePreset() == SchemaStylePreset.PRINT
                    && panel.edges().stream().anyMatch(e -> panel.roleOf(panel.nodeById(e.getFromNodeId()),
                            panel.findPort(e.getFromNodeId(), e.getFromPortId())) == InterfaceRole.SYNC);
            if (panel.edges().stream().anyMatch(SchemaEdge::isDashed))
                keys.add(DocumentText.get("legend.schema.dashed"));
            if (sync) keys.add(DocumentText.get("legend.schema.sync"));
            if (panel.settings.activeProfile().getSchemaWireHopStyle() != WireHopStyle.NONE)
                keys.add(DocumentText.get("legend.schema.hop"));
            if (!panel.classicMode() && panel.settings.activeProfile().getOpticalLineStyle()
                    != com.vjstb.ledscheme.settings.OpticalLineStyle.STANDARD
                    && panel.edges().stream().anyMatch(panel::isOpticalEdge))
                keys.add(DocumentText.get("legend.schema.optical"));
        }
        if (wiring && panel.nodes().stream().anyMatch(n -> n.getType() == SchemaNodeType.SCREEN)) {
            if (ExportRendering.isPrint()) {
                keys.add(DocumentText.get("legend.schema.screenWiring",
                        com.vjstb.ledscheme.i18n.UiText.get("exportDialogs", panel.mode == SchemaMode.POWER
                                ? "scheme.printPowerLegend" : "scheme.printSignalLegend") + ". "
                        + com.vjstb.ledscheme.i18n.UiText.get("exportDialogs", "scheme.printDirectionLegend")));
            } else keys.add(DocumentText.get("legend.schema.wiring"));
        }
        return keys;
    }

    int legendHeight(int width, boolean wiring) {
        var legend = DiagramLegend.layout(Math.max(1, width - 32), 14, legendKeys(wiring));
        return legend.height() == 0 ? 0 : legend.height() + 32;
    }

    /** Запас под толщину линий и стрелки у самой границы содержимого, px. */
    static final double EXPORT_BOUNDS_SLACK = 6;

    /** Границы блоков, маршрутов и подписей в модельных координатах. Размер холста нужен лишь пустому листу:
     *  при редактировании холст растёт с запасом для прокрутки, который не должен попадать в документ. */
    double[] exportContentBounds(int width, int height) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (SchemaNode n : panel.nodes()) {
            minX = Math.min(minX, n.getX());
            minY = Math.min(minY, n.getY());
            maxX = Math.max(maxX, n.getX() + n.getWidth());
            maxY = Math.max(maxY, n.getY() + n.getHeight());
            var bundleLabels = panel.exportBundleLabelBounds(n);
            if (bundleLabels != null) {
                minX = Math.min(minX, bundleLabels.getMinX() - EXPORT_BOUNDS_SLACK);
                minY = Math.min(minY, bundleLabels.getMinY() - EXPORT_BOUNDS_SLACK);
                maxX = Math.max(maxX, bundleLabels.getMaxX() + EXPORT_BOUNDS_SLACK);
                maxY = Math.max(maxY, bundleLabels.getMaxY() + EXPORT_BOUNDS_SLACK);
            }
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
            if (panel.visibleEdgeLabel(edge, display)) {
                java.awt.Rectangle chip = panel.labelChipBounds(edge);
                if (chip != null) {
                    minX = Math.min(minX, chip.x - EXPORT_BOUNDS_SLACK);
                    minY = Math.min(minY, chip.y - EXPORT_BOUNDS_SLACK);
                    maxX = Math.max(maxX, chip.x + chip.width + EXPORT_BOUNDS_SLACK);
                    maxY = Math.max(maxY, chip.y + chip.height + EXPORT_BOUNDS_SLACK);
                }
            }
        }
        if (minX == Double.POSITIVE_INFINITY) {
            return new double[]{0, 0, Math.max(1, width), Math.max(1, height)};
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    /** Рендер ДЛЯ ЭКСПОРТА: как {@link #renderImage(int, int, boolean, double)}, но картинка охватывает ВСЁ
     *  содержимое ({@link #exportContentBounds}: блоки, линии, подписи — в том числе левее/выше нуля) и ещё поля
     *  {@link #EXPORT_MARGIN_FRACTION} со всех сторон. Фон полей — фон оформления схемы. */
    public BufferedImage renderImageWithMargin(int width, int height, boolean renderScreenWiring, double dpiScale) {
        return renderImageWithMargin(width, height, renderScreenWiring, dpiScale, true);
    }

    BufferedImage renderImageWithMargin(int width, int height, boolean renderScreenWiring, double dpiScale, boolean includeLegend) {
        double[] b = exportContentBounds(width, height);
        int minX = (int) Math.floor(b[0]);
        int minY = (int) Math.floor(b[1]);
        int contentW = (int) Math.ceil(b[2]) - minX;
        int contentH = (int) Math.ceil(b[3]) - minY;
        int mx = (int) Math.round(contentW * EXPORT_MARGIN_FRACTION);
        int my = (int) Math.round(contentH * EXPORT_MARGIN_FRACTION);
        int imageW = contentW + 2 * mx, drawingH = contentH + 2 * my;
        var legend = DiagramLegend.layout(Math.max(1, imageW - 32), 14, includeLegend ? legendKeys(renderScreenWiring) : List.of());
        int extra = legend.height() == 0 ? 0 : legend.height() + 32;
        BufferedImage image = render(width, height, renderScreenWiring, dpiScale, imageW, drawingH + extra,
                mx - minX, my - minY);
        if (extra > 0) {
            Graphics2D g = image.createGraphics();
            try {
                g.scale(dpiScale, dpiScale);
                Color bg = SchemaStyle.forPreset(panel.settings.activeProfile().effectiveExportSchemaStylePreset()).background;
                g.setColor(bg); g.fillRect(0, drawingH, imageW, extra);
                Color text = bg.getRed() + bg.getGreen() + bg.getBlue() > 384 ? Color.BLACK : Color.WHITE;
                legend.paint(g, 16, drawingH + 16, text);
            } finally { g.dispose(); }
        }
        return image;
    }

    BufferedImage render(int width, int height, boolean renderScreenWiring, double dpiScale, int imageW,
            int imageH, int offsetX, int offsetY) {
        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(imageW * dpiScale)),
                Math.max(1, (int) Math.round(imageH * dpiScale)), PictogramPdfLayers.active() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        PictogramPdfLayers.attach(img);
        Graphics2D g2 = img.createGraphics();
        panel.exporting = true;
        try {
            // При дробном DPI округление размера растра может дать лишний крайний пиксель.
            g2.setColor(SchemaStyle.forPreset(panel.activePreset()).background);
            g2.fillRect(0, 0, img.getWidth(), img.getHeight());
            g2.scale(dpiScale, dpiScale);
            g2.translate(offsetX, offsetY);
            panel.paint(g2, width, height, renderScreenWiring);
        } finally {
            panel.exporting = false;
        }
        g2.dispose();
        return img;
    }
}
