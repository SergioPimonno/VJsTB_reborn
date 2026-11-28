package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetShape;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.PowerConnectorType;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Window;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Модальный диалог добавления/редактирования типа кабинета в библиотеке. */
public class CabinetTypeDialog extends JDialog {

    private final JTextField nameField = new JTextField();
    private final JTextField widthField = new JTextField();
    private final JTextField heightField = new JTextField();
    private final JTextField depthField = new JTextField();
    private final JTextField concaveLimitField = new JTextField();
    private final JTextField convexLimitField = new JTextField();
    private final JTextField resWField = new JTextField();
    private final JTextField resHField = new JTextField();
    private final JTextField powerField = new JTextField();
    private final JTextField weightField = new JTextField();
    /** Допустимые формы этой модели кабинета — какие вообще физически существуют
     *  (сужает выбор в радиальном меню "Форма" на конкретной ячейке, см. Task #79/v1.4). */
    private final Map<CabinetShape, JCheckBox> shapeChecks = new LinkedHashMap<>();
    /** Форма по умолчанию — какая из отмеченных выше применяется новым ячейкам этого
     *  типа; список вариантов всегда ограничен отмеченными допустимыми формами. */
    private final JComboBox<CabinetShape> defaultShapeField = new JComboBox<>(CabinetShape.values());
    /** Угол непрямоугольной формы (Task #91/v1.5) — в каком углу ячейки стоит прямой
     *  угол треугольника (0°=левый нижний, далее по часовой стрелке — см.
     *  CabinetType.getRotationDeg/SchemeRenderer.trianglePolygon). Только 4 варианта
     *  осмысленны физически (шаг в четверть оборота), поэтому комбобокс, а не
     *  произвольное число. Активно, только пока среди допустимых форм есть хотя бы
     *  одна непрямоугольная — для чисто прямоугольного кабинета угол не нужен. */
    private final JComboBox<Integer> rotationField = new JComboBox<>(new Integer[]{0, 90, 180, 270});
    private final JLabel rotationLabel = new JLabel(libraryText("angleForNonrectangularShapes"));
    /** Живой предпросмотр формы+угла (Task #92/v1.5) — вместо того чтобы гадать по
     *  голому числу градусов, какой угол именно куда повернёт треугольник. */
    private final ShapePreviewPanel previewPanel = new ShapePreviewPanel();
    private JDialog previewDialog;
    private final JLabel previewLabel = new JLabel(libraryText("shapePreview"));
    private JPanel previewRow;
    private final JComboBox<PowerConnectorType> powerConnectorTypeField = new JComboBox<>(PowerConnectorType.values());
    /** Номинал разъёма (А) для типа "Другой" — для PowerCon/TRUEcon номинал фиксирован
     *  (16А, ограничение вводного кабеля, см. PowerCalc), для произвольного разъёма
     *  его нужно указать вручную, иначе расчёт нагрузки (Task #80/#81) не сможет
     *  проверить цепочки этого типа кабинета. */
    private final JTextField customConnectorAmpField = new JTextField();
    private final JLabel customConnectorAmpLabel = new JLabel(libraryText("currentRatingForOtherConnectorAUsed"));
    private final JTextField powerConnectorsField = new JTextField();
    private final JTextField signalConnectorsField = new JTextField();
    private final JComboBox<String> companyField = new JComboBox<>();
    /** Видимость в палитре (см. {@code CabinetType#isVisibleInPalette()}) —
     *  сужает выбор в радиальном/выпадающем меню типа кабинета на ячейке для
     *  больших библиотек; отмечено по умолчанию для новых типов. */
    private final JCheckBox visibleInPaletteCheck = new JCheckBox(libraryText("showInCabinetTypePalette"));

    /** См. {@code CabinetType#isExportAsStandardCabinet()} — доступна всегда (раньше была
     *  серой для прямоугольных типов, хотя влияет и на них: смесь типов одного разрешения). */
    private final JCheckBox exportAsStandardCheck = new JCheckBox(libraryText("exportToNovalctAsAStandardRectangular"));

    /** См. {@code CabinetType#isReceiverCardSeparate()}: тип — модуль без своей приёмной карты (шлейф в общую
     *  карту, питание от блока питания; docs/receiver-cards/PLAN.md, D1). */
    private final JCheckBox receiverCardSeparateCheck = new JCheckBox(libraryText("separateReceivingCardModulesShareACard"));

    private CabinetType result;
    private final AppModel model;

    public CabinetTypeDialog(Window owner, AppModel model, CabinetType existing) {
        super(owner, existing == null ? libraryText("newLedCabinet") : libraryText("editLedCabinet"), ModalityType.APPLICATION_MODAL);
        this.model = model;
        companyField.setEditable(true);
        companyField.setModel(new javax.swing.DefaultComboBoxModel<>(model.getKnownCompanies().toArray(new String[0])));

        // Форма разбита на ДВЕ отдельные GridLayout-панели (formTop/formBottom), а не
        // одну общую — GridLayout заставляет ВСЕ строки сетки иметь одинаковую
        // высоту; предпросмотр формы (previewRow, ~64px) между ними рисуется как
        // самостоятельная панель BoxLayout-секции, а не строка внутри GridLayout —
        // иначе он растягивал КАЖДУЮ строку всей формы до 64px, и диалог (14+ строк)
        // занимал весь экран (баг-репорт, Task #94/v1.5).
        JPanel formTop = new JPanel(new GridLayout(0, 2, 8, 6));
        formTop.setBorder(BorderFactory.createEmptyBorder(14, 14, 6, 14));
        formTop.add(new JLabel(libraryText("name")));
        formTop.add(nameField);
        formTop.add(new JLabel(libraryText("companyEquipmentOwner")));
        formTop.add(companyField);
        formTop.add(new JLabel(libraryText("widthMm")));
        formTop.add(widthField);
        formTop.add(new JLabel(libraryText("heightMm")));
        formTop.add(heightField);
        formTop.add(new JLabel(libraryText("depthMmOptional")));
        formTop.add(depthField);
        formTop.add(new JLabel(UiText.get("libraryForms", "cabinet.maxConcave")));
        formTop.add(concaveLimitField);
        formTop.add(new JLabel(UiText.get("libraryForms", "cabinet.maxConvex")));
        formTop.add(convexLimitField);
        for (JTextField field : new JTextField[]{concaveLimitField, convexLimitField}) {
            field.setToolTipText(UiText.get("libraryForms", "cabinet.bendLimitTip"));
        }
        formTop.add(new JLabel(libraryText("horizontalResolutionPx")));
        formTop.add(resWField);
        formTop.add(new JLabel(libraryText("verticalResolutionPx")));
        formTop.add(resHField);
        formTop.add(new JLabel(libraryText("powerW")));
        formTop.add(powerField);
        formTop.add(new JLabel(libraryText("weightKg")));
        formTop.add(weightField);
        javax.swing.DefaultListCellRenderer shapeRenderer = new javax.swing.DefaultListCellRenderer();
        defaultShapeField.setRenderer((list, value, index, selected, focus) -> shapeRenderer.getListCellRendererComponent(
                list, value == null ? "" : LibraryText.shapeLabel(value), index, selected, focus));
        javax.swing.DefaultListCellRenderer connectorRenderer = new javax.swing.DefaultListCellRenderer();
        powerConnectorTypeField.setRenderer((list, value, index, selected, focus) ->
                connectorRenderer.getListCellRendererComponent(list, value == PowerConnectorType.OTHER
                        ? UiText.get("libraryForms", "cabinet.otherConnector") : value, index, selected, focus));
        JPanel shapesPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (CabinetShape s : CabinetShape.values()) {
            JCheckBox cb = new JCheckBox(LibraryText.shapeLabel(s));
            cb.addActionListener(ev -> onShapeCheckChanged());
            shapeChecks.put(s, cb);
            shapesPanel.add(cb);
        }
        formTop.add(new JLabel(libraryText("allowedShapes")));
        formTop.add(shapesPanel);
        formTop.add(new JLabel(libraryText("defaultShape")));
        formTop.add(defaultShapeField);
        formTop.add(rotationLabel);
        formTop.add(rotationField);

        // Предпросмотр формы+угла — сразу после поля угла, но ВНЕ GridLayout (см.
        // комментарий выше). Строится ДО refreshRotationVisibility()/refreshPreview()
        // ниже — им нужна ссылка на previewRow, чтобы скрывать панель целиком для
        // чисто прямоугольных кабинетов.
        previewRow = new JPanel(new BorderLayout(10, 0));
        previewRow.setBorder(BorderFactory.createEmptyBorder(0, 14, 6, 14));
        previewRow.add(previewLabel, BorderLayout.WEST);
        JPanel previewHolder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JButton previewButton = new JButton(libraryText("shapePreview"));
        previewButton.addActionListener(e -> {
            refreshPreview();
            if (previewDialog == null) {
                previewDialog = new JDialog(this, libraryText("shapePreview"), false);
                previewDialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
                previewDialog.add(previewPanel);
                previewDialog.setSize(480, 400);
                previewDialog.setLocationRelativeTo(this);
            }
            previewDialog.setVisible(true);
            previewDialog.toFront();
        });
        previewHolder.add(previewButton);
        previewRow.add(previewHolder, BorderLayout.CENTER);

        JPanel formBottom = new JPanel(new GridLayout(0, 2, 8, 6));
        formBottom.setBorder(BorderFactory.createEmptyBorder(6, 14, 14, 14));
        formBottom.add(new JLabel(libraryText("powerConnectorType")));
        formBottom.add(powerConnectorTypeField);
        formBottom.add(customConnectorAmpLabel);
        formBottom.add(customConnectorAmpField);
        powerConnectorTypeField.addActionListener(ev -> refreshCustomConnectorAmpVisibility());
        formBottom.add(new JLabel(libraryText("powerLinesPerCabinet0BuiltIn")));
        formBottom.add(powerConnectorsField);
        formBottom.add(new JLabel(libraryText("signalLinesPerCabinet0BuiltIn")));
        formBottom.add(signalConnectorsField);
        formBottom.add(new JLabel(libraryText("paletteVisibility")));
        formBottom.add(visibleInPaletteCheck);
        formBottom.add(new JLabel(libraryText("novalctExport")));
        formBottom.add(exportAsStandardCheck);
        formBottom.add(new JLabel(libraryText("modularScreen")));
        formBottom.add(receiverCardSeparateCheck);

        CabinetType src = existing != null ? existing : new CabinetType();
        nameField.setText(src.getName());
        companyField.getEditor().setItem(src.getCompany() != null ? src.getCompany() : "");
        widthField.setText(num(src.getWidthMm()));
        heightField.setText(num(src.getHeightMm()));
        depthField.setText(src.getDepthMm() != null ? num(src.getDepthMm()) : "");
        concaveLimitField.setText(src.getMaxConcaveAngleDeg() == null ? "" : num(src.getMaxConcaveAngleDeg()));
        convexLimitField.setText(src.getMaxConvexAngleDeg() == null ? "" : num(src.getMaxConvexAngleDeg()));
        resWField.setText(String.valueOf(src.getResolutionWidth()));
        resHField.setText(String.valueOf(src.getResolutionHeight()));
        powerField.setText(num(src.getPowerConsumptionW()));
        weightField.setText(num(src.getWeightKg()));
        Set<CabinetShape> allowedShapes = src.getAllowedShapes();
        for (var entry : shapeChecks.entrySet()) {
            entry.getValue().setSelected(allowedShapes.contains(entry.getKey()));
        }
        refreshDefaultShapeOptions();
        defaultShapeField.setSelectedItem(src.getShape());
        rotationField.setSelectedItem(nearestQuarterTurn(src.getRotationDeg()));
        defaultShapeField.addActionListener(ev -> refreshPreview());
        rotationField.addActionListener(ev -> refreshPreview());
        refreshRotationVisibility();
        refreshPreview();
        powerConnectorTypeField.setSelectedItem(src.getPowerConnectorType());
        customConnectorAmpField.setText(src.getCustomConnectorAmpRating() != null
                ? num(src.getCustomConnectorAmpRating()) : "");
        refreshCustomConnectorAmpVisibility();
        powerConnectorsField.setText(String.valueOf(src.getPowerConnectorsNeeded()));
        signalConnectorsField.setText(String.valueOf(src.getSignalConnectorsNeeded()));
        visibleInPaletteCheck.setSelected(src.isVisibleInPalette());
        exportAsStandardCheck.setSelected(src.isExportAsStandardCabinet());
        receiverCardSeparateCheck.setSelected(src.isReceiverCardSeparate());
        refreshRotationVisibility();

        javax.swing.event.DocumentListener previewChanges = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { refreshPreview(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { refreshPreview(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { refreshPreview(); }
        };
        widthField.getDocument().addDocumentListener(previewChanges);
        heightField.getDocument().addDocumentListener(previewChanges);
        JButton ok = new JButton(libraryText("save"));
        ok.addActionListener(e -> onOk(existing));
        JButton cancel = new JButton(libraryText("cancel"));
        cancel.addActionListener(e -> { result = null; dispose(); });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(ok);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.add(formTop);
        content.add(previewRow);
        content.add(formBottom);
        content.add(buttons);

        setLayout(new BorderLayout());
        add(content, BorderLayout.CENTER);
        getRootPane().setDefaultButton(ok);
        pack();
        setLocationRelativeTo(owner);
    }

    /** Не даём снять последнюю галочку — хотя бы одна форма должна остаться
     *  допустимой, иначе форму по умолчанию неоткуда будет взять. */
    private void onShapeCheckChanged() {
        boolean anyChecked = shapeChecks.values().stream().anyMatch(JCheckBox::isSelected);
        if (!anyChecked) {
            shapeChecks.values().iterator().next().setSelected(true);
        }
        refreshDefaultShapeOptions();
        refreshRotationVisibility();
        refreshPreview();
    }

    /** Угол нужен, только пока среди допустимых форм есть хотя бы одна непрямоугольная —
     *  чисто прямоугольному кабинету ориентировать нечего. */
    private void refreshRotationVisibility() {
        boolean anyNonRectangle = shapeChecks.entrySet().stream()
                .anyMatch(e -> e.getValue().isSelected() && e.getKey() != CabinetShape.RECTANGLE);
        rotationLabel.setEnabled(anyNonRectangle);
        rotationField.setEnabled(anyNonRectangle);
        previewLabel.setVisible(anyNonRectangle);
        previewPanel.setVisible(anyNonRectangle);
        if (previewRow != null) {
            previewRow.setVisible(anyNonRectangle);
        }
    }

    private void refreshPreview() {
        CabinetShape shape = (CabinetShape) defaultShapeField.getSelectedItem();
        Integer rotation = (Integer) rotationField.getSelectedItem();
        previewPanel.update(shape, rotation != null ? rotation : 0, previewDimension(widthField), previewDimension(heightField));
    }

    private static double previewDimension(JTextField field) {
        try { return Math.max(1, MathExpr.eval(field.getText())); }
        catch (IllegalArgumentException ex) { return 500; }
    }

    private static int nearestQuarterTurn(double deg) {
        int q = Math.floorMod(Math.round(deg / 90.0), 4);
        return q * 90;
    }

    /** Список формы по умолчанию всегда ограничен отмеченными допустимыми формами —
     *  иначе можно было бы выбрать значением по умолчанию форму, которую сам же
     *  только что снял с допустимых. */
    private void refreshDefaultShapeOptions() {
        CabinetShape prevSelected = (CabinetShape) defaultShapeField.getSelectedItem();
        java.util.List<CabinetShape> checked = new java.util.ArrayList<>();
        for (var entry : shapeChecks.entrySet()) {
            if (entry.getValue().isSelected()) {
                checked.add(entry.getKey());
            }
        }
        defaultShapeField.setModel(new javax.swing.DefaultComboBoxModel<>(checked.toArray(new CabinetShape[0])));
        if (prevSelected != null && checked.contains(prevSelected)) {
            defaultShapeField.setSelectedItem(prevSelected);
        } else if (!checked.isEmpty()) {
            defaultShapeField.setSelectedItem(checked.get(0));
        }
    }

    /** Поле номинала актуально только для типа "Другой" — для PowerCon/TRUEcon
     *  номинал фиксирован в PowerCalc и не редактируется здесь. */
    private void refreshCustomConnectorAmpVisibility() {
        boolean isOther = powerConnectorTypeField.getSelectedItem() == PowerConnectorType.OTHER;
        customConnectorAmpLabel.setVisible(isOther);
        customConnectorAmpField.setVisible(isOther);
        customConnectorAmpField.setEnabled(isOther);
    }

    private static Double optionalBendAngle(JTextField field) {
        if (field.getText().isBlank()) return null;
        double value = MathExpr.eval(field.getText());
        if (!Double.isFinite(value) || value < 0 || value > 180)
            throw new IllegalArgumentException(UiText.get("libraryForms", "cabinet.bendLimitRange"));
        return value;
    }

    private void onOk(CabinetType existing) {
        try {
            CabinetType ct = existing != null ? existing.copy() : new CabinetType();
            String name = nameField.getText().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException(libraryText("enterACabinetName"));
            }
            ct.setName(name);
            String company = String.valueOf(companyField.getEditor().getItem()).trim();
            ct.setCompany(company.isEmpty() ? null : company);
            ct.setWidthMm(parsePositive(widthField.getText(), UiText.get("libraryForms", "cabinet.width")));
            ct.setHeightMm(parsePositive(heightField.getText(), UiText.get("libraryForms", "cabinet.height")));
            ct.setDepthMm(depthField.getText().trim().isEmpty() ? null : parsePositive(depthField.getText(), UiText.get("libraryForms", "cabinet.depth")));
            ct.setMaxConcaveAngleDeg(optionalBendAngle(concaveLimitField));
            ct.setMaxConvexAngleDeg(optionalBendAngle(convexLimitField));
            ct.setResolutionWidth((int) parsePositive(resWField.getText(), UiText.get("libraryForms", "cabinet.resolutionW")));
            ct.setResolutionHeight((int) parsePositive(resHField.getText(), UiText.get("libraryForms", "cabinet.resolutionH")));
            ct.setPowerConsumptionW(parseNonNeg(powerField.getText(), UiText.get("libraryForms", "cabinet.power")));
            ct.setWeightKg(parseNonNeg(weightField.getText(), UiText.get("libraryForms", "cabinet.weight")));
            Set<CabinetShape> allowed = new LinkedHashSet<>();
            for (var entry : shapeChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    allowed.add(entry.getKey());
                }
            }
            CabinetShape defaultShape = (CabinetShape) defaultShapeField.getSelectedItem();
            if (defaultShape == null || !allowed.contains(defaultShape)) {
                defaultShape = allowed.iterator().next();
            }
            ct.setShape(defaultShape);
            ct.setAllowedShapes(allowed);
            Integer rotation = (Integer) rotationField.getSelectedItem();
            ct.setRotationDeg(rotation != null ? rotation : 0);
            PowerConnectorType connectorType = (PowerConnectorType) powerConnectorTypeField.getSelectedItem();
            ct.setPowerConnectorType(connectorType);
            if (connectorType == PowerConnectorType.OTHER && !customConnectorAmpField.getText().trim().isEmpty()) {
                ct.setCustomConnectorAmpRating(parsePositive(customConnectorAmpField.getText(), UiText.get("libraryForms", "cabinet.rating")));
            } else {
                ct.setCustomConnectorAmpRating(null);
            }
            ct.setPowerConnectorsNeeded((int) parseNonNeg(powerConnectorsField.getText(), UiText.get("libraryForms", "cabinet.powerLines")));
            ct.setSignalConnectorsNeeded((int) parseNonNeg(signalConnectorsField.getText(), UiText.get("libraryForms", "cabinet.signalLines")));
            ct.setVisibleInPalette(visibleInPaletteCheck.isSelected());
            ct.setExportAsStandardCabinet(exportAsStandardCheck.isSelected());
            ct.setReceiverCardSeparate(receiverCardSeparateCheck.isSelected());
            if (existing != null && existing.isReceiverCardSeparate() && !ct.isReceiverCardSeparate()
                    && !confirmModuleFlagRemoval(existing)) {
                return; // остаёмся в диалоге: пользователь может вернуть флаг или отменить правку целиком
            }
            result = ct;
            dispose();
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Снятие флага «Приёмная карта отдельно» у типа, который стоит на экранах с картами и блоками питания, удалит эти
     * карты и блоки (их ячейки перестанут быть модулями) вместе со звеньями в цепочках — поэтому до сохранения
     * спрашиваем, не молча (docs/receiver-cards/PLAN.md, раздел 5). Если терять нечего — без вопроса.
     */
    private boolean confirmModuleFlagRemoval(CabinetType existing) {
        com.vjstb.ledscheme.service.ModuleIntegrity.Impact impact = model.moduleFlagRemovalImpact(existing.getId());
        if (!impact.any()) {
            return true;
        }
        int choice = JOptionPane.showConfirmDialog(this, removalMessage(impact), libraryText("clearTheModuleFlag"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
    }

    /** Текст подтверждения: «2 карты, 1 блок питания и их цепочки будут удалены» (+ сколько потеряют часть модулей). */
    static String removalMessage(com.vjstb.ledscheme.service.ModuleIntegrity.Impact impact) {
        java.util.List<String> gone = new java.util.ArrayList<>();
        if (impact.cardsRemoved() > 0) {
            gone.add(partCount(impact.cardsRemoved(), "card"));
        }
        if (impact.suppliesRemoved() > 0) {
            gone.add(partCount(impact.suppliesRemoved(), "supply"));
        }
        StringBuilder sb = new StringBuilder(UiText.get("libraryForms", "cabinet.unmark"));
        if (!gone.isEmpty()) {
            sb.append(UiText.get("libraryForms", "cabinet.removed", String.join(", ", gone)));
        }
        java.util.List<String> shrunk = new java.util.ArrayList<>();
        if (impact.cardsShrunk() > 0) {
            shrunk.add(partCount(impact.cardsShrunk(), "card"));
        }
        if (impact.suppliesShrunk() > 0) {
            shrunk.add(partCount(impact.suppliesShrunk(), "supply"));
        }
        if (!shrunk.isEmpty()) {
            sb.append(UiText.get("libraryForms", "cabinet.shrunk", String.join(", ", shrunk)));
        }
        sb.append(UiText.get("libraryForms", "cabinet.confirmUnmark"));
        return sb.toString();
    }

    private static String partCount(int n, String kind) {
        String form = UiText.en() ? (n == 1 ? "one" : "many")
                : com.vjstb.ledscheme.ui.receiver.RuPlural.of(n, "one", "few", "many");
        return UiText.get("libraryForms", "quantity." + kind + "." + form, n);
    }

    private double parsePositive(String s, String field) {
        double v = parseNonNeg(s, field);
        if (v <= 0) {
            throw new IllegalArgumentException(UiText.get("libraryForms", "cabinet.positive", field));
        }
        return v;
    }

    private double parseNonNeg(String s, String field) {
        try {
            double v = MathExpr.eval(s);
            if (v < 0) {
                throw new IllegalArgumentException(UiText.get("libraryForms", "cabinet.nonnegative", field));
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(UiText.get("libraryForms", "cabinet.number", field));
        }
    }

    private static String num(double v) {
        if (v == Math.rint(v)) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    /** Показывает диалог; возвращает заполненный тип или null при отмене. */
    public CabinetType showDialog() {
        setVisible(true);
        return result;
    }

    static Component vgap() {
        return Box.createVerticalStrut(6);
    }

    /** Небольшая живая отрисовка выбранной формы+угла (Task #92/v1.5) — тот же
     *  реальный контур, что и в схемах (SchemeRenderer.outlineCabinetShape), вместо
     *  того чтобы угадывать по голому числу градусов, куда именно повернётся
     *  прямой угол треугольника. */
    private static final class ShapePreviewPanel extends JPanel {
        private CabinetShape shape = CabinetShape.RECTANGLE;
        private int rotationDeg;
        private double widthMm = 500, heightMm = 500;

        ShapePreviewPanel() {
            setPreferredSize(new Dimension(64, 64));
            setOpaque(false);
        }

        void update(CabinetShape shape, int rotationDeg, double widthMm, double heightMm) {
            this.shape = shape != null ? shape : CabinetShape.RECTANGLE;
            this.rotationDeg = rotationDeg;
            this.widthMm = widthMm;
            this.heightMm = heightMm;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int pad = 4;
            double scale = Math.max(0, Math.min((getWidth() - pad * 2) / widthMm, (getHeight() - pad * 2) / heightMm));
            int w = (int) Math.round(widthMm * scale), h = (int) Math.round(heightMm * scale);
            int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g2.setColor(Palette.PANEL);
            g2.fillRect(x, y, w, h);
            g2.setColor(new Color(0x2f, 0x81, 0xf7).darker());
            SchemeRenderer.fillCabinetShape(g2, x, y, w, h, shape, rotationDeg);
            g2.setColor(Palette.ACCENT);
            SchemeRenderer.outlineCabinetShape(g2, x, y, w, h, shape, rotationDeg);
            g2.dispose();
        }
    }
}
