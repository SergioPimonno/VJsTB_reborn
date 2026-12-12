package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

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
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.SocketHit;
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.Interaction;

/**
 * Классический режим отрисовки общей схемы (этап Р5 плана docs/next-version/CANVAS_VIEWPORT.md, вынесено из {@code SchemaCanvasPanel}):
 * дорефакторинговые раскладка, отрисовка и хит-тест гнёзд строкой у края блока, без ролей и ортотрассировки. Включается
 * настройкой «Способ отрисовки общей схемы»; современный режим этим классом не затронут.
 */
final class ClassicSchemaRenderer {

    private final SchemaCanvasPanel panel;

    ClassicSchemaRenderer(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    // ======================================================================
    //  Классический режим отрисовки (docs/schema-ports-rework/PLAN.md, задача
    //  T5.5, решение D16) — дорефакторинговые приватные методы раскладки/
    //  отрисовки/хит-тестинга гнёзд, перенесённые ОДИН В ОДИН из версии
    //  SchemaCanvasPanel на master ДО этого плана (коммит 5fad735, см. DIALOG.md
    //  реплика 4): гнёзда строкой у одного из двух краёв узла (см.
    //  isConnectorsVertical) — не на рамке через NodePortLayout, без ролей,
    //  ориентации, орто-трассировки и перетаскивания групп. Переключается
    //  глобально через UserProfile.schemaRenderMode (см. panel.classicMode() выше) —
    //  ни одна строка MODERN-пути (NodePortLayout/OrthogonalRouter/раздел выше)
    //  этим блоком не затронута. Цвета по-прежнему берутся из общего SchemaStyle
    //  (T3.1) — вынос цветов из литералов в объект стиля ортогонален этой задаче
    //  (это более ранняя переработка), поэтому пресет «Печатный» (§2.7 PLAN.md)
    //  работает и в классическом режиме тоже; проверено, что "Экранный" пресет
    //  задаёт ТЕ ЖЕ цвета, что были здесь захардкожены до T3.1.
    // ======================================================================

    /** Одна карта/группа разъёмов классической раскладки — см. {@code PortEntry}
     *  версии до этого плана. */
    private record PortEntryClassic(CardPort port, String groupName, String cardId) {
    }

    /** Одно гнездо классической раскладки — см. {@code SocketRect} версии до
     *  этого плана. */
    private record SocketRectClassic(PortEntryClassic entry, boolean isIn, int dotX, int dotY, int slotIndex) {
        int centerX() {
            return dotX + CLASSIC_CONNECTOR_DOT_D / 2;
        }

        int centerY() {
            return dotY + CLASSIC_CONNECTOR_DOT_D / 2;
        }
    }

    static final int CLASSIC_CONNECTOR_ROW_H = 13;
    static final int CLASSIC_CONNECTOR_DOT_D = 7;
    static final int CLASSIC_PORT_ROWS_TOP_OFFSET = 38;
    static final int CLASSIC_CARD_HEADER_H = CLASSIC_CONNECTOR_ROW_H;
    static final int CLASSIC_CARD_BLOCK_PAD = 3;
    static final int CLASSIC_CARD_BLOCK_GAP = 6;
    static final int CLASSIC_CONNECTOR_COL_W = 18;
    static final int CLASSIC_CARD_HEADER_W = CLASSIC_CONNECTOR_COL_W;
    static final int CLASSIC_SOCKET_EDGE_MARGIN = 6;
    static final int CLASSIC_SOCKET_ROW_HIT_PAD = 3;

    static List<PortEntryClassic> flattenCardPortsClassic(List<SchemaCard> cards) {
        List<PortEntryClassic> all = new ArrayList<>();
        for (SchemaCard c : cards) {
            for (CardPort p : c.getPorts()) {
                all.add(new PortEntryClassic(p, c.getName(), c.getId()));
            }
        }
        return all;
    }

    /** Список гнёзд узла в классической раскладке — см. {@code portsOf} версии
     *  до этого плана. */
    static List<PortEntryClassic> portsOfClassic(SchemaNode n) {
        if (!n.getCards().isEmpty()) {
            return flattenCardPortsClassic(n.getCards());
        }
        if (n.getMode() == SchemaMode.POWER && !n.getPowerConnectors().isEmpty()) {
            List<PortEntryClassic> all = new ArrayList<>();
            for (CardPort p : n.getPowerConnectors()) {
                all.add(new PortEntryClassic(p, null, null));
            }
            return all;
        }
        return List.of();
    }

    /** Геометрия гнёзд разъёмов узла в классической раскладке — см. {@code
     *  computeSocketRects} версии до этого плана. */
    List<SocketRectClassic> computeSocketRectsClassic(List<PortEntryClassic> ports, int x, int y, int w, int h) {
        boolean individual = panel.settings.activeProfile().getConnectorDisplayMode(panel.mode) == ConnectorDisplayMode.INDIVIDUAL;
        boolean vertical = panel.settings.activeProfile().isConnectorsVertical(panel.mode);
        List<SocketRectClassic> rects = new ArrayList<>();
        String prevCardId = null;
        boolean started = false;
        int along = (vertical ? x : y) + CLASSIC_PORT_ROWS_TOP_OFFSET;
        int alongMax = (vertical ? x + w : y + h) - 4;
        int alongStep = vertical ? CLASSIC_CONNECTOR_COL_W : CLASSIC_CONNECTOR_ROW_H;
        int headerStep = vertical ? CLASSIC_CARD_HEADER_W : CLASSIC_CARD_HEADER_H;
        int acrossNear = vertical ? y + CLASSIC_PORT_ROWS_TOP_OFFSET : x;
        int acrossFar = vertical ? y + h - 4 : x + w;
        outer:
        for (PortEntryClassic entry : ports) {
            String cardId = entry.cardId();
            if (!started || !Objects.equals(cardId, prevCardId)) {
                if (started) {
                    along += CLASSIC_CARD_BLOCK_GAP;
                }
                if (cardId != null) {
                    along += headerStep;
                }
                prevCardId = cardId;
                started = true;
            }
            PortDirection dir = entry.port().getDirection();
            int slots = individual && dir != PortDirection.IN_OUT ? Math.max(1, entry.port().getCount()) : 1;
            for (int slot = 0; slot < slots; slot++) {
                if (along > alongMax) {
                    break outer;
                }
                if (vertical) {
                    int dotX = along;
                    if (dir == PortDirection.IN_OUT) {
                        rects.add(new SocketRectClassic(entry, true, dotX, acrossNear + CLASSIC_SOCKET_EDGE_MARGIN, slot));
                        rects.add(new SocketRectClassic(entry, false, dotX,
                                acrossFar - CLASSIC_CONNECTOR_DOT_D - CLASSIC_SOCKET_EDGE_MARGIN, slot));
                    } else {
                        boolean isIn = dir == PortDirection.IN;
                        int dotY = isIn ? acrossNear + CLASSIC_SOCKET_EDGE_MARGIN
                                : acrossFar - CLASSIC_CONNECTOR_DOT_D - CLASSIC_SOCKET_EDGE_MARGIN;
                        rects.add(new SocketRectClassic(entry, isIn, dotX, dotY, slot));
                    }
                } else {
                    int dotY = along - CLASSIC_CONNECTOR_DOT_D;
                    if (dir == PortDirection.IN_OUT) {
                        rects.add(new SocketRectClassic(entry, true, acrossNear + CLASSIC_SOCKET_EDGE_MARGIN, dotY, slot));
                        rects.add(new SocketRectClassic(entry, false,
                                acrossFar - CLASSIC_CONNECTOR_DOT_D - CLASSIC_SOCKET_EDGE_MARGIN, dotY, slot));
                    } else {
                        boolean isIn = dir == PortDirection.IN;
                        int dotX = isIn ? acrossNear + CLASSIC_SOCKET_EDGE_MARGIN
                                : acrossFar - CLASSIC_CONNECTOR_DOT_D - CLASSIC_SOCKET_EDGE_MARGIN;
                        rects.add(new SocketRectClassic(entry, isIn, dotX, dotY, slot));
                    }
                }
                along += alongStep;
            }
        }
        return rects;
    }

    /** Рамки-блоки карт — см. {@code drawCardBlockBorders} версии до этого плана. */
    void drawCardBlockBordersClassic(Graphics2D g2, List<SocketRectClassic> rects, int x, int y, int w, int h) {
        boolean vertical = panel.settings.activeProfile().isConnectorsVertical(panel.mode);
        int acrossNear = vertical ? y + CLASSIC_PORT_ROWS_TOP_OFFSET : x;
        int acrossFar = vertical ? y + h - 4 : x + w;
        String curCardId = null;
        String curCardName = null;
        int blockStart = -1;
        int blockEnd = -1;
        boolean open = false;
        for (SocketRectClassic r : rects) {
            String cardId = r.entry().cardId();
            int alongPos = vertical ? r.dotX() : r.dotY();
            if (!open || !Objects.equals(cardId, curCardId)) {
                if (open && curCardId != null) {
                    paintCardBlockBorderClassic(g2, vertical, acrossNear, acrossFar, blockStart, blockEnd);
                }
                curCardId = cardId;
                curCardName = r.entry().groupName();
                int headerAlong = alongPos - (vertical ? CLASSIC_CARD_HEADER_W : CLASSIC_CARD_HEADER_H);
                blockStart = headerAlong - CLASSIC_CARD_BLOCK_PAD;
                blockEnd = alongPos + CLASSIC_CONNECTOR_DOT_D + CLASSIC_CARD_BLOCK_PAD;
                open = true;
                if (cardId != null) {
                    paintCardBlockHeaderClassic(g2, vertical, acrossNear, acrossFar, headerAlong, curCardName);
                }
            } else {
                blockEnd = Math.max(blockEnd, alongPos + CLASSIC_CONNECTOR_DOT_D + CLASSIC_CARD_BLOCK_PAD);
            }
        }
        if (open && curCardId != null) {
            paintCardBlockBorderClassic(g2, vertical, acrossNear, acrossFar, blockStart, blockEnd);
        }
    }

    void paintCardBlockBorderClassic(Graphics2D g2, boolean vertical, int acrossNear, int acrossFar,
                                              int alongStart, int alongEnd) {
        g2.setColor(panel.style.cardBlockBorder);
        g2.setStroke(new BasicStroke(1f));
        if (vertical) {
            g2.drawRoundRect(alongStart, acrossNear + 3, alongEnd - alongStart, acrossFar - acrossNear - 6, 6, 6);
        } else {
            g2.drawRoundRect(acrossNear + 3, alongStart, acrossFar - acrossNear - 6, alongEnd - alongStart, 6, 6);
        }
    }

    void paintCardBlockHeaderClassic(Graphics2D g2, boolean vertical, int acrossNear, int acrossFar,
                                              int headerAlong, String cardName) {
        if (cardName == null || cardName.isEmpty()) {
            return;
        }
        int pad = panel.labelPaddingPx();
        g2.setColor(panel.style.cardBlockHeaderText);
        if (vertical) {
            int maxLen = (acrossFar - acrossNear) - 12 - pad * 2;
            drawVerticalLabelCenteredClassic(g2, cardName, headerAlong + CLASSIC_CONNECTOR_DOT_D / 2,
                    (acrossNear + acrossFar) / 2, maxLen);
        } else {
            String clipped = panel.clipToWidth(g2, cardName, (acrossFar - acrossNear) - 16 - pad * 2);
            g2.drawString(clipped, acrossNear + 8 + pad, headerAlong + CLASSIC_CONNECTOR_DOT_D);
        }
    }

    void drawVerticalLabelGrowUpClassic(Graphics2D g2, String text, int centerX, int bottomY, int maxLen) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String clipped = panel.clipToWidth(g2, text, Math.max(0, maxLen));
        FontMetrics fm = g2.getFontMetrics();
        Graphics2D g2r = (Graphics2D) g2.create();
        g2r.translate(centerX + fm.getAscent() / 2.0, bottomY);
        g2r.rotate(-Math.PI / 2);
        g2r.drawString(clipped, 0, 0);
        g2r.dispose();
    }

    void drawVerticalLabelGrowDownClassic(Graphics2D g2, String text, int centerX, int topY, int maxLen) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String clipped = panel.clipToWidth(g2, text, Math.max(0, maxLen));
        FontMetrics fm = g2.getFontMetrics();
        Graphics2D g2r = (Graphics2D) g2.create();
        g2r.translate(centerX - fm.getAscent() / 2.0, topY);
        g2r.rotate(Math.PI / 2);
        g2r.drawString(clipped, 0, 0);
        g2r.dispose();
    }

    void drawVerticalLabelCenteredClassic(Graphics2D g2, String text, int centerX, int centerY, int maxLen) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String clipped = panel.clipToWidth(g2, text, Math.max(0, maxLen));
        int textLen = g2.getFontMetrics().stringWidth(clipped);
        drawVerticalLabelGrowUpClassic(g2, clipped, centerX, centerY + textLen / 2, maxLen);
    }

    /** Разъёмы узла построчно в классической раскладке — см. {@code
     *  drawConnectorRows} версии до этого плана. */
    void drawConnectorRowsClassic(Graphics2D g2, SchemaNode node, List<PortEntryClassic> ports,
                                           int x, int y, int w, int h) {
        boolean vertical = panel.settings.activeProfile().isConnectorsVertical(panel.mode);
        List<SocketRectClassic> rects = computeSocketRectsClassic(ports, x, y, w, h);
        drawCardBlockBordersClassic(g2, rects, x, y, w, h);
        int acrossNear = vertical ? y + CLASSIC_PORT_ROWS_TOP_OFFSET : x;
        int acrossFar = vertical ? y + h - 4 : x + w;
        for (SocketRectClassic r : rects) {
            CardPort port = r.entry().port();
            boolean hovered = panel.hoveredSocket != null && panel.hoveredSocket.node() == node && panel.hoveredSocket.port() == port;
            boolean expandedRow = panel.settings.activeProfile().getConnectorDisplayMode(panel.mode) == ConnectorDisplayMode.INDIVIDUAL
                    && port.getCount() > 1 && port.getDirection() != PortDirection.IN_OUT;
            g2.setColor(panel.content.socketFill(port, r.isIn() ? PortDirection.IN : PortDirection.OUT,
                    r.slotIndex(), !expandedRow));
            g2.fillOval(r.dotX(), r.dotY(), CLASSIC_CONNECTOR_DOT_D, CLASSIC_CONNECTOR_DOT_D);
            g2.setColor(hovered ? panel.style.socketRingHovered : panel.style.socketRingDefault);
            g2.setStroke(new BasicStroke(hovered ? 2f : 1f));
            int ring = hovered ? 2 : 0;
            g2.drawOval(r.dotX() - ring, r.dotY() - ring,
                    CLASSIC_CONNECTOR_DOT_D + ring * 2, CLASSIC_CONNECTOR_DOT_D + ring * 2);

            if (vertical && !r.isIn() && port.getDirection() == PortDirection.IN_OUT) {
                continue;
            }

            String label = expandedRow ? port.getConnectorType() + " #" + (r.slotIndex() + 1)
                    : port.getCount() + "×" + port.getConnectorType();
            g2.setColor(panel.style.socketLabelText);
            int pad = panel.labelPaddingPx();
            if (vertical) {
                int maxLen = (acrossFar - acrossNear) / 2 - CLASSIC_CONNECTOR_DOT_D - 8 - pad * 2;
                int labelCenterX = r.dotX() + CLASSIC_CONNECTOR_DOT_D / 2;
                if (r.isIn()) {
                    drawVerticalLabelGrowDownClassic(g2, label, labelCenterX,
                            r.dotY() + CLASSIC_CONNECTOR_DOT_D + 4 + pad, maxLen);
                } else {
                    drawVerticalLabelGrowUpClassic(g2, label, labelCenterX, r.dotY() - 4 - pad, maxLen);
                }
            } else {
                int maxTextW = w - CLASSIC_CONNECTOR_DOT_D - 16 - pad * 2;
                String clipped = panel.clipToWidth(g2, label, maxTextW);
                FontMetrics fm = g2.getFontMetrics();
                int textX = r.isIn() ? r.dotX() + CLASSIC_CONNECTOR_DOT_D + 4 + pad
                        : r.dotX() - 4 - pad - fm.stringWidth(clipped);
                g2.drawString(clipped, textX, r.dotY() + CLASSIC_CONNECTOR_DOT_D);
            }
        }
        long renderedEntries = rects.stream().map(SocketRectClassic::entry).distinct().count();
        if (renderedEntries < ports.size()) {
            int remaining = ports.size() - (int) renderedEntries;
            g2.setColor(panel.style.cardBlockHeaderText);
            if (vertical) {
                int hintX = rects.isEmpty() ? x + 4 : rects.get(rects.size() - 1).dotX() + CLASSIC_CONNECTOR_COL_W;
                int hintY = acrossNear + (acrossFar - acrossNear) / 2;
                g2.drawString("+" + remaining, hintX, hintY);
            } else {
                int hintY = rects.isEmpty() ? y + CLASSIC_PORT_ROWS_TOP_OFFSET
                        : rects.get(rects.size() - 1).dotY() + CLASSIC_CONNECTOR_DOT_D + CLASSIC_CONNECTOR_ROW_H;
                g2.drawString(UiText.get("stageDetails", "node.more", remaining), x + 10, hintY);
            }
        }
    }

    /** Экранные координаты гнезда в классической раскладке — см. {@code
     *  socketPosition} версии до этого плана. */
    Point socketPositionClassic(SchemaNode node, String portId, SchemaEdge forEdge) {
        if (portId == null) {
            return null;
        }
        List<SocketRectClassic> rects = computeSocketRectsClassic(portsOfClassic(node), (int) node.getX(), (int) node.getY(),
                (int) node.getWidth(), (int) node.getHeight());
        List<SocketRectClassic> matches = new ArrayList<>();
        for (SocketRectClassic r : rects) {
            if (r.entry().port().getId().equals(portId)) {
                matches.add(r);
            }
        }
        if (matches.isEmpty()) {
            return null;
        }
        if (matches.size() == 1 || matches.get(0).entry().port().getDirection() == PortDirection.IN_OUT) {
            SocketRectClassic r = matches.get(0);
            return new Point(r.centerX(), r.centerY());
        }
        int ordinal = forEdge != null
                ? panel.content.edgeOrdinal(forEdge, portId)
                : panel.usedCount(portId, null);
        ordinal = Math.max(0, Math.min(ordinal, matches.size() - 1));
        SocketRectClassic r = matches.get(ordinal);
        return new Point(r.centerX(), r.centerY());
    }

    /** Гнездо разъёма под точкой клика/курсора в классической раскладке — см.
     *  {@code socketAt} версии до этого плана. */
    SocketHit socketAtClassic(Point p) {
        boolean vertical = panel.settings.activeProfile().isConnectorsVertical(panel.mode);
        for (SchemaNode n : panel.nodes()) {
            List<PortEntryClassic> ports = portsOfClassic(n);
            if (ports.isEmpty()) {
                continue;
            }
            int nx = (int) n.getX(), ny = (int) n.getY(), nw = (int) n.getWidth(), nh = (int) n.getHeight();
            if (vertical) {
                if (p.y < ny || p.y > ny + nh) {
                    continue;
                }
            } else {
                if (p.x < nx || p.x > nx + nw) {
                    continue;
                }
            }
            List<SocketRectClassic> rects = computeSocketRectsClassic(ports, nx, ny, nw, nh);
            for (SocketRectClassic r : rects) {
                boolean hit;
                if (vertical) {
                    int colLeft = r.dotX() - CLASSIC_SOCKET_ROW_HIT_PAD;
                    int colRight = r.dotX() + CLASSIC_CONNECTOR_DOT_D + CLASSIC_SOCKET_ROW_HIT_PAD;
                    hit = p.x >= colLeft && p.x <= colRight;
                } else {
                    int rowTop = r.dotY() - CLASSIC_SOCKET_ROW_HIT_PAD;
                    int rowBottom = r.dotY() + CLASSIC_CONNECTOR_DOT_D + CLASSIC_SOCKET_ROW_HIT_PAD;
                    hit = p.y >= rowTop && p.y <= rowBottom;
                }
                if (hit) {
                    return new SocketHit(n, r.entry().port());
                }
            }
        }
        return null;
    }

    /** Классический рендер (docs/schema-ports-rework/PLAN.md, задача T5.5) — см.
     *  javadoc раздела выше. Отличия от MODERN {@link #paint}, помимо самой
     *  раскладки гнёзд, воспроизводят поведение "как было до этого плана":
     *  заголовок узла центрируется только при включённой вертикальной раскладке
     *  (правило T3.2 "название под верхней строкой гнёзд" сюда не относится);
     *  чип подписи связи всегда виден (D14/T4.5 ещё не существовало); стрелка —
     *  на каждом отрезке маршрута (D15/T4.5 ещё не существовало); цвет связи по
     *  умолчанию — фиксированный {@link SchemaStyle#defaultEdgeColor}, без
     *  разрешения по роли гнезда (D9/T4.4 — {@link #edgeDefaultColor}); маршрут
     *  связи никогда не считается через {@code OrthogonalRouter} (см. ветку
     *  panel.classicMode() в {@link #routePoints}). */
    void paintClassic(Graphics2D g2, int width, int height, boolean renderScreenWiring) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(panel.style.background);
        g2.fillRect(0, 0, width, height);

        List<SchemaNode> ns = panel.nodes();
        List<SchemaEdge> es = panel.edges();

        if (ns.isEmpty() && es.isEmpty()) {
            g2.setColor(panel.style.mutedText);
            g2.setFont(panel.getFont().deriveFont(14f));
            String msg = UiText.get("stageDetails", "diagram.empty");
            g2.drawString(msg, SchemaCanvasPanel.MARGIN, SchemaCanvasPanel.MARGIN + 20);
            return;
        }

        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setFont(SchemaCanvasPanel.EDGE_FONT);
        Map<SchemaEdge, List<double[]>> routeCache = new IdentityHashMap<>();
        for (SchemaEdge edge : es) {
            routeCache.put(edge, panel.routePoints(edge));
        }
        WireHopStyle hopStyle = panel.settings.activeProfile().getSchemaWireHopStyle();
        Map<SchemaEdge, List<double[]>> hopMap = hopStyle != WireHopStyle.NONE
                ? panel.computeWireHops(es, routeCache) : null;
        WireHopGeometry.ArcShape arcShape = hopStyle == WireHopStyle.TRUNCATED
                ? WireHopGeometry.ArcShape.FLAT_TOP : WireHopGeometry.ArcShape.CUBIC;
        for (SchemaEdge edge : es) {
            List<double[]> pts = routeCache.get(edge);
            if (pts == null) {
                continue;
            }
            // Подсветка — ЛЮБАЯ связь из многовыделения, точки излома (ниже) — только
            // у "главной" {@link #panel.selectedEdge} (см. симметричный комментарий в MODERN-
            // пути выше, доводка T4.4, баг-репорт пользователя 2026-09-18).
            boolean selected = panel.selectedEdges.contains(edge);
            Color customColor = edge.getColor() != null ? new Color(edge.getColor()) : null;
            g2.setColor(selected ? panel.style.accent : customColor != null ? customColor : panel.style.defaultEdgeColor);
            float strokeWidth = selected ? 3f : 2f;
            g2.setStroke(edge.isDashed()
                    ? new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{7, 5}, 0)
                    : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            List<double[]> hops = hopMap == null ? null : hopMap.get(edge);
            List<WireHopGeometry.HopSpan> hopSpans = hops == null || hops.isEmpty()
                    ? List.of()
                    : WireHopGeometry.hopSpans(pts, hops, SchemaRouting.HOP_RADIUS);
            if (!hopSpans.isEmpty()) {
                g2.draw(WireHopGeometry.hoppedPathFromSpans(pts, hopSpans, SchemaRouting.HOP_RADIUS, arcShape));
            } else {
                for (int i = 0; i < pts.size() - 1; i++) {
                    g2.drawLine((int) Math.round(pts.get(i)[0]), (int) Math.round(pts.get(i)[1]),
                            (int) Math.round(pts.get(i + 1)[0]), (int) Math.round(pts.get(i + 1)[1]));
                }
            }
            // Стрелка — на КАЖДОМ отрезке (настройки T4.5/D15 "у приёмника /
            // на каждом отрезке" до этого плана не было — старое поведение и
            // есть нынешняя настройка "на каждом отрезке").
            WireHopGeometry.RenderRoute rr = WireHopGeometry.renderPoints(pts, hopSpans);
            List<double[]> rpts = rr.points();
            boolean[] onArc = rr.arcSegment();
            for (int i = 0; i < rpts.size() - 1; i++) {
                if (onArc[i]) {
                    continue;
                }
                panel.drawArrow(g2, rpts.get(i)[0], rpts.get(i)[1], rpts.get(i + 1)[0], rpts.get(i + 1)[1]);
            }
            if (edge == panel.selectedEdge) {
                for (int i = 1; i < pts.size() - 1; i++) {
                    int wx = (int) pts.get(i)[0], wy = (int) pts.get(i)[1];
                    g2.setColor(Color.WHITE);
                    g2.fillOval(wx - 4, wy - 4, 8, 8);
                    g2.setColor(panel.style.accent);
                    g2.drawOval(wx - 4, wy - 4, 8, 8);
                }
            }
            g2.setStroke(new BasicStroke(strokeWidth));

            // Чип подписи — ВСЕГДА виден (D14/T4.5 "только при наведении/
            // выделении" до этого плана не было).
            java.awt.Rectangle chip = panel.labelChipBounds(edge);
            if (chip != null) {
                String display = edge.displayLabel();
                boolean hasLabel = display != null && !display.isEmpty();
                g2.setColor(selected ? panel.style.accent : (hasLabel ? panel.style.labelChipBackground : panel.style.labelChipBackgroundEmpty));
                g2.fillRoundRect(chip.x, chip.y, chip.width, chip.height, 8, 8);
                g2.setColor(selected ? panel.style.selectedOutline : panel.style.labelChipBorder);
                g2.setStroke(new BasicStroke(1f));
                g2.drawRoundRect(chip.x, chip.y, chip.width, chip.height, 8, 8);
                g2.setColor(hasLabel || selected ? panel.style.labelChipText : panel.style.labelChipTextEmpty);
                String text = hasLabel ? display : UiText.get("stageDetails", "label.add");
                Font edgeLabelFont = panel.edgeFont(edge);
                g2.setFont(edgeLabelFont);
                g2.drawString(text, chip.x + 7, chip.y + chip.height - g2.getFontMetrics().getDescent() - 2);
                g2.setFont(SchemaCanvasPanel.EDGE_FONT);
            }
        }

        if (panel.interaction == Interaction.CONNECT && panel.connectPendingId != null && panel.lastMouse != null) {
            SchemaNode pending = panel.nodeById(panel.connectPendingId);
            if (pending != null) {
                Point socket = panel.connectPendingCabinetInstanceId != null
                        ? panel.cabinetSocketPosition(pending, panel.connectPendingCabinetInstanceId)
                        : panel.socketPosition(pending, panel.connectPendingPortId, null);
                int px, py;
                if (socket != null) {
                    px = socket.x;
                    py = socket.y;
                } else {
                    double[] center = {pending.getX() + pending.getWidth() / 2.0, pending.getY() + pending.getHeight() / 2.0};
                    double[] clipped = panel.clipToBorder(pending, center, new double[]{panel.lastMouse.x, panel.lastMouse.y});
                    px = (int) clipped[0];
                    py = (int) clipped[1];
                }
                g2.setColor(panel.style.accent);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0,
                        new float[]{5, 4}, 0));
                g2.drawLine(px, py, panel.lastMouse.x, panel.lastMouse.y);
            }
        }

        boolean verticalConnectors = panel.settings.activeProfile().isConnectorsVertical(panel.mode);
        panel.loadBadgeRects.clear();
        Scene loadScene = panel.model.getCurrentScene();
        com.vjstb.ledscheme.service.SchemaLoadCalc.Evaluator loadEvaluator =
                panel.mode == SchemaMode.POWER && loadScene != null
                        && panel.settings.activeProfile().isLoadTrackingEnabled()
                        ? new com.vjstb.ledscheme.service.SchemaLoadCalc.Evaluator(loadScene, panel.model) : null;
        for (SchemaNode n : ns) {
            Font titleFont = panel.nodeTitleFont(n);
            if (n.getPictogram() != null) {
                panel.paintPictogram(g2, n);
                continue;
            }
            if (n.getNote() != null) {
                SchemaNotes.paint(g2,n,panel.selectedNodes.contains(n),panel.style.selectedOutline,panel.style.resizeHandle);
                continue;
            }
            Font metaFont = panel.nodeMetaFont(n);
            boolean selected = panel.selectedNodes.contains(n);
            boolean pending = n.getId().equals(panel.connectPendingId);
            int nw = (int) n.getWidth(), nh = (int) n.getHeight();
            Color fill = panel.style.nodeFill(n.getType());
            g2.setColor(fill);
            g2.fillRoundRect((int) n.getX(), (int) n.getY(), nw, nh, 10, 10);
            g2.setColor(pending ? panel.style.pendingOutline : (selected ? panel.style.selectedOutline : panel.style.nodeBorder));
            g2.setStroke(new BasicStroke(selected || pending ? 2.5f : 1.4f));
            g2.drawRoundRect((int) n.getX(), (int) n.getY(), nw, nh, 10, 10);
            panel.drawPositionLock(g2, n, nw);

            com.vjstb.ledscheme.service.SchemaLoadCalc.NodeLoad nodeLoad = null;
            if (loadEvaluator != null && n.getType() != SchemaNodeType.SCREEN) {
                nodeLoad = loadEvaluator.evaluate(n);
            }
            boolean overloaded = nodeLoad != null && nodeLoad.overloaded();
            if (overloaded) {
                g2.setColor(panel.style.warn);
                g2.setStroke(new BasicStroke(3f));
                g2.drawRoundRect((int) n.getX() - 1, (int) n.getY() - 1, nw + 2, nh + 2, 12, 12);
            }

            String title = n.getType() == SchemaNodeType.SCREEN ? panel.resolveScreenLabel(n) : n.getLabel();
            if (title == null || title.isEmpty()) {
                title = panel.model.categoryDisplayLabel(n.getType());
            }
            title = panel.withConverterModeTag(n, panel.withControllerLegendTag(n, title));
            g2.setColor(panel.style.titleText);
            g2.setFont(titleFont);
            // Название по центру блока — ТОЛЬКО когда включена вертикальная
            // раскладка гнёзд (как до этого плана — см. javadoc paintClassic).
            boolean centerTitle = verticalConnectors && n.getType() != SchemaNodeType.SCREEN
                    && !portsOfClassic(n).isEmpty();
            if (centerTitle) {
                String clippedTitle = panel.clipToWidth(g2, title, nw - 16);
                int titleW = g2.getFontMetrics().stringWidth(clippedTitle);
                int titleX = (int) n.getX() + (nw - titleW) / 2;
                int titleY = (int) n.getY() + nh / 2 + g2.getFontMetrics().getAscent() / 2 - 2;
                g2.drawString(clippedTitle, titleX, titleY);
            } else {
                panel.drawClipped(g2, title, (int) n.getX() + 8 + panel.labelPaddingPx(), (int) n.getY() + 20 + panel.labelPaddingPx(),
                        nw - 16);
            }
            g2.setFont(metaFont);
            g2.setColor(panel.style.metaText);
            if (n.getType() == SchemaNodeType.SCREEN) {
                if (renderScreenWiring) {
                    panel.drawScreenWiringThumbnail(g2, n, nw, nh);
                } else {
                    panel.drawClipped(g2, panel.screenMeta(n), (int) n.getX() + 8, (int) n.getY() + 38, nw - 16);
                }
            } else if (n.isAutoPortLegend()) {
                panel.drawPortLegendContent(g2, n, nw, nh);
            } else if (n.isAutoLineLegend()) {
                // Легенда линий (T5.4) — самостоятельная сущность холста, отдельная
                // от старого/нового способа раскладки гнёзд как такового (не
                // обращается к NodePortLayout) — по решению из отчёта T5.5 оставлена
                // работающей в обоих режимах.
                panel.drawLineLegendContent(g2, n, nw, nh);
            } else if (!portsOfClassic(n).isEmpty()) {
                drawConnectorRowsClassic(g2, n, portsOfClassic(n), (int) n.getX(), (int) n.getY(), nw, nh);
            } else {
                panel.drawClipped(g2, panel.model.categoryDisplayLabel(n.getType()), (int) n.getX() + 8, (int) n.getY() + 38, nw - 16);
            }

            panel.paintLoadBadge(g2, n, nodeLoad);

            if (selected) {
                int hx = (int) n.getX() + nw, hy = (int) n.getY() + nh;
                int[] xs = {hx - SchemaCanvasPanel.RESIZE_HANDLE, hx, hx};
                int[] ys = {hy, hy - SchemaCanvasPanel.RESIZE_HANDLE, hy};
                g2.setColor(panel.style.resizeHandle);
                g2.fillPolygon(xs, ys, 3);
            }
        }

    }
}
