package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.InterfaceRole;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.schemalayout.PortRoleResolver;
import com.vjstb.ledscheme.service.schemalayout.ThruResolver;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/**
 * Комплектация карт ввода/вывода (медиасервер/видеопроцессор наподобие Barco E2,
 * PixelHue Q8, или карты видеовхода Novastar H-серии): список установленных карт
 * + добавление/удаление. Работает и с узлом общей схемы, и с пресетом библиотеки
 * оборудования — через {@link CardsHost}. Одна карта может сочетать несколько
 * групп разъёмов разного типа/направления (например 2×HDMI2.1 IN + 2×DP1.2 IN на
 * одной карте) — перед сохранением карты пользователь набирает список таких групп.
 * Суммарные IN/OUT считаются по всем картам.
 */
public class CardsConfigDialog extends JDialog {

    /** Абстракция над источником карт — узел схемы или пресет библиотеки. */
    public interface CardsHost {
        List<SchemaCard> getCards();
        void addCard(String name, List<CardPort> ports);
        /** Правит уже существующую карту НА МЕСТЕ (сохраняя id) — не удалять и
         *  добавлять заново, иначе провод схемы, подключённый к порту этой карты,
         *  потерял бы соединение (см. PowerConnectorsConfigDialog.updateConnector). */
        void updateCard(String cardId, String name, List<CardPort> ports);
        void removeCard(String cardId);

        /** Тип узла-владельца карты — нужен только для "угадывания" роли гнёзд
         *  БЕЗ явного {@link CardPort#getRole()}/{@link
         *  com.vjstb.ledscheme.model.InterfaceType#getDefaultRole()} (см.
         *  {@link PortRoleResolver#resolveForLibrary}, docs/schema-ports-rework/
         *  PLAN.md, задача T5.1): один и тот же тип интерфейса (Ethernet/Fiber)
         *  означает LED-данные на контроллере/конвертере/экране и обычную IP-сеть
         *  везде остальном. {@code null} по умолчанию — тип узла неизвестен
         *  (например, "Прочее оборудование"), эвристика тогда просто не отличает
         *  LED-данные от обычной сети, откатываясь на сетевой/видео вариант. */
        default SchemaNodeType nodeTypeOrNull() {
            return null;
        }
    }

    static JComboBox<PortDirection> directionPicker() {
        JComboBox<PortDirection> combo = new JComboBox<>(PortDirection.values());
        javax.swing.DefaultListCellRenderer renderer = new javax.swing.DefaultListCellRenderer();
        combo.setRenderer((list, value, index, selected, focus) ->
                renderer.getListCellRendererComponent(list, value == null ? "" : directionLabel(value),
                        index, selected, focus));
        return combo;
    }

    static String directionLabel(PortDirection direction) {
        return UiText.get("stageDetails", "direction." + direction.name());
    }

    public static CardsHost forNode(AppModel model, SchemaNode node) {
        return new CardsHost() {
            @Override
            public List<SchemaCard> getCards() {
                return node.getCards();
            }

            @Override
            public void addCard(String name, List<CardPort> ports) {
                model.addCardToNode(node, name, ports);
            }

            @Override
            public void updateCard(String cardId, String name, List<CardPort> ports) {
                model.updateCardOnNode(node, cardId, name, ports);
            }

            @Override
            public void removeCard(String cardId) {
                model.removeCardFromNode(node, cardId);
            }

            @Override
            public SchemaNodeType nodeTypeOrNull() {
                return node.getType();
            }
        };
    }

    public static CardsHost forPreset(AppModel model, com.vjstb.ledscheme.model.EquipmentPreset preset) {
        return new CardsHost() {
            @Override
            public List<SchemaCard> getCards() {
                return preset.getCards();
            }

            @Override
            public void addCard(String name, List<CardPort> ports) {
                model.addCardToPreset(preset, name, ports);
            }

            @Override
            public void updateCard(String cardId, String name, List<CardPort> ports) {
                model.updateCardOnPreset(preset, cardId, name, ports);
            }

            @Override
            public void removeCard(String cardId) {
                model.removeCardFromPreset(preset, cardId);
            }

            @Override
            public SchemaNodeType nodeTypeOrNull() {
                return preset.getCategory();
            }
        };
    }

    /** Сентинел «роль по умолчанию (из библиотеки/эвристика)» в комбобоксе — {@code
     *  null}, чтобы не проставлять {@link CardPort#setRole} лишний раз без нужды
     *  (см. addPendingPort/applyRoleToSelectedPending ниже). */
    private static final InterfaceRole[] ROLE_OPTIONS_WITH_DEFAULT;
    static {
        InterfaceRole[] values = InterfaceRole.values();
        ROLE_OPTIONS_WITH_DEFAULT = new InterfaceRole[values.length + 1];
        System.arraycopy(values, 0, ROLE_OPTIONS_WITH_DEFAULT, 1, values.length);
    }

    /** Три состояния транзита в комбобоксе — см. {@link CardPort#getThru()} и
     *  {@link ThruResolver}: {@code null} элемент = "авто" (угадывается по составу
     *  карты), TRUE/FALSE — явно "да"/"нет". */
    private static final Boolean[] THRU_OPTIONS = {null, Boolean.TRUE, Boolean.FALSE};

    private final CardsHost host;
    private final AppModel model;
    private final DefaultListModel<SchemaCard> listModel = new DefaultListModel<>();
    private final JList<SchemaCard> list = new JList<>(listModel);
    private final JLabel totalsLabel = new JLabel();

    private final JTextField nameField = new JTextField();
    /** To-Do v3.0, п. 14: при установке такой карты в блок её название дописывается к названию блока. */
    private final javax.swing.JCheckBox appendToNodeNameBox = new javax.swing.JCheckBox(libraryText("appendCardNameToBlockName"));
    final InterfaceTypeVersionPicker connectorPicker;
    final javax.swing.JComboBox<PortDirection> directionCombo = directionPicker();
    final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 64, 1));
    /** Роль и транзит добавляемой ПРЯМО СЕЙЧАС группы разъёмов (docs/schema-ports-
     *  rework/PLAN.md, задача T5.1) — по умолчанию "не задана"/"авто", т.е. группа
     *  наследует роль из вида интерфейса библиотеки/эвристики (см.
     *  {@link PortRoleResolver#resolveForLibrary}) и авто-угадывание транзита (см.
     *  {@link ThruResolver}), как и до появления этих полей. */
    // Пакетная видимость (не private) — только для CardsConfigDialogRoleThruTest
    // (тот же пакет, docs/schema-ports-rework/PLAN.md задача T5.1): дымовой Swing-тест
    // ведёт диалог через его реальные комбобоксы/список набора карты, как
    // PowerStagePanelChainRowClickTest ведёт реальные компоненты через dispatchEvent,
    // а не проверяет вручную вынесенную "чистую" копию логики массового назначения.
    final JComboBox<InterfaceRole> roleCombo = new JComboBox<>(ROLE_OPTIONS_WITH_DEFAULT);
    final JComboBox<Boolean> thruCombo = new JComboBox<>(THRU_OPTIONS);

    /** Группы разъёмов набираемой (ещё не сохранённой) карты. */
    final List<CardPort> pendingPorts = new ArrayList<>();
    private final DefaultListModel<CardPort> pendingModel = new DefaultListModel<>();
    final JList<CardPort> pendingList = new JList<>(pendingModel);

    /** id карты, редактируемой сейчас (см. toggleEditSelected/addCard) — null
     *  означает обычный режим «набрать и сохранить новую карту». */
    private String editingCardId;
    private JButton saveButton;
    private JButton editButton;

    public CardsConfigDialog(Window owner, AppModel model, SchemaNode node) {
        this(owner, labelOf(model, node), forNode(model, node), model);
    }

    public CardsConfigDialog(Window owner, String title, CardsHost host, AppModel model) {
        this(owner, title, host, model, false);
    }

    /** {@code readOnly} — только просмотр списка карт без права добавлять/менять/
     *  удалять (используется для карт общих/расшаренных элементов библиотеки:
     *  раньше такие элементы вообще не давали открыть этот диалог, теперь можно
     *  хотя бы посмотреть комплектацию — правка идёт через отдельную личную копию,
     *  см. LibrariesStagePanel — «Скопировать и править…»). */
    public CardsConfigDialog(Window owner, String title, CardsHost host, AppModel model, boolean readOnly) {
        super(owner, UiText.get("stageDetails", "cards.title", title, (readOnly ? UiText.get("stageDetails", "readOnly") : "")),
                ModalityType.APPLICATION_MODAL);
        this.host = host;
        this.model = model;
        this.connectorPicker = new InterfaceTypeVersionPicker(model);

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                if (value instanceof SchemaCard c) {
                    setText("<html><b>" + escape(c.getName()) + "</b> — " + escape(c.portsSummary()) + "</html>");
                }
                return this;
            }
        });
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setPreferredSize(new Dimension(420, 140));
        content.add(listScroll, BorderLayout.NORTH);

        JPanel mid = new JPanel();
        mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));

        roleCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                setText(value == null ? libraryText("defaultFromLibrary") : SettingsChoices.label((InterfaceRole) value));
                return this;
            }
        });
        thruCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                setText(value == null ? libraryText("auto") : Boolean.TRUE.equals(value) ? libraryText("yes") : libraryText("no"));
                return this;
            }
        });

        JPanel portForm = new JPanel(new GridLayout(0, 2, 6, 4));
        portForm.setBorder(BorderFactory.createTitledBorder(libraryText("addAConnectorGroupToTheCard")));
        portForm.add(new JLabel(libraryText("connector")));
        portForm.add(connectorPicker);
        portForm.add(new JLabel(libraryText("direction")));
        portForm.add(directionCombo);
        portForm.add(new JLabel(libraryText("quantity")));
        portForm.add(countSpinner);
        MathFields.enableExpressions(countSpinner);
        portForm.add(new JLabel(libraryText("role")));
        portForm.add(roleCombo);
        portForm.add(new JLabel(libraryText("passThrough")));
        portForm.add(thruCombo);
        mid.add(portForm);

        JButton addPort = new JButton(libraryText("addConnectorGroup"));
        addPort.addActionListener(e -> addPendingPort());
        mid.add(Box.createVerticalStrut(4));
        mid.add(addPort);

        // Множественное выделение — нужно для массового назначения роли/транзита
        // сразу нескольким группам (docs/schema-ports-rework/PLAN.md, задача T5.1),
        // а не по одной; "Убрать выбранную группу"/Delete ниже тоже работают по
        // всему выделению не хуже прежнего (JList сам поддерживает это в обоих режимах).
        pendingList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        pendingList.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                if (value instanceof CardPort p) {
                    setText(pendingPortLabel(p));
                }
                return this;
            }
        });
        JScrollPane pendingScroll = new JScrollPane(pendingList);
        pendingScroll.setPreferredSize(new Dimension(420, 70));
        mid.add(Box.createVerticalStrut(6));
        mid.add(pendingScroll);
        JButton removePort = new JButton(libraryText("removeSelectedGroup"));
        removePort.addActionListener(e -> removePendingPort());
        UiKit.bindDeleteKey(pendingList, this::removePendingPort);
        mid.add(Box.createVerticalStrut(4));
        mid.add(removePort);

        JButton assignRoleBtn = new JButton(libraryText("assignRoleToSelection"));
        assignRoleBtn.addActionListener(e -> showAssignRoleMenu(assignRoleBtn));
        JButton assignThruBtn = new JButton(libraryText("setPassThroughForSelection"));
        assignThruBtn.addActionListener(e -> showAssignThruMenu(assignThruBtn));
        JPanel massAssignRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        massAssignRow.add(assignRoleBtn);
        massAssignRow.add(assignThruBtn);
        mid.add(Box.createVerticalStrut(2));
        mid.add(massAssignRow);

        JPanel nameForm = new JPanel(new GridLayout(0, 2, 6, 4));
        nameForm.setBorder(BorderFactory.createTitledBorder(libraryText("cardNameAndSaveOptions")));
        nameField.putClientProperty("JTextField.placeholderText", UiText.get("stageDetails", "cards.example"));
        nameForm.add(new JLabel(libraryText("cardName")));
        nameForm.add(nameField);
        nameForm.add(new JLabel(""));
        nameForm.add(appendToNodeNameBox);
        mid.add(Box.createVerticalStrut(6));
        mid.add(nameForm);

        saveButton = new JButton(libraryText("saveCard"));
        saveButton.addActionListener(e -> addCard());
        mid.add(Box.createVerticalStrut(4));
        mid.add(saveButton);
        content.add(mid, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        totalsLabel.setForeground(Palette.MUTED);
        bottom.add(totalsLabel, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        editButton = new JButton(libraryText("editSelectedCard"));
        editButton.addActionListener(e -> toggleEditSelected());
        JButton remove = new JButton(libraryText("deleteSelectedCard"));
        remove.addActionListener(e -> removeSelected());
        UiKit.bindDeleteKey(list, this::removeSelected);
        JButton close = new JButton(libraryText("close"));
        close.addActionListener(e -> dispose());
        btns.add(editButton);
        btns.add(remove);
        btns.add(close);
        bottom.add(btns, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);

        setContentPane(content);
        if (readOnly) {
            connectorPicker.setEnabled(false);
            directionCombo.setEnabled(false);
            countSpinner.setEnabled(false);
            roleCombo.setEnabled(false);
            thruCombo.setEnabled(false);
            addPort.setEnabled(false);
            removePort.setEnabled(false);
            assignRoleBtn.setEnabled(false);
            assignThruBtn.setEnabled(false);
            nameField.setEnabled(false);
            saveButton.setEnabled(false);
            editButton.setEnabled(false);
            remove.setEnabled(false);
        }
        refresh();
        pack();
        setLocationRelativeTo(owner);
    }

    void addPendingPort() {
        String connector = connectorPicker.getValue();
        if (connector.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("specifyAConnectorType"), libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        PortDirection dir = (PortDirection) directionCombo.getSelectedItem();
        int count = (Integer) countSpinner.getValue();
        CardPort port = new CardPort(connector, dir, count);
        // null остаётся null (роль/транзит по умолчанию — из библиотеки/эвристики/
        // авто-угадывания), не подставляем какое-то значение просто потому, что
        // комбобокс сейчас на сентинеле — иначе КАЖДАЯ добавленная группа получала
        // бы "явный" thru=false вместо настоящего null (docs/schema-ports-rework/
        // PLAN.md, задача T5.1: авто-угадывание должно оставаться доступным).
        port.setRole((InterfaceRole) roleCombo.getSelectedItem());
        port.setThru((Boolean) thruCombo.getSelectedItem());
        pendingPorts.add(port);
        refreshPending();
    }

    void removePendingPort() {
        int[] indices = pendingList.getSelectedIndices();
        if (indices.length == 0) {
            return;
        }
        // В обратном порядке — иначе индексы "уезжают" после первого же remove().
        for (int i = indices.length - 1; i >= 0; i--) {
            pendingPorts.remove(indices[i]);
        }
        refreshPending();
    }

    private void refreshPending() {
        pendingModel.clear();
        for (CardPort p : pendingPorts) {
            pendingModel.addElement(p);
        }
    }

    /** Подпись строки в списке набираемой карты: явная роль/транзит — обычным
     *  шрифтом, УГАДАННые (когда {@link CardPort#getRole()}/{@link
     *  CardPort#getThru()} ещё {@code null}) — курсивом с пометкой, чтобы было видно,
     *  что это не сохранённое в библиотеке значение, а вычисленное на лету (docs/
     *  schema-ports-rework/PLAN.md, задача T5.1). Транзит имеет смысл только для
     *  OUT-групп (см. {@link ThruResolver} class-javadoc) — для IN/IN_OUT не
     *  показывается вовсе, а не выводится бессмысленное "нет". */
    String pendingPortLabel(CardPort p) {
        StringBuilder sb = new StringBuilder("<html>");
        sb.append(p.getCount()).append("× ").append(escape(p.getConnectorType()))
                .append(" (").append(directionLabel(p.getDirection()).toLowerCase(UiText.locale())).append(')');
        InterfaceRole role = PortRoleResolver.resolveForLibrary(p, host.nodeTypeOrNull(), model.getInterfaceTypes());
        if (p.getRole() != null) {
            sb.append(UiText.get("stageDetails", "cards.role")).append(SettingsChoices.label(role));
        } else {
            sb.append(UiText.get("stageDetails", "cards.inferredRole")).append(SettingsChoices.label(role)).append(UiText.get("stageDetails", "cards.inferred"));
        }
        if (p.getDirection() == PortDirection.OUT) {
            boolean thru = ThruResolver.isThru(p, pendingPorts, null);
            if (p.getThru() != null) {
                sb.append(UiText.get("stageDetails", "cards.thru")).append(thru ? UiText.get("stageDetails", "yes") : UiText.get("stageDetails", "no"));
            } else {
                sb.append(UiText.get("stageDetails", "cards.autoThru")).append(thru ? UiText.get("stageDetails", "yes") : UiText.get("stageDetails", "no")).append(UiText.get("stageDetails", "cards.auto"));
            }
        }
        sb.append("</html>");
        return sb.toString();
    }

    /** Меню массового назначения роли (docs/schema-ports-rework/PLAN.md, задача
     *  T5.1) — применяется КО ВСЕМ группам, выделенным в pendingList сейчас; пустое
     *  выделение — предупреждение вместо тихого бездействия (легко забыть выделить
     *  хоть что-то, кнопка при этом остаётся активной всегда). */
    void showAssignRoleMenu(Component invoker) {
        List<CardPort> selected = pendingList.getSelectedValuesList();
        if (selected.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("selectConnectorGroupsInTheListAbove"),
                    libraryText("assignRole"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        JMenuItem byDefault = new JMenuItem(libraryText("defaultFromLibrary"));
        byDefault.addActionListener(e -> applyRoleToSelectedPending(selected, null));
        menu.add(byDefault);
        menu.addSeparator();
        for (InterfaceRole role : InterfaceRole.values()) {
            JMenuItem item = new JMenuItem(SettingsChoices.label(role));
            item.addActionListener(e -> applyRoleToSelectedPending(selected, role));
            menu.add(item);
        }
        menu.show(invoker, 0, invoker.getHeight());
    }

    void applyRoleToSelectedPending(List<CardPort> selected, InterfaceRole role) {
        for (CardPort p : selected) {
            p.setRole(role);
        }
        refreshPending();
    }

    /** Меню массового назначения транзита — та же логика, что {@link
     *  #showAssignRoleMenu}, но всего три варианта (см. {@link #THRU_OPTIONS}). */
    void showAssignThruMenu(Component invoker) {
        List<CardPort> selected = pendingList.getSelectedValuesList();
        if (selected.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("selectConnectorGroupsInTheListAbove"),
                    libraryText("setPassThrough"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        JMenuItem auto = new JMenuItem(libraryText("auto"));
        auto.addActionListener(e -> applyThruToSelectedPending(selected, null));
        JMenuItem yes = new JMenuItem(libraryText("yes"));
        yes.addActionListener(e -> applyThruToSelectedPending(selected, Boolean.TRUE));
        JMenuItem no = new JMenuItem(libraryText("no"));
        no.addActionListener(e -> applyThruToSelectedPending(selected, Boolean.FALSE));
        menu.add(auto);
        menu.add(yes);
        menu.add(no);
        menu.show(invoker, 0, invoker.getHeight());
    }

    void applyThruToSelectedPending(List<CardPort> selected, Boolean thru) {
        for (CardPort p : selected) {
            p.setThru(thru);
        }
        refreshPending();
    }

    private void addCard() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("enterACardName"), libraryText("checkInput"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (pendingPorts.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("addAtLeastOneConnectorGroup"), libraryText("checkInput"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (editingCardId != null) {
            String cardId = editingCardId;
            try {
                SchemaCard editing = host.getCards().stream().filter(c -> c.getId().equals(cardId)).findFirst().orElse(null);
                if (editing != null) {
                    editing.setAppendToNodeName(appendToNodeNameBox.isSelected());
                }
                host.updateCard(cardId, name, new ArrayList<>(pendingPorts));
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), libraryText("error"), JOptionPane.ERROR_MESSAGE);
                return;
            }
            cancelEdit();
        } else {
            host.addCard(name, new ArrayList<>(pendingPorts));
            if (appendToNodeNameBox.isSelected() && !host.getCards().isEmpty()) {
                SchemaCard added = host.getCards().get(host.getCards().size() - 1);
                added.setAppendToNodeName(true);
                host.updateCard(added.getId(), name, new ArrayList<>(pendingPorts)); // сохранить флаг через обычный путь изменения
            }
            nameField.setText("");
            appendToNodeNameBox.setSelected(false);
        }
        pendingPorts.clear();
        refreshPending();
        refresh();
    }

    /** ЛКМ по кнопке «Редактировать…»: первый клик загружает выбранную карту (её
     *  название и группы разъёмов — КОПИЯМИ, сохраняя id каждой группы, если её не
     *  уберут из списка ниже) в форму набора карты; повторный клик по той же
     *  (теперь «Отменить…») кнопке отменяет редактирование без сохранения. */
    private void toggleEditSelected() {
        if (editingCardId != null) {
            cancelEdit();
            return;
        }
        SchemaCard sel = list.getSelectedValue();
        if (sel == null) {
            JOptionPane.showMessageDialog(this, libraryText("selectACardInTheListAbove"),
                    libraryText("edit"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        editingCardId = sel.getId();
        nameField.setText(sel.getName());
        appendToNodeNameBox.setSelected(sel.isAppendToNodeName());
        pendingPorts.clear();
        for (CardPort p : sel.getPorts()) {
            pendingPorts.add(p.copy());
        }
        refreshPending();
        saveButton.setText(libraryText("saveCardChanges"));
        editButton.setText(libraryText("cancelEditing"));
    }

    /** Открывает диалог сразу на правке карты {@code cardId} (запрос 2026-11-16: «в клиенте нельзя править созданные
     *  карточки» — функция была спрятана за кнопкой «Редактировать выбранную карту»); после копирования общего
     *  оборудования id карт могут смениться, поэтому запасной поиск — по названию. */
    public void editCard(String cardId, String cardName) {
        SchemaCard found = null;
        for (int i = 0; i < listModel.size(); i++) {
            SchemaCard c = listModel.get(i);
            if (c.getId().equals(cardId)) {
                found = c;
                break;
            }
            if (found == null && c.getName() != null && c.getName().equals(cardName)) {
                found = c;
            }
        }
        if (found == null) {
            return;
        }
        if (editingCardId != null) {
            cancelEdit();
        }
        list.setSelectedValue(found, true);
        toggleEditSelected();
    }

    private void cancelEdit() {
        editingCardId = null;
        nameField.setText("");
        appendToNodeNameBox.setSelected(false);
        pendingPorts.clear();
        refreshPending();
        saveButton.setText(libraryText("saveCard"));
        editButton.setText(libraryText("editSelectedCard"));
    }

    private void removeSelected() {
        SchemaCard sel = list.getSelectedValue();
        if (sel != null) {
            host.removeCard(sel.getId());
            refresh();
        }
    }

    private void refresh() {
        listModel.clear();
        int totalIn = 0, totalOut = 0;
        for (SchemaCard c : host.getCards()) {
            listModel.addElement(c);
            totalIn += c.totalInputs();
            totalOut += c.totalOutputs();
        }
        totalsLabel.setText(UiText.get("stageDetails", "cards.totals", totalIn, totalOut, host.getCards().size()));
    }

    private static String labelOf(AppModel model, SchemaNode node) {
        return node.getLabel() == null || node.getLabel().isEmpty() ? model.categoryDisplayLabel(node.getType()) : node.getLabel();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
