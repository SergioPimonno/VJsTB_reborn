package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.schemalayout.ThruResolver;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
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
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/**
 * Разъёмы питания оборудования (щиты, дистрибьюторы и т.п. в схеме ПИТАНИЯ):
 * плоский список «тип разъёма (PowerCon/CEE/Schuko…) + направление + количество».
 * В отличие от {@link CardsConfigDialog} (видеокарты медиасерверов/контроллеров)
 * тут нет группировки по картам — силовое оборудование не имеет сменных карт,
 * достаточно просто перечислить разъёмы ввода/вывода. Работает и с узлом схемы,
 * и с пресетом библиотеки — через {@link PowerConnectorsHost}.
 */
public class PowerConnectorsConfigDialog extends JDialog {

    /** Абстракция над источником разъёмов — узел схемы или пресет библиотеки.
     *  getLoadDeratingPercent/setLoadDeratingPercent (Task #86/#87) значимы только
     *  для узла схемы (запас — свойство конкретного силового блока, не пресета
     *  библиотеки) — у пресета остаются заглушками по умолчанию. */
    public interface PowerConnectorsHost {
        List<CardPort> getConnectors();
        CardPort addConnector(String connectorType, PortDirection direction, int count, int phaseCount,
                               Double breakerAmps);
        /** Правит уже существующий разъём НА МЕСТЕ (сохраняя id) — иначе провод схемы,
         *  уже подключённый к нему, потерял бы соединение при remove+add. */
        void updateConnector(String portId, String connectorType, PortDirection direction, int count,
                              int phaseCount, Double breakerAmps);
        void removeConnector(String portId);
        default Double getLoadDeratingPercent() {
            return null;
        }
        default void setLoadDeratingPercent(Double percent) {
        }
        default boolean supportsDerating() {
            return false;
        }
        /** Запас (%) по умолчанию для ЭТОГО конкретного узла (зависит от типа узла —
         *  см. PowerCalc.defaultDeratingPercentFor), пока явно не переопределён. */
        default double defaultDeratingPercent() {
            return com.vjstb.ledscheme.service.PowerCalc.defaultDeratingPercent();
        }
    }

    public static PowerConnectorsHost forNode(AppModel model, SchemaNode node) {
        return new PowerConnectorsHost() {
            @Override
            public List<CardPort> getConnectors() {
                return node.getPowerConnectors();
            }

            @Override
            public CardPort addConnector(String connectorType, PortDirection direction, int count, int phaseCount,
                                          Double breakerAmps) {
                return model.addPowerConnectorToNode(node, connectorType, direction, count, phaseCount, breakerAmps);
            }

            @Override
            public void updateConnector(String portId, String connectorType, PortDirection direction, int count,
                                         int phaseCount, Double breakerAmps) {
                model.updatePowerConnectorOnNode(node, portId, connectorType, direction, count, phaseCount,
                        breakerAmps);
            }

            @Override
            public void removeConnector(String portId) {
                model.removePowerConnectorFromNode(node, portId);
            }

            @Override
            public Double getLoadDeratingPercent() {
                return node.getLoadDeratingPercent();
            }

            @Override
            public void setLoadDeratingPercent(Double percent) {
                model.setSchemaNodeLoadDeratingPercent(node, percent);
            }

            @Override
            public boolean supportsDerating() {
                return true;
            }

            @Override
            public double defaultDeratingPercent() {
                return com.vjstb.ledscheme.service.PowerCalc.defaultDeratingPercentFor(node.getType());
            }
        };
    }

    public static PowerConnectorsHost forPreset(AppModel model, EquipmentPreset preset) {
        return new PowerConnectorsHost() {
            @Override
            public List<CardPort> getConnectors() {
                return preset.getPowerConnectors();
            }

            @Override
            public CardPort addConnector(String connectorType, PortDirection direction, int count, int phaseCount,
                                          Double breakerAmps) {
                return model.addPowerConnectorToPreset(preset, connectorType, direction, count, phaseCount,
                        breakerAmps);
            }

            @Override
            public void updateConnector(String portId, String connectorType, PortDirection direction, int count,
                                         int phaseCount, Double breakerAmps) {
                model.updatePowerConnectorOnPreset(preset, portId, connectorType, direction, count, phaseCount,
                        breakerAmps);
            }

            @Override
            public void removeConnector(String portId) {
                model.removePowerConnectorFromPreset(preset, portId);
            }
        };
    }

    private final PowerConnectorsHost host;
    private final DefaultListModel<CardPort> listModel = new DefaultListModel<>();
    private final JList<CardPort> list = new JList<>(listModel);
    private final JLabel totalsLabel = new JLabel();

    private final JComboBox<String> connectorCombo = new JComboBox<>();
    private final JComboBox<PortDirection> directionCombo = CardsConfigDialog.directionPicker();
    private final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 64, 1));
    /** Сколько фаз реально разведено на добавляемой группе разъёмов (Task #80) —
     *  физически имеет смысл только 1 или 3 (однофазный/трёхфазный разъём), поэтому
     *  вместо произвольного спиннера — выпадающий список из этих двух вариантов и
     *  «Иное…» для редкого случая (запрашивает число отдельным диалогом). */
    private final JComboBox<String> phaseCombo = new JComboBox<>(new String[]{"1", "3", UiText.get("stageDetails", "connectors.other")});
    private int customPhaseCount = 2;
    private boolean suppressPhaseComboEvents;
    /** Номинал автомата, А — если ниже номинала самого разъёма (Task #86); пусто —
     *  берётся номинал разъёма как есть. */
    private final javax.swing.JTextField breakerField = new javax.swing.JTextField();
    /** Три состояния транзита (docs/schema-ports-rework/PLAN.md, задача T5.1) —
     *  роль здесь НЕ редактируется (в схеме питания роль всегда {@code POWER},
     *  см. class-javadoc PortRoleResolver §"Питание"), только транзит: "авто"
     *  (угадывается по составу ВСЕГО списка разъёмов узла — у силового оборудования
     *  нет карт, см. {@link ThruResolver} class-javadoc), "да"/"нет" — явно. */
    private final JComboBox<Boolean> thruCombo = new JComboBox<>(new Boolean[]{null, Boolean.TRUE, Boolean.FALSE});
    private javax.swing.JTextField deratingField;
    private final AppModel model;
    /** id разъёма, редактируемого сейчас (см. editSelected/addOrSaveConnector) —
     *  null означает обычный режим «добавить новый». */
    private String editingPortId;
    private JButton addOrSaveButton;
    private JButton editButton;

    public PowerConnectorsConfigDialog(Window owner, String title, PowerConnectorsHost host, AppModel model) {
        this(owner, title, host, model, false);
    }

    /** {@code readOnly} — см. аналогичный параметр {@link CardsConfigDialog} (то же
     *  для общих/расшаренных пресетов: просмотр списка разъёмов без права его менять). */
    public PowerConnectorsConfigDialog(Window owner, String title, PowerConnectorsHost host, AppModel model,
                                        boolean readOnly) {
        super(owner, UiText.get("stageDetails", "connectors.title", title,
                (readOnly ? UiText.get("stageDetails", "readOnly") : "")),
                ModalityType.APPLICATION_MODAL);
        this.host = host;
        this.model = model;
        // Каталог "Тип разъёма" (см. AppModel.getPowerConnectorPresets, Библиотеки →
        // «Разъёмы питания») — раньше был жёстко зашитым списком без возможности
        // редактирования (баг-репорт 2026-09-30). Кабели пользовательской библиотеки
        // (см. AppModel.cableTypesForMode) — добавляются следом, чтобы сохранённый
        // ранее кастомный переходник (например «CEE 32A → 6×PowerCon») сразу
        // предлагался при заведении нового разъёма распределения.
        java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>();
        if (model != null) {
            for (com.vjstb.ledscheme.model.PowerConnectorPreset p : model.getPowerConnectorPresets()) {
                types.add(p.getName());
            }
            for (com.vjstb.ledscheme.model.CableType c : model.cableTypesForMode(com.vjstb.ledscheme.model.SchemaMode.POWER)) {
                types.add(c.getLabel());
            }
        }
        connectorCombo.setModel(new javax.swing.DefaultComboBoxModel<>(types.toArray(new String[0])));
        connectorCombo.setEditable(true);
        thruCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                setText(value == null ? libraryText("auto") : Boolean.TRUE.equals(value) ? libraryText("yes") : libraryText("no"));
                return this;
            }
        });

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                if (value instanceof CardPort p) {
                    StringBuilder sb = new StringBuilder("<html>");
                    sb.append(p.getCount()).append("× ").append(escape(p.getConnectorType())).append(" (")
                            .append(CardsConfigDialog.directionLabel(p.getDirection()).toLowerCase(UiText.locale())).append(')');
                    if (p.getPhaseCount() > 1) {
                        sb.append(", ").append(p.getPhaseCount()).append(UiText.get("stageDetails", "connectors.phases"));
                    }
                    if (p.getBreakerAmps() != null) {
                        sb.append(UiText.get("stageDetails", "connectors.breaker")).append(UiKit.fmt(p.getBreakerAmps())).append(UiText.get("blockDiagram", "unit.amp"));
                    }
                    // Транзит имеет смысл только для OUT (см. ThruResolver class-javadoc) —
                    // для IN/IN_OUT не показываем вовсе, а не бессмысленное "нет".
                    if (p.getDirection() == PortDirection.OUT) {
                        boolean thru = ThruResolver.isThru(p, host.getConnectors(), null);
                        if (p.getThru() != null) {
                            sb.append(UiText.get("stageDetails", "cards.thru")).append(thru ? UiText.get("stageDetails", "yes") : UiText.get("stageDetails", "no"));
                        } else {
                            sb.append(UiText.get("stageDetails", "cards.autoThru")).append(thru ? UiText.get("stageDetails", "yes") : UiText.get("stageDetails", "no")).append(UiText.get("stageDetails", "cards.auto"));
                        }
                    }
                    sb.append("</html>");
                    setText(sb.toString());
                }
                return this;
            }
        });
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setPreferredSize(new Dimension(380, 140));
        content.add(listScroll, BorderLayout.NORTH);

        JPanel mid = new JPanel();
        mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));

        phaseCombo.addActionListener(e -> onPhaseComboChanged());

        JPanel form = new JPanel(new GridLayout(0, 2, 6, 4));
        form.setBorder(BorderFactory.createTitledBorder(libraryText("addConnector")));
        form.add(new JLabel(libraryText("connectorType")));
        form.add(connectorCombo);
        form.add(new JLabel(libraryText("direction")));
        form.add(directionCombo);
        form.add(new JLabel(libraryText("quantity")));
        form.add(countSpinner);
        MathFields.enableExpressions(countSpinner);
        form.add(new JLabel(libraryText("wiredPhases")));
        form.add(phaseCombo);
        form.add(new JLabel(libraryText("circuitBreakerRatingAOptional")));
        form.add(breakerField);
        form.add(new JLabel(libraryText("passThrough")));
        form.add(thruCombo);
        mid.add(form);

        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        addOrSaveButton = new JButton(libraryText("addConnector2"));
        addOrSaveButton.addActionListener(e -> addOrSaveConnector());
        addRow.add(addOrSaveButton);
        editButton = new JButton(libraryText("editSelectedConnector"));
        editButton.addActionListener(e -> toggleEditSelected());
        addRow.add(editButton);
        mid.add(Box.createVerticalStrut(4));
        mid.add(addRow);

        if (host.supportsDerating()) {
            mid.add(Box.createVerticalStrut(8));
            JPanel deratingRow = new JPanel(new BorderLayout(6, 0));
            deratingRow.setBorder(BorderFactory.createTitledBorder(libraryText("loadMarginForThisBlock")));
            deratingField = new javax.swing.JTextField();
            Double d = host.getLoadDeratingPercent();
            deratingField.setText(d != null ? UiKit.fmt(d) : "");
            JButton applyDerating = new JButton(libraryText("apply"));
            applyDerating.addActionListener(e -> applyDerating());
            deratingRow.add(new JLabel(UiText.get("stageDetails", "connectors.margin", UiKit.fmt(host.defaultDeratingPercent()))),
                    BorderLayout.WEST);
            deratingRow.add(deratingField, BorderLayout.CENTER);
            deratingRow.add(applyDerating, BorderLayout.EAST);
            mid.add(deratingRow);
        }
        content.add(mid, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        totalsLabel.setForeground(Palette.MUTED);
        bottom.add(totalsLabel, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton remove = new JButton(libraryText("removeSelectedConnector"));
        remove.addActionListener(e -> removeSelected());
        UiKit.bindDeleteKey(list, this::removeSelected);
        JButton close = new JButton(libraryText("close"));
        close.addActionListener(e -> dispose());
        btns.add(remove);
        btns.add(close);
        bottom.add(btns, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);

        setContentPane(content);
        if (readOnly) {
            connectorCombo.setEnabled(false);
            directionCombo.setEnabled(false);
            countSpinner.setEnabled(false);
            phaseCombo.setEnabled(false);
            breakerField.setEnabled(false);
            thruCombo.setEnabled(false);
            addOrSaveButton.setEnabled(false);
            editButton.setEnabled(false);
            remove.setEnabled(false);
            if (deratingField != null) {
                deratingField.setEnabled(false);
            }
        }
        refresh();
        pack();
        setLocationRelativeTo(owner);
    }

    private void onPhaseComboChanged() {
        if (suppressPhaseComboEvents) {
            return;
        }
        if (UiText.get("stageDetails", "connectors.other").equals(phaseCombo.getSelectedItem())) {
            String input = JOptionPane.showInputDialog(this, libraryText("numberOfPhases"), customPhaseCount);
            if (input == null) {
                // Отмена — возвращаем предыдущий выбор, а не оставляем "Иное…" без числа.
                setPhaseCountField(customPhaseCount == 1 || customPhaseCount == 3 ? customPhaseCount : 1);
                return;
            }
            try {
                int n = Integer.parseInt(input.trim());
                if (n < 1) {
                    throw new NumberFormatException();
                }
                customPhaseCount = n;
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, libraryText("enterAWholeNumberOfPhasesAt"),
                        libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
                setPhaseCountField(1);
            }
        }
    }

    private int selectedPhaseCount() {
        Object sel = phaseCombo.getSelectedItem();
        if ("1".equals(sel)) {
            return 1;
        }
        if ("3".equals(sel)) {
            return 3;
        }
        return customPhaseCount;
    }

    private void setPhaseCountField(int phases) {
        suppressPhaseComboEvents = true;
        try {
            if (phases == 1) {
                phaseCombo.setSelectedItem("1");
            } else if (phases == 3) {
                phaseCombo.setSelectedItem("3");
            } else {
                customPhaseCount = phases;
                phaseCombo.setSelectedItem(UiText.get("stageDetails", "connectors.other"));
            }
        } finally {
            suppressPhaseComboEvents = false;
        }
    }

    /** ЛКМ по кнопке «Редактировать…»: первый клик загружает выбранный разъём в
     *  форму и переключает форму/кнопки в режим редактирования; повторный клик по
     *  той же (теперь «Отменить…») кнопке отменяет редактирование без сохранения. */
    private void toggleEditSelected() {
        if (editingPortId != null) {
            cancelEdit();
            return;
        }
        CardPort sel = list.getSelectedValue();
        if (sel == null) {
            JOptionPane.showMessageDialog(this, libraryText("selectAConnectorInTheListAbove"),
                    libraryText("edit"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        editingPortId = sel.getId();
        connectorCombo.getEditor().setItem(sel.getConnectorType());
        directionCombo.setSelectedItem(sel.getDirection());
        countSpinner.setValue(sel.getCount());
        setPhaseCountField(sel.getPhaseCount());
        breakerField.setText(sel.getBreakerAmps() != null ? UiKit.fmt(sel.getBreakerAmps()) : "");
        thruCombo.setSelectedItem(sel.getThru());
        addOrSaveButton.setText(libraryText("saveChanges"));
        editButton.setText(libraryText("cancelEditing"));
    }

    private void cancelEdit() {
        editingPortId = null;
        connectorCombo.getEditor().setItem("");
        breakerField.setText("");
        thruCombo.setSelectedItem(null);
        addOrSaveButton.setText(libraryText("addConnector2"));
        editButton.setText(libraryText("editSelectedConnector"));
    }

    private void addOrSaveConnector() {
        String connector = String.valueOf(connectorCombo.getEditor().getItem()).trim();
        if (connector.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("specifyAConnectorType"), libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        String breakerText = breakerField.getText().trim().replace(',', '.');
        Double breakerAmps = null;
        if (!breakerText.isEmpty()) {
            try {
                breakerAmps = Double.parseDouble(breakerText);
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, libraryText("enterABreakerRatingInAmpsOr"),
                        libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
                return;
            }
        }
        PortDirection dir = (PortDirection) directionCombo.getSelectedItem();
        int count = (Integer) countSpinner.getValue();
        int phases = selectedPhaseCount();
        Boolean thru = (Boolean) thruCombo.getSelectedItem();
        if (editingPortId != null) {
            String portId = editingPortId;
            // AppModel в задаче T5.1 (docs/schema-ports-rework/PLAN.md) — "горячий"
            // файл (правит параллельный агент этапов 2-4 схемы, PLAN.md §0 правило
            // 10), а updatePowerConnectorOnNode/Preset ещё не принимают транзит
            // параметром. port — ЖИВАЯ ссылка на объект из host.getConnectors() (не
            // копия), поэтому мутируем поле НАПРЯМУЮ здесь же, одним действием
            // редактирования вместе с остальными полями формы, и полагаемся на
            // host.updateConnector() ниже, чтобы получить обычные pushUndo()/
            // changed() (сохранение на диск + уведомление слушателей) — как и для
            // остальных полей этой формы. Когда AppModel перестанет быть "горячим" —
            // стоит добавить туда параметр thru и убрать этот обход.
            CardPort port = findConnectorById(portId);
            if (port != null) {
                port.setThru(thru);
            }
            try {
                host.updateConnector(portId, connector, dir, count, phases, breakerAmps);
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), libraryText("error"), JOptionPane.ERROR_MESSAGE);
                return;
            }
            cancelEdit();
        } else {
            CardPort created = host.addConnector(connector, dir, count, phases, breakerAmps);
            created.setThru(thru);
            // addConnector() уже сохранил разъём БЕЗ транзита (changed() внутри
            // сработал раньше, чем мы успели проставить поле) — "трогаем" тот же
            // разъём ещё раз теми же значениями остальных полей, чтобы получить
            // второй changed()/persist() и гарантированно сохранить thru на диск
            // (см. комментарий выше про то же самое в ветке редактирования); лишняя
            // запись в истории отмены — известный побочный эффект этого обхода.
            host.updateConnector(created.getId(), connector, dir, count, phases, breakerAmps);
            breakerField.setText("");
            thruCombo.setSelectedItem(null);
        }
        refresh();
    }

    private CardPort findConnectorById(String portId) {
        for (CardPort p : host.getConnectors()) {
            if (p.getId().equals(portId)) {
                return p;
            }
        }
        return null;
    }

    private void applyDerating() {
        String text = deratingField.getText().trim().replace(',', '.');
        if (text.isEmpty()) {
            host.setLoadDeratingPercent(null);
            return;
        }
        try {
            host.setLoadDeratingPercent(Double.parseDouble(text));
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, libraryText("enterAPercentageOrLeaveBlankTo"), libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
        }
    }

    private void removeSelected() {
        CardPort sel = list.getSelectedValue();
        if (sel != null) {
            host.removeConnector(sel.getId());
            refresh();
        }
    }

    private void refresh() {
        listModel.clear();
        int totalIn = 0, totalOut = 0;
        for (CardPort p : host.getConnectors()) {
            listModel.addElement(p);
            if (p.getDirection() != PortDirection.OUT) {
                totalIn += p.getCount();
            }
            if (p.getDirection() != PortDirection.IN) {
                totalOut += p.getCount();
            }
        }
        totalsLabel.setText(UiText.get("stageDetails", "connectors.totals", totalIn, totalOut, host.getConnectors().size()));
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
