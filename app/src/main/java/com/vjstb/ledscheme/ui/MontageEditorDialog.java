package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.MontageDocument;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Free page composition for installers. A drag edits a detached block and commits once on release. */
public final class MontageEditorDialog extends JFrame {
    private final AppModel model;
    private final SettingsManager settings;
    private final String sceneId;
    private MontageDocument document;
    private Page copiedPage;
    private Block copiedBlock;
    private String pageId, blockId;
    private boolean filling, committing, closed;
    private long generation;
    private MontageSources sources;
    private final DefaultListModel<String> pageNames = new DefaultListModel<>(), blockNames = new DefaultListModel<>();
    private final JList<String> pages = new JList<>(pageNames), blocks = new JList<>(blockNames);
    private final Canvas canvas = new Canvas();
    private final JScrollPane sheetScroll = new JScrollPane(canvas);
    private static final double SCREEN_PIXELS_PER_MM = 96d / 25.4;
    private final JSpinner zoom = new JSpinner(new SpinnerNumberModel(100, 10, 400, 10));
    private boolean fitPage = true, updatingZoom;
    private final JLabel status = new JLabel(" ");
    private final JTextField pageTitle = new JTextField();
    private final JComboBox<Paper> paper = new JComboBox<>(Paper.values());
    private final JCheckBox landscape = new JCheckBox("Альбомная");
    private final JCheckBox showStamps = new JCheckBox(MontageSources.text("montage.stamp.all"));
    private final JButton duplicateBlock = button("Копия", this::copyBlock);
    private final JButton removeBlock = button("Удалить", this::deleteBlock);
    private final JButton transfer = button("Перенести на лист", this::transferBlock);
    private final JTextArea text = new JTextArea(5, 18);
    private final JLabel captionLabel = new JLabel("Подпись");
    private final JPanel schemaOptions = new JPanel(new GridLayout(0, 1, 0, 4));
    private final JComboBox<MontageSources.Choice> source = new JComboBox<>();
    private final JComboBox<String> appearance = new JComboBox<>(new String[]{"Как в редакторе схемы", "Печатное оформление"});
    private final JCheckBox legend = new JCheckBox("Пояснения под схемой");
    private final JCheckBox wiring = new JCheckBox("Расключение экранов");
    private final JButton fitImage = button("Вписать в поля листа", this::fitSelectedImage);
    private final JButton reload = button("Обновить схемы", this::reloadSources);
    private boolean refreshingSources;
    private final CardLayout contentLayout = new CardLayout();
    private final JPanel contentCards = new JPanel(contentLayout);
    private final DefaultTableModel stampFields = new DefaultTableModel(new Object[]{"Поле", "Значение"}, 0);
    private final JTable stampTable = new JTable(stampFields);
    private final JSpinner x = number(0, 0, 420), y = number(0, 0, 420), width = number(100, 5, 420), height = number(35, 5, 420), font = number(12, 6, 96);
    private final JCheckBox bold = new JCheckBox("Жирный"), reverse = new JCheckBox("Обратная стрелка"), rising = new JCheckBox("Стрелка снизу вверх");
    private final JTextField color = new JTextField("#172b4d");
    private final JButton colorPick = button("Палитра", this::chooseColor);
    private final JButton captionReset = button("Подпись под изображением", () -> { if (block() != null) edit(d -> { block().captionX = null; block().captionY = null; canvas.captionSelected = false; }); });
    private final JButton stampCorner = button("В правый нижний угол", () -> { if (block() != null && block().kind == Kind.STAMP) edit(d -> block().placeAtBottomRight(page())); });
    private final javax.swing.Timer renderDelay;
    private final AppModel.Listener listener = this::modelChanged;
    private SwingWorker<MontagePdfWriter.Preview, Void> previewWorker;
    private boolean pendingRender;

    public static void showWindow(Window owner, AppModel model, SettingsManager settings) {
        if (model.getCurrentScene() == null) {
            JOptionPane.showMessageDialog(owner, "Выберите сцену"); return;
        }
        new MontageEditorDialog(owner, model, settings).setVisible(true);
    }

    public MontageEditorDialog(Window owner, AppModel model, SettingsManager settings) {
        super("ТЗ на монтаж");
        if (owner != null) setIconImages(owner.getIconImages());
        this.model = model; this.settings = settings; sceneId = model.getCurrentScene().getId();
        if (model.getCurrentScene().getMontageDocument() == null)
            model.setMontageDocument(MontageDocument.fromScene(model.getCurrentScene()));
        document = model.getCurrentScene().getMontageDocument().copy();
        document.showStamps(document.stampsVisible(), model.getCurrentScene().getName());
        if (!document.pages.isEmpty()) pageId = document.pages.get(0).id;
        sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        renderDelay = new javax.swing.Timer(160, e -> render()); renderDelay.setRepeats(false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        JPanel top = new JPanel(new GridLayout(0, 1, 0, 3));
        JPanel pageBar = flow();
        pageBar.add(button("Новый лист", () -> edit(d -> { Page p = d.newPage(model.getCurrentScene().getName()); p.title = "Монтаж"; d.pages.add(p); pageId = p.id; blockId = null; })));
        pageBar.add(button("Копия листа", this::copyPage));
        pageBar.add(button("Удалить лист", this::deletePage));
        pageBar.add(button("Отменить", model::undo));
        pageBar.add(button("Экспорт PDF", this::exportPdf));
        pageBar.add(button("Параметры новых листов", this::pageDefaults));
        JButton margins = button("Поля листа", this::editMargins);
        margins.setName("montage.margins");
        margins.setToolTipText("Отступы, заголовок и номер листа. Можно применить ко всему ТЗ.");
        pageBar.add(margins);
        top.add(pageBar);
        JPanel pageSettings = flow(); pageSettings.setName("montage.pageSettings");
        pageTitle.setColumns(22); pageTitle.setName("montage.pageTitle"); paper.setName("montage.paper"); landscape.setName("montage.landscape");
        pageSettings.add(new JLabel("Лист:")); pageSettings.add(pageTitle); pageSettings.add(paper); pageSettings.add(landscape);
        pageSettings.add(button("Применить страницу", this::applyPage));
        showStamps.setName("montage.stampAll");
        showStamps.setToolTipText(MontageSources.text("montage.stamp.hint"));
        showStamps.addActionListener(e -> toggleStamps());
        pageSettings.add(showStamps);
        top.add(pageSettings);
        JPanel addBar = flow(); addBar.add(new JLabel("Добавить:"));
        addBar.add(button("Текст", () -> add(Kind.TEXT))); addBar.add(button("Пометка", () -> add(Kind.NOTE)));
        addBar.add(button("Изображение / PDF", this::importImage));
        addBar.add(button("Схема из проекта", this::addSource));
        addBar.add(button("Стрелка", () -> add(Kind.ARROW))); addBar.add(button("Рамка", () -> add(Kind.FRAME)));
        top.add(addBar); add(top, BorderLayout.NORTH);
        JPanel nav = new JPanel(new BorderLayout(4, 4)); nav.setPreferredSize(new Dimension(230, 650));
        JPanel pageList = new JPanel(new BorderLayout()); pageList.add(new JLabel("Листы"), BorderLayout.NORTH); pageList.add(new JScrollPane(pages));
        JPanel pageTools = new JPanel(new GridLayout(0, 1, 3, 3)); pageTools.setName("montage.pageTools");
        JPanel arrows = new JPanel(new GridLayout(1, 2, 4, 0));
        arrows.add(button("Лист ↑", () -> movePage(-1))); arrows.add(button("Лист ↓", () -> movePage(1))); pageTools.add(arrows);
        pageTools.add(button("Переименовать", this::renamePage));
        reload.setName("montage.refresh");
        reload.setToolTipText("Заново прочитать связанные схемы из проекта, сохранив расположение блоков ТЗ");
        pageTools.add(reload);
        pageList.add(pageTools, BorderLayout.SOUTH);
        pages.setName("montage.pages"); pages.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pages.setToolTipText("Перетаскивание и Ctrl+↑/↓ — порядок листов. Ctrl+C/V — копировать/вставить, Ctrl+D — дубликат, Delete — удалить.");
        UiKit.enableListReorder(pages, this::reorderPage);
        bindOn(pages, "control UP", "pageUp", () -> movePage(-1)); bindOn(pages, "control DOWN", "pageDown", () -> movePage(1));
        bindOn(pages, "control C", "copyPage", () -> { if (page() != null) { copiedPage = page().copy(); copiedBlock = null; status.setText("Лист скопирован"); } });
        bindOn(pages, "control V", "paste", this::pasteClipboard);
        bindOn(pages, "control D", "duplicatePage", this::copyPage);
        bindOn(pages, "DELETE", "deletePage", this::deletePage);
        JPopupMenu pageMenu = new JPopupMenu();
        JMenuItem rename = new JMenuItem("Переименовать"), delete = new JMenuItem("Удалить");
        rename.addActionListener(e -> renamePage()); delete.addActionListener(e -> deletePage()); pageMenu.add(rename); pageMenu.add(delete);
        pages.addMouseListener(new MouseAdapter() {
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int i = pages.locationToIndex(e.getPoint());
                if (i < 0 || !pages.getCellBounds(i, i).contains(e.getPoint())) return;
                pages.setSelectedIndex(i); pageMenu.show(pages, e.getX(), e.getY());
            }
            public void mousePressed(MouseEvent e) { popup(e); }
            public void mouseReleased(MouseEvent e) { popup(e); }
        });
        JPanel blockList = new JPanel(new BorderLayout()); blockList.add(new JLabel("Блоки · сверху — задний план"), BorderLayout.NORTH); blockList.add(new JScrollPane(blocks));
        blocks.setName("montage.blocks");
        blocks.setToolTipText("Ctrl+C — копировать блок, Ctrl+V — вставить на выбранный лист, Ctrl+D — дубликат.");
        JPanel blockBar = new JPanel(new GridLayout(0, 2, 4, 4)); blockBar.add(button("Ниже", () -> moveBlock(-1))); blockBar.add(button("Выше", () -> moveBlock(1)));
        blockBar.add(duplicateBlock); blockBar.add(removeBlock);
        blockBar.add(button("Копировать", this::copyBlockToClipboard)); blockBar.add(button("Вставить", this::pasteClipboard));
        for (JComponent target : new JComponent[]{blocks, canvas}) {
            bindOn(target, "control C", "copyBlock", this::copyBlockToClipboard);
            bindOn(target, "control V", "paste", this::pasteClipboard);
            bindOn(target, "control D", "duplicateBlock", this::copyBlock);
            bindOn(target, "DELETE", "deleteBlock", this::deleteBlock);
        }
        blockList.add(blockBar, BorderLayout.SOUTH);
        JSplitPane lists = new JSplitPane(JSplitPane.VERTICAL_SPLIT, pageList, blockList); lists.setResizeWeight(.45); nav.add(lists);
        sheetScroll.setName("montage.sheetScroll");
        sheetScroll.getVerticalScrollBar().setUnitIncrement(32); sheetScroll.getHorizontalScrollBar().setUnitIncrement(32);
        JPanel sheet = new JPanel(new BorderLayout()); sheet.add(viewTools(), BorderLayout.NORTH); sheet.add(sheetScroll);
        sheetScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { updateFit(); }
        });
        sheetScroll.setWheelScrollingEnabled(false);
        sheetScroll.addMouseWheelListener(e -> {
            if (e.isControlDown()) {
                Point point = SwingUtilities.convertPoint(sheetScroll, e.getPoint(), canvas);
                setZoom(canvas.scale / SCREEN_PIXELS_PER_MM * Math.pow(1.15, -e.getPreciseWheelRotation()), point);
            } else {
                JScrollBar bar = e.isShiftDown() ? sheetScroll.getHorizontalScrollBar() : sheetScroll.getVerticalScrollBar();
                bar.setValue(bar.getValue() + e.getUnitsToScroll() * bar.getUnitIncrement());
            }
            e.consume();
        });
        JSplitPane left = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, nav, sheet); left.setResizeWeight(0); left.setDividerLocation(240);
        JScrollPane inspectorScroll = new JScrollPane(inspector());
        inspectorScroll.setPreferredSize(new Dimension(315, 650));
        inspectorScroll.setMinimumSize(new Dimension(260, 100));
        inspectorScroll.getVerticalScrollBar().setUnitIncrement(24);
        JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, inspectorScroll); all.setResizeWeight(1); all.setDividerLocation(1050);
        add(all); status.setBorder(BorderFactory.createEmptyBorder(3, 10, 5, 10)); add(status, BorderLayout.SOUTH);
        pages.addListSelectionListener(e -> { if (!filling && !e.getValueIsAdjusting() && pages.getSelectedIndex() >= 0) {
            pageId = document.pages.get(pages.getSelectedIndex()).id; blockId = null; canvas.captionSelected = false;
            sheetScroll.getViewport().setViewPosition(new Point()); refreshBlocks();
        }});
        blocks.addListSelectionListener(e -> { if (!filling && !e.getValueIsAdjusting() && page() != null) {
            int i = blocks.getSelectedIndex(); blockId = i < 0 ? null : page().blocks.get(i).id; canvas.captionSelected = false; fillInspector(); canvas.repaint();
        }});
        bind("control Z", "undo", model::undo);
        bind("F11", "maximize", this::toggleMaximized);
        bind("ESCAPE", "deselect", () -> { blockId = null; canvas.captionSelected = false; refresh(); });
        for (String key : new String[]{"LEFT", "RIGHT", "UP", "DOWN"}) {
            canvas.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
            canvas.getActionMap().put(key, new AbstractAction() { public void actionPerformed(ActionEvent e) { nudge(key); } });
        }
        canvas.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"), "delete");
        canvas.getActionMap().put("delete", new AbstractAction() { public void actionPerformed(ActionEvent e) { deleteBlock(); } });
        model.addListener(listener); setSize(1400, 900); setMinimumSize(new Dimension(1050, 680)); setLocationRelativeTo(owner);
        refresh();
    }

    private void toggleMaximized() {
        setExtendedState((getExtendedState() & MAXIMIZED_BOTH) != 0 ? NORMAL : MAXIMIZED_BOTH);
    }
    private JPanel viewTools() {
        JPanel tools = flow(); tools.add(new JLabel("Масштаб:"));
        tools.add(button("−", () -> setZoom(canvas.scale / SCREEN_PIXELS_PER_MM / 1.25, null)));
        zoom.setName("montage.zoom"); zoom.setEditor(new JSpinner.NumberEditor(zoom, "0'%'"));
        zoom.setPreferredSize(new Dimension(86, zoom.getPreferredSize().height)); MathFields.enableExpressions(zoom);
        zoom.setToolTipText("Масштаб страницы. Ctrl + колесо мыши — приближение под указателем.");
        zoom.addChangeListener(e -> { if (!updatingZoom) setZoom(((Number) zoom.getValue()).doubleValue() / 100, null); });
        tools.add(zoom); tools.add(button("+", () -> setZoom(canvas.scale / SCREEN_PIXELS_PER_MM * 1.25, null)));
        JButton fit = button("Вписать лист", () -> { fitPage = true; updateFit(); sheetScroll.getViewport().setViewPosition(new Point()); });
        fit.setName("montage.fitPage"); tools.add(fit); return tools;
    }
    private void updateFit() {
        if (!fitPage || page() == null) { canvas.revalidate(); canvas.repaint(); return; }
        Dimension extent = sheetScroll.getViewport().getExtentSize();
        if (extent.width <= 40 || extent.height <= 40) return;
        double next = Math.min((extent.width - 40) / page().widthMm(), (extent.height - 40) / page().heightMm());
        applyViewScale(Math.max(.1 * SCREEN_PIXELS_PER_MM, next));
    }
    private void applyViewScale(double next) {
        boolean changed = Math.abs(canvas.scale - next) > .0001;
        canvas.scale = next; updatingZoom = true;
        try { zoom.setValue((int) Math.round(next / SCREEN_PIXELS_PER_MM * 100)); } finally { updatingZoom = false; }
        canvas.revalidate(); canvas.repaint(); if (changed) schedule();
    }
    private void setZoom(double factor, Point anchor) {
        if (page() == null || canvas.before != null) return;
        JViewport viewport = sheetScroll.getViewport(); Point view = viewport.getViewPosition(); Dimension extent = viewport.getExtentSize();
        if (anchor == null) anchor = new Point(view.x + extent.width / 2, view.y + extent.height / 2);
        double mx = (anchor.x - 20) / canvas.scale, my = (anchor.y - 20) / canvas.scale;
        Point offset = new Point(anchor.x - view.x, anchor.y - view.y);
        fitPage = false; applyViewScale(Math.max(.1, Math.min(4, factor)) * SCREEN_PIXELS_PER_MM);
        // Layout first, then preserve the page location under the cursor (or viewport centre).
        sheetScroll.validate();
        Dimension size = canvas.getPreferredSize();
        viewport.setViewSize(new Dimension(Math.max(size.width, extent.width), Math.max(size.height, extent.height)));
        viewport.setViewPosition(new Point(
                Math.max(0, Math.min(size.width - extent.width, (int) Math.round(20 + mx * canvas.scale - offset.x))),
                Math.max(0, Math.min(size.height - extent.height, (int) Math.round(20 + my * canvas.scale - offset.y)))));
    }

    private JPanel inspector() {
        JPanel p = new JPanel(); p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS)); p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        p.add(new JLabel("Выбранный блок"));
        source.setName("montage.schemaSource"); appearance.setName("montage.schemaStyle");
        source.setPrototypeDisplayValue(new MontageSources.Choice("Общая схема сигнала", new Block()));
        source.setToolTipText("Лист общей схемы из текущей сцены");
        appearance.setToolTipText("Цвета и вид из активного профиля или жёлтые блоки на белом фоне");
        schemaOptions.add(new JLabel("Лист схемы")); schemaOptions.add(source); schemaOptions.add(appearance);
        schemaOptions.setMaximumSize(new Dimension(Integer.MAX_VALUE, schemaOptions.getPreferredSize().height));
        wiring.setName("montage.wiring"); legend.setName("montage.legend");
        fitImage.setName("montage.fitImage");
        wiring.setToolTipText("Показать цепочки внутри блоков экранов");
        legend.setToolTipText("Пояснения к обозначениям внизу изображения");
        p.add(schemaOptions); p.add(wiring); p.add(legend); p.add(fitImage); p.add(captionLabel);
        text.setLineWrap(true); text.setWrapStyleWord(true); text.setToolTipText("Текст или подпись изображения. Enter — новая строка.");
        contentCards.add(new JScrollPane(text), "text");
        stampTable.setName("montage.stampFields"); stampTable.setRowHeight(24);
        stampTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        stampTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        stampTable.getColumnModel().getColumn(0).setPreferredWidth(85);
        stampTable.getColumnModel().getColumn(1).setPreferredWidth(140);
        JPanel stampEditor = new JPanel(new BorderLayout(3, 3));
        stampEditor.add(new JScrollPane(stampTable));
        JPanel stampButtons = flow();
        stampButtons.add(button("Строка +", () -> { finishStampCell(); stampFields.addRow(new Object[]{"", ""}); stampTable.setRowSelectionInterval(stampFields.getRowCount() - 1, stampFields.getRowCount() - 1); }));
        stampButtons.add(button("Строка −", () -> { finishStampCell(); int row = stampTable.getSelectedRow(); if (row >= 0) stampFields.removeRow(row); }));
        stampButtons.setToolTipText("Номер листа, число листов и формат добавляются автоматически.");
        stampEditor.add(stampButtons, BorderLayout.SOUTH); contentCards.add(stampEditor, "stamp");
        contentCards.setPreferredSize(new Dimension(240, 170)); p.add(contentCards);
        JPanel geometry = new JPanel(new GridLayout(0, 2, 6, 5));
        JPanel colorControl = new JPanel(new BorderLayout(4, 0)); colorControl.add(color); colorControl.add(colorPick, BorderLayout.EAST);
        color.setColumns(7); colorPick.setText("▾"); colorPick.setToolTipText("Выбрать цвет из палитры"); colorPick.getAccessibleContext().setAccessibleName("Палитра цвета");
        colorPick.setName("montage.colorPicker"); color.setToolTipText("Можно выбрать цвет в палитре или ввести #RRGGBB");
        Object[][] rows = {{"X, мм", x}, {"Y, мм", y}, {"Ширина, мм", width}, {"Высота, мм", height}, {"Шрифт, пт", font}, {"Цвет", colorControl}};
        for (Object[] row : rows) { JLabel label = new JLabel((String) row[0]); label.setLabelFor((Component) row[1]); geometry.add(label); geometry.add((Component) row[1]); }
        geometry.setMaximumSize(new Dimension(Integer.MAX_VALUE, geometry.getPreferredSize().height));
        p.add(geometry); p.add(bold); p.add(reverse); p.add(rising); p.add(button("Применить блок", this::applyBlock));
        p.add(transfer);
        stampCorner.setName("montage.stampCorner"); stampCorner.setToolTipText("Разместить основную надпись в 5 мм от нижнего и правого края листа"); p.add(stampCorner);
        p.add(captionReset);
        JLabel tip = new JLabel("<html><body style='width:230px'>Блок и его подпись можно перетаскивать отдельно. Нижний правый маркер меняет размер блока. Стрелки — шаг 1 мм. Ctrl+Z — отмена.</body></html>");
        tip.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0)); p.add(tip);
        for (Component c : p.getComponents()) if (c instanceof JComponent jc) jc.setAlignmentX(LEFT_ALIGNMENT);
        for (JSpinner s : new JSpinner[]{x, y, width, height, font}) MathFields.enableExpressions(s);
        return p;
    }
    private void bind(String key, String name, Runnable action) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getRootPane().getActionMap().put(name, new AbstractAction() { public void actionPerformed(ActionEvent e) { action.run(); } });
    }
    private static void bindOn(JComponent component, String key, String name, Runnable action) {
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), name);
        component.getActionMap().put(name, new AbstractAction() { public void actionPerformed(ActionEvent e) { action.run(); } });
    }
    private void chooseColor() {
        Color current; try { current = Color.decode(color.getText()); } catch (RuntimeException e) { current = Color.BLACK; }
        Color picked = UiKit.showColorChooser(this, "Цвет блока", current, settings, RecentColorsChooserPanel.Channel.LINES, false);
        if (picked != null) { color.setText(String.format("#%06x", picked.getRGB() & 0xffffff)); colorPick.setIcon(new ColorIcon(picked)); }
    }
    private record ColorIcon(Color ink) implements Icon {
        public int getIconWidth() { return 14; } public int getIconHeight() { return 14; }
        public void paintIcon(Component c, Graphics g, int x, int y) { g.setColor(ink); g.fillRect(x, y, 14, 14); g.setColor(c.getForeground()); g.drawRect(x, y, 13, 13); }
    }
    private static JSpinner number(double value, double min, double max) { return new JSpinner(new SpinnerNumberModel(value, min, max, 1d)); }
    private static JPanel flow() { return new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3)); }
    private static JButton button(String name, Runnable action) { JButton b = new JButton(name); b.addActionListener(e -> action.run()); return b; }
    private static String label(Kind kind) { return switch (kind) {
        case TEXT -> "Текст"; case NOTE -> "Пометка"; case IMAGE -> "Изображение"; case OVERVIEW -> "Обзор сцены";
        case SIGNAL -> "Расключение сигнала"; case POWER -> "Расключение питания"; case SCHEMA -> "Общая схема";
        case ARROW -> "Стрелка"; case FRAME -> "Рамка"; case STAMP -> "Основная надпись";
        case SCENE_PREVIEW -> "3D-превью сцены"; case SCREEN_PREVIEW -> "3D-превью экрана";
        case STRUCTURE_PREVIEW -> MontageSources.text("montage.structure.label");
        case PRERIG -> "Прериг сцены"; case JOINT_ANGLES -> "Углы стыков кабинетов";
    }; }
    private Page page() { return document.pages.stream().filter(p -> Objects.equals(p.id, pageId)).findFirst().orElse(null); }
    private Block block() { return page() == null ? null : page().blocks.stream().filter(b -> Objects.equals(b.id, blockId)).findFirst().orElse(null); }
    private void edit(Consumer<MontageDocument> change) {
        if (closed) return;
        change.accept(document); committing = true;
        try { model.setMontageDocument(document); } finally { committing = false; }
        refresh();
    }
    private void modelChanged() {
        if (committing || closed) return;
        canvas.before = null; canvas.beforeCaption = null;
        if (model.getCurrentScene() == null || !sceneId.equals(model.getCurrentScene().getId())) { dispose(); return; }
        MontageDocument saved = model.getCurrentScene().getMontageDocument();
        document = saved == null ? new MontageDocument() : saved.copy();
        document.showStamps(document.stampsVisible(), model.getCurrentScene().getName());
        sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        refresh();
    }
    private void refresh() {
        filling = true;
        showStamps.setSelected(document.stampsVisible());
        if (page() == null) pageId = document.pages.isEmpty() ? null : document.pages.get(0).id;
        pageNames.clear(); for (int i = 0; i < document.pages.size(); i++) {
            Page p = document.pages.get(i); pageNames.addElement((i + 1) + ". " + p.title); if (p.id.equals(pageId)) pages.setSelectedIndex(i);
        }
        pages.ensureIndexIsVisible(pages.getSelectedIndex());
        filling = false; refreshBlocks();
    }
    private void refreshBlocks() {
        filling = true;
        blockNames.clear();
        if (page() != null) { for (Block b : page().blocks) blockNames.addElement(label(b.kind) + (b.text.isBlank() ? "" : " · " + b.text.lines().findFirst().orElse("")));
            blocks.setSelectedIndex(page().blocks.indexOf(block())); }
        filling = false; fillInspector(); updateFit(); schedule();
    }
    private void fillInspector() {
        Page p = page();
        for (JComponent c : new JComponent[]{pageTitle, paper, landscape}) c.setEnabled(p != null);
        pageTitle.setText(p == null ? "" : p.title);
        if (p != null) { paper.setSelectedItem(p.paper); landscape.setSelected(p.landscape); }
        Block b = block();
        for (JComponent c : new JComponent[]{text, x, y, width, height, font, color, colorPick, bold, reverse, rising}) c.setEnabled(b != null);
        boolean image = b != null && b.image(), schema = image && b.kind == Kind.SCHEMA;
        schemaOptions.setVisible(schema); wiring.setVisible(schema);
        legend.setVisible(schema || image && (b.kind == Kind.SIGNAL || b.kind == Kind.POWER || b.kind == Kind.OVERVIEW));
        legend.setText(image && b.kind == Kind.OVERVIEW ? "Легенда кабинетов" : "Пояснения под схемой");
        fitImage.setVisible(image); captionLabel.setVisible(image);
        captionReset.setVisible(image && b.text != null && !b.text.isBlank());
        reverse.setVisible(b != null && b.kind == Kind.ARROW); rising.setVisible(reverse.isVisible());
        if (image) legend.setSelected(b.showLegend);
        if (schema) {
            source.removeAllItems();
            for (SchemaSheet sheet : model.getCurrentScene().getSchemaSheets()) {
                Block ref = new Block(); ref.kind = Kind.SCHEMA; ref.sheetId = sheet.getId();
                source.addItem(new MontageSources.Choice(sheet.getName(), ref));
            }
            int index = -1;
            for (int i = 0; i < source.getItemCount(); i++)
                if (Objects.equals(source.getItemAt(i).block().sheetId, b.sheetId)) index = i;
            if (index < 0) source.insertItemAt(new MontageSources.Choice("Лист удалён", b), 0);
            source.setSelectedIndex(Math.max(0, index));
            appearance.setSelectedIndex(b.printSchema ? 1 : 0); wiring.setSelected(b.showWiring);
        }
        boolean stamp = b != null && b.kind == Kind.STAMP;
        stampCorner.setVisible(stamp);
        for (JButton button : new JButton[]{duplicateBlock, removeBlock, transfer}) {
            button.setEnabled(b != null && !stamp);
            button.setToolTipText(stamp ? MontageSources.text("montage.stamp.manage") : null);
        }
        if (stampTable.isEditing()) stampTable.getCellEditor().cancelCellEditing();
        contentLayout.show(contentCards, b != null && b.kind == Kind.STAMP ? "stamp" : "text");
        if (b == null) { text.setText(""); return; }
        reverse.setEnabled(b.kind == Kind.ARROW); rising.setEnabled(b.kind == Kind.ARROW);
        if (b.kind == Kind.STAMP) {
            stampFields.setRowCount(0);
            if (b.text != null && !b.text.isEmpty()) for (String line : b.text.split("\\R", -1)) {
                String[] pair = line.split("=", 2); stampFields.addRow(new Object[]{pair[0], pair.length == 2 ? pair[1] : ""});
            }
        }
        text.setText(b.text); x.setValue(b.x); y.setValue(b.y); width.setValue(b.width); height.setValue(b.height); font.setValue(b.fontSize);
        color.setText(b.color); bold.setSelected(b.bold); reverse.setSelected(b.reverse); rising.setSelected(b.rising);
        try { colorPick.setIcon(new ColorIcon(Color.decode(b.color))); } catch (RuntimeException ignored) { colorPick.setIcon(null); }
    }
    private void toggleStamps() {
        boolean enabled = showStamps.isSelected();
        boolean editingStamp = block() != null && block().kind == Kind.STAMP;
        if (editingStamp && !commitFields()) {
            showStamps.setSelected(document.stampsVisible());
            return;
        }
        edit(d -> {
            if (editingStamp) applyFields();
            d.showStamps(enabled, model.getCurrentScene().getName());
            if (enabled && page() != null) blockId = page().stamp().id;
            else if (editingStamp) blockId = null;
            canvas.captionSelected = false;
        });
    }
    private boolean commitFields() {
        finishStampCell();
        try { for (JSpinner s : new JSpinner[]{x, y, width, height, font}) s.commitEdit(); Color.decode(color.getText()); }
        catch (Exception e) { error("Проверьте размеры и цвет в формате #RRGGBB"); return false; }
        return true;
    }
    private void applyBlock() {
        if (block() != null && commitFields()) edit(d -> applyFields());
    }
    private void applyFields() {
        Block b = block(); b.text = b.kind == Kind.STAMP ? stampText() : text.getText();
        if (b.kind == Kind.SCHEMA) {
            if (source.getSelectedItem() instanceof MontageSources.Choice choice) b.sheetId = choice.block().sheetId;
            b.showWiring = wiring.isSelected();
            b.printSchema = appearance.getSelectedIndex() == 1;
        }
        if (legend.isVisible()) b.showLegend = legend.isSelected();
        b.x = val(x); b.y = val(y); b.width = val(width); b.height = val(height);
        b.fontSize = val(font); b.color = color.getText(); b.bold = bold.isSelected();
        b.reverse = reverse.isSelected(); b.rising = rising.isSelected(); b.constrain(page());
    }
    private void finishStampCell() { if (stampTable.isEditing()) stampTable.getCellEditor().stopCellEditing(); }
    private String stampText() {
        java.util.List<String> rows = new ArrayList<>();
        for (int i = 0; i < stampFields.getRowCount(); i++)
            rows.add(Objects.toString(stampFields.getValueAt(i, 0), "").replace('=', ' ') + "=" + Objects.toString(stampFields.getValueAt(i, 1), ""));
        return String.join("\n", rows);
    }
    private static double val(JSpinner s) { return ((Number) s.getValue()).doubleValue(); }
    private void add(Kind kind) {
        if (page() == null) return;
        edit(d -> { Block b = new Block(); b.kind = kind;
            if (kind == Kind.TEXT || kind == Kind.NOTE) b.text = kind == Kind.TEXT ? "Подпись" : "Примечание";
            if (kind == Kind.ARROW) { b.width = 45; b.height = 20; }
            b.constrain(page()); page().blocks.add(b); blockId = b.id;
        });
    }
    private void addSource() {
        if (page() == null) return;
        java.util.List<Block> choices = new ArrayList<>(); java.util.List<String> names = new ArrayList<>();
        Block overview = new Block(); overview.kind = Kind.OVERVIEW; choices.add(overview); names.add("Обзор сцены и параметры");
        for (Screen s : model.getCurrentScene().getScreens()) for (Kind k : new Kind[]{Kind.POWER, Kind.SIGNAL}) {
            Block b = new Block(); b.kind = k; b.screenId = s.getId(); choices.add(b); names.add(s.getName() + " · " + label(k));
        }
        for (SchemaSheet s : model.getCurrentScene().getSchemaSheets()) { Block b = new Block(); b.kind = Kind.SCHEMA; b.sheetId = s.getId(); choices.add(b); names.add(s.getName()); }
        for (var choice : MontageSources.spatialChoices(model.getCurrentScene())) { choices.add(choice.block()); names.add(choice.name()); }
        JComboBox<String> pick = new JComboBox<>(names.toArray(String[]::new)); pick.setName("montage.sourcePicker");
        JPanel sourcePanel = new JPanel(new BorderLayout(6, 8)); sourcePanel.add(pick, BorderLayout.NORTH);
        JLabel hint = new JLabel("<html><body style='width:420px'>" + MontageSources.spatialHint(model.getCurrentScene()) + "</body></html>");
        hint.setName("montage.sourceHint"); sourcePanel.add(hint, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, sourcePanel, "Схема из проекта", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Block b = choices.get(pick.getSelectedIndex()); b.width = 175; b.height = 110;
        edit(d -> { b.constrain(page()); page().blocks.add(b); blockId = b.id; });
    }
    private void copyPage() { insertPage(page()); }
    private void insertPage(Page source) { if (source != null) edit(d -> { Page p = source.copy(); p.id = UUID.randomUUID().toString();
        p.blocks.forEach(b -> b.id = UUID.randomUUID().toString());
        p.hiddenStamps.forEach(b -> b.id = UUID.randomUUID().toString());
        d.pages.add(d.pages.indexOf(page()) + 1, p);
        d.showStamps(d.stampsVisible(), model.getCurrentScene().getName());
        pageId = p.id; blockId = null; }); }
    private void renamePage() {
        if (page() == null) return;
        String title = JOptionPane.showInputDialog(this, "Название листа", page().title);
        if (title != null && !title.equals(page().title)) edit(d -> page().title = title);
    }
    private void applyPage() {
        if (page() == null) return;
        Page size = new Page(); size.paper = (Paper) paper.getSelectedItem(); size.landscape = landscape.isSelected();
        if (!page().margins.fits(size.widthMm(), size.heightMm())) {
            error("Уменьшите поля листа для выбранного формата."); return;
        }
        edit(d -> { page().title = pageTitle.getText(); page().resize(size.paper, size.landscape); });
    }

    private void editMargins() {
        if (page() == null) return;
        Margins m = page().margins.copy();
        JPanel fields = new JPanel(new GridLayout(0, 2, 10, 6));
        String[] labels = {"Слева, мм", "Справа, мм", "Сверху, мм", "Снизу, мм"};
        double[] initial = {m.left, m.right, m.top, m.bottom};
        JSpinner[] values = new JSpinner[4];
        for (int i = 0; i < values.length; i++) {
            JSpinner input = values[i] = number(initial[i], 0, 415);
            input.setName("montage.margin." + i); MathFields.enableExpressions(input);
            JLabel label = new JLabel(labels[i]); label.setLabelFor(input);
            fields.add(label); fields.add(input);
        }
        JCheckBox header = new JCheckBox("Заголовок и линия", m.header);
        JCheckBox footer = new JCheckBox("Формат и номер слева внизу", m.footer);
        JCheckBox all = new JCheckBox("Применить ко всем листам");
        header.setName("montage.header"); footer.setName("montage.footer"); all.setName("montage.marginsAll");
        JPanel options = new JPanel(new GridLayout(0, 1, 0, 3));
        options.add(header); options.add(footer); options.add(all);
        JLabel hint = new JLabel("<html>Заголовку требуется 16 мм сверху, номеру — 8 мм снизу.<br>При включённой основной надписи номер уже есть в таблице.</html>");
        JPanel body = new JPanel(new BorderLayout(8, 10));
        body.add(fields, BorderLayout.NORTH); body.add(options); body.add(hint, BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(this, body, "Поля листа", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try { for (JSpinner input : values) input.commitEdit(); }
            catch (java.text.ParseException e) { error("Проверьте значения полей."); continue; }
            m.left = val(values[0]); m.right = val(values[1]); m.top = val(values[2]); m.bottom = val(values[3]);
            m.header = header.isSelected(); m.footer = footer.isSelected();
            var targets = all.isSelected() ? document.pages : java.util.List.of(page());
            Page invalid = targets.stream().filter(p -> !m.fits(p.widthMm(), p.heightMm())).findFirst().orElse(null);
            if (invalid != null) { error("Слишком большие поля для листа «" + invalid.title + "»."); continue; }
            edit(d -> targets.forEach(p -> p.applyMargins(m)));
            return;
        }
    }

    private void pageDefaults() {
        JComboBox<Paper> format = new JComboBox<>(Paper.values()); format.setSelectedItem(document.defaultPaper);
        JCheckBox horizontal = new JCheckBox("Альбомная", document.defaultLandscape);
        JPanel fields = flow(); fields.add(new JLabel("Формат:")); fields.add(format); fields.add(horizontal);
        if (JOptionPane.showConfirmDialog(this, fields, "Параметры новых листов", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION)
            edit(d -> { d.defaultPaper = (Paper) format.getSelectedItem(); d.defaultLandscape = horizontal.isSelected(); });
    }
    private void reorderPage(int from, int drop) {
        if (from < 0 || from >= document.pages.size() || drop < 0 || drop > document.pages.size()) return;
        int target = drop > from ? drop - 1 : drop;
        if (target != from) edit(d -> { Page p = d.pages.remove(from); d.pages.add(target, p); pageId = p.id; });
    }
    private void deletePage() { if (page() != null && JOptionPane.showConfirmDialog(this, "Удалить лист со всеми блоками?", "ТЗ на монтаж", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) edit(d -> d.pages.remove(page())); }
    private void movePage(int delta) { int i = document.pages.indexOf(page()); if (i >= 0 && i + delta >= 0 && i + delta < document.pages.size()) edit(d -> java.util.Collections.swap(d.pages, i, i + delta)); }
    private boolean independentBlock() {
        if (block() == null) return false;
        if (block().kind != Kind.STAMP) return true;
        status.setText(MontageSources.text("montage.stamp.manage"));
        return false;
    }
    private void copyBlock() { if (independentBlock()) edit(d -> { Block b = block().copy(); b.id = UUID.randomUUID().toString(); b.x += 5; b.y += 5; b.constrain(page()); page().blocks.add(b); blockId = b.id; }); }
    private void copyBlockToClipboard() {
        if (block() == null) return;
        copiedBlock = block().copy(); copiedPage = null; status.setText("Блок скопирован. Выберите лист и нажмите Ctrl+V.");
    }
    private void pasteClipboard() {
        if (copiedBlock != null && copiedBlock.kind == Kind.STAMP && !document.stampsVisible()) {
            status.setText(MontageSources.text("montage.stamp.manage"));
            return;
        }
        if (copiedBlock != null && page() != null) edit(d -> {
            Block b = copiedBlock.copy(); b.id = UUID.randomUUID().toString();
            if (b.kind == Kind.STAMP) page().blocks.remove(page().stamp());
            if (b.kind == Kind.STAMP && (b.x + b.width > page().widthMm() - 5 || b.y + b.height > page().heightMm() - 5)) b.placeAtBottomRight(page());
            else b.constrain(page());
            page().blocks.add(b); blockId = b.id; canvas.captionSelected = false;
        });
        else if (copiedPage != null) insertPage(copiedPage);
    }
    private void deleteBlock() { if (independentBlock()) edit(d -> page().blocks.remove(block())); }
    private void moveBlock(int delta) { if (block() == null) return; int i = page().blocks.indexOf(block());
        if (i + delta >= 0 && i + delta < page().blocks.size()) edit(d -> java.util.Collections.swap(page().blocks, i, i + delta)); }
    private void transferBlock() {
        if (!independentBlock() || document.pages.size() < 2) return;
        JComboBox<String> pick = new JComboBox<>(); document.pages.forEach(p -> pick.addItem(p.title));
        if (JOptionPane.showConfirmDialog(this, pick, "Перенести на лист", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        edit(d -> { Block b = block(); page().blocks.remove(b); Page target = d.pages.get(pick.getSelectedIndex()); b.constrain(target); target.blocks.add(b); pageId = target.id; });
    }
    private void nudge(String key) { if (block() != null) edit(d -> { Block b = block(); double dx = key.equals("LEFT") ? -1 : key.equals("RIGHT") ? 1 : 0;
        double dy = key.equals("UP") ? -1 : key.equals("DOWN") ? 1 : 0;
        var caption = canvas.captionBounds(b);
        if (canvas.captionSelected && caption != null) canvas.placeCaption(b, caption.x() + dx, caption.y() + dy, caption);
        else { b.x += dx; b.y += dy; b.constrain(page()); } }); }
    private void fitSelectedImage() {
        if (block() == null || !block().image() || !commitFields()) return;
        edit(d -> { applyFields(); page().fitImage(block()); });
    }

    private void importImage() {
        if (page() == null) return;
        JFileChooser chooser = new JFileChooser(); chooser.setFileFilter(new FileNameExtensionFilter("Изображения и PDF", "png", "jpg", "jpeg", "bmp", "pdf"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile(); String targetPage = pageId; status.setText("Чтение " + file.getName());
        new SwingWorker<java.util.List<Block>, Void>() {
            protected java.util.List<Block> doInBackground() throws Exception {
                java.util.List<Block> imported = new ArrayList<>();
                if (file.getName().toLowerCase().endsWith(".pdf")) try (var pdf = Loader.loadPDF(file)) {
                    PDFRenderer renderer = new PDFRenderer(pdf);
                    for (int i = 0; i < pdf.getNumberOfPages(); i++) imported.add(imageBlock(renderer.renderImageWithDPI(i, 180)));
                } else { BufferedImage image = ImageIO.read(file); if (image == null) throw new IOException("Формат изображения не поддерживается"); imported.add(imageBlock(image)); }
                return imported;
            }
            protected void done() { if (closed) return; try { var imported = get(); edit(d -> {
                Page target = d.pages.stream().filter(p -> p.id.equals(targetPage)).findFirst().orElse(null); if (target == null) return;
                for (int i = 0; i < imported.size(); i++) {
                    if (i > 0) { Page p = d.newPage(model.getCurrentScene().getName()); p.title = file.getName() + " · " + (i + 1); d.pages.add(d.pages.indexOf(target) + 1, p); target = p; }
                    Block b = imported.get(i); target.fitImage(b); target.blocks.add(b);
                }
            }); } catch (Exception e) { error(message(e)); } }
        }.execute();
    }
    private static Block imageBlock(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); ImageIO.write(image, "png", out);
        Block b = new Block(); b.kind = Kind.IMAGE; b.imageData = Base64.getEncoder().encodeToString(out.toByteArray()); return b;
    }
    private void exportPdf() {
        JFileChooser chooser = new JFileChooser(); chooser.setSelectedFile(new File("ТЗ на монтаж.pdf")); chooser.setFileFilter(new FileNameExtensionFilter("PDF", "pdf"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath(); if (!target.toString().toLowerCase().endsWith(".pdf")) target = Path.of(target + ".pdf");
        if (Files.exists(target) && JOptionPane.showConfirmDialog(this, "Заменить существующий PDF?", "Экспорт", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Path destination = target; MontageDocument copy = document.copy(); MontageSources exportSources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        status.setText("Экспорт PDF");
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception { MontagePdfWriter.write(copy, destination, exportSources::image); return null; }
            protected void done() { try { get(); status.setText("Сохранено: " + destination); } catch (Exception e) { error(message(e)); } }
        }.execute();
    }
    private void reloadSources() {
        sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        refreshingSources = true;
        schedule();
    }
    private void schedule() { generation++; renderDelay.setInitialDelay(160); renderDelay.restart(); }
    private void scheduleDrag() { generation++; if (!renderDelay.isRunning()) { renderDelay.setInitialDelay(45); renderDelay.restart(); } }
    private void render() {
        if (closed || page() == null) { canvas.image = null; canvas.repaint(); return; }
        if (previewWorker != null) { pendingRender = true; return; }
        long requested = generation; Page page = page().copy(); int number = document.pages.indexOf(page()) + 1, total = document.pages.size(); MontageSources renderer = sources;
        double density = getGraphicsConfiguration() == null ? 1 : getGraphicsConfiguration().getDefaultTransform().getScaleX();
        double previewScale = canvas.scale / MontagePdfWriter.PT * density;
        status.setText("Обновление страницы");
        previewWorker = new SwingWorker<>() {
            protected MontagePdfWriter.Preview doInBackground() throws Exception { return MontagePdfWriter.preview(page, number, total, renderer::image, previewScale); }
            protected void done() {
                previewWorker = null;
                if (closed) return;
                try { var preview = get(); if (requested == generation || canvas.before != null && page.id.equals(pageId)) {
                    canvas.image = preview.image(); canvas.imagePage = page.id; canvas.captions = preview.captions(); canvas.revalidate(); canvas.repaint();
                    status.setText(preview.problems().isEmpty() ? (refreshingSources ? "Схемы обновлены" : " ") : preview.problems().get(0));
                    refreshingSources = false;
                }} catch (Exception e) { if (requested == generation) status.setText(message(e)); }
                if (pendingRender || requested != generation) { pendingRender = false; render(); }
            }
        }; previewWorker.execute();
    }
    private static String message(Throwable e) { while (e.getCause() != null) e = e.getCause(); return e.getMessage() == null ? e.toString() : e.getMessage(); }
    private void error(String value) { status.setText(value); JOptionPane.showMessageDialog(this, value, "ТЗ на монтаж", JOptionPane.ERROR_MESSAGE); }
    @Override public void dispose() { closed = true; generation++; renderDelay.stop(); model.removeListener(listener); super.dispose(); }

    private final class Canvas extends JPanel implements Scrollable {
        BufferedImage image; String imagePage;
        java.util.Map<String, MontagePdfWriter.CaptionBounds> captions = java.util.Map.of();
        Point start; Block before; boolean resizing, captionSelected;
        MontagePdfWriter.CaptionBounds beforeCaption;
        double scale = 2;
        Canvas() {
            setName("montage.canvas"); setFocusable(true); setToolTipText("Перетащите блок или подпись. Угол — размер. Стрелки — 1 мм. Ctrl+C/V — копировать/вставить блок. Ctrl + колесо — масштаб.");
            MouseAdapter mouse = new MouseAdapter() {
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    requestFocusInWindow(); if (page() == null) return;
                    double mx = (e.getX() - 20) / scale, my = (e.getY() - 20) / scale;
                    Block selected = block();
                    resizing = !captionSelected && selected != null && Math.abs(mx - selected.x - selected.width) * scale < 12 && Math.abs(my - selected.y - selected.height) * scale < 12;
                    if (!resizing) { blockId = null; captionSelected = false; for (int i = page().blocks.size() - 1; i >= 0; i--) { Block b = page().blocks.get(i);
                        var cb = captionBounds(b);
                        if (cb != null && cb.contains(mx, my)) { blockId = b.id; captionSelected = true; break; }
                        if (hit(b, mx, my)) { blockId = b.id; break; } } }
                    if (block() != null) {
                        before = block().copy(); start = e.getPoint(); beforeCaption = captionSelected ? captionBounds(block()) : null;
                    }
                    filling = true; blocks.setSelectedIndex(page().blocks.indexOf(block())); filling = false; fillInspector(); repaint();
                }
                public void mouseDragged(MouseEvent e) {
                    if (before == null || block() == null) return;
                    Block b = block(); double dx = (e.getX() - start.x) / scale, dy = (e.getY() - start.y) / scale;
                    if (captionSelected && beforeCaption != null) placeCaption(b, beforeCaption.x() + dx, beforeCaption.y() + dy, beforeCaption);
                    else if (resizing) { b.width = before.width + dx; b.height = before.height + dy; }
                    else { b.x = before.x + dx; b.y = before.y + dy; }
                    b.constrain(page()); scheduleDrag(); repaint();
                }
                public void mouseReleased(MouseEvent e) {
                    if (before != null && block() != null) {
                        Block b = block(); boolean changed = b.x != before.x || b.y != before.y || b.width != before.width || b.height != before.height
                                || !Objects.equals(b.captionX, before.captionX) || !Objects.equals(b.captionY, before.captionY);
                        before = null; beforeCaption = null; if (changed) edit(d -> {}); else repaint();
                    }
                }
            }; addMouseListener(mouse); addMouseMotionListener(mouse);
        }
        private MontagePdfWriter.CaptionBounds captionBounds(Block b) {
            if (!Objects.equals(pageId, imagePage) || !b.image() || b.text == null || b.text.isBlank()) return null;
            var cached = captions.get(b.id); if (cached == null) return null;
            double cx = b.x + (b.captionX == null ? 0 : b.captionX), cy = b.y + (b.captionY == null ? b.height - cached.height() : b.captionY);
            Margins m = page().margins;
            cx = Math.max(m.left, Math.min(page().widthMm() - m.right - cached.width(), cx));
            cy = Math.max(m.contentTop(), Math.min(page().heightMm() - m.contentBottom() - cached.height(), cy));
            return new MontagePdfWriter.CaptionBounds(cx, cy, cached.width(), cached.height());
        }
        private void placeCaption(Block b, double px, double py, MontagePdfWriter.CaptionBounds box) {
            Margins m = page().margins;
            b.captionX = Math.max(m.left, Math.min(page().widthMm() - m.right - box.width(), px)) - b.x;
            b.captionY = Math.max(m.contentTop(), Math.min(page().heightMm() - m.contentBottom() - box.height(), py)) - b.y;
        }
        private boolean hit(Block b, double mx, double my) {
            double tolerance = 6 / scale;
            if (b.kind == Kind.ARROW)
                return java.awt.geom.Line2D.ptSegDist(b.x, b.rising ? b.y + b.height : b.y,
                        b.x + b.width, b.rising ? b.y : b.y + b.height, mx, my) <= tolerance;
            if (mx < b.x - tolerance || mx > b.x + b.width + tolerance || my < b.y - tolerance || my > b.y + b.height + tolerance) return false;
            return b.kind != Kind.FRAME || Math.min(Math.min(Math.abs(mx - b.x), Math.abs(mx - b.x - b.width)),
                    Math.min(Math.abs(my - b.y), Math.abs(my - b.y - b.height))) <= tolerance;
        }
        @Override public Dimension getPreferredSize() { return page() == null ? new Dimension(600, 500)
                : new Dimension((int) Math.ceil(page().widthMm() * scale) + 40, (int) Math.ceil(page().heightMm() * scale) + 40); }
        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(700, 600); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 32; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(32, (orientation == SwingConstants.HORIZONTAL ? visible.width : visible.height) - 32);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return getParent() instanceof JViewport v && getPreferredSize().width <= v.getWidth(); }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent() instanceof JViewport v && getPreferredSize().height <= v.getHeight(); }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics); if (page() == null) return;
            Graphics2D g = (Graphics2D) graphics.create();
            int pw = (int) Math.round(page().widthMm() * scale), ph = (int) Math.round(page().heightMm() * scale);
            g.setColor(Color.WHITE); g.fillRect(20, 20, pw, ph);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (image != null && pageId.equals(imagePage)) g.drawImage(image, 20, 20, pw, ph, null);
            Block b = block();
            if (b != null) {
                // Never stretch a crop of the composed page: it contains unrelated blocks beneath frames.
                // Coalesced PDF previews keep the entire composition correct during a gesture.
                Color selection = UIManager.getColor("Component.focusColor"); g.setColor(selection == null ? Color.BLUE : selection); g.setStroke(new BasicStroke(2));
                var caption = captionBounds(b);
                if (captionSelected && caption != null) {
                    g.drawRect(20 + (int) (caption.x() * scale), 20 + (int) (caption.y() * scale), (int) (caption.width() * scale), (int) (caption.height() * scale));
                } else {
                    int bx = 20 + (int) (b.x * scale), by = 20 + (int) (b.y * scale), bw = (int) (b.width * scale), bh = (int) (b.height * scale);
                    g.drawRect(bx, by, bw, bh); g.fillRect(bx + bw - 5, by + bh - 5, 10, 10);
                    if (caption != null) { g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 3}, 0));
                        g.drawRect(20 + (int) (caption.x() * scale), 20 + (int) (caption.y() * scale), (int) (caption.width() * scale), (int) (caption.height() * scale)); }
                }
            }
            g.dispose();
        }
    }
}
