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
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.BundleChipHit;
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.CabinetSocketHit;
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.Interaction;
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.SocketHit;

/**
 * Жесты мыши и колеса на общей схеме (этап Р3 плана docs/next-version/CANVAS_VIEWPORT.md): нажатие, протяжка, отпускание,
 * наведение, зум и панорама. Раньше это был анонимный {@code MouseAdapter} на 680 строк в конструкторе панели. Состояние,
 * которое нужно ТОЛЬКО жестам (перетаскиваемый узел, изменяемый размер, перетаскиваемый излом и т.п.), живёт здесь;
 * всё, что читает отрисовка или меню, остаётся в панели и доступно через {@link #panel}.
 */
final class SchemaInteractionController extends MouseAdapter {

    private final SchemaCanvasPanel panel;


    SchemaInteractionController(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    private static java.util.List<com.vjstb.ledscheme.model.EdgeWaypoint> copyWaypoints(
            java.util.List<com.vjstb.ledscheme.model.EdgeWaypoint> src) {
        java.util.List<com.vjstb.ledscheme.model.EdgeWaypoint> out = new java.util.ArrayList<>();
        for (var w : src) {
            out.add(new com.vjstb.ledscheme.model.EdgeWaypoint(w.getX(), w.getY()));
        }
        return out;
    }

    /** Подготовка группового переноса отрезка (To-Do v3.0, п. 22): для каждой другой выделенной связи ищется ближайший
     *  средний отрезок ТОЙ ЖЕ ориентации (горизонтальный или вертикальный), что у основного; он тянется на ту же дельту.
     *  Автомаршруты материализуются в ручные, как и у основной связи. Исходные ломаные всех связей запоминаются для отмены. */
    private void startSegmentGroup(SegmentHit main, Point mp, boolean groupDrag) {
        panel.draggingSegmentGroup.clear();
        panel.draggingSegmentOriginals.clear();
        panel.materializeAutoRouteIfNeeded(main.edge());
        panel.draggingSegmentOriginals.put(main.edge(), copyWaypoints(main.edge().getWaypoints()));
        if (!groupDrag) {
            return;
        }
        var ma = main.edge().getWaypoints().get(main.wpA());
        var mb = main.edge().getWaypoints().get(main.wpB());
        boolean horizontal = Math.abs(ma.getY() - mb.getY()) <= Math.abs(ma.getX() - mb.getX());
        for (SchemaEdge other : new java.util.ArrayList<>(panel.selectedEdges)) {
            if (other == main.edge()) {
                continue;
            }
            panel.materializeAutoRouteIfNeeded(other);
            java.util.List<double[]> pts = panel.routePoints(other);
            if (pts == null || pts.size() < 4) {
                continue;
            }
            int best = -1;
            double bestDist = Double.MAX_VALUE;
            for (int i = 1; i <= pts.size() - 3; i++) {
                boolean segHorizontal = Math.abs(pts.get(i)[1] - pts.get(i + 1)[1])
                        <= Math.abs(pts.get(i)[0] - pts.get(i + 1)[0]);
                if (segHorizontal != horizontal) {
                    continue;
                }
                double d = SchemaHitTester.distanceToSegment(mp.x, mp.y, pts.get(i)[0], pts.get(i)[1],
                        pts.get(i + 1)[0], pts.get(i + 1)[1]);
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            if (best < 0) {
                continue;
            }
            var wa = other.getWaypoints().get(best - 1);
            var wb = other.getWaypoints().get(best);
            panel.draggingSegmentGroup.add(new SchemaCanvasPanel.SegmentGroupMember(other, best - 1, best,
                    new double[]{wa.getX(), wa.getY()}, new double[]{wb.getX(), wb.getY()}));
            panel.draggingSegmentOriginals.put(other, copyWaypoints(other.getWaypoints()));
        }
    }

    // ---- автопрокрутка при перетаскивании (этап С3 плана docs/next-version/CANVAS_VIEWPORT.md) ----

    /** Полоса у края окна, где начинается автопрокрутка, px. */
    private static final int AUTOSCROLL_EDGE = 28;
    /** Предельная скорость автопрокрутки, px за шаг таймера (30 мс). */
    private static final int AUTOSCROLL_MAX_STEP = 36;
    private javax.swing.Timer autoScrollTimer;
    private int lastModifiersEx;

    /** Шаг прокрутки по одной оси: 0 внутри окна, к краю растёт пропорционально тому, насколько курсор вошёл в полосу
     *  (или вышел за окно). */
    static int stepFor(int pos, int size) {
        if (pos < AUTOSCROLL_EDGE) {
            return -Math.min(AUTOSCROLL_MAX_STEP, 4 + (AUTOSCROLL_EDGE - pos) / 2);
        }
        if (pos > size - AUTOSCROLL_EDGE) {
            return Math.min(AUTOSCROLL_MAX_STEP, 4 + (pos - (size - AUTOSCROLL_EDGE)) / 2);
        }
        return 0;
    }

    /** Если курсор у края окна (или за ним) во время перетаскивания — запускает прокрутку, которая идёт, пока кнопка
     *  зажата, даже без движения мыши, и каждый шаг повторяет перетаскивание в новой точке (блок едет за курсором). Холст
     *  при этом растёт сам: {@code revalidate()} заново считает границы мира (они только растут). */
    private void autoScroll(MouseEvent e) {
        javax.swing.JViewport vp = panel.viewportOrNull();
        if (vp == null) {
            return;
        }
        lastModifiersEx = e.getModifiersEx();
        Point inView = SwingUtilities.convertPoint(panel, e.getPoint(), vp);
        if (stepFor(inView.x, vp.getWidth()) == 0 && stepFor(inView.y, vp.getHeight()) == 0) {
            stopAutoScroll();
            return;
        }
        if (autoScrollTimer == null) {
            autoScrollTimer = new javax.swing.Timer(30, ev -> autoScrollTick(vp));
            autoScrollTimer.start();
        }
    }

    private void autoScrollTick(javax.swing.JViewport vp) {
        java.awt.PointerInfo info = java.awt.MouseInfo.getPointerInfo();
        if (info == null) {
            stopAutoScroll();
            return;
        }
        Point screen = info.getLocation();
        Point inView = new Point(screen);
        SwingUtilities.convertPointFromScreen(inView, vp);
        int dx = stepFor(inView.x, vp.getWidth());
        int dy = stepFor(inView.y, vp.getHeight());
        if (dx == 0 && dy == 0) {
            stopAutoScroll();
            return;
        }
        panel.revalidate();
        Point pos = vp.getViewPosition();
        int maxX = Math.max(0, panel.getPreferredSize().width - vp.getWidth());
        int maxY = Math.max(0, panel.getPreferredSize().height - vp.getHeight());
        Point next = new Point(Math.max(0, Math.min(maxX, pos.x + dx)), Math.max(0, Math.min(maxY, pos.y + dy)));
        if (!next.equals(pos)) {
            vp.setViewPosition(next);
        }
        Point inPanel = new Point(screen);
        SwingUtilities.convertPointFromScreen(inPanel, panel);
        // повторяем перетаскивание в новой точке: блок (или рамка) едет за курсором
        mouseDragged(new MouseEvent(panel, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), lastModifiersEx,
                inPanel.x, inPanel.y, 1, false, MouseEvent.BUTTON1));
    }

    private void stopAutoScroll() {
        if (autoScrollTimer != null) {
            autoScrollTimer.stop();
            autoScrollTimer = null;
        }
    }

            @Override
            public void mousePressed(MouseEvent e) {
                stopAutoScroll();
                if (panel.placementActive() && !SwingUtilities.isMiddleMouseButton(e)) { // режим «призрак»: клик ставит блок, правая кнопка отменяет
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        panel.commitPlacement(panel.toModel(e.getPoint()));
                    } else {
                        panel.cancelPlacement();
                    }
                    return;
                }
                panel.requestFocusInWindow();
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    // Зажатая СКМ — перемещение по схеме без слайдеров (по просьбе
                    // пользователя, привычно из графических/CAD-редакторов).
                    javax.swing.JScrollPane sp = (javax.swing.JScrollPane)
                            SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, panel);
                    if (sp != null) {
                        panel.panStartScreen = e.getLocationOnScreen();
                        panel.panStartViewPosition = sp.getViewport().getViewPosition();
                        panel.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                    return;
                }
                if (SwingUtilities.isRightMouseButton(e)) {
                    panel.handleRightClick(e);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                Point mp = panel.toModel(e.getPoint());
                SchemaNode hit = panel.nodeAt(mp);
                if (panel.interaction == Interaction.CONNECT) {
                    // Чип подписи связи ("+ подпись"/уже назначенная подпись) должен
                    // открывать редактор подписи независимо от текущего инструмента
                    // (баг-репорт: назначение подписи работало только в режиме
                    // "Перемещение", т.к. этот CONNECT-блок всегда завершался return
                    // раньше, чем управление доходило до проверки чипа ниже,
                    // применявшейся только в ветке MOVE — см. Task #95/v1.5).
                    SchemaEdge chipHitConnect = panel.edgeLabelChipAt(mp);
                    if (chipHitConnect != null) {
                        panel.selectedNodes.clear();
                        panel.selectSingleEdge(chipHitConnect);
                        panel.repaint();
                        panel.editEdgeLabel(chipHitConnect);
                        return;
                    }
                    CabinetSocketHit cabinetHit = panel.cabinetSocketAt(mp);
                    if (cabinetHit != null) {
                        if (panel.connectPendingId == null) {
                            panel.connectPendingId = cabinetHit.node().getId();
                            panel.connectPendingPortId = null;
                            panel.connectPendingCabinetInstanceId = cabinetHit.cabinetInstanceId();
                        } else if (panel.connectPendingId.equals(cabinetHit.node().getId())
                                && cabinetHit.cabinetInstanceId().equals(panel.connectPendingCabinetInstanceId)) {
                            panel.connectPendingId = null;
                            panel.connectPendingCabinetInstanceId = null;
                        } else {
                            try {
                                panel.model.addSchemaEdge(panel.mode, panel.connectPendingId, panel.connectPendingPortId,
                                        panel.connectPendingCabinetInstanceId, cabinetHit.node().getId(), null,
                                        cabinetHit.cabinetInstanceId(), null,
                                        panel.settings.activeProfile().getNewEdgeRouteMode());
                                panel.onChanged.run();
                            } catch (RuntimeException ex) {
                                JOptionPane.showMessageDialog(panel.dialogOwner(), ex.getMessage(),
                                        UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                            }
                            panel.connectPendingId = null;
                            panel.connectPendingPortId = null;
                            panel.connectPendingCabinetInstanceId = null;
                        }
                        panel.repaint();
                        return;
                    }
                    boolean socketMode = panel.settings.activeProfile().isSocketWiringEnabled(panel.mode);
                    SocketHit socketHit = socketMode ? panel.socketAt(mp) : null;
                    if (socketHit != null) {
                        if (panel.connectPendingId == null) {
                            panel.connectPendingId = socketHit.node().getId();
                            panel.connectPendingPortId = socketHit.port().getId();
                            panel.connectPendingCabinetInstanceId = null;
                        } else if (panel.connectPendingId.equals(socketHit.node().getId())) {
                            panel.connectPendingId = null;
                            panel.connectPendingPortId = null;
                            panel.connectPendingCabinetInstanceId = null;
                        } else {
                            SchemaNode fromNode = panel.nodeById(panel.connectPendingId);
                            CardPort fromPort = panel.findPort(panel.connectPendingId, panel.connectPendingPortId);
                            CardPort toPort = panel.findPort(socketHit.node().getId(), socketHit.port().getId());
                            String capError = panel.capacityError(fromPort, panel.connectPendingPortId,
                                    toPort, socketHit.port().getId());
                            String dirError = capError == null
                                    ? panel.directionError(fromNode, fromPort, socketHit.node(), toPort) : null;
                            if (capError != null || dirError != null) {
                                JOptionPane.showMessageDialog(panel.dialogOwner(), capError != null ? capError : dirError,
                                        UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                            } else {
                                try {
                                    panel.model.addSchemaEdge(panel.mode, panel.connectPendingId, panel.connectPendingPortId,
                                            panel.connectPendingCabinetInstanceId, socketHit.node().getId(),
                                            socketHit.port().getId(), null, null,
                                            panel.settings.activeProfile().getNewEdgeRouteMode());
                                    panel.onChanged.run();
                                } catch (RuntimeException ex) {
                                    JOptionPane.showMessageDialog(panel.dialogOwner(), ex.getMessage(),
                                            UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                                }
                            }
                            panel.connectPendingId = null;
                            panel.connectPendingPortId = null;
                            panel.connectPendingCabinetInstanceId = null;
                        }
                        panel.repaint();
                        return;
                    }
                    if (hit == null) {
                        panel.connectPendingId = null;
                        panel.connectPendingPortId = null;
                        panel.connectPendingCabinetInstanceId = null;
                    } else if (panel.connectPendingId == null) {
                        panel.connectPendingId = hit.getId();
                        panel.connectPendingPortId = null;
                        panel.connectPendingCabinetInstanceId = null;
                    } else if (panel.connectPendingId.equals(hit.getId())) {
                        panel.connectPendingId = null;
                        panel.connectPendingPortId = null;
                        panel.connectPendingCabinetInstanceId = null;
                    } else {
                        try {
                            panel.model.addSchemaEdge(panel.mode, panel.connectPendingId, panel.connectPendingPortId,
                                    panel.connectPendingCabinetInstanceId, hit.getId(), null, null, null,
                                    panel.settings.activeProfile().getNewEdgeRouteMode());
                        } catch (RuntimeException ex) {
                            JOptionPane.showMessageDialog(panel.dialogOwner(), ex.getMessage(),
                                    UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                        }
                        panel.connectPendingId = null;
                        panel.connectPendingPortId = null;
                        panel.connectPendingCabinetInstanceId = null;
                        panel.onChanged.run();
                    }
                    panel.repaint();
                    return;
                }
                // Нажатие на пин В РЕЖИМЕ «Перемещение» — начало перетаскивания ГРУППЫ
                // гнёзд (не узла целиком), проверяется раньше resizeHandleAt/nodeAt
                // ниже — симметрично handleRightClick, который так же ставит socketAt
                // впереди nodeAt (PLAN.md, задача T3.3).
                // Перетаскивание ГРУППЫ гнёзд — только MODERN (docs/schema-ports-
                // rework/PLAN.md, задача T5.5): в CLASSIC гнёзда не группируются
                // через PortPlacement/NodePortLayout, нажатие на пин должно вести
                // себя как раньше — то есть просто не совпасть ни с чем здесь и
                // провалиться до обычного перетаскивания узла целиком ниже.
                SocketHit groupDragHit = panel.classicMode() ? null : panel.socketAt(mp);
                if (groupDragHit != null) {
                    panel.selectedNodes.clear();
                    panel.selectedNodes.add(groupDragHit.node());
                    panel.selectSingleEdge(null);
                    panel.draggingGroupNode = groupDragHit.node();
                    panel.draggingGroupPort = groupDragHit.port();
                    panel.draggingGroupPressMp = mp;
                    panel.draggingGroupMoved = false;
                    panel.draggingGroupPreviewSide = null;
                    panel.draggingGroupPreviewOrder = null;
                    panel.repaint();
                    return;
                }
                SchemaNode resizeHit = panel.resizeHandleAt(mp);
                if (resizeHit != null) {
                    // Хват за уголок ВСЕГДА сужает выделение до одного узла — resize
                    // осмыслен только для одного блока за раз (см. isAutoSizedScreenWiringNode
                    // и сам resize-drag ниже, которые оперируют ровно одним panel.resizeNode).
                    panel.selectedNodes.clear();
                    panel.selectedNodes.add(resizeHit);
                    panel.selectSingleEdge(null);
                    if (resizeHit.isPositionLocked()) {
                        panel.repaint();
                        return;
                    }
                    panel.resizeNode = resizeHit;
                    panel.repaint();
                    return;
                }
                WaypointHit wpHit = panel.waypointAt(mp);
                if (wpHit != null) {
                    panel.selectSingleEdge(wpHit.edge());
                    panel.selectedNodes.clear();
                    panel.materializeAutoRouteIfNeeded(wpHit.edge());
                    panel.draggingWaypointEdge = wpHit.edge();
                    panel.draggingWaypointIndex = wpHit.index();
                    panel.repaint();
                    return;
                }
                if (hit != null) {
                    // Shift/Ctrl+клик по узлу — добавить/убрать его из выделения БЕЗ
                    // начала перетаскивания (баг-репорт: "возможность выделять несколько
                    // блоков... для перетаскивания и удаления") — как и в большинстве
                    // редакторов схем, такой клик не двигает блок сам по себе.
                    if (e.isShiftDown() || e.isControlDown()) {
                        if (!panel.selectedNodes.remove(hit)) {
                            panel.selectedNodes.add(hit);
                        }
                        panel.selectSingleEdge(null);
                        panel.repaint();
                        return;
                    }
                    // Обычный клик по узлу, УЖЕ входящему в многовыделение — не сбрасывает
                    // его (тащить нужно ВСЮ группу), иначе (клик вне текущего выделения,
                    // либо выделения не было) — сужает выделение до этого одного узла.
                    if (!panel.selectedNodes.contains(hit)) {
                        panel.selectedNodes.clear();
                        panel.selectedNodes.add(hit);
                    }
                    panel.selectSingleEdge(null);
                    if (hit.isPositionLocked()) {
                        panel.repaint();
                        return;
                    }
                    panel.dragNode = hit;
                    panel.dragOffX = mp.x - hit.getX();
                    panel.dragOffY = mp.y - hit.getY();
                    panel.dragStartPositions.clear();
                    for (SchemaNode n : panel.selectedNodes) {
                        if (!n.isPositionLocked()) {
                            panel.dragStartPositions.put(n, new double[]{n.getX(), n.getY()});
                        }
                    }
                    panel.captureDragStartWaypoints();
                    panel.repaint();
                    return;
                }
                BundleChipHit busChip = panel.bundleChipAt(mp);
                if (busChip != null && busChip.merged() && busChip.editable()) {
                    panel.selectedNodes.clear();
                    panel.selectSingleEdge(null);
                    double[] off = busChip.node().getBusLabelOffsets().get(busChip.portId());
                    panel.draggingBusHit = busChip;
                    panel.draggingBusStartDx = off != null ? off[0] : 0;
                    panel.draggingBusStartDy = off != null ? off[1] : 0;
                    panel.draggingBusPressMp = mp;
                    panel.draggingBusMoved = false;
                    panel.repaint();
                    return;
                }
                SchemaEdge chipHit = panel.edgeLabelChipAt(mp);
                if (chipHit != null) {
                    panel.selectedNodes.clear();
                    panel.selectSingleEdge(chipHit);
                    // Не открываем редактор подписи сразу по нажатию — короткий клик
                    // без сдвига мыши откроет его в mouseReleased (см. panel.draggingLabelMoved),
                    // а реальное перетаскивание сместит чип (Task #3).
                    panel.draggingLabelEdge = chipHit;
                    panel.draggingLabelStartDx = chipHit.getLabelDx();
                    panel.draggingLabelStartDy = chipHit.getLabelDy();
                    panel.draggingLabelPressMp = mp;
                    panel.draggingLabelMoved = false;
                    panel.repaint();
                    return;
                }
                // Перетаскивание целого отрезка маршрута ВЫДЕЛЕННОЙ связи (после
                // узла/гнезда/чипа — те приоритетнее). Двигаются обе точки излома
                // отрезка на одну дельту; крайние отрезки segmentAt не отдаёт.
                SegmentHit segHit = panel.segmentAmongSelected(mp);
                if (segHit != null) {
                    panel.selectedNodes.clear();
                    boolean groupDrag = panel.selectedEdges.size() > 1 && panel.selectedEdges.contains(segHit.edge());
                    if (groupDrag) {
                        panel.selectedEdge = segHit.edge(); // главная = та, за которую взялись; остальное выделение остаётся
                    } else {
                        panel.selectSingleEdge(segHit.edge());
                    }
                    panel.materializeAutoRouteIfNeeded(segHit.edge());
                    panel.draggingSegmentEdge = segHit.edge();
                    panel.draggingSegmentWpA = segHit.wpA();
                    panel.draggingSegmentWpB = segHit.wpB();
                    var wa = panel.draggingSegmentEdge.getWaypoints().get(panel.draggingSegmentWpA);
                    var wb = panel.draggingSegmentEdge.getWaypoints().get(panel.draggingSegmentWpB);
                    panel.draggingSegmentStartA = new double[]{wa.getX(), wa.getY()};
                    panel.draggingSegmentStartB = new double[]{wb.getX(), wb.getY()};
                    panel.draggingSegmentPressMp = mp;
                    panel.draggingSegmentMoved = false;
                    startSegmentGroup(segHit, mp, groupDrag);
                    panel.repaint();
                    return;
                }
                // Клик прямо по связи (не узел/гнездо/чип/отрезок — те приоритетнее):
                // Shift/Ctrl добавляет/убирает её из многовыделения БЕЗ сброса узлов
                // (баг-репорт пользователя 2026-09-18: "не работает групповое
                // выделение линий, только по одной") — тот же приём, что уже был у
                // {@link #panel.selectedNodes}. Пусто (не узел, не связь) — Shift/Ctrl
                // добавляет к текущему выделению по завершении протяжки (см.
                // mouseReleased), иначе выделение сбрасывается сразу (клик без
                // движения = просто снять выделение, протяжка ниже — прямоугольник-
                // «резинка», баг-репорт про выделение нескольких блоков).
                SchemaEdge plainEdgeHit = panel.edgeAt(mp);
                if (plainEdgeHit != null && (e.isShiftDown() || e.isControlDown())) {
                    panel.toggleEdgeSelection(plainEdgeHit);
                    panel.repaint();
                    return;
                }
                if (!(e.isShiftDown() || e.isControlDown())) {
                    panel.selectedNodes.clear();
                    panel.selectSingleEdge(null);
                }
                if (plainEdgeHit != null) {
                    panel.selectSingleEdge(plainEdgeHit);
                } else {
                    panel.rubberBandStart = mp;
                    panel.rubberBandCurrent = mp;
                }
                panel.repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (panel.panStartScreen == null && SwingUtilities.isLeftMouseButton(e)) {
                    autoScroll(e);
                }
                if (panel.panStartScreen != null) {
                    javax.swing.JScrollPane sp = (javax.swing.JScrollPane)
                            SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, panel);
                    if (sp != null) {
                        Point now = e.getLocationOnScreen();
                        int dx = now.x - panel.panStartScreen.x;
                        int dy = now.y - panel.panStartScreen.y;
                        int maxX = Math.max(0, panel.getWidth() - sp.getViewport().getWidth());
                        int maxY = Math.max(0, panel.getHeight() - sp.getViewport().getHeight());
                        Point newPos = new Point(
                                Math.max(0, Math.min(maxX, panel.panStartViewPosition.x - dx)),
                                Math.max(0, Math.min(maxY, panel.panStartViewPosition.y - dy)));
                        Point previous = sp.getViewport().getViewPosition();
                        sp.getViewport().setViewPosition(newPos);
                        if (panel.placementActive()) {
                            panel.movePlacement(panel.toModel(new Point(e.getX() + newPos.x - previous.x,
                                    e.getY() + newPos.y - previous.y)));
                        }
                    }
                    return;
                }
                Point mp = panel.toModel(e.getPoint());
                if (panel.resizeNode != null) {
                    double newW = Math.max(SchemaCanvasPanel.MIN_NODE_W, mp.x - panel.resizeNode.getX());
                    double newH = Math.max(SchemaCanvasPanel.MIN_NODE_H, mp.y - panel.resizeNode.getY());
                    // Shift во время растягивания — привязка ПРАВОЙ и НИЖНЕЙ граней
                    // (хват за юго-восточный уголок) к краям/центрам других узлов, как
                    // при перетаскивании. Без Shift — свободный размер, как раньше.
                    if (e.isShiftDown()) {
                        double[] snapped = panel.snapResize(panel.resizeNode, newW, newH);
                        newW = snapped[0];
                        newH = snapped[1];
                    } else {
                        panel.snapper.clearGuides();
                    }
                    // Узел-экран в режиме "схема расключения" — тянуть можно за любую
                    // ось, но обводка блока всегда пересчитывается так, чтобы миниатюра
                    // заполняла её БЕЗ пустого поля (см. AppModel.screenWiringHeightForWidth/
                    // screenWiringWidthForHeight, запрос: "размер блока должен
                    // выравниваться в зависимости от текущего размера схемы расключения
                    // с учётом шапки") — берём вариант, что просит БОЛЬШУЮ площадь
                    // (обычно тот, куда пользователь реально потянул).
                    if (panel.resizeNode.getType() == SchemaNodeType.SCREEN
                            && panel.settings.activeProfile().isSchemaScreensAsWiringDiagram()) {
                        Screen scr = panel.screenById(panel.resizeNode.getScreenRefId());
                        if (scr != null) {
                            Double hForW = panel.model.screenWiringHeightForWidth(scr, newW);
                            Double wForH = panel.model.screenWiringWidthForHeight(scr, newH);
                            if (hForW != null && wForH != null) {
                                if (newW * hForW >= wForH * newH) {
                                    newH = Math.max(SchemaCanvasPanel.MIN_NODE_H, hForW);
                                } else {
                                    newW = Math.max(SchemaCanvasPanel.MIN_NODE_W, wForH);
                                }
                            }
                        }
                    }
                    panel.resizeNode.setWidth(newW);
                    panel.resizeNode.setHeight(newH);
                    panel.revalidate();
                    panel.repaint();
                } else if (panel.draggingWaypointEdge != null) {
                    com.vjstb.ledscheme.model.EdgeWaypoint w =
                            panel.draggingWaypointEdge.getWaypoints().get(panel.draggingWaypointIndex);
                    double candidateX = mp.x;
                    double candidateY = mp.y;
                    // Shift во время перетаскивания точки излома провода — привязка к
                    // краям/центрам узлов и к другим точкам излома (см. Task с уточнением:
                    // привязки нужны именно узлам ПРОВОДОВ, а не блокам оборудования —
                    // те двигаются свободно и без Shift, как раньше).
                    if (e.isShiftDown()) {
                        double[] snapped = panel.snapWaypointPosition(panel.draggingWaypointEdge, panel.draggingWaypointIndex,
                                candidateX, candidateY);
                        candidateX = snapped[0];
                        candidateY = snapped[1];
                    } else {
                        panel.snapper.clearGuides();
                    }
                    w.setX(candidateX);
                    w.setY(candidateY);
                    panel.repaint();
                } else if (panel.draggingSegmentEdge != null) {
                    // Свободный 2D-перенос всего отрезка: дельта от точки нажатия,
                    // обе точки излома едут на неё от своих стартовых координат.
                    double dx = mp.x - panel.draggingSegmentPressMp.x;
                    double dy = mp.y - panel.draggingSegmentPressMp.y;
                    if (!panel.draggingSegmentMoved && Math.hypot(dx, dy) > 3) {
                        panel.draggingSegmentMoved = true;
                    }
                    if (e.isShiftDown()) {
                        // Привязка по «якорной» точке A (как при групповом драге
                        // узлов), вторая точка B смещается на ту же итоговую дельту —
                        // отрезок не искажается.
                        double[] snapped = panel.snapWaypointPosition(panel.draggingSegmentEdge, panel.draggingSegmentWpA,
                                panel.draggingSegmentStartA[0] + dx, panel.draggingSegmentStartA[1] + dy);
                        dx = snapped[0] - panel.draggingSegmentStartA[0];
                        dy = snapped[1] - panel.draggingSegmentStartA[1];
                    } else {
                        panel.snapper.clearGuides();
                    }
                    var wa = panel.draggingSegmentEdge.getWaypoints().get(panel.draggingSegmentWpA);
                    var wb = panel.draggingSegmentEdge.getWaypoints().get(panel.draggingSegmentWpB);
                    wa.setX(panel.draggingSegmentStartA[0] + dx);
                    wa.setY(panel.draggingSegmentStartA[1] + dy);
                    wb.setX(panel.draggingSegmentStartB[0] + dx);
                    wb.setY(panel.draggingSegmentStartB[1] + dy);
                    for (SchemaCanvasPanel.SegmentGroupMember m : panel.draggingSegmentGroup) {
                        var ma = m.edge().getWaypoints().get(m.wpA());
                        var mb = m.edge().getWaypoints().get(m.wpB());
                        ma.setX(m.startA()[0] + dx);
                        ma.setY(m.startA()[1] + dy);
                        mb.setX(m.startB()[0] + dx);
                        mb.setY(m.startB()[1] + dy);
                    }
                    panel.repaint();
                } else if (panel.draggingBusHit != null) {
                    double dx = panel.draggingBusStartDx + (mp.x - panel.draggingBusPressMp.x);
                    double dy = panel.draggingBusStartDy + (mp.y - panel.draggingBusPressMp.y);
                    if (!panel.draggingBusMoved
                            && Math.hypot(mp.x - panel.draggingBusPressMp.x, mp.y - panel.draggingBusPressMp.y) > 3) {
                        panel.draggingBusMoved = true;
                    }
                    panel.draggingBusHit.node().getBusLabelOffsets().put(panel.draggingBusHit.portId(), new double[]{dx, dy});
                    panel.repaint();
                } else if (panel.draggingLabelEdge != null) {
                    double dx = panel.draggingLabelStartDx + (mp.x - panel.draggingLabelPressMp.x);
                    double dy = panel.draggingLabelStartDy + (mp.y - panel.draggingLabelPressMp.y);
                    if (!panel.draggingLabelMoved
                            && Math.hypot(mp.x - panel.draggingLabelPressMp.x, mp.y - panel.draggingLabelPressMp.y) > 3) {
                        panel.draggingLabelMoved = true;
                    }
                    panel.draggingLabelEdge.setLabelDx(dx);
                    panel.draggingLabelEdge.setLabelDy(dy);
                    panel.repaint();
                } else if (panel.draggingGroupNode != null) {
                    panel.lastMouse = mp;
                    if (!panel.draggingGroupMoved
                            && Math.hypot(mp.x - panel.draggingGroupPressMp.x, mp.y - panel.draggingGroupPressMp.y) > 3) {
                        panel.draggingGroupMoved = true;
                    }
                    if (panel.draggingGroupMoved) {
                        var side = com.vjstb.ledscheme.service.schemalayout.GroupDropTarget.sideFor(
                                panel.draggingGroupNode.getX(), panel.draggingGroupNode.getY(),
                                panel.draggingGroupNode.getWidth(), panel.draggingGroupNode.getHeight(), mp.x, mp.y);
                        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> otherPins = new ArrayList<>();
                        for (var p : panel.nodeLayout(panel.draggingGroupNode).pins()) {
                            if (p.port() != panel.draggingGroupPort) {
                                otherPins.add(p);
                            }
                        }
                        panel.draggingGroupPreviewSide = side;
                        panel.draggingGroupPreviewOrder = com.vjstb.ledscheme.service.schemalayout.GroupDropTarget.orderFor(
                                side, panel.draggingGroupNode.getX(), panel.draggingGroupNode.getY(), otherPins, mp.x, mp.y);
                    }
                    panel.repaint();
                } else if (panel.dragNode != null) {
                    double candidateX = mp.x - panel.dragOffX;
                    double candidateY = mp.y - panel.dragOffY;
                    // Shift во время перетаскивания — привязка к краям/центрам других
                    // узлов (как в yEd): без Shift положение свободное, как раньше.
                    // Работает и при групповом выделении: привязка считается по
                    // якорному узлу (panel.dragNode), остальные выделённые двигаются на ту же
                    // дельту (см. ниже), поэтому взаимное расположение группы не
                    // искажается. Сами перетаскиваемые узлы исключены из целей
                    // привязки внутри snapPosition (иначе якорь липнул бы к соседям
                    // по группе на их старых позициях).
                    if (e.isShiftDown()) {
                        double[] snapped = panel.snapPosition(panel.dragNode, candidateX, candidateY);
                        candidateX = snapped[0];
                        candidateY = snapped[1];
                    } else {
                        panel.snapper.clearGuides();
                    }
                    // Двигаем ВСЕ выделенные узлы разом, от дельты anchor'а (panel.dragNode) —
                    // сохраняет их взаимное расположение (баг-репорт про множественное
                    // выделение/перетаскивание).
                    double[] anchorStart = panel.dragStartPositions.get(panel.dragNode);
                    double dx = anchorStart != null ? candidateX - anchorStart[0] : 0;
                    double dy = anchorStart != null ? candidateY - anchorStart[1] : 0;
                    for (SchemaNode n : panel.dragStartPositions.keySet()) {
                        double[] start = panel.dragStartPositions.get(n);
                        if (start == null) {
                            continue;
                        }
                        n.setX(Math.max(0, start[0] + dx));
                        n.setY(Math.max(0, start[1] + dy));
                    }
                    panel.adjustManualWaypointsForNodeDrag();
                    panel.revalidate();
                    panel.repaint();
                } else if (panel.rubberBandStart != null) {
                    panel.rubberBandCurrent = mp;
                    panel.repaint();
                } else if (panel.interaction == Interaction.CONNECT && panel.connectPendingId != null) {
                    panel.lastMouse = mp;
                    panel.repaint();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                Point mp = panel.toModel(e.getPoint());
                if (panel.placementActive()) {
                    panel.movePlacement(mp);
                    return;
                }
                if (panel.interaction == Interaction.CONNECT) {
                    if (panel.connectPendingId != null) {
                        panel.lastMouse = mp;
                    }
                    CabinetSocketHit cabinetHover = panel.cabinetSocketAt(mp);
                    if (!java.util.Objects.equals(cabinetHover, panel.hoveredCabinetSocket)) {
                        panel.hoveredCabinetSocket = cabinetHover;
                        panel.repaint();
                    }
                    SocketHit hover = cabinetHover == null && panel.settings.activeProfile().isSocketWiringEnabled(panel.mode)
                            ? panel.socketAt(mp) : null;
                    if (!java.util.Objects.equals(hover, panel.hoveredSocket)) {
                        panel.hoveredSocket = hover;
                    }
                    panel.setCursor(Cursor.getPredefinedCursor(
                            hover != null || cabinetHover != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    panel.repaint();
                } else if (panel.interaction == Interaction.MOVE) {
                    boolean overHandle = panel.resizeHandleAt(mp) != null;
                    boolean overSegment = !overHandle && panel.waypointAt(mp) == null && panel.segmentAt(mp) != null;
                    panel.setCursor(Cursor.getPredefinedCursor(
                            overHandle ? Cursor.SE_RESIZE_CURSOR
                                    : overSegment ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
                    SchemaEdge hover = panel.edgeAt(mp);
                    if (hover != panel.hoveredEdge) {
                        panel.hoveredEdge = hover;
                        panel.repaint();
                    }
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                stopAutoScroll();
                if (panel.panStartScreen != null) {
                    panel.panStartScreen = null;
                    panel.panStartViewPosition = null;
                    panel.setCursor(Cursor.getPredefinedCursor(panel.placementActive() ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
                    return;
                }
                if (panel.resizeNode != null) {
                    panel.model.resizeSchemaNode(panel.resizeNode, panel.resizeNode.getWidth(), panel.resizeNode.getHeight());
                    panel.resizeNode = null;
                    panel.onChanged.run();
                } else if (panel.draggingWaypointEdge != null) {
                    panel.model.setSchemaEdgeWaypoints(panel.draggingWaypointEdge, panel.draggingWaypointEdge.getWaypoints());
                    panel.draggingWaypointEdge = null;
                    panel.draggingWaypointIndex = -1;
                    panel.onChanged.run();
                } else if (panel.draggingSegmentEdge != null) {
                    if (panel.draggingSegmentMoved) {
                        // Одна запись в отмену на весь драг, в том числе для всей выделенной группы линий: итоговые изломы
                        // запоминаем, исходные возвращаем (снимок отмены — «до»), затем записываем итог одним вызовом.
                        java.util.Map<SchemaEdge, java.util.List<com.vjstb.ledscheme.model.EdgeWaypoint>> finals =
                                new java.util.LinkedHashMap<>();
                        for (var en : panel.draggingSegmentOriginals.entrySet()) {
                            finals.put(en.getKey(), copyWaypoints(en.getKey().getWaypoints()));
                            en.getKey().setWaypoints(copyWaypoints(en.getValue()));
                        }
                        panel.model.setSchemaEdgesWaypoints(finals);
                        panel.onChanged.run();
                    }
                    panel.draggingSegmentGroup.clear();
                    panel.draggingSegmentOriginals.clear();
                    // Клик без сдвига — связь просто осталась выделенной (см. mousePressed),
                    // маршрут не трогаем и снимок не пишем.
                    panel.draggingSegmentEdge = null;
                    panel.draggingSegmentWpA = -1;
                    panel.draggingSegmentWpB = -1;
                    panel.draggingSegmentPressMp = null;
                    panel.draggingSegmentStartA = null;
                    panel.draggingSegmentStartB = null;
                    panel.draggingSegmentMoved = false;
                    panel.snapper.clearGuides();
                } else if (panel.draggingBusHit != null) {
                    BundleChipHit hit = panel.draggingBusHit;
                    double[] now = hit.node().getBusLabelOffsets().get(hit.portId());
                    double nx = now != null ? now[0] : 0;
                    double ny = now != null ? now[1] : 0;
                    // вернуть исходное смещение, чтобы запись отмены снимала СТАРОЕ состояние
                    if (panel.draggingBusStartDx == 0 && panel.draggingBusStartDy == 0) {
                        hit.node().getBusLabelOffsets().remove(hit.portId());
                    } else {
                        hit.node().getBusLabelOffsets().put(hit.portId(),
                                new double[]{panel.draggingBusStartDx, panel.draggingBusStartDy});
                    }
                    panel.draggingBusHit = null;
                    panel.draggingBusPressMp = null;
                    boolean moved = panel.draggingBusMoved;
                    panel.draggingBusMoved = false;
                    if (moved) {
                        panel.model.setSchemaBusLabelOffset(hit.node(), hit.portId(), nx, ny);
                        panel.onChanged.run();
                    } else {
                        panel.editBundleLabel(hit);
                    }
                    panel.repaint();
                } else if (panel.draggingLabelEdge != null) {
                    if (panel.draggingLabelMoved) {
                        panel.model.setSchemaEdgeLabelOffset(panel.draggingLabelEdge,
                                panel.draggingLabelEdge.getLabelDx(), panel.draggingLabelEdge.getLabelDy());
                    } else {
                        // Клик без сдвига — вернуть смещение как было (на случай
                        // микро-дрожания курсора) и открыть редактор подписи, как раньше.
                        panel.draggingLabelEdge.setLabelDx(panel.draggingLabelStartDx);
                        panel.draggingLabelEdge.setLabelDy(panel.draggingLabelStartDy);
                        panel.editEdgeLabel(panel.draggingLabelEdge);
                    }
                    panel.draggingLabelEdge = null;
                    panel.draggingLabelPressMp = null;
                    panel.draggingLabelMoved = false;
                } else if (panel.draggingGroupNode != null) {
                    // Клик без сдвига — просто выделение узла (уже сделано в
                    // mousePressed), раскладку не трогаем, как и у чипа подписи/
                    // отрезка маршрута выше.
                    if (panel.draggingGroupMoved && panel.draggingGroupPreviewSide != null) {
                        panel.model.setPortPlacement(panel.draggingGroupNode, panel.draggingGroupPort.getId(),
                                panel.draggingGroupPreviewSide, panel.draggingGroupPreviewOrder);
                        panel.onChanged.run();
                    }
                    panel.draggingGroupNode = null;
                    panel.draggingGroupPort = null;
                    panel.draggingGroupPressMp = null;
                    panel.draggingGroupMoved = false;
                    panel.draggingGroupPreviewSide = null;
                    panel.draggingGroupPreviewOrder = null;
                } else if (panel.dragNode != null) {
                    if (panel.selectedNodes.size() > 1) {
                        java.util.Map<SchemaNode, double[]> positions = new java.util.LinkedHashMap<>();
                        for (SchemaNode n : panel.selectedNodes) {
                            positions.put(n, new double[]{n.getX(), n.getY()});
                        }
                        panel.model.moveSchemaNodes(positions);
                    } else {
                        panel.model.moveSchemaNode(panel.dragNode, panel.dragNode.getX(), panel.dragNode.getY());
                    }
                    panel.dragNode = null;
                    panel.dragStartPositions.clear();
                    panel.dragStartWaypoints.clear();
                    panel.onChanged.run();
                } else if (panel.rubberBandStart != null) {
                    panel.finishRubberBandSelection();
                    panel.rubberBandStart = null;
                    panel.rubberBandCurrent = null;
                    panel.repaint();
                }
                panel.snapper.clearGuides();
                panel.repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    Point mp = panel.toModel(e.getPoint());
                    SchemaNode hit = panel.nodeAt(mp);
                    if (hit != null && hit.getType() == SchemaNodeType.SCREEN && hit.getScreenRefId() != null
                            && panel.onScreenActivated != null) {
                        Screen scr = panel.screenById(hit.getScreenRefId());
                        if (scr != null) {
                            panel.onScreenActivated.accept(scr);
                        }
                        return;
                    }
                    // Двойной клик по пустому месту на линии связи (не по узлу, не по
                    // чипу подписи) — добавляет точку излома маршрута прямо там, где
                    // кликнули (см. Task #85/v1.4). Работает только в режиме
                    // «Перемещение» — в режиме «Соединение» двойной клик там же ничего
                    // особого не значит, но лучше не путать с логикой соединения гнёзд.
                    if (hit == null && panel.interaction == Interaction.MOVE && panel.edgeLabelChipAt(mp) == null) {
                        SchemaEdge edgeHit = panel.edgeAt(mp);
                        if (edgeHit != null) {
                            panel.insertWaypoint(edgeHit, mp);
                        }
                    }
                }
            }

            /** Ctrl+колесо — масштаб схемы (нет способа приблизить/отдалить схему
             *  сейчас вовсе); обычное колесо/Shift+колесо не трогаем — это стандартная
             *  прокрутка JScrollPane, вокруг которого построен холст, и должна
             *  продолжать работать как раньше. */
            @Override
            public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                if (e.isControlDown()) {
                    // зум ВОКРУГ курсора (этап С2): шаг 10 % за щелчок, точка под мышью остаётся на месте
                    double factor = Math.pow(1.1, -e.getPreciseWheelRotation());
                    panel.zoomAround(sc -> sc * factor, e.getPoint());
                } else {
                    javax.swing.JScrollPane sp = (javax.swing.JScrollPane)
                            SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, panel);
                    if (sp != null) {
                        javax.swing.JScrollBar bar = e.isShiftDown() ? sp.getHorizontalScrollBar()
                                : sp.getVerticalScrollBar();
                        Point previous = sp.getViewport().getViewPosition();
                        bar.setValue(bar.getValue() + e.getUnitsToScroll() * bar.getUnitIncrement());
                        if (panel.placementActive()) {
                            Point now = sp.getViewport().getViewPosition();
                            panel.movePlacement(panel.toModel(new Point(e.getX() + now.x - previous.x,
                                    e.getY() + now.y - previous.y)));
                        }
                    }
                }
            }
}
