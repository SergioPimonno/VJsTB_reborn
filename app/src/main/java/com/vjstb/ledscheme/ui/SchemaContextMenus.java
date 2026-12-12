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
import com.vjstb.ledscheme.service.OpticalRouting;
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
import com.vjstb.ledscheme.ui.SchemaCanvasPanel.BundleChipHit;

/**
 * Контекстные меню общей схемы (этап Р5 плана docs/next-version/CANVAS_VIEWPORT.md, вынесено из {@code SchemaCanvasPanel}):
 * разбор ПКМ, меню узла, связи, излома, группы гнёзд, многовыделения, чипа пучка, выравнивание и раскладка блоков,
 * сохранение блока в библиотеку. Состояние выделения и модель берутся из панели.
 */
final class SchemaContextMenus {

    private final SchemaCanvasPanel panel;

    SchemaContextMenus(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    void handleRightClick(MouseEvent e) {
        Point mp = panel.toModel(e.getPoint());
        // ПКМ по чипу общей подписи шины — меню «Подпись шины…»/«Размер шрифта…»
        // (запрос пользователя 2026-09-30), проверяется ПЕРВЫМ: чип стоит в точке
        // расхождения маршрутов, довольно далеко от гнезда/узла, но на дорогу к
        // цели связь и чип могут визуально совпасть с самой линией связи ниже.
        BundleChipHit bundleHit = panel.bundleChipAt(mp);
        if (bundleHit != null) {
            panel.showBundleChipMenu(bundleHit, e.getX(), e.getY());
            return;
        }
        // ПКМ по пину — меню ГРУППЫ гнёзд (PLAN.md, задача T3.3), а не общее меню
        // блока: проверяется ПЕРВЫМ, потому что пины лежат ровно на границе узла и
        // иначе всегда проигрывали бы hit-test по прямоугольнику узла (nodeAt ниже).
        // Меню ГРУППЫ гнёзд — только MODERN (docs/schema-ports-rework/PLAN.md,
        // задача T5.5): до этого плана правого клика по гнезду отдельно не было
        // вовсе, ПКМ по узлу с гнёздами сразу открывал обычное меню узла ниже.
        SocketHit socketHit = panel.classicMode() ? null : panel.socketAt(mp);
        if (socketHit != null) {
            showGroupMenu(socketHit.node(), socketHit.port(), e.getX(), e.getY());
            return;
        }
        SchemaNode hitNode = panel.nodeAt(mp);
        if (hitNode != null) {
            // ПКМ по узлу, УЖЕ входящему в многовыделение — сохраняет его целиком
            // (меню предложит удалить ВСЕ выбранные узлы), иначе сужает выделение
            // до этого одного узла и показывает обычное подробное меню.
            if (!panel.selectedNodes.contains(hitNode)) {
                panel.selectedNodes.clear();
                panel.selectedNodes.add(hitNode);
            }
            panel.selectSingleEdge(null);
            panel.repaint();
            if (panel.selectedNodes.size() > 1) {
                showMultiNodeMenu(e.getX(), e.getY());
            } else {
                showNodeMenu(hitNode, e.getX(), e.getY());
            }
            return;
        }
        // ПКМ по чипу подписи связи — сразу диалог «Размер шрифта…» для ЭТОЙ подписи
        // (запрос пользователя), а не общее меню связи: чип часто стоит в стороне от
        // самой линии (см. Task #3, перетаскивание чипа), поэтому проверяется ДО
        // хит-теста излома/линии — иначе ПКМ по чипу мог просто ничего не найти.
        SchemaEdge chipHit = panel.edgeLabelChipAt(mp);
        if (chipHit != null) {
            panel.selectedNodes.clear();
            panel.selectSingleEdge(chipHit);
            panel.repaint();
            promptFontSize(UiText.get("blockDiagram", "font.edge"), chipHit.getFontSize(), schemeEdgeFontSize(), size -> {
                panel.model.setSchemaEdgeFontSize(chipHit, size);
                panel.onChanged.run();
                panel.repaint();
            });
            return;
        }
        // Точки излома видны/хватаются только у уже ВЫДЕЛЕННОЙ связи (см. waypointAt),
        // поэтому этот хит-тест что-то находит, только если ПКМ пришёлся по излому связи,
        // которая уже была выделена левым кликом — в этом случае показываем отдельное
        // меню одной точки, а не общее меню связи.
        WaypointHit wpHit = panel.waypointAt(mp);
        if (wpHit != null) {
            showWaypointMenu(wpHit.edge(), wpHit.index(), e.getX(), e.getY());
            return;
        }
        SchemaEdge hitEdge = panel.edgeAt(mp);
        if (hitEdge != null) {
            // ПКМ по связи, УЖЕ входящей в многовыделение — сохраняет его целиком
            // (меню предложит удалить/перетрассировать ВСЕ выбранные связи), иначе
            // сужает выделение до этой одной связи и показывает подробное меню —
            // тот же приём, что уже был у узлов (баг-репорт пользователя
            // 2026-09-18: "не работает групповое выделение линий").
            if (!panel.selectedEdges.contains(hitEdge)) {
                panel.selectSingleEdge(hitEdge);
            }
            panel.selectedNodes.clear();
            panel.repaint();
            if (panel.selectedEdges.size() > 1) {
                showMultiEdgeMenu(e.getX(), e.getY());
            } else {
                showEdgeMenu(hitEdge, e.getX(), e.getY());
            }
        }
    }

    /** Контекстное меню для КЛИКА ПРАВОЙ по связи, входящей в многовыделение (см.
     *  {@link #handleRightClick}) — только общие для группы действия (удаление,
     *  перетрассировка, цвет), подробное меню одной связи ({@link #showEdgeMenu}) для
     *  группы неприменимо целиком (например, редактирование отдельной подписи).
     *  Тот же приём, что {@link #showMultiNodeMenu} для узлов. */
    void showMultiEdgeMenu(int x, int y) {
        buildMultiEdgeMenu().show(panel, x, y);
    }

    JPopupMenu buildMultiEdgeMenu() {
        JPopupMenu menu = new JPopupMenu();
        addEdgeColorMenuItems(menu, List.copyOf(panel.selectedEdges));
        menu.addSeparator();
        javax.swing.JMenuItem reroute = new javax.swing.JMenuItem(
                UiText.get("blockDiagram", "route.count", panel.selectedEdges.size()));
        reroute.addActionListener(ev -> panel.rerouteSelected());
        menu.add(reroute);
        menu.addSeparator();
        javax.swing.JMenuItem del = new javax.swing.JMenuItem(UiText.get("blockDiagram", "delete.count", panel.selectedEdges.size()));
        del.addActionListener(ev -> panel.deleteSelected());
        menu.add(del);
        return menu;
    }

    /** Контекстное меню для КЛИКА ПРАВОЙ по узлу, входящему в многовыделение (см.
     *  {@link #handleRightClick}) — только общие для группы действия (удаление),
     *  подробное меню одного узла ({@link #showNodeMenu}) для группы неприменимо
     *  (переименование/тип/карты — свойства ОДНОГО конкретного узла). */
    void showMultiNodeMenu(int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        addSelectionGeometryMenuItems(menu, panel.selectedNodes);
        menu.addSeparator();
        addBlockLayoutMenuItems(menu, panel.selectedNodes);
        menu.addSeparator();
        javax.swing.JMenuItem del = new javax.swing.JMenuItem(UiText.get("blockDiagram", "delete.count", panel.selectedNodes.size()));
        del.addActionListener(ev -> panel.deleteSelected());
        menu.add(del);
        menu.show(panel, x, y);
    }

    /** Команды аккуратного размещения блоков и фиксация их координат. Доступны
     *  и без гнёзд, поэтому добавляются отдельно от меню раскладки портов. */
    void addSelectionGeometryMenuItems(JPopupMenu menu, Collection<SchemaNode> targets) {
        boolean allLocked = !targets.isEmpty() && targets.stream().allMatch(SchemaNode::isPositionLocked);
        javax.swing.JMenu arrange = new javax.swing.JMenu(UiText.get("blockDiagram", "align"));
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.left"), AppModel.SchemaNodeAlignment.LEFT);
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.centerX"), AppModel.SchemaNodeAlignment.CENTER_HORIZONTAL);
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.right"), AppModel.SchemaNodeAlignment.RIGHT);
        arrange.addSeparator();
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.top"), AppModel.SchemaNodeAlignment.TOP);
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.centerY"), AppModel.SchemaNodeAlignment.CENTER_VERTICAL);
        addAlignmentItem(arrange, UiText.get("blockDiagram", "align.bottom"), AppModel.SchemaNodeAlignment.BOTTOM);
        if (targets.size() >= 3) {
            arrange.addSeparator();
            addAlignmentItem(arrange, UiText.get("blockDiagram", "align.spaceX"), AppModel.SchemaNodeAlignment.DISTRIBUTE_HORIZONTAL);
            addAlignmentItem(arrange, UiText.get("blockDiagram", "align.spaceY"), AppModel.SchemaNodeAlignment.DISTRIBUTE_VERTICAL);
        }
        arrange.setEnabled(targets.stream().filter(n -> !n.isPositionLocked()).count() >= 2);
        menu.add(arrange);
        javax.swing.JMenuItem lock = new javax.swing.JMenuItem(allLocked ? UiText.get("blockDiagram", "position.unlock") : UiText.get("blockDiagram", "position.lock"));
        lock.addActionListener(ev -> {
            panel.model.setSchemaNodesPositionLocked(targets, !allLocked);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(lock);
    }

    void addAlignmentItem(javax.swing.JMenu menu, String label, AppModel.SchemaNodeAlignment alignment) {
        javax.swing.JMenuItem item = new javax.swing.JMenuItem(label);
        item.addActionListener(ev -> {
            panel.model.alignSchemaNodes(panel.selectedNodes, alignment);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(item);
    }

    /** «Ориентация ▸ / Повернуть по часовой / Только задействованные гнёзда / Вернуть
     *  раскладку по умолчанию» — общая часть меню блока (PLAN.md, задача T3.3), одна
     *  и та же что для одного узла ({@link #showNodeMenu}), что для многовыделения
     *  ({@link #showMultiNodeMenu}: пункты применяются ко ВСЕМ узлам {@code targets}
     *  одним действием отмены, см. {@code AppModel.setSchemaNodesOrientation} и
     *  соседние мутаторы). На многовыделении с разными текущими значениями галочки
     *  ориентации/«только занятые» намеренно не проставляются (нет одного общего
     *  состояния, которое было бы честно показать) — {@code single} различает эти
     *  два случая. */
    void addBlockLayoutMenuItems(JPopupMenu menu, Collection<SchemaNode> targets) {
        // Ориентация/«только задействованные»/раскладка гнёзд — понятия, которых
        // до этого плана не было (docs/schema-ports-rework/PLAN.md, задача T5.5):
        // в CLASSIC пункты меню просто не добавляются, а не показываются
        // неработающими — тот же принцип, что и для панели SchemaPanel.
        if (panel.classicMode()) {
            return;
        }
        SchemaNode single = targets.size() == 1 ? targets.iterator().next() : null;

        javax.swing.JMenu orientationMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "orientation"));
        for (NodeOrientation o : NodeOrientation.values()) {
            boolean current = single != null
                    && (single.getOrientation() == o || (single.getOrientation() == null && o == NodeOrientation.RIGHT));
            javax.swing.JMenuItem item = new javax.swing.JMenuItem((current ? "✓ " : "") + o.getLabel());
            item.addActionListener(ev -> {
                panel.model.setSchemaNodesOrientation(targets, o);
                panel.onChanged.run();
                panel.repaint();
            });
            orientationMenu.add(item);
        }
        menu.add(orientationMenu);

        javax.swing.JMenuItem rotate = new javax.swing.JMenuItem(UiText.get("blockDiagram", "orientation.clockwise"));
        rotate.addActionListener(ev -> panel.rotateSelectedNodes());
        menu.add(rotate);

        javax.swing.JCheckBoxMenuItem onlyUsed = new javax.swing.JCheckBoxMenuItem(
                UiText.get("blockDiagram", "sockets.used"), single != null && single.isOnlyUsedPorts());
        onlyUsed.addActionListener(ev -> {
            panel.model.setOnlyUsedPorts(targets, onlyUsed.isSelected());
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(onlyUsed);

        // Только для блока экрана, в котором есть модули, — иначе пункт ничего не значит
        Screen unitsScreen = single != null && single.getType() == SchemaNodeType.SCREEN
                ? panel.screenById(single.getScreenRefId()) : null;
        if (unitsScreen != null
                && com.vjstb.ledscheme.service.ScreenModules.of(unitsScreen, panel.model.getWorkspace()).isModular()) {
            javax.swing.JCheckBoxMenuItem unitsWhenSmall = new javax.swing.JCheckBoxMenuItem(
                    UiText.get("blockDiagram", "modules.compact"), single.isUnitsWhenSmall());
            unitsWhenSmall.setToolTipText(UiText.get("blockDiagram", "modules.compactTip"));
            unitsWhenSmall.addActionListener(ev -> {
                panel.model.setSchemaNodesUnitsWhenSmall(targets, unitsWhenSmall.isSelected());
                panel.onChanged.run();
                panel.repaint();
            });
            menu.add(unitsWhenSmall);
        }

        boolean anyPlacements = targets.stream().anyMatch(n -> !n.getPortPlacements().isEmpty());
        javax.swing.JMenuItem resetLayout = new javax.swing.JMenuItem(UiText.get("blockDiagram", "sockets.reset"));
        resetLayout.setEnabled(anyPlacements);
        resetLayout.addActionListener(ev -> {
            panel.model.resetPortPlacements(targets);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(resetLayout);
    }

    static final Map<NodeSide, String> SIDE_LABELS = new java.util.LinkedHashMap<>();
    static {
        SIDE_LABELS.put(NodeSide.TOP, UiText.get("blockDiagram", "side.top"));
        SIDE_LABELS.put(NodeSide.RIGHT, UiText.get("blockDiagram", "side.right"));
        SIDE_LABELS.put(NodeSide.BOTTOM, UiText.get("blockDiagram", "side.bottom"));
        SIDE_LABELS.put(NodeSide.LEFT, UiText.get("blockDiagram", "side.left"));
    }

    /** Меню ГРУППЫ гнёзд (ПКМ по пину, PLAN.md, задача T3.3) — «Свернуть/Развернуть/
     *  Авто», «Сторона ▸», «Роль в этом проекте ▸», «Транзит ▸» — все читают/пишут
     *  через один и тот же {@link PortPlacement} группы (см. {@code AppModel}
     *  мутаторы {@code setGroupCollapsed}/{@code setPortPlacement}/{@code
     *  setPortRoleOverride}/{@code setPortThruOverride}), каждый пункт — отдельное
     *  действие отмены (симметрично тому, как правится один разъём в других
     *  диалогах конфигурации карт). */
    void showGroupMenu(SchemaNode node, CardPort port, int x, int y) {
        String portId = port.getId();
        PortPlacement current = node.findPortPlacement(portId);
        JPopupMenu menu = new JPopupMenu();

        Boolean collapsed = current != null ? current.getCollapsed() : null;
        javax.swing.JMenuItem collapseAuto = new javax.swing.JMenuItem(UiText.get("blockDiagram", "group.auto", (collapsed == null ? "✓ " : "")));
        collapseAuto.addActionListener(ev -> applyGroupCollapsed(node, portId, null));
        javax.swing.JMenuItem collapseYes = new javax.swing.JMenuItem(
                UiText.get("blockDiagram", "group.collapse", (Boolean.TRUE.equals(collapsed) ? "✓ " : "")));
        collapseYes.addActionListener(ev -> applyGroupCollapsed(node, portId, Boolean.TRUE));
        javax.swing.JMenuItem collapseNo = new javax.swing.JMenuItem(
                UiText.get("blockDiagram", "group.expand", (Boolean.FALSE.equals(collapsed) ? "✓ " : "")));
        collapseNo.addActionListener(ev -> applyGroupCollapsed(node, portId, Boolean.FALSE));
        menu.add(collapseAuto);
        menu.add(collapseYes);
        menu.add(collapseNo);
        menu.addSeparator();

        NodeSide currentSide = current != null ? current.getSide() : null;
        Double currentOrder = current != null ? current.getOrder() : null;
        javax.swing.JMenu sideMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "side"));
        javax.swing.JMenuItem sideAuto = new javax.swing.JMenuItem(UiText.get("blockDiagram", "group.auto", (currentSide == null ? "✓ " : "")));
        sideAuto.addActionListener(ev -> {
            panel.model.setPortPlacement(node, portId, null, currentOrder);
            panel.onChanged.run();
            panel.repaint();
        });
        sideMenu.add(sideAuto);
        for (var entry : SIDE_LABELS.entrySet()) {
            NodeSide side = entry.getKey();
            javax.swing.JMenuItem item = new javax.swing.JMenuItem((side == currentSide ? "✓ " : "") + entry.getValue());
            item.addActionListener(ev -> {
                panel.model.setPortPlacement(node, portId, side, currentOrder);
                panel.onChanged.run();
                panel.repaint();
            });
            sideMenu.add(item);
        }
        menu.add(sideMenu);

        InterfaceRole currentRole = current != null ? current.getRoleOverride() : null;
        javax.swing.JMenu roleMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "role"));
        javax.swing.JMenuItem roleAuto = new javax.swing.JMenuItem(UiText.get("blockDiagram", "role.default", (currentRole == null ? "✓ " : "")));
        roleAuto.addActionListener(ev -> applyGroupRole(node, portId, null));
        roleMenu.add(roleAuto);
        for (InterfaceRole role : InterfaceRole.values()) {
            javax.swing.JMenuItem item = new javax.swing.JMenuItem((role == currentRole ? "✓ " : "") + SettingsChoices.label(role));
            item.addActionListener(ev -> applyGroupRole(node, portId, role));
            roleMenu.add(item);
        }
        menu.add(roleMenu);

        Boolean currentThru = current != null ? current.getThruOverride() : null;
        javax.swing.JMenu thruMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "thru"));
        javax.swing.JMenuItem thruAuto = new javax.swing.JMenuItem(UiText.get("blockDiagram", "group.auto", (currentThru == null ? "✓ " : "")));
        thruAuto.addActionListener(ev -> applyGroupThru(node, portId, null));
        javax.swing.JMenuItem thruYes = new javax.swing.JMenuItem(
                UiText.get("blockDiagram", "yes", (Boolean.TRUE.equals(currentThru) ? "✓ " : "")));
        thruYes.addActionListener(ev -> applyGroupThru(node, portId, Boolean.TRUE));
        javax.swing.JMenuItem thruNo = new javax.swing.JMenuItem(
                UiText.get("blockDiagram", "no", (Boolean.FALSE.equals(currentThru) ? "✓ " : "")));
        thruNo.addActionListener(ev -> applyGroupThru(node, portId, Boolean.FALSE));
        thruMenu.add(thruAuto);
        thruMenu.add(thruYes);
        thruMenu.add(thruNo);
        if (node.getType() == SchemaNodeType.CONTROLLER && com.vjstb.ledscheme.service.OpticalRouting.fiber(port)) {
            menu.add(opticalRolesMenu(node, port));
        } else menu.add(thruMenu);

        menu.show(panel, x, y);
    }

    javax.swing.JMenu opticalRolesMenu(SchemaNode node, com.vjstb.ledscheme.model.CardPort port) {
        javax.swing.JMenu roles = new javax.swing.JMenu(UiText.get("opticalRouting", "role"));
        var placement = node.findPortPlacement(port.getId());
        for (int socket = 1; socket <= port.getCount(); socket++) {
            int index = socket;
            var current = placement == null ? null : placement.getOpticalRoles().get(socket);
            javax.swing.JMenu item = new javax.swing.JMenu("Fiber #" + socket);
            for (var role : new com.vjstb.ledscheme.model.OpticalRoute.Role[]{null,
                    com.vjstb.ledscheme.model.OpticalRoute.Role.MAIN, com.vjstb.ledscheme.model.OpticalRoute.Role.BACKUP}) {
                javax.swing.JMenuItem option = new javax.swing.JMenuItem((role == current ? "* " : "")
                        + UiText.get("opticalRouting", role == null ? "unspecified" : role.name()));
                option.addActionListener(e -> {
                    panel.model.setOpticalSocketRole(node, port.getId(), index, role);
                    panel.onChanged.run(); panel.repaint();
                });
                item.add(option);
            }
            roles.add(item);
        }
        return roles;
    }

    void applyGroupCollapsed(SchemaNode node, String portId, Boolean collapsed) {
        CardPort port = OpticalRouting.group(node.getCards(), portId);
        if (Boolean.FALSE.equals(collapsed) && panel.mode == SchemaMode.SIGNAL && port != null
                && port.getCount() > 1 && OpticalRouting.fiber(port) && !panel.classicMode()) {
            // A collapsed two-socket converter can be only one row high. The layout then
            // clips socket 2 and a cable on that input appears to land on socket 1.
            panel.model.runAtomicBatch(UiText.get("stageActions","socket.collapse"), false, List.of(), null, () -> {
                panel.model.setGroupCollapsed(node, portId, false);
                var fit = panel.contentFitSize(node);
                if (fit != null && (node.getWidth() < fit[0] || node.getHeight() < fit[1])) {
                    panel.model.setSchemaNodesSizes(Map.of(node, new double[]{
                            Math.max(node.getWidth(), fit[0]), Math.max(node.getHeight(), fit[1])}));
                }
                return null;
            });
        } else {
            panel.model.setGroupCollapsed(node, portId, collapsed);
        }
        panel.onChanged.run();
        panel.repaint();
    }

    void applyGroupRole(SchemaNode node, String portId, InterfaceRole role) {
        panel.model.setPortRoleOverride(node, portId, role);
        panel.onChanged.run();
        panel.repaint();
    }

    void applyGroupThru(SchemaNode node, String portId, Boolean thru) {
        panel.model.setPortThruOverride(node, portId, thru);
        panel.onChanged.run();
        panel.repaint();
    }

    void showNodeMenu(SchemaNode node, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        if (node.getPictogram() != null) {
            javax.swing.JMenuItem edit = new javax.swing.JMenuItem(SchemaPictograms.t("edit"));
            edit.addActionListener(ev -> SchemaPictograms.edit(panel,panel.model,panel.settings,panel.mode,node));
            menu.add(edit); addSelectionGeometryMenuItems(menu,List.of(node));
            javax.swing.JMenuItem delete = new javax.swing.JMenuItem(UiText.get("blockDiagram", "delete.count", 1));
            delete.addActionListener(ev -> panel.deleteSelected()); menu.add(delete);
            menu.show(panel,x,y); return;
        }
        if (node.getNote() != null) {
            javax.swing.JMenuItem edit = new javax.swing.JMenuItem(SchemaNotes.t("edit"));
            edit.addActionListener(ev -> SchemaNotes.edit(panel,panel.model,panel.settings,panel.mode,node));
            menu.add(edit);
            addSelectionGeometryMenuItems(menu, List.of(node));
            javax.swing.JMenuItem delete = new javax.swing.JMenuItem(UiText.get("blockDiagram", "delete.count", 1));
            delete.addActionListener(ev -> panel.deleteSelected()); menu.add(delete);
            menu.show(panel,x,y); return;
        }
        if (node.isAutoLineLegend()) {
            javax.swing.JMenuItem cableColors = new javax.swing.JMenuItem(UiText.get("blockDiagram", "cables.colors"));
            cableColors.addActionListener(ev -> panel.showCableColorsDialog());
            menu.add(cableColors);
            menu.addSeparator();
        }
        if (node.getType() != SchemaNodeType.SCREEN) {
            addRenameMenuItem(menu, node);
            javax.swing.JMenu typeMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "node.appearance"));
            for (SchemaNodeType t : SchemaNodeType.values()) {
                if (t == SchemaNodeType.SCREEN) {
                    continue;
                }
                javax.swing.JMenuItem item = new javax.swing.JMenuItem(panel.model.categoryDisplayLabel(t));
                item.setBackground(panel.nodeColor(t));
                item.setOpaque(true);
                item.addActionListener(ev -> {
                    panel.model.updateSchemaNode(node, node.getLabel(), t, node.getScreenRefId());
                    panel.onChanged.run();
                    panel.repaint();
                });
                typeMenu.add(item);
            }
            menu.add(typeMenu);
        }
        // Ручная привязка блока-контроллера к реальному экземпляру контроллера сцены
        // (см. AppModel.linkSchemaNodeToController) — тот же эффект, что и у блока,
        // заведённого автозаполнением (AppModel.autoPopulateSchema): подпись узла
        // получает "(Контроллер N)" в скобках (см. withControllerLegendTag), а
        // сопоставить блок со строкой легенды портов становится можно. Нужна тем, кто
        // автозаполнением не пользуется и заводит блоки контроллеров вручную.
        if (node.getType() == SchemaNodeType.CONTROLLER) {
            Scene scene = panel.model.getCurrentScene();
            List<com.vjstb.ledscheme.model.ControllerInstance> controllers =
                    scene != null ? panel.model.controllersInScene(scene) : List.of();
            javax.swing.JMenu linkMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "link.to"));
            linkMenu.setEnabled(!controllers.isEmpty());
            for (com.vjstb.ledscheme.model.ControllerInstance ci : controllers) {
                boolean current = ci.getId().equals(node.getControllerInstanceRefId());
                // Тип контроллера в скобках — чтобы при нескольких одинаково названных
                // "Контроллер N" было понятно, какой из них какой модели (запрос
                // пользователя, чат 2026-09-24).
                String typeName = panel.model.getEquipmentPresets().stream()
                        .filter(pr -> pr.getId().equals(ci.getControllerTypeId()))
                        .map(com.vjstb.ledscheme.model.EquipmentPreset::getName).findFirst().orElse(null);
                javax.swing.JMenuItem item = new javax.swing.JMenuItem((current ? "✓ " : "") + ci.getLabel()
                        + (typeName != null ? " (" + typeName + ")" : ""));
                item.addActionListener(ev -> {
                    panel.model.linkSchemaNodeToController(node, ci.getId());
                    panel.onChanged.run();
                    panel.repaint();
                });
                linkMenu.add(item);
            }
            if (node.getControllerInstanceRefId() != null) {
                if (!controllers.isEmpty()) {
                    linkMenu.addSeparator();
                }
                javax.swing.JMenuItem unlink = new javax.swing.JMenuItem(UiText.get("blockDiagram", "unlink"));
                unlink.addActionListener(ev -> {
                    panel.model.linkSchemaNodeToController(node, null);
                    panel.onChanged.run();
                    panel.repaint();
                });
                linkMenu.add(unlink);
            }
            menu.add(linkMenu);
        }
        // Карты (сигнальные гнёзда) доступны любому не-экранному узлу СИГНАЛЬНОЙ
        // схемы — симметрично тому, как "Разъёмы питания…" ниже доступны любому
        // не-экранному узлу схемы ПИТАНИЯ. Раньше это было ограничено только типами
        // "Медиасервер"/"Контроллер", из-за чего для остальных типов (конвертер,
        // прочее оборудование) не было способа добавить/отредактировать карты
        // вручную — хотя они могли УЖЕ иметь карты (например, из пресета).
        if (node.getMode() == SchemaMode.SIGNAL && node.getType() != SchemaNodeType.SCREEN && !node.isAutoPortLegend()) {
            javax.swing.JMenuItem cards = new javax.swing.JMenuItem(UiText.get("blockDiagram", "cards.configure"));
            cards.addActionListener(ev -> {
                CardsConfigDialog dlg = new CardsConfigDialog(SwingUtilities.getWindowAncestor(panel), panel.model, node);
                dlg.setVisible(true);
                panel.onChanged.run();
                panel.repaint();
            });
            menu.add(cards);
        }
        // «Сохранить блок в библиотеку…» (запрос 2026-09-30, п. 9) — заменил кнопку
        // «Сохранить как пресет» в форме «Добавить узел», которая сохраняла ПУСТОЙ пресет
        // (только подпись). Здесь сохраняется блок целиком, с картами и разъёмами. Не для
        // экранов, авто-легенд и сетевого оборудования (у него своя библиотека типов).
        if (node.getType() != SchemaNodeType.SCREEN && !node.isAutoPortLegend() && !node.isAutoLineLegend()
                && node.getNetworkDeviceTypeId() == null) {
            javax.swing.JMenuItem saveToLibrary = new javax.swing.JMenuItem(UiText.get("blockDiagram", "preset.save"));
            boolean hasContent = !node.getCards().isEmpty() || !node.getPowerConnectors().isEmpty();
            saveToLibrary.setEnabled(hasContent);
            if (!hasContent) {
                saveToLibrary.setToolTipText(UiText.get("blockDiagram", "preset.empty"));
            }
            saveToLibrary.addActionListener(ev -> promptSaveNodeToLibrary(node));
            menu.add(saveToLibrary);
        }
        // Блок сетевого оборудования из библиотеки (docs/schema-ports-rework/PLAN.md,
        // D11/T3.4) — число портов Ethernet/Fiber могли поправить в библиотеке УЖЕ
        // ПОСЛЕ того, как блок поставили на схему; пункт пересобирает карту "Сеть"
        // по актуальным данным {@code NetworkDeviceType} (см. AppModel#refreshNetworkDevicePorts).
        if (node.getNetworkDeviceTypeId() != null) {
            javax.swing.JMenuItem refreshPorts = new javax.swing.JMenuItem(UiText.get("blockDiagram", "ports.refresh"));
            refreshPorts.addActionListener(ev -> {
                try {
                    panel.model.refreshNetworkDevicePorts(node);
                    panel.onChanged.run();
                    panel.repaint();
                } catch (RuntimeException ex) {
                    JOptionPane.showMessageDialog(panel.dialogOwner(), ex.getMessage(), UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                }
            });
            menu.add(refreshPorts);
        }
        if (node.getMode() == SchemaMode.POWER && node.getType() != SchemaNodeType.SCREEN) {
            javax.swing.JMenuItem connectors = new javax.swing.JMenuItem(UiText.get("blockDiagram", "power.connectors"));
            connectors.addActionListener(ev -> {
                String title = node.getLabel() == null || node.getLabel().isEmpty()
                        ? panel.model.categoryDisplayLabel(node.getType()) : node.getLabel();
                PowerConnectorsConfigDialog dlg = new PowerConnectorsConfigDialog(
                        SwingUtilities.getWindowAncestor(panel), title,
                        PowerConnectorsConfigDialog.forNode(panel.model, node), panel.model);
                dlg.setVisible(true);
                panel.onChanged.run();
                panel.repaint();
            });
            menu.add(connectors);
            javax.swing.JMenuItem stats = new javax.swing.JMenuItem(UiText.get("blockDiagram", "node.stats"));
            stats.addActionListener(ev -> showNodeLoadStats(node));
            menu.add(stats);
        }
        if (node.getType() == SchemaNodeType.SCREEN && panel.onScreenActivated != null) {
            javax.swing.JMenuItem open = new javax.swing.JMenuItem(UiText.get("blockDiagram", "chain.open"));
            open.addActionListener(ev -> {
                Screen scr = panel.screenById(node.getScreenRefId());
                if (scr != null) {
                    panel.onScreenActivated.accept(scr);
                }
            });
            menu.add(open);
        }
        if (panel.hasPorts(node)) {
            menu.addSeparator();
            addBlockLayoutMenuItems(menu, List.of(node));
        }
        menu.addSeparator();
        addSelectionGeometryMenuItems(menu, panel.selectedNodes.size() > 1 && panel.selectedNodes.contains(node)
                ? panel.selectedNodes : List.of(node));
        menu.addSeparator();
        if (panel.contentFitSize(node) != null) {
            javax.swing.JMenuItem fitItem = new javax.swing.JMenuItem(panel.selectedNodes.size() > 1 && panel.selectedNodes.contains(node)
                    ? UiText.get("blockDiagram", "size.fitSelected") : UiText.get("blockDiagram", "size.fitOne"));
            fitItem.addActionListener(ev -> panel.fitNodesToContent(
                    panel.selectedNodes.size() > 1 && panel.selectedNodes.contains(node) ? new ArrayList<>(panel.selectedNodes) : List.of(node)));
            menu.add(fitItem);
        }
        javax.swing.JMenuItem fontSizeItem = new javax.swing.JMenuItem(UiText.get("blockDiagram", "font.size"));
        fontSizeItem.addActionListener(ev -> promptFontSize(UiText.get("blockDiagram", "font.block"), node.getFontSize(), schemeNodeFontSize(), size -> {
            panel.model.setSchemaNodesFontSize(List.of(node), size);
            panel.onChanged.run();
            panel.repaint();
        }));
        menu.add(fontSizeItem);
        javax.swing.JMenuItem del = new javax.swing.JMenuItem(UiText.get("blockDiagram", "node.delete"));
        del.addActionListener(ev -> {
            panel.model.deleteSchemaNode(node);
            panel.selectedNodes.remove(node);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(del);
        menu.show(panel, x, y);
    }

    /** ПКМ → «Статистика блока…»: окно с разбивкой загрузки силового узла (см. {@link
     *  NodeLoadStatsDialog}). Доступно и при выключенном учёте нагрузки в профиле — это явное
     *  действие пользователя, индикатор на блоке при этом не рисуется. */
    void showNodeLoadStats(SchemaNode node) {
        Scene scene = panel.model.getCurrentScene();
        if (scene == null) {
            return;
        }
        String title = node.getLabel() == null || node.getLabel().isEmpty()
                ? panel.model.categoryDisplayLabel(node.getType()) : node.getLabel();
        NodeLoadStatsDialog.show(SwingUtilities.getWindowAncestor(panel), title,
                com.vjstb.ledscheme.service.SchemaLoadCalc.stats(node, scene, panel.model),
                panel.settings.activeProfile().isPowerUnitKw());
    }

    /** Диалог «Сохранить блок в библиотеку…» (запрос 2026-09-30, п. 9): название
     *  (по умолчанию подпись блока), необязательное описание и строка «Будет сохранено:
     *  N карт, M портов, K разъёмов питания» — чтобы пользователь видел, что именно
     *  уйдёт в пресет (раскладка гнёзд, размер и привязки блока в него не переходят).
     *  Если в личной библиотеке уже есть пресет того же режима/категории с таким
     *  именем — выбор «Заменить» (id пресета сохраняется) / «Другое имя» / «Отмена»;
     *  общие пресеты не заменяются, см. {@code AppModel.findPersonalPresetForNode}. */
    void promptSaveNodeToLibrary(SchemaNode node) {
        int cardCount = node.getCards().size();
        int portCount = 0;
        for (com.vjstb.ledscheme.model.SchemaCard c : node.getCards()) {
            portCount += c.getPorts().size();
        }
        int connectorCount = node.getPowerConnectors().size();
        String defaultName = node.getLabel() == null || node.getLabel().isBlank()
                ? panel.model.categoryDisplayLabel(node.getType()) : node.getLabel();
        javax.swing.JTextField nameField = new javax.swing.JTextField(defaultName, 28);
        javax.swing.JTextField descField = new javax.swing.JTextField(28);
        JPanel form = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
        form.add(new javax.swing.JLabel(UiText.get("blockDiagram", "preset.name")));
        form.add(nameField);
        form.add(new javax.swing.JLabel(UiText.get("blockDiagram", "preset.description")));
        form.add(descField);
        form.add(new javax.swing.JLabel(UiText.get("blockDiagram", "preset.summary", cardCount, portCount, connectorCount)));
        while (true) {
            int result = JOptionPane.showConfirmDialog(panel.dialogOwner(), form, UiText.get("blockDiagram", "preset.save"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (result != JOptionPane.OK_OPTION) {
                return;
            }
            String name = nameField.getText().trim();
            if (name.isEmpty()) {
                JOptionPane.showMessageDialog(panel.dialogOwner(), UiText.get("blockDiagram", "preset.nameRequired"), UiText.get("blockDiagram", "error"),
                        JOptionPane.ERROR_MESSAGE);
                continue;
            }
            try {
                com.vjstb.ledscheme.model.EquipmentPreset existing = panel.model.findPersonalPresetForNode(node, name);
                if (existing != null) {
                    Object[] options = {UiText.get("blockDiagram", "replace"), UiText.get("blockDiagram", "preset.otherName"), UiText.get("blockDiagram", "cancel")};
                    int choice = JOptionPane.showOptionDialog(panel.dialogOwner(),
                            UiText.get("blockDiagram", "preset.replacePrompt", existing.getName()),
                            UiText.get("blockDiagram", "preset.exists"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                            null, options, options[1]);
                    if (choice == 1) {
                        continue;
                    }
                    if (choice != 0) {
                        return;
                    }
                    panel.model.replaceEquipmentPresetContents(existing, node);
                    announcePresetSaved(existing.getName(), node, true);
                    return;
                }
                panel.model.saveSchemaNodeAsPreset(node, name, descField.getText());
                announcePresetSaved(name, node, false);
                return;
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(panel.dialogOwner(), ex.getMessage(), UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
    }

    /** Сообщение после сохранения пресета: где его искать. Список пресетов в форме
     *  «Добавить узел» обновляется сам — SchemaPanel подписан на изменения модели. */
    void announcePresetSaved(String name, SchemaNode node, boolean replaced) {
        JOptionPane.showMessageDialog(panel.dialogOwner(),
                UiText.get("blockDiagram", "preset.savedMessage", name,
                        (replaced ? UiText.get("blockDiagram", "preset.updated") : UiText.get("blockDiagram", "preset.saved")),
                        panel.model.categoryDisplayLabel(node.getType())),
                UiText.get("blockDiagram", "done"), JOptionPane.INFORMATION_MESSAGE);
    }

    /** Размер шрифта блоков ТЕКУЩЕЙ схемы по умолчанию (то, к чему возвращает «0 —
     *  как у схемы» в диалоге «Размер шрифта…» блока), запрос 2026-09-30, пункт 1. */
    int schemeNodeFontSize() {
        com.vjstb.ledscheme.model.SchemaSheet sheet = panel.model.currentSchemaSheet(panel.mode);
        Integer d = sheet != null ? sheet.getDefaultFontSize() : null;
        return d != null ? d : com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics.LABEL_FONT_SIZE;
    }

    /** То же для подписей линий текущей схемы. */
    int schemeEdgeFontSize() {
        com.vjstb.ledscheme.model.SchemaSheet sheet = panel.model.currentSchemaSheet(panel.mode);
        Integer d = sheet != null ? sheet.getDefaultEdgeFontSize() : null;
        return d != null ? d : com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.EDGE_FONT_SIZE;
    }

    /** Диалог «Размер шрифта…» — общий для пункта меню узла и связи (docs/schema-
     *  ports-rework — размер шрифта переехал из библиотеки/админ-консоли сюда,
     *  задаётся per-instance прямо на холсте). Спиннер 0..72, 0 = «как у схемы»
     *  ({@code null} в модели; {@code schemeSize} — этот размер для подписи) — {@code apply} вызывается только по ОК,
     *  отмена диалога ничего не меняет. */
    void promptFontSize(String title, Integer current, int schemeSize,
                                java.util.function.Consumer<Integer> apply) {
        javax.swing.SpinnerNumberModel spinnerModel =
                new javax.swing.SpinnerNumberModel(current != null ? current : 0, 0, 72, 1);
        javax.swing.JSpinner spinner = new javax.swing.JSpinner(spinnerModel);
        JPanel form = new JPanel(new java.awt.BorderLayout(6, 6));
        // «0 — как у схемы» (запрос 2026-09-30, пункт 1): с появлением «Шрифта схемы…»
        // ноль больше не «стандартный», а «не переопределять размер схемы»; сам
        // размер схемы показываем в подписи, чтобы было понятно, к чему вернётся блок
        form.add(new javax.swing.JLabel(UiText.get("blockDiagram", "font.prompt", schemeSize)),
                java.awt.BorderLayout.WEST);
        form.add(spinner, java.awt.BorderLayout.CENTER);
        int result = JOptionPane.showConfirmDialog(panel.dialogOwner(), form, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) {
            return;
        }
        int value = (Integer) spinner.getValue();
        apply.accept(value > 0 ? value : null);
    }

    void addRenameMenuItem(JPopupMenu menu, SchemaNode node) {
        javax.swing.JMenuItem rename = new javax.swing.JMenuItem(UiText.get("blockDiagram", "rename"));
        rename.addActionListener(ev -> {
            String input = LabelEditDialog.show(panel, UiText.get("blockDiagram", "node.name"), UiText.get("blockDiagram", "node.label"), node.getLabel());
            if (input != null) {
                panel.model.updateSchemaNode(node, input.trim(), node.getType(), node.getScreenRefId());
                panel.onChanged.run();
                panel.repaint();
            }
        });
        menu.add(rename);
    }

    void showEdgeMenu(SchemaEdge edge, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        javax.swing.JMenuItem note = new javax.swing.JMenuItem(SchemaNotes.t("edge.title"));
        note.setName("schema.edge.note");
        note.addActionListener(ev -> SchemaNotes.editEdge(panel,panel.model,edge));
        menu.add(note);
        javax.swing.JMenuItem label = new javax.swing.JMenuItem(UiText.get("blockDiagram", "edge.label"));
        label.addActionListener(ev -> panel.editEdgeLabel(edge));
        menu.add(label);

        javax.swing.JCheckBoxMenuItem dashedItem = new javax.swing.JCheckBoxMenuItem(UiText.get("blockDiagram", "edge.dashed"), edge.isDashed());
        dashedItem.addActionListener(ev -> {
            panel.model.setSchemaEdgeDashed(edge, dashedItem.isSelected());
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(dashedItem);

        addEdgeColorMenuItems(menu, List.of(edge));

        javax.swing.JMenuItem fontSizeItem = new javax.swing.JMenuItem(UiText.get("blockDiagram", "font.size"));
        fontSizeItem.addActionListener(ev -> promptFontSize(UiText.get("blockDiagram", "font.edge"), edge.getFontSize(), schemeEdgeFontSize(), size -> {
            panel.model.setSchemaEdgeFontSize(edge, size);
            panel.onChanged.run();
            panel.repaint();
        }));
        menu.add(fontSizeItem);
        if (edge.getLabelDx() != 0 || edge.getLabelDy() != 0) {
            javax.swing.JMenuItem resetLabelPos = new javax.swing.JMenuItem(UiText.get("blockDiagram", "edge.resetLabel"));
            resetLabelPos.addActionListener(ev -> {
                panel.model.setSchemaEdgeLabelOffset(edge, 0, 0);
                panel.onChanged.run();
                panel.repaint();
            });
            menu.add(resetLabelPos);
        }

        addEdgeRoutingMenuItems(menu, edge);
        menu.show(panel, x, y);
    }

    /** One chooser for the captured selection; a reset restores each edge's own automatic cable/role color. */
    void addEdgeColorMenuItems(JPopupMenu menu, List<SchemaEdge> targets) {
        if (targets.isEmpty()) return;
        boolean multi = targets.size() > 1;
        String title = multi ? UiText.get("blockDiagram", "edge.colors", targets.size()) : UiText.get("blockDiagram", "edge.color");
        javax.swing.JMenuItem colorItem = new javax.swing.JMenuItem(title);
        colorItem.addActionListener(ev -> {
            Integer first = targets.getFirst().getColor();
            Color initial = first != null && targets.stream().allMatch(e -> Objects.equals(e.getColor(), first))
                    ? new Color(first) : panel.style.defaultEdgeColor;
            Color chosen = UiKit.showColorChooser(panel, title, initial, panel.settings);
            if (chosen != null) {
                panel.model.setSchemaEdgesColor(targets, chosen.getRGB());
                panel.onChanged.run();
                panel.repaint();
            }
        });
        menu.add(colorItem);
        if (targets.stream().anyMatch(e -> e.getColor() != null)) {
            javax.swing.JMenuItem resetColor = new javax.swing.JMenuItem(multi
                    ? UiText.get("blockDiagram", "edge.resetColors", targets.size()) : UiText.get("blockDiagram", "edge.resetColor"));
            resetColor.addActionListener(ev -> {
                panel.model.setSchemaEdgesColor(targets, null);
                panel.onChanged.run();
                panel.repaint();
            });
            menu.add(resetColor);
        }

    }

    private void addEdgeRoutingMenuItems(JPopupMenu menu, SchemaEdge edge) {
        // «Маршрут ▸» (docs/schema-ports-rework/PLAN.md, задача T4.4/§2.6) — прямое
        // переключение режима прокладки, в отличие от «Выпрямить» ниже (которое
        // только стирает изломы, не трогая сам режим).
        javax.swing.JMenu routeMenu = new javax.swing.JMenu(UiText.get("blockDiagram", "edge.route"));
        EdgeRouteMode currentRouteMode = edge.effectiveRouteMode();
        javax.swing.JRadioButtonMenuItem autoItem =
                new javax.swing.JRadioButtonMenuItem(UiText.get("blockDiagram", "edge.orthogonal"), currentRouteMode == EdgeRouteMode.AUTO);
        autoItem.addActionListener(ev -> {
            panel.model.setEdgeRouteMode(edge, EdgeRouteMode.AUTO);
            panel.onChanged.run();
            panel.repaint();
        });
        routeMenu.add(autoItem);
        javax.swing.JRadioButtonMenuItem manualItem =
                new javax.swing.JRadioButtonMenuItem(UiText.get("blockDiagram", "edge.manual"), currentRouteMode == EdgeRouteMode.MANUAL);
        manualItem.addActionListener(ev -> {
            panel.model.setEdgeRouteMode(edge, EdgeRouteMode.MANUAL);
            panel.onChanged.run();
            panel.repaint();
        });
        routeMenu.add(manualItem);
        javax.swing.JRadioButtonMenuItem straightItem =
                new javax.swing.JRadioButtonMenuItem(UiText.get("blockDiagram", "edge.direct"), currentRouteMode == EdgeRouteMode.STRAIGHT);
        straightItem.addActionListener(ev -> {
            panel.model.setEdgeRouteMode(edge, EdgeRouteMode.STRAIGHT);
            panel.onChanged.run();
            panel.repaint();
        });
        routeMenu.add(straightItem);
        menu.add(routeMenu);

        javax.swing.JMenuItem straighten = new javax.swing.JMenuItem(UiText.get("blockDiagram", "edge.straighten"));
        straighten.setEnabled(!edge.getWaypoints().isEmpty());
        straighten.addActionListener(ev -> {
            panel.model.setSchemaEdgeWaypoints(edge, List.of());
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(straighten);

        javax.swing.JMenuItem del = new javax.swing.JMenuItem(UiText.get("blockDiagram", "edge.delete"));
        del.addActionListener(ev -> {
            panel.model.deleteSchemaEdge(edge);
            panel.selectSingleEdge(null);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(del);
    }

    void showWaypointMenu(SchemaEdge edge, int index, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        javax.swing.JMenuItem del = new javax.swing.JMenuItem(UiText.get("blockDiagram", "edge.deleteWaypoint"));
        del.addActionListener(ev -> {
            List<EdgeWaypoint> updated = new ArrayList<>(edge.getWaypoints());
            updated.remove(index);
            panel.model.setSchemaEdgeWaypoints(edge, updated);
            panel.onChanged.run();
            panel.repaint();
        });
        menu.add(del);
        menu.show(panel, x, y);
    }
}
