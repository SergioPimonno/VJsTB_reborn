package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Сетка портов контроллера для расключения сигнала: ЛКМ по порту — начать
 * (перезапустить) цепочку на этот порт. Резерв назначается либо на уровне
 * порта (2×клик — {@link PortListener#onPortBackupLinkRequested}), либо на
 * уровне целого контроллера (ПКМ по строке контроллера — см. SignalStagePanel) —
 * в обоих случаях зарезервированный порт красится и блокируется здесь одинаково.
 */
public class PortPickerPanel extends JPanel {

    public interface PortListener {
        void onPortSelected(int port);
        default void onRoutedPortSelected(com.vjstb.ledscheme.model.OpticalRoute.Port port) { }
        default void onRoutedBackupRequested(com.vjstb.ledscheme.model.OpticalRoute.Port port) { }
        default void onDirectBackupRequested(int port) { }
        /** Двойной клик — запросить назначение резервного (другого) порта для этого порта. */
        void onPortBackupLinkRequested(int port);
        /** ПКМ по заголовку карты (виден только когда у контроллера карт больше
         *  одной) — пометить/снять эту карту ПОКАЗАННОГО (см. {@link #rebuild})
         *  контроллера как «ждущую» резервной связки. Аналог ПКМ по строке
         *  контроллера в {@code SignalStagePanel}, только на уровне карты. */
        void onCardHeaderRightClick(int poolIdx);
        /** ЛКМ по заголовку ДРУГОЙ карты, пока метка от {@link #onCardHeaderRightClick}
         *  ждёт — завершает связку: эта карта становится ОСНОВНОЙ, отмеченная —
         *  резервной для неё. Без ожидающей метки ничего не делает. */
        void onCardHeaderLeftClick(int poolIdx);
    }

    private com.vjstb.ledscheme.model.OpticalRoute.Port activeRoutedPort;
    public void setActiveRoutedPort(com.vjstb.ledscheme.model.OpticalRoute.Port port) { activeRoutedPort = port; }
    private final AppModel model;
    private final PortListener listener;

    /** Фиксированное число колонок — раскладка не зависит от текущей (возможно ещё не
     *  установленной на момент первой сборки) ширины контейнера, в отличие от FlowLayout. */
    private static final int COLUMNS = 6;

    public PortPickerPanel(AppModel model, PortListener listener) {
        this.model = model;
        this.listener = listener;
        // Раньше вся сетка была ОДНИМ GridLayout на всю панель — годилось, пока
        // портов было мало и они шли одним сплошным диапазоном. Теперь портов
        // может быть НЕСКОЛЬКО отдельных пулов нумерации (по одному на карту
        // контроллера, см. ControllerInstance.ethernetPoolCount, баг-репорт: "у меня в
        // Н2 2 выходные карты — должен видеть 2 области портов") — вертикальный
        // стек, где на каждый пул своя мини-сетка (+ заголовок карты, если пулов
        // больше одного), собирается заново в rebuild().
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
    }

    /** Без выбранного контроллера — сетка пуста (см. rebuild(Integer, ControllerInstance)). */
    public void rebuild(Integer activePort) {
        rebuild(activePort, null);
    }

    /** selectedController — сетка показывает ТОЛЬКО порты ЭТОГО контроллера,
     *  локальными номерами (1..N), а не сквозным номером по всем контроллерам
     *  сцены — раньше "Действующее число портов" суммировало порты всех
     *  контроллеров сцены и подписи вида "1→9" сбивали с толку, к какому
     *  контроллеру какой порт относится на самом деле (см. Task #73).
     *  null (контроллеров в сцене нет вовсе) — сетка ПУСТАЯ: раньше здесь рисовалась
     *  полностью кликабельная сетка по legacy Screen.signalPortCount (никогда не
     *  редактируемому из текущего UI, всегда равному дефолтным 8) — клик создавал
     *  цепочку, ссылающуюся на порт несуществующего контроллера ("осиротевшие"
     *  данные, баг-репорт v1.5). Панель над сеткой уже сообщает "Контроллеры не
     *  назначены" — рисовать под этим сообщением активные кнопки нечего. */
    public void rebuild(Integer activePort, ControllerInstance selectedController) {
        rebuild(activePort, selectedController, null, null);
    }

    /** {@code pendingCardBackupControllerId}/{@code pendingCardBackupPoolIdx} —
     *  карта, помеченная ПКМ как «ждущая» резервной связки (см. {@link
     *  PortListener#onCardHeaderRightClick}) — подсвечивается заголовком в рамке,
     *  ТОЛЬКО если она принадлежит {@code selectedController} (иначе метка стоит на
     *  карте контроллера, который сейчас не показан в этой сетке вовсе). */
    public void rebuild(Integer activePort, ControllerInstance selectedController,
            String pendingCardBackupControllerId, Integer pendingCardBackupPoolIdx) {
        removeAll();
        Screen scr = model.getCurrentScreen();
        if (scr == null || selectedController == null) {
            revalidate();
            repaint();
            return;
        }
        // Цепочки хранятся на уровне СЦЕНЫ, а не экрана (см. Task #78) — порт может
        // ссылаться на цепочку, физически лежащую на любом экране этой сцены.
        List<SignalChain> chains = model.getCurrentScene() != null
                ? model.getCurrentScene().getSignalChains() : List.of();
        int offset = model.portOffsetOf(scr, selectedController);
        ControllerInstance t = selectedController;
        int rangeStart = offset + 1;
        int rangeEnd = offset + t.effectivePortCount();
        // Отдельная область (мини-сетка) на КАЖДЫЙ пул нумерации Ethernet-портов —
        // как правило, один пул на карту контроллера (см. ControllerInstance
        // .ethernetPoolCount) — Ethernet-порты каждой карты нумеруются заново от 1,
        // а не сквозным номером на весь контроллер (раньше fiber-порты первой
        // группы "съедали" первые номера, и Ethernet начинался не с 1 — баг-репорт).
        int poolCount = t.ethernetPoolCount();
        for (int poolIdx = 0; poolIdx < poolCount; poolIdx++) {
            int portsInPool = t.ethernetPortCountInPool(poolIdx);
            if (portsInPool == 0) {
                continue;
            }
            // Баг-репорт: t.getCards().get(poolIdx) — СЫРОЙ индекс, считает ВСЕ карты
            // подряд, включая чисто входные (без единого Ethernet-выхода) -- у H2-серии
            // Novastar (карта 1 — HDMI+DP Input, карта 2 — Ethernet+Fiber Output)
            // showed "Карта 1 — HDMI+DP Input card" над портами ВЫХОДНОЙ карты.
            // sendingCardAt(poolIdx) резолвит ТЕМ ЖЕ способом, что и сама нумерация
            // портов (ethernetPortCountInPool/globalPortFor чуть выше/ниже) — только
            // среди карт с ethernetOutput, см. её javadoc в ControllerInstance.
            com.vjstb.ledscheme.model.SchemaCard sendingCard = t.sendingCardAt(poolIdx);
            String cardName = sendingCard != null ? sendingCard.getName() : "";
            JLabel header = new JLabel(sendingCard == null
                    ? UiText.get("stageWiring", "controller.outputs")
                    : UiText.get("stageWiring", "card.title", (poolIdx + 1), (cardName.isEmpty() ? "" : " - " + cardName)));
            header.setName("controllerPool." + poolIdx);
            header.setFont(header.getFont().deriveFont(Font.BOLD, 11f));
            header.setAlignmentX(LEFT_ALIGNMENT);
            boolean pending = selectedController.getId().equals(pendingCardBackupControllerId)
                    && Objects.equals(poolIdx, pendingCardBackupPoolIdx);
            boolean reservedAsBackup = model.isCardReservedAsBackup(
                    model.getCurrentScene(), selectedController.getId(), poolIdx);
            header.setForeground(reservedAsBackup ? Color.ORANGE : Palette.MUTED);
            header.setBorder(pending ? BorderFactory.createLineBorder(Color.ORANGE, 2) : null);
            header.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            header.setToolTipText(UiText.get("stageWiring", "card.backupTip"));
            int capturedPoolIdx = poolIdx;
            header.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isRightMouseButton(e)) {
                        listener.onCardHeaderRightClick(capturedPoolIdx);
                    } else if (SwingUtilities.isLeftMouseButton(e)) {
                        listener.onCardHeaderLeftClick(capturedPoolIdx);
                    }
                }
            });
            add(header);
            JPanel grid = new JPanel(new GridLayout(0, COLUMNS, 4, 4));
            grid.setAlignmentX(LEFT_ALIGNMENT);
            grid.setOpaque(false);
            for (int local = 1; local <= portsInPool; local++) {
                int controllerLocal = t.globalPortFor(poolIdx, local);
                int port = offset + controllerLocal;
                grid.add(portButton(scr, chains, port, activePort, t, offset, local));
            }
            add(grid);
            if (poolIdx < poolCount - 1) {
                add(javax.swing.Box.createVerticalStrut(6));
            }
        }
        if (t.getCards().stream().flatMap(c -> c.getPorts().stream()).anyMatch(com.vjstb.ledscheme.service.OpticalRouting::fiber)) {
            JButton configure = new JButton(com.vjstb.ledscheme.i18n.UiText.get("opticalRouting", "configure"));
            configure.setName("configureOpticalRouting");
            configure.addActionListener(e -> { OpticalRoutingPanel.show(this, model, selectedController); rebuild(activePort, selectedController); });
            add(configure);
            java.util.Map<String, JPanel> routedGrids = new java.util.LinkedHashMap<>();
            for (var routed : com.vjstb.ledscheme.service.OpticalRouting.ports(model, model.getCurrentScene(), t.getId())) {
                String key = routed.cardId() + "/" + routed.fiberGroupId() + "/" + routed.fiberSocket() + "/" + routed.converterNodeId() + "/" + routed.groupId();
                JPanel grid = routedGrids.get(key);
                if (grid == null) {
                    var card = t.getCards().stream().filter(c -> c.getId().equals(routed.cardId())).findFirst().orElseThrow();
                    JLabel heading = new JLabel(card.getName() + " / Fiber #" + routed.fiberSocket() + " → "
                            + com.vjstb.ledscheme.service.OpticalRouting.label(model.getCurrentScene(), routed));
                    heading.setName("routedCard." + key); heading.setToolTipText(heading.getText());
                    add(heading);
                    grid = new JPanel(new GridLayout(0, COLUMNS, 4, 4));
                    grid.setAlignmentX(LEFT_ALIGNMENT); routedGrids.put(key, grid); add(grid);
                }
                JButton button = new JButton("P" + routed.port());
                button.setName("routedPort." + routed.converterNodeId() + "." + routed.groupId() + "." + routed.port());
                button.putClientProperty("routedPort", routed);
                boolean occupied = com.vjstb.ledscheme.service.OpticalRouting.occupied(model.getCurrentScene(), routed, null);
                button.setToolTipText(com.vjstb.ledscheme.service.OpticalRouting.label(model.getCurrentScene(), routed)
                        + " — " + com.vjstb.ledscheme.i18n.UiText.get("opticalRouting", occupied ? "occupied" : "portTip"));
                SignalChain routedChain = chains.stream().filter(c -> com.vjstb.ledscheme.service.OpticalRouting.sameOutput(c.getRoutedPort(),routed)).findFirst().orElse(null);
                SignalChain routedReserve = chains.stream().filter(c -> com.vjstb.ledscheme.service.OpticalRouting.sameOutput(c.getBackupRoutedPort(),routed)).findFirst().orElse(null);
                if (routedChain != null) {
                    button.setBackground(SignalChainColors.color(routedChain,model.controllersInScene(model.getCurrentScene())));
                    button.setForeground(Palette.TEXT);
                } else if (routedReserve != null) {
                    button.setBackground(dim(SignalChainColors.color(routedReserve,model.controllersInScene(model.getCurrentScene()))));
                    button.setForeground(Palette.TEXT);
                    button.setBorder(BorderFactory.createLineBorder(Color.ORANGE,2));
                } else if (occupied) { button.setBackground(Palette.BORDER); button.setForeground(Palette.TEXT); }
                if (com.vjstb.ledscheme.service.OpticalRouting.sameOutput(activeRoutedPort, routed)) button.setBackground(Palette.ACCENT);
                button.addActionListener(e -> listener.onRoutedPortSelected(routed));
                button.addMouseListener(new MouseAdapter() {
                    @Override public void mousePressed(MouseEvent e) {
                        if (SwingUtilities.isRightMouseButton(e)) listener.onRoutedBackupRequested(routed);
                    }
                });
                grid.add(button);
            }
            if (routedGrids.isEmpty()) add(new JLabel(com.vjstb.ledscheme.i18n.UiText.get("opticalRouting", "noRoutes")));
        }
        revalidate();
        repaint();
    }

    private JButton portButton(Screen scr, List<SignalChain> chains, int port, Integer activePort,
                                ControllerInstance t, int offset, int poolLocalPort) {
        var controllers = model.controllersInScene(model.getCurrentScene());
        SignalChain main = chains.stream().filter(c -> !c.isBackup() && c.getRoutedPort() == null
                && SignalChainColors.samePort(controllers,c.getPortNumber(),port)).findFirst().orElse(null);
        SignalChain directBackup = chains.stream().filter(c -> c.isBackup() && c.getRoutedPort() == null
                && SignalChainColors.samePort(controllers,c.getPortNumber(),port)).findFirst().orElse(null);
        Integer backupLink = main != null ? main.getBackupPortNumber() : null;

        // Порт, зарезервированный ПОД бэкап другого порта, — у него самого не может
        // быть собственной цепочки (main == null для такого порта), поэтому раньше
        // он не получал никакой заливки и визуально не отличался от свободного.
        // Ищем, чей это резерв, чтобы дать ту же заливку, что и у «хозяина» —
        // по аналогии с тем, как уже прописанный порт красится цветом своей цепочки.
        SignalChain reservedFor = null;
        for (SignalChain c : chains) {
            if (c.getBackupRoutedPort() == null && SignalChainColors.samePort(controllers,c.getBackupPortNumber(),port)) {
                reservedFor = c;
                break;
            }
        }
        // Порт целиком принадлежит контроллеру, который сам назначен резервным для
        // другого контроллера этого экрана (см. SignalStagePanel — ПКМ по строке
        // контроллера) — такой порт не может получить свою цепочку вообще, поэтому
        // тускло закрашивается и блокируется, а не просто подсвечивается.
        boolean controllerReserved = reservedFor == null && main == null && directBackup == null && model.isPortReservedAsBackup(scr, port);

        int localPort = poolLocalPort;
        // Если резервный порт лежит в диапазоне ЭТОГО ЖЕ контроллера — раскладываем
        // его на (пул, локальный номер) той же формулой, что и основной, показывая
        // "К{пул}·{номер}" (или просто номер, если у контроллера всего один пул —
        // согласованно с основным); если резерв на ДРУГОМ контроллере или указывает
        // на fiber-порт (не входит ни в один Ethernet-пул) — локальный номер был бы
        // бессмысленным/обманчивым, показываем глобальный со знаком "P".
        String backupLabel = null;
        if (backupLink != null) {
            int backupControllerLocal = backupLink - offset;
            int[] backupPool = t != null ? t.ethernetPoolLocalPort(backupControllerLocal) : null;
            if (backupPool != null) {
                backupLabel = t.ethernetPoolCount() > 1
                        ? UiText.get("stageWiring", "port.cardNumber", (backupPool[0] + 1), backupPool[1])
                        : String.valueOf(backupPool[1]);
            } else {
                backupLabel = "P" + backupLink;
            }
        }

        // Ширина у всех кнопок ОДИНАКОВАЯ: GridLayout растягивает каждую ячейку
        // до размера самой широкой — переменная ширина раздула бы всю сетку.
        JButton b = new JButton(String.valueOf(localPort) + (backupLabel != null ? "→" + backupLabel : ""));
        b.setName("signal.port." + port);
        b.putClientProperty("signal.physicalPort",SignalChainColors.physicalPort(controllers,port));
        b.setPreferredSize(new Dimension(42, 30));
        b.setMargin(new java.awt.Insets(1, 1, 1, 1));
        b.setFont(b.getFont().deriveFont(10f));
        b.setFocusable(false);

        if (Objects.equals(activePort, port)) {
            b.setBackground(Palette.ACCENT);
            b.setForeground(java.awt.Color.BLACK);
        } else if (main != null) {
            b.setBackground(SignalChainColors.color(main, controllers));
            b.setForeground(java.awt.Color.BLACK);
        } else if (directBackup != null) {
            b.setBackground(SignalChainColors.color(directBackup, controllers));
            b.setForeground(Palette.TEXT);
        } else if (reservedFor != null) {
            // Приглушённый (не полный) цвет "хозяина" — этот порт сам НЕ активен, а
            // только ждёт подхвата на случай отказа основного, полноценный яркий цвет
            // выглядел бы так же "занято", как у реально прописанного порта (см. Task #74).
            b.setBackground(dim(SignalChainColors.color(reservedFor, controllers)));
            b.setForeground(Palette.TEXT);
        } else if (controllerReserved) {
            b.setBackground(Palette.BORDER);
            b.setForeground(Palette.MUTED);
        }
        b.setEnabled(!controllerReserved);
        b.setToolTipText(UiText.get("stageWiring", "port.tip", localPort, port,
                (main != null ? UiText.get("stageWiring", "port.chain",
                        com.vjstb.ledscheme.service.ChainLinks.countsText(model.getCurrentScene(), main.getCabinetInstanceIds())) : UiText.get("stageWiring", "port.noChain")),
                (backupLink != null ? UiText.get("stageWiring", "port.backup", backupLabel) : ""),
                (reservedFor != null ? UiText.get("stageWiring", "port.reservedFor", reservedFor.getPortNumber()) : ""),
                (controllerReserved ? UiText.get("stageWiring", "port.controllerReserved") : "")));
        b.setBorder(reservedFor != null || backupLink != null || directBackup != null || controllerReserved
                ? BorderFactory.createLineBorder(Color.ORANGE, 2)
                : BorderFactory.createLineBorder(Palette.BORDER, 1));

        b.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    listener.onDirectBackupRequested(port);
                } else if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    listener.onPortBackupLinkRequested(port);
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    listener.onPortSelected(port);
                }
            }
        });
        return b;
    }

    /** Приглушённая версия цвета — блендинг к фону панели вполовину (см. Task #74:
     *  бэкап-порты должны визуально отличаться от активных, а не быть такими же яркими). */
    private static Color dim(Color c) {
        return new Color(
                (c.getRed() + Palette.PANEL.getRed()) / 2,
                (c.getGreen() + Palette.PANEL.getGreen()) / 2,
                (c.getBlue() + Palette.PANEL.getBlue()) / 2);
    }
}
