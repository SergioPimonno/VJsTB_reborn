package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.graphimport.GraphMlReader;
import com.vjstb.ledscheme.service.graphimport.ImportedGraph;
import com.vjstb.ledscheme.service.graphimport.NameMatcher;
import com.vjstb.ledscheme.service.graphimport.SchemaGraphImport;
import com.vjstb.ledscheme.service.graphimport.SchemaGraphImport.Action;
import com.vjstb.ledscheme.service.graphimport.SchemaGraphImport.NodePlan;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Импорт схемы из yEd {@code .graphml} на новый лист общей схемы (запрос 2026-10-25): выбор файла, затем таблица
 * «блок файла → чем заменить»: оборудование библиотеки (подобрано по названию, показаны ещё варианты и оценка
 * совпадения), пустой блок с тем же названием или «не переносить»; картинки экранов пользователь сопоставляет с
 * экранами проекта сам. После импорта — отчёт (что подобрано приблизительно, чего нет в библиотеке, какие связи без
 * гнёзд). Логика — в {@link SchemaGraphImport}, здесь только окно.
 */
public final class SchemaGraphImportDialog extends JDialog {

    private static File lastDirectory;

    /** Один пункт выпадающего списка строки таблицы. */
    private static final class Option {
        final Action action;
        final EquipmentPreset preset;
        final double score;
        final boolean confirmed;
        final Screen screen;
        final String text;

        Option(Action action, EquipmentPreset preset, double score, boolean confirmed, Screen screen, String text) {
            this.action = action;
            this.preset = preset;
            this.score = score;
            this.confirmed = confirmed;
            this.screen = screen;
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private record Row(NodePlan plan, JComboBox<Option> combo) {
    }

    private final AppModel model;
    private final SchemaMode mode;
    private final ImportedGraph graph;
    private final List<Row> rows = new ArrayList<>();
    private final JTextField sheetName = new JTextField(28);
    private boolean imported;
    private final boolean showReport;

    /** Спрашивает файл и показывает окно импорта; ничего не делает, если пользователь отказался. */
    public static void run(Component owner, AppModel model, SchemaMode mode,
            com.vjstb.ledscheme.settings.SettingsManager settings) {
        if (model.getCurrentScene() == null) {
            JOptionPane.showMessageDialog(owner, UiText.get("blockDiagram", "scene.choose"), UiText.get("blockDiagram", "import.title"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser(lastDirectory);
        fc.setDialogTitle(UiText.get("blockDiagram", "import.yed"));
        fc.setFileFilter(new FileNameExtensionFilter(UiText.get("blockDiagram", "import.filter"), "graphml"));
        if (fc.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = fc.getSelectedFile();
        lastDirectory = file.getParentFile();
        ImportedGraph graph;
        try {
            graph = GraphMlReader.read(file.toPath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(owner, ex.getMessage(), UiText.get("blockDiagram", "import.readError"),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (graph.nodes().isEmpty()) {
            JOptionPane.showMessageDialog(owner, UiText.get("blockDiagram", "import.empty"), UiText.get("blockDiagram", "import.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        new SchemaGraphImportDialog(owner, model, mode, graph, settings, true).setVisible(true);
    }

    /** Окно для тестов: без показа отчёта (он модальный). */
    static SchemaGraphImportDialog create(Component owner, AppModel model, SchemaMode mode, ImportedGraph graph,
            com.vjstb.ledscheme.settings.SettingsManager settings) {
        return new SchemaGraphImportDialog(owner, model, mode, graph, settings, false);
    }

    private final com.vjstb.ledscheme.settings.SettingsManager settings;

    private SchemaGraphImportDialog(Component owner, AppModel model, SchemaMode mode, ImportedGraph graph,
            com.vjstb.ledscheme.settings.SettingsManager settings, boolean showReport) {
        super(owner == null ? null : SwingUtilities.getWindowAncestor(owner), UiText.get("blockDiagram", "import.file", graph.name()), ModalityType.APPLICATION_MODAL);
        this.showReport = showReport;
        this.settings = settings;
        this.model = model;
        this.mode = mode;
        this.graph = graph;

        List<EquipmentPreset> library = model.getEquipmentPresets();
        List<NodePlan> plans = SchemaGraphImport.propose(graph, mode, library);
        Scene scene = model.getCurrentScene();
        long images = plans.stream().filter(p -> p.node().kind() == ImportedGraph.Kind.IMAGE).count();

        JLabel info = new JLabel(UiText.get("blockDiagram", "import.summary", escape(graph.name()), plans.size(), images,
                graph.edges().size(),
                (mode == SchemaMode.POWER ? UiText.get("blockDiagram", "import.power") : UiText.get("blockDiagram", "import.signal"))));
        info.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));

        JPanel grid = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int y = 0;
        c.gridy = y++;
        c.gridx = 0;
        grid.add(bold(UiText.get("blockDiagram", "import.source")), c);
        c.gridx = 1;
        grid.add(bold(UiText.get("blockDiagram", "import.target")), c);
        for (NodePlan plan : plans) {
            JComboBox<Option> combo = buildCombo(plan, scene);
            rows.add(new Row(plan, combo));
            c.gridy = y++;
            c.gridx = 0;
            c.fill = GridBagConstraints.NONE;
            c.weightx = 0;
            boolean image = plan.node().kind() == ImportedGraph.Kind.IMAGE;
            String text = image ? UiText.get("blockDiagram", "import.picture",
                    (plan.node().label().isBlank() ? "" : " «" + plan.node().label() + "»"))
                    : plan.node().label();
            JLabel lbl = new JLabel(text.isBlank() ? UiText.get("blockDiagram", "import.unnamed") : text);
            lbl.setToolTipText(image ? UiText.get("blockDiagram", "import.screenHint") : null);
            grid.add(lbl, c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            grid.add(combo, c);
            if (!image) {
                c.gridx = 2;
                c.fill = GridBagConstraints.NONE;
                c.weightx = 0;
                JButton other = new JButton("");
                other.setToolTipText(UiText.get("blockDiagram", "import.pickEquipment"));
                other.addActionListener(e -> chooseFromLibrary(combo, library));
                grid.add(other, c);
            }
        }
        // одинаковые блоки файла (восемь «Socapex->6x16A») выбираются один раз: выбор в одной строке переносится на
        // остальные строки с той же подписью
        for (Row r : rows) {
            if (r.plan().node().kind() != ImportedGraph.Kind.IMAGE) {
                r.combo().addActionListener(e -> propagate(r));
            }
        }
        JScrollPane scroll = new JScrollPane(grid);
        scroll.setPreferredSize(new Dimension(760, 420));
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        sheetName.setText(UiText.get("blockDiagram", "import.sheetDefault", graph.name()));
        JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        nameRow.add(new JLabel(UiText.get("blockDiagram", "import.sheetName")));
        nameRow.add(sheetName);

        JButton ok = new JButton(UiText.get("blockDiagram", "import.run"));
        ok.addActionListener(e -> doImport(plans));
        JButton cancel = new JButton(UiText.get("blockDiagram", "cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(ok);
        buttons.add(cancel);
        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.add(nameRow, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        root.add(info, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(ok);
        pack();
        setLocationRelativeTo(owner);
    }

    private boolean propagating;

    /** Переносит выбор строки {@code source} на строки с той же подписью блока. */
    private void propagate(Row source) {
        if (propagating) {
            return;
        }
        Option chosen = (Option) source.combo().getSelectedItem();
        if (chosen == null) {
            return;
        }
        propagating = true;
        try {
            String label = source.plan().node().label();
            for (Row other : rows) {
                if (other == source || other.plan().node().kind() == ImportedGraph.Kind.IMAGE
                        || !other.plan().node().label().equals(label)) {
                    continue;
                }
                JComboBox<Option> combo = other.combo();
                Option match = null;
                for (int i = 0; i < combo.getItemCount(); i++) {
                    Option o = combo.getItemAt(i);
                    if (o.action == chosen.action && (chosen.action != Action.PRESET || o.preset == chosen.preset)) {
                        match = o;
                        break;
                    }
                }
                if (match == null && chosen.action == Action.PRESET) {
                    match = new Option(Action.PRESET, chosen.preset, chosen.score, chosen.confirmed, null, chosen.text);
                    combo.insertItemAt(match, 0);
                }
                if (match != null) {
                    combo.setSelectedItem(match);
                }
            }
        } finally {
            propagating = false;
        }
    }

    private static JLabel bold(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD));
        return l;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Пункты строки: у оборудования — кандидаты библиотеки, пустой блок, пропуск; у картинки — пропуск и экраны. */
    private JComboBox<Option> buildCombo(NodePlan plan, Scene scene) {
        JComboBox<Option> combo = new JComboBox<>();
        if (plan.node().kind() == ImportedGraph.Kind.IMAGE) {
            Option skip = new Option(Action.SKIP, null, 0, false, null, UiText.get("blockDiagram", "import.skip"));
            combo.addItem(skip);
            Option sameName = null;
            for (Screen s : scene.getScreens()) {
                Option o = new Option(Action.SCREEN, null, 0, false, s, UiText.get("blockDiagram", "import.screen", s.getName()));
                combo.addItem(o);
                if (sameName == null && s.getName() != null && s.getName().trim().equalsIgnoreCase(plan.node().label().trim())) {
                    sameName = o;
                }
            }
            // экрана ещё нет в проекте — картинку можно перенести пустым блоком с её подписью (схему потом можно
            // привязать к экранам вручную: пункт «Изменить тип/экран» блока)
            Option stub = null;
            if (!plan.node().label().isBlank()) {
                stub = new Option(Action.STUB, null, 0, false, null, UiText.get("blockDiagram", "import.stub", plan.node().label()));
                combo.addItem(stub);
            }
            // название экрана совпало с подписью картинки — подставляем его; в проекте вообще нет экранов — пустой блок
            combo.setSelectedItem(sameName != null ? sameName : scene.getScreens().isEmpty() && stub != null ? stub : skip);
            return combo;
        }
        Option selected = null;
        for (NameMatcher.Candidate cand : plan.candidates()) {
            Option o = new Option(Action.PRESET, cand.preset(), cand.score(), false, null,
                    cand.preset().getName() + " — " + cand.reason().label() + ", " + Math.round(cand.score() * 100) + "%");
            combo.addItem(o);
            if (plan.action() == Action.PRESET && plan.preset() == cand.preset()) {
                selected = o;
            }
        }
        Option stub = new Option(Action.STUB, null, 0, false, null,
                UiText.get("blockDiagram", "import.stub",
                        (plan.node().label().isBlank() ? UiText.get("blockDiagram", "import.block") : plan.node().label())));
        combo.addItem(stub);
        combo.addItem(new Option(Action.SKIP, null, 0, false, null, UiText.get("blockDiagram", "import.skip")));
        combo.setSelectedItem(selected != null ? selected : stub);
        return combo;
    }

    /** «…»: любой пресет библиотеки этого режима; выбранный добавляется в список строки и выбирается. */
    private void chooseFromLibrary(JComboBox<Option> combo, List<EquipmentPreset> library) {
        List<EquipmentPreset> all = new ArrayList<>();
        for (EquipmentPreset p : library) {
            if (p.getMode() == mode && p.getName() != null && !p.getName().isBlank()) {
                all.add(p);
            }
        }
        all.sort(Comparator.comparing(p -> p.getName().toLowerCase(java.util.Locale.ROOT)));
        if (all.isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("blockDiagram", "import.noEquipment"), UiText.get("blockDiagram", "library"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] items = all.stream().map(p -> new Object() {
            @Override
            public String toString() {
                return p.getName() + " (" + p.getCategory().getLabel() + ")";
            }
        }).toArray();
        Object pick = JOptionPane.showInputDialog(this, UiText.get("blockDiagram", "import.libraryEquipment"), UiText.get("blockDiagram", "import.chooseEquipment"),
                JOptionPane.PLAIN_MESSAGE, null, items, items[0]);
        if (pick == null) {
            return;
        }
        EquipmentPreset chosen = all.get(java.util.Arrays.asList(items).indexOf(pick));
        Option o = new Option(Action.PRESET, chosen, 1.0, true, null, UiText.get("blockDiagram", "import.manual", chosen.getName()));
        combo.insertItemAt(o, 0);
        combo.setSelectedItem(o);
    }

    private void doImport(List<NodePlan> plans) {
        for (Row r : rows) {
            Option o = (Option) r.combo().getSelectedItem();
            if (o == null) {
                continue;
            }
            switch (o.action) {
                case PRESET -> r.plan().usePreset(o.preset, o.score, o.confirmed);
                case STUB -> r.plan().useStub();
                case SCREEN -> r.plan().useScreen(o.screen);
                default -> r.plan().skip();
            }
        }
        if (plans.stream().allMatch(p -> p.action() == Action.SKIP)) {
            JOptionPane.showMessageDialog(this, UiText.get("blockDiagram", "import.noSelection"), UiText.get("blockDiagram", "import.title"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        SchemaGraphImport.Result result;
        try {
            // подгонка блоков — тем же способом, что кнопка «Подогнать блоки» (по настройкам отображения групп гнёзд)
            SchemaCanvasPanel canvas = new SchemaCanvasPanel(model, mode, settings);
            result = SchemaGraphImport.apply(model, mode, sheetName.getText(), graph, plans,
                    nodes -> canvas.fitNodesToContent(nodes));
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, UiText.get("blockDiagram", "import.error", ex.getMessage()), UiText.get("blockDiagram", "error"),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        imported = true;
        dispose();
        if (showReport) {
            showReport(result);
        }
    }

    private void showReport(SchemaGraphImport.Result r) {
        StringBuilder sb = new StringBuilder();
        sb.append(UiText.get("blockDiagram", "import.created", r.sheetName()));
        sb.append(UiText.get("blockDiagram", "import.blocks", r.nodes(), r.screens(), r.stubs()));
        sb.append(UiText.get("blockDiagram", "import.connections", r.edges(), r.edgesWithPorts()));
        if (r.edgesDropped() > 0) {
            sb.append(UiText.get("blockDiagram", "import.dropped", r.edgesDropped()));
        }
        if (!r.notes().isEmpty()) {
            sb.append(UiText.get("blockDiagram", "import.notes"));
            for (String n : r.notes()) {
                sb.append(" • ").append(n).append('\n');
            }
        }
        sb.append(UiText.get("blockDiagram", "import.undo"));
        JTextArea area = new JTextArea(sb.toString(), 16, 64);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(getOwner(), new JScrollPane(area), UiText.get("blockDiagram", "import.title"), JOptionPane.INFORMATION_MESSAGE);
    }

    /** Для тестов: выполнен ли импорт. */
    boolean imported() {
        return imported;
    }

    int rowCountForTest() {
        return rows.size();
    }

    /** Для тестов: пункты выпадающего списка строки {@code row} (подписи). */
    List<String> optionsForTest(int row) {
        List<String> out = new ArrayList<>();
        JComboBox<Option> combo = rows.get(row).combo();
        for (int i = 0; i < combo.getItemCount(); i++) {
            out.add(combo.getItemAt(i).toString());
        }
        return out;
    }

    String selectedForTest(int row) {
        return String.valueOf(rows.get(row).combo().getSelectedItem());
    }

    String labelOfRowForTest(int row) {
        return rows.get(row).plan().node().label();
    }

    boolean isImageRowForTest(int row) {
        return rows.get(row).plan().node().kind() == ImportedGraph.Kind.IMAGE;
    }

    void chooseForTest(int row, String startsWith) {
        JComboBox<Option> combo = rows.get(row).combo();
        for (int i = 0; i < combo.getItemCount(); i++) {
            if (combo.getItemAt(i).toString().startsWith(startsWith)) {
                combo.setSelectedIndex(i);
                return;
            }
        }
        throw new IllegalArgumentException(startsWith + " not in " + optionsForTest(row));
    }

    void importForTest() {
        doImport(rows.stream().map(Row::plan).toList());
    }
}
