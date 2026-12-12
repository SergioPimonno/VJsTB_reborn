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
 * Маршруты связей общей схемы (этап Р4 плана docs/next-version/CANVAS_VIEWPORT.md, вынесено из {@code SchemaCanvasPanel}):
 * концы линий на гнёздах и рамках блоков, автоматический ортогональный маршрут, точки излома, «мостики» на пересечениях,
 * середина маршрута для подписи. Чистые функции (клип к рамке, ближайшая сторона, обходы, середина) статические; остальное
 * опирается на раскладку гнёзд и модель через {@link #panel}.
 */
final class SchemaRouting {

    private final SchemaCanvasPanel panel;

    SchemaRouting(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    /** Если между одной и той же парой узлов несколько связей (разного типа/цвета),
     *  без разнесения их линии/подписи легли бы друг на друга неразличимо. Индекс
     *  связи внутри своей пары (порядок не важен — важно, что каждая получает свой
     *  сдвиг) + их общее число в паре. */
    int[] edgeSlot(SchemaEdge edge) {
        int[] painted = panel.edgeSlotForPaint(edge);
        if (painted != null) {
            return painted;
        }
        String key = pairKey(edge.getFromNodeId(), edge.getToNodeId());
        int idx = 0, total = 0;
        for (SchemaEdge e : panel.edges()) {
            if (pairKey(e.getFromNodeId(), e.getToNodeId()).equals(key)) {
                if (e == edge) {
                    idx = total;
                }
                total++;
            }
        }
        return new int[]{idx, total};
    }

    static String pairKey(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    /** Концы связи (ax,ay,bx,by) со сдвигом перпендикулярно линии, если у пары узлов
     *  несколько связей — иначе они рисовались бы друг поверх друга. Гнездо разъёма
     *  (если связь заведена через конкретный CardPort — см. socketPosition) даёт
     *  ТОЧНЫЙ якорь линии; для конца БЕЗ гнезда (узел без разъёмов вовсе — например
     *  узел-ссылка на экран, либо связь узел-узел без выбора конкретного разъёма)
     *  линия больше не бьёт в геометрический центр блока (что выглядело так, будто
     *  линия "протыкает" блок насквозь), а обрезается по границе прямоугольника —
     *  точке излома на пересечении луча "центр → противоположный конец связи (или
     *  первая/последняя точка излома пользователя)" с рамкой узла.
     *  <p>Перпендикулярный сдвиг НЕ применяется, если у связи ТОЧНЫЙ якорь на ОБОИХ
     *  концах (гнездо кабинета или конкретный CardPort с обеих сторон) — тогда все
     *  связи, ссылающиеся на одну и ту же пару гнёзд (например, несколько кабинетов
     *  экрана, автоматически подключённых к одной и той же группе «6×CEE 16A» —
     *  см. AppModel#autoPopulateSchema), должны визуально сходиться РОВНО в эту
     *  группу, а не веером расходиться в стороны (баг-репорт) — сдвиг остаётся
     *  только для старых связей «узел-узел» без выбранных гнёзд ни на одном конце,
     *  где он и был изначально задуман (несколько разных физических кабелей между
     *  одной парой блоков оборудования, которым иначе физически негде разойтись). */
    double[] endpointsFor(SchemaEdge edge) {
        SchemaNode a = panel.nodeById(edge.getFromNodeId());
        SchemaNode b = panel.nodeById(edge.getToNodeId());
        if (a == null || b == null) {
            return null;
        }
        Point aSocket = edge.getFromCabinetInstanceId() != null
                ? panel.cabinetSocketPosition(a, edge.getFromCabinetInstanceId())
                : panel.socketPosition(a, edge.getFromPortId(), edge);
        Point bSocket = edge.getToCabinetInstanceId() != null
                ? panel.cabinetSocketPosition(b, edge.getToCabinetInstanceId())
                : panel.socketPosition(b, edge.getToPortId(), edge);
        List<com.vjstb.ledscheme.model.EdgeWaypoint> wps = edge.getWaypoints();

        double[] aCenter = {a.getX() + a.getWidth() / 2.0, a.getY() + a.getHeight() / 2.0};
        double[] bCenter = {b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0};
        double[] aAim = !wps.isEmpty() ? new double[]{wps.get(0).getX(), wps.get(0).getY()}
                : (bSocket != null ? new double[]{bSocket.x, bSocket.y} : bCenter);
        double[] bAim = !wps.isEmpty() ? new double[]{wps.get(wps.size() - 1).getX(), wps.get(wps.size() - 1).getY()}
                : (aSocket != null ? new double[]{aSocket.x, aSocket.y} : aCenter);

        double ax, ay, bx, by;
        if (aSocket != null) {
            ax = aSocket.x;
            ay = aSocket.y;
        } else {
            double[] p = clipToBorder(a, aCenter, aAim);
            ax = p[0];
            ay = p[1];
        }
        if (bSocket != null) {
            bx = bSocket.x;
            by = bSocket.y;
        } else {
            double[] p = clipToBorder(b, bCenter, bAim);
            bx = p[0];
            by = p[1];
        }
        int[] slot = aSocket != null && bSocket != null ? new int[]{0, 1} : edgeSlot(edge);
        int idx = slot[0], total = slot[1];
        if (total > 1) {
            double dx = bx - ax, dy = by - ay;
            double len = Math.hypot(dx, dy);
            if (len > 0.001) {
                double nx = -dy / len, ny = dx / len;
                double offset = (idx - (total - 1) / 2.0) * SchemaCanvasPanel.EDGE_OFFSET_STEP;
                ax += nx * offset;
                ay += ny * offset;
                bx += nx * offset;
                by += ny * offset;
            }
        }
        return new double[]{ax, ay, bx, by};
    }

    /** Точка пересечения луча "center → toward" с рамкой прямоугольника узла —
     *  используется вместо голого центра для конца связи БЕЗ конкретного гнезда
     *  (см. endpointsFor), чтобы линия визуально начиналась/заканчивалась строго на
     *  границе блока, а не била в его геометрический центр. Стандартный приём
     *  пересечения луча из центра прямоугольника с его границей: минимальный
     *  масштаб, на котором луч достигает вертикальной ИЛИ горизонтальной стороны. */
    static double[] clipToBorder(SchemaNode node, double[] center, double[] toward) {
        double halfW = node.getWidth() / 2.0;
        double halfH = node.getHeight() / 2.0;
        double dx = toward[0] - center[0];
        double dy = toward[1] - center[1];
        if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6) {
            return center;
        }
        double scaleX = Math.abs(dx) > 1e-6 ? halfW / Math.abs(dx) : Double.POSITIVE_INFINITY;
        double scaleY = Math.abs(dy) > 1e-6 ? halfH / Math.abs(dy) : Double.POSITIVE_INFINITY;
        if (node.getPictogram() != null) return SchemaPictograms.anchor(node, scaleX <= scaleY
                ? (dx < 0 ? NodeSide.LEFT : NodeSide.RIGHT) : (dy < 0 ? NodeSide.TOP : NodeSide.BOTTOM));
        double scale = Math.min(scaleX, scaleY);
        return new double[]{center[0] + dx * scale, center[1] + dy * scale};
    }

    /** Полный маршрут связи в экранных координатах: начало, все точки излома по
     *  порядку, конец — прямые отрезки между соседними точками рисуются как одна
     *  ломаная линия (см. Task #85/v1.4). Без точек излома — те же 2 точки, что и
     *  раньше (обычная прямая линия узел-узел).
     *  <p>{@link EdgeRouteMode#AUTO} (docs/schema-ports-rework/PLAN.md, задача T4.4)
     *  считается заново каждый раз через {@link #autoRoutePoints} — сохранённые
     *  {@code edge.getWaypoints()} у такой связи не используются вовсе (см. {@link
     *  SchemaEdge#effectiveRouteMode()}); если авто-трассировка невозможна (узел
     *  одного из концов исчез — не про геометрию, а про целостность данных), тихо
     *  откатывается на путь ниже (та же прямая/по изломам линия, что и для {@link
     *  EdgeRouteMode#MANUAL}/{@link EdgeRouteMode#STRAIGHT}). Гнёзда-кабинеты
     *  расключения экрана И обычные связи узел-узел БЕЗ гнезда вовсе — тоже
     *  полноценно трассируются (закрытые баг-репорты пользователя 2026-09-18:
     *  "линии не перетрассировываются по прямым углам, режим авто" и "если
     *  подключать линию к блоку экрана без режима кабинеты-тоже гнёзда, то линия
     *  не трассируется под углом") — см. {@link #routeEndpointFor}. */
    List<double[]> routePoints(SchemaEdge edge) {
        // CLASSIC (docs/schema-ports-rework/PLAN.md, задача T5.5) никогда не
        // трассирует через OrthogonalRouter — до этого плана EdgeRouteMode.AUTO
        // не существовало вовсе, все связи шли по сохранённым изломам/прямой
        // линией (ветка ниже). Само значение routeMode при этом не трогаем —
        // переключение обратно в MODERN должно увидеть его как ни в чём не бывало.
        if (!panel.classicMode() && edge.effectiveRouteMode() == EdgeRouteMode.AUTO) {
            List<double[]> auto = autoRoutePoints(edge);
            if (auto != null) {
                return auto;
            }
        }
        double[] ends = endpointsFor(edge);
        if (ends == null) {
            return null;
        }
        List<double[]> pts = new ArrayList<>();
        pts.add(new double[]{ends[0], ends[1]});
        for (com.vjstb.ledscheme.model.EdgeWaypoint w : edge.getWaypoints()) {
            pts.add(new double[]{w.getX(), w.getY()});
        }
        pts.add(new double[]{ends[2], ends[3]});
        return pts;
    }

    /** Ортогональная трассировка ОДНОЙ связи через {@code OrthogonalRouter} (T4.1) —
     *  {@code null}, если один из узлов связи не найден (устаревшая ссылка, не
     *  геометрия — сторона находится ВСЕГДА, см. {@link #routeEndpointFor}: у
     *  обычного гнезда/кабинета/даже безгнездовой связи узел-узел). Список препятствий — прямоугольники ВСЕХ
     *  остальных узлов ТОГО ЖЕ режима схемы (сигнал/питание не смешиваются, как и
     *  везде в холсте), кроме двух узлов самой связи — иначе усы упирались бы в
     *  собственный же блок, у которого гнездо стоит ровно на границе (см. javadoc
     *  {@code OrthogonalRouter}). Отступ от ЧУЖИХ блоков — та же настройка длины
     *  уса ({@code UserProfile.getSchemaRouteStubPx()}), что и у самого гнезда
     *  (пожелание пользователя 2026-09-18: "чтобы этот отступ применялся к блокам
     *  целиком", а не только к точке входа в гнездо) — раньше был отдельной жёстко
     *  зашитой константой (10px), несвязанной с настройкой уса. */
    List<double[]> autoRoutePoints(SchemaEdge edge) {
        SchemaNode a = panel.nodeById(edge.getFromNodeId());
        SchemaNode b = panel.nodeById(edge.getToNodeId());
        if (a == null || b == null) {
            return null;
        }
        // Ориентировочная точка КАЖДОГО конца — используется только как "куда
        // смотреть" для гнезда-БЕЗ-гнезда на ДРУГОМ конце (см. routeEndpointFor
        // ниже) — тот же порядок отката, что и aSocket/bSocket в endpointsFor.
        double[] aRef = referencePointFor(a, edge.getFromPortId(), edge.getFromCabinetInstanceId());
        double[] bRef = referencePointFor(b, edge.getToPortId(), edge.getToCabinetInstanceId());
        RouteEndpoint ea = routeEndpointFor(a, edge.getFromPortId(), edge.getFromCabinetInstanceId(), edge, bRef, false);
        RouteEndpoint eb = routeEndpointFor(b, edge.getToPortId(), edge.getToCabinetInstanceId(), edge, aRef, true);
        if (ea == null || eb == null) {
            return null;
        }
        double stub = panel.settings.activeProfile().getSchemaRouteStubPx();
        List<com.vjstb.ledscheme.service.schemalayout.OrthogonalRouter.Obstacle> obstacles = new ArrayList<>();
        for (SchemaNode n : panel.nodes()) {
            // Гнездо-кабинет (см. routeEndpointFor) может лежать ГЛУБОКО внутри
            // своего же узла (миниатюра расключения экрана) — для него собственный
            // узел по-прежнему приходится исключать целиком, иначе исходная точка
            // трассировки сама оказалась бы "внутри" препятствия и авто-трассировка
            // сразу отказала бы (откат на fallback/прямую).
            if ((n == a && ea.insideNode()) || (n == b && eb.insideNode())) {
                continue;
            }
            if (n == a || n == b) {
                // Обычное гнездо лежит РОВНО на границе узла — раньше свой же узел
                // исключался из препятствий ЦЕЛИКОМ (иначе внешнее раздутие
                // затянуло бы гнездо, лежащее на НЕраздутой границе, "внутрь"
                // препятствия). Но полное исключение позволяло связующему участку
                // маршрута срезать напрямую ЧЕРЕЗ/ПОД телом своего же узла, если
                // гнездо на одной стороне, а маршрут удобнее вести с другой (баг-
                // репорт пользователя 2026-09-18: "если гнездо слева, а линия идёт
                // справа или снизу, то она заходит под блок"). Раздутие на ВСЕ 4
                // стороны (как у чужих блоков) тоже не годится — тогда сторона,
                // где стоит само гнездо, "съела" бы гнездо и его ус целиком. Вместо
                // этого — раздуваем только 3 стороны, отличные от стороны гнезда
                // (см. {@link #selfObstacleWithClearance}) — тот же отступ, что и
                // от чужих блоков, для обхода СВОЕГО ЖЕ блока с других сторон (баг-
                // репорт пользователя 2026-09-18: "отступ линии снизу/сверху блока
                // не работает" — раньше тут было 0 со всех сторон), но без риска
                // проглотить собственное гнездо на четвёртой стороне.
                obstacles.add(selfObstacleWithClearance(n, n == a ? ea.side() : eb.side(), stub));
                continue;
            }
            obstacles.add(new com.vjstb.ledscheme.service.schemalayout.OrthogonalRouter.Obstacle(
                    n.getX() - stub, n.getY() - stub, n.getWidth() + 2 * stub, n.getHeight() + 2 * stub));
        }
        var result = com.vjstb.ledscheme.service.schemalayout.OrthogonalRouter.route(
                ea.x(), ea.y(), ea.side(), eb.x(), eb.y(), eb.side(), obstacles, stub);
        List<double[]> points = result.points();
        // принудительная грань входа в блок экрана (см. forcedEntrySide): первая/последняя точка маршрута
        // лежит на грани блока строго напротив гнезда-кабинета — заменяем её самим гнездом (отрезок
        // перпендикулярен грани, лежит под заливкой узла)
        if (ea.inner() != null && !points.isEmpty()) {
            points = new ArrayList<>(points);
            points.set(0, ea.inner());
        }
        if (eb.inner() != null && !points.isEmpty()) {
            points = new ArrayList<>(points);
            points.set(points.size() - 1, eb.inner());
        }
        return points;
    }

    /** Прямоугольник СВОЕГО ЖЕ узла как препятствие (см. {@link #autoRoutePoints}) —
     *  раздут отступом {@code margin} на 3 стороны, кроме той, где стоит {@code
     *  pinSide} (гнездо этого конца связи). Та сторона остаётся РОВНО на истинной
     *  границе узла (без раздутия): гнездо лежит на ней, а ус уходит ДАЛЬШЕ
     *  наружу — оба варианта строго вне (или на границе) прямоугольника даже без
     *  запаса, {@code Obstacle.containsInterior} использует строгое неравенство.
     *  Раздутие ТРЁХ остальных сторон — баг-репорт пользователя 2026-09-18:
     *  "отступ линии снизу/сверху блока не работает" — маршрут, огибающий свой же
     *  блок с ЛЮБОЙ другой стороны (не той, где гнездо), должен держать тот же
     *  отступ, что и от чужих блоков, а не идти вплотную. */
    static com.vjstb.ledscheme.service.schemalayout.OrthogonalRouter.Obstacle selfObstacleWithClearance(
            SchemaNode n, NodeSide pinSide, double margin) {
        double left = n.getX();
        double top = n.getY();
        double right = n.getX() + n.getWidth();
        double bottom = n.getY() + n.getHeight();
        if (pinSide != NodeSide.LEFT) {
            left -= margin;
        }
        if (pinSide != NodeSide.RIGHT) {
            right += margin;
        }
        if (pinSide != NodeSide.TOP) {
            top -= margin;
        }
        if (pinSide != NodeSide.BOTTOM) {
            bottom += margin;
        }
        return new com.vjstb.ledscheme.service.schemalayout.OrthogonalRouter.Obstacle(left, top, right - left, bottom - top);
    }

    /** Точка привязки конца связи для орто-трассировки + сторона, определяющая
     *  направление "уса" ({@link com.vjstb.ledscheme.service.schemalayout.
     *  OrthogonalRouter}) — обычное гнездо ({@link #pinFor}), гнездо-кабинет на
     *  миниатюре расключения экрана ({@code cabinetInstanceId != null}), либо (баг-
     *  репорт пользователя 2026-09-18: "если подключать линию к блоку экрана без
     *  режима кабинеты-тоже гнёзда, то линия не трассируется под углом") ОБЫЧНАЯ
     *  связь узел-узел БЕЗ гнезда вовсе ({@code portId == null}) — та же точка на
     *  границе, что рисует {@link #endpointsFor}/{@link #clipToBorder} (луч из
     *  центра узла к {@code aim} — грубой точке ДРУГОГО конца связи, только чтобы
     *  знать, в какую сторону смотреть). Во всех трёх случаях, где у гнезда нет
     *  готовой стороны из раскладки блока (кабинет, безгнездовая связь), сторона —
     *  ближайшая грань рамки узла к точке ({@link #nearestSide}). Ус в этом случае
     *  просто идёт от точки наружу по этой стороне — визуально не хуже прежней
     *  прямой линии (тот же путь внутри блока не виден за его заливкой), а с точки
     *  выхода из блока трассировка уже полноценно огибает препятствия под 90°, как
     *  и для обычных гнёзд. */
    /** @param inner       не {@code null} — реальная точка гнезда-кабинета ВНУТРИ блока экрана при
     *                     принудительной грани входа (см. {@link #routeEndpointFor}): маршрут начинается на
     *                     этой грани, а в готовую ломаную точка добавляется первой/последней —
     *                     отрезок от неё до грани лежит под заливкой блока
     *  @param insideNode  гнездо-кабинет лежит глубоко внутри узла и принудительная грань не применялась —
     *                     свой узел из препятствий исключается целиком (как и раньше) */
    private record RouteEndpoint(double x, double y, NodeSide side, double[] inner, boolean insideNode) {
        RouteEndpoint(double x, double y, NodeSide side) {
            this(x, y, side, null, false);
        }
    }

    /** Принудительная грань входа в блок экрана (запрос пользователя 2026-10-02: «чтобы линии
     *  старались заходить в блоки экранов снизу — так визуально красивее», настройка «Вход связей в
     *  блоки экранов», по умолчанию — снизу): только для КОНЦА-ПРИЁМНИКА связи; {@code null} — не
     *  принудительно (ближайшая грань). Источник/выход экрана остаётся на своей стороне — иначе связь
     *  экран→экран торчала бы обоими концами вниз. */
    NodeSide forcedEntrySide(SchemaNode node, boolean entering) {
        if (!entering || node.getType() != SchemaNodeType.SCREEN) {
            return null;
        }
        return panel.settings.activeProfile().getSchemaScreenEntrySide(panel.mode).nodeSide();
    }

    /** Точка на грани {@code side} блока «под» точкой {@code (x, y)}; {@code clamp} — не ближе
     *  {@code inset} к углу (для связи без гнезда, чтобы линия не липла к рамке в самом углу). */
    static double[] borderPointOnSide(SchemaNode node, NodeSide side, double x, double y, boolean clamp) {
        double left = node.getX(), right = node.getX() + node.getWidth();
        double top = node.getY(), bottom = node.getY() + node.getHeight();
        double inset = clamp ? Math.min(16, Math.min(node.getWidth(), node.getHeight()) / 4.0) : 0;
        double cx = Math.max(left + inset, Math.min(right - inset, x));
        double cy = Math.max(top + inset, Math.min(bottom - inset, y));
        return switch (side) {
            case BOTTOM -> new double[]{cx, bottom};
            case TOP -> new double[]{cx, top};
            case LEFT -> new double[]{left, cy};
            case RIGHT -> new double[]{right, cy};
        };
    }

    RouteEndpoint routeEndpointFor(SchemaNode node, String portId, String cabinetInstanceId,
                                            SchemaEdge forEdge, double[] aim, boolean entering) {
        NodeSide forced = forcedEntrySide(node, entering);
        if (cabinetInstanceId != null) {
            Point p = panel.cabinetSocketPosition(node, cabinetInstanceId);
            if (p == null) {
                return null;
            }
            if (forced != null) {
                // маршрут стартует на выбранной грани блока прямо напротив гнезда; участок «гнездо → грань»
                // лежит под заливкой узла и подставляется в ломаную как есть (см. autoRoutePoints)
                double[] b = borderPointOnSide(node, forced, p.x, p.y, false);
                return new RouteEndpoint(b[0], b[1], forced, new double[]{p.x, p.y}, false);
            }
            return new RouteEndpoint(p.x, p.y, nearestSide(node, p.x, p.y), null, true);
        }
        if (portId == null) {
            double[] center = {node.getX() + node.getWidth() / 2.0, node.getY() + node.getHeight() / 2.0};
            if (forced != null) {
                // точка на выбранной грани строго напротив другого конца, но не в самом углу —
                // линия заходит перпендикулярно грани, а не по диагонали рамки
                double[] b = borderPointOnSide(node, forced, aim[0], aim[1], true);
                return new RouteEndpoint(b[0], b[1], forced);
            }
            if (node.getPictogram() != null) {
                double dx = (aim[0] - center[0]) / node.getWidth();
                double dy = (aim[1] - center[1]) / node.getHeight();
                NodeSide side = Math.abs(dx) >= Math.abs(dy) ? (dx < 0 ? NodeSide.LEFT : NodeSide.RIGHT)
                        : (dy < 0 ? NodeSide.TOP : NodeSide.BOTTOM);
                double[] anchor = SchemaPictograms.anchor(node, side);
                double[] border = borderPointOnSide(node, side, anchor[0], anchor[1], false);
                return new RouteEndpoint(border[0], border[1], side, anchor, false);
            }
            double[] p = clipToBorder(node, center, aim);
            return new RouteEndpoint(p[0], p[1], nearestSide(node, p[0], p[1]));
        }
        var pin = panel.pinFor(node, portId, forEdge);
        if (pin == null) {
            return null;
        }
        return new RouteEndpoint(node.getX() + pin.x(), node.getY() + pin.y(), pin.side());
    }

    /** Грубая точка конца связи для {@code aim} на ДРУГОМ конце (см.
     *  {@link #routeEndpointFor}) — тот же порядок отката, что и aSocket/bSocket в
     *  {@link #endpointsFor}: настоящее гнездо/кабинет, если есть, иначе просто
     *  центр узла. Не обязана быть идеально точной — используется только чтобы
     *  {@link #clipToBorder} знал, в какую сторону "смотреть" безгнездовым концом. */
    double[] referencePointFor(SchemaNode node, String portId, String cabinetInstanceId) {
        Point p = cabinetInstanceId != null ? panel.cabinetSocketPosition(node, cabinetInstanceId)
                : portId != null ? panel.socketPosition(node, portId, null) : null;
        if (p != null) {
            return new double[]{p.x, p.y};
        }
        return new double[]{node.getX() + node.getWidth() / 2.0, node.getY() + node.getHeight() / 2.0};
    }

    /** Ближайшая грань рамки узла {@code node} к точке {@code (px, py)} — нужна
     *  гнёздам-кабинетам (см. {@link #routeEndpointFor}), у которых нет собственной
     *  стороны из раскладки {@link com.vjstb.ledscheme.service.schemalayout.NodePortLayout}. */
    static NodeSide nearestSide(SchemaNode node, double px, double py) {
        double left = px - node.getX();
        double right = node.getX() + node.getWidth() - px;
        double top = py - node.getY();
        double bottom = node.getY() + node.getHeight() - py;
        double min = Math.min(Math.min(left, right), Math.min(top, bottom));
        if (min == left) {
            return NodeSide.LEFT;
        }
        if (min == right) {
            return NodeSide.RIGHT;
        }
        return min == top ? NodeSide.TOP : NodeSide.BOTTOM;
    }

    /** Радиус полукруглого «мостика»-обхода на пересечении линий (логические px,
     *  масштабируется зумом холста вместе со всей отрисовкой). Заметно крупнее
     *  стрелки направления (та выступает ~5px в сторону от линии) — при близких
     *  размерах дуга и треугольник на схеме сливаются в одно пятно. */
    static final int HOP_RADIUS = 9;

    /** Для каждой связи — список её дуг-обходов {@code {segIndex, t}} в местах
     *  пересечения с другими связями, где ЭТА связь лежит сверху (её сегмент в
     *  точке пересечения длиннее; при равенстве длин — связь, которая раньше в
     *  {@code es}, детерминированный tie-break). Пары перебираются в лоб
     *  (сегмент×сегмент): связей на схеме десятки, это микросекунды. Считается
     *  каждую перерисовку — геометрия связей всё равно уже пересчитана в
     *  {@code routeCache}. */
    static Map<SchemaEdge, List<double[]>> computeWireHops(
            List<SchemaEdge> es, Map<SchemaEdge, List<double[]>> routeCache) {
        Map<SchemaEdge, List<double[]>> hopMap = new IdentityHashMap<>();
        for (int ei = 0; ei < es.size(); ei++) {
            List<double[]> r1 = routeCache.get(es.get(ei));
            if (r1 == null || r1.size() < 2) {
                continue;
            }
            for (int ej = ei + 1; ej < es.size(); ej++) {
                List<double[]> r2 = routeCache.get(es.get(ej));
                if (r2 == null || r2.size() < 2) {
                    continue;
                }
                for (int s1 = 0; s1 < r1.size() - 1; s1++) {
                    double a1x = r1.get(s1)[0], a1y = r1.get(s1)[1];
                    double a2x = r1.get(s1 + 1)[0], a2y = r1.get(s1 + 1)[1];
                    double len1 = WireHopGeometry.segLen(a1x, a1y, a2x, a2y);
                    for (int s2 = 0; s2 < r2.size() - 1; s2++) {
                        double b1x = r2.get(s2)[0], b1y = r2.get(s2)[1];
                        double b2x = r2.get(s2 + 1)[0], b2y = r2.get(s2 + 1)[1];
                        double[] cp = WireHopGeometry.crossParams(a1x, a1y, a2x, a2y, b1x, b1y, b2x, b2y);
                        if (cp == null) {
                            continue;
                        }
                        double len2 = WireHopGeometry.segLen(b1x, b1y, b2x, b2y);
                        boolean firstOnTop = WireHopGeometry.aIsOnTop(len1, len2);
                        SchemaEdge top = es.get(firstOnTop ? ei : ej);
                        int seg = firstOnTop ? s1 : s2;
                        double t = firstOnTop ? cp[0] : cp[1];
                        hopMap.computeIfAbsent(top, k -> new ArrayList<>()).add(new double[]{seg, t});
                    }
                }
            }
        }
        for (List<double[]> v : hopMap.values()) {
            v.sort((p, q) -> p[0] != q[0] ? Double.compare(p[0], q[0]) : Double.compare(p[1], q[1]));
        }
        return hopMap;
    }

    /** Точка на середине ОБЩЕЙ длины ломаной (по пройденному пути, а не просто
     *  геометрический центр между началом и концом) — чтобы подпись не залезала в
     *  угол излома при сильно изогнутом маршруте. */
    static double[] midOfRoute(List<double[]> pts) {
        double total = 0;
        for (int i = 0; i < pts.size() - 1; i++) {
            total += Math.hypot(pts.get(i + 1)[0] - pts.get(i)[0], pts.get(i + 1)[1] - pts.get(i)[1]);
        }
        double half = total / 2;
        double walked = 0;
        for (int i = 0; i < pts.size() - 1; i++) {
            double ax = pts.get(i)[0], ay = pts.get(i)[1];
            double bx = pts.get(i + 1)[0], by = pts.get(i + 1)[1];
            double segLen = Math.hypot(bx - ax, by - ay);
            if (walked + segLen >= half || i == pts.size() - 2) {
                double t = segLen > 0.0001 ? (half - walked) / segLen : 0;
                t = Math.max(0, Math.min(1, t));
                return new double[]{ax + t * (bx - ax), ay + t * (by - ay)};
            }
            walked += segLen;
        }
        return pts.get(0);
    }
}
