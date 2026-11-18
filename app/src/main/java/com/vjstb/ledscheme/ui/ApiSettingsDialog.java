package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.api.ApiRuntime;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.ExternalApi;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

/**
 * Окно «Внешний API» (модуль {@code external_api}, {@code docs/external-api/PLAN.md}): включить локальный API и порт,
 * выпустить/отозвать токены (значение показывается один раз), посмотреть журнал вызовов — кто и что сделал с проектом.
 * Правки самих проектов окно не делает; правки через API видны в стеке отмены с подписью «API: …».
 */
public class ApiSettingsDialog extends JDialog {

    private static ApiSettingsDialog open;

    private final ExternalApi api;
    private final JCheckBox enabledBox = new JCheckBox("Включить внешний API");
    private final JSpinner portSpin = new JSpinner(new SpinnerNumberModel(ApiSettings.DEFAULT_PORT, 1024, 65535, 1));
    private final JLabel status = new JLabel(" ");
    private final DefaultTableModel tokensModel = new DefaultTableModel(
            new Object[]{"Имя", "Права", "Создан", "Последний вызов"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable tokensTable = new JTable(tokensModel);
    private final DefaultTableModel journalModel = new DefaultTableModel(
            new Object[]{"Время", "Кто", "Операция", "Статус", "мс", "Ревизия", "Сообщение"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final Consumer<ApiRuntime.JournalEntry> journalListener =
            e -> SwingUtilities.invokeLater(this::refreshJournal);
    private List<ApiSettings.TokenRecord> shownTokens = List.of();

    /** Открыть (одно окно на приложение: повторный вызов выводит уже открытое вперёд). */
    public static void open(Window owner, ExternalApi api) {
        if (open == null || !open.isDisplayable()) {
            open = new ApiSettingsDialog(owner, api);
        }
        open.setVisible(true);
        open.toFront();
    }

    ApiSettingsDialog(Window owner, ExternalApi api) {
        super(owner, "Внешний API", ModalityType.MODELESS);
        this.api = api;
        AgentVisuals.attach(api);
        MathFields.enableExpressions(portSpin);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Доступ", buildAccessTab());
        tabs.addTab("Журнал", buildJournalTab());
        tabs.addTab("Курсоры агентов", buildCursorsTab());

        JButton close = new JButton("Закрыть");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(close);

        setLayout(new BorderLayout());
        add(tabs, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        api.runtime().addJournalListener(journalListener);

        enabledBox.setSelected(api.settings().isEnabled());
        portSpin.setValue(api.settings().port());
        refreshTokens();
        refreshJournal();
        refreshStatus();
        setPreferredSize(new Dimension(760, 520));
        pack();
        setLocationRelativeTo(owner);
    }

    @Override
    public void dispose() {
        api.runtime().removeJournalListener(journalListener);
        super.dispose();
    }

    private JPanel buildAccessTab() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel intro = new JLabel("<html><body style='width:640px'>Локальный API для ИИ-агентов, n8n и скриптов: "
                + "они читают и правят проекты этого приложения. Доступ — только с этого компьютера "
                + "(127.0.0.1) и только по токену. Каждая правка через API — отдельный шаг отмены «API: …».</body></html>");
        intro.setAlignmentX(LEFT_ALIGNMENT);
        top.add(intro);
        top.add(Box.createVerticalStrut(8));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.add(enabledBox);
        // Галочка действует сразу (2026-11-16: пользователь поставил её, не нажал «Применить» — API так и не запустился,
        // а ИИ-агент долго искал, почему порт закрыт). «Применить» нужна только для смены порта.
        enabledBox.addActionListener(e -> applyServer());
        row.add(new JLabel("Порт:"));
        portSpin.setEditor(new JSpinner.NumberEditor(portSpin, "#"));
        row.add(portSpin);
        JButton apply = new JButton("Применить порт");
        apply.setToolTipText("Сохранить порт и перезапустить API на нём");
        apply.addActionListener(e -> applyServer());
        row.add(apply);
        top.add(row);
        top.add(Box.createVerticalStrut(6));
        status.setAlignmentX(LEFT_ALIGNMENT);
        top.add(status);
        JPanel exportRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        exportRow.setAlignmentX(LEFT_ALIGNMENT);
        JTextField exportPath = new JTextField(api.settings().exportDirectory().toString(), 42);
        exportPath.setEditable(false);
        JButton exportFolder = new JButton("Папка экспорта…");
        exportFolder.addActionListener(e -> {
            javax.swing.JFileChooser chooser = new javax.swing.JFileChooser(api.settings().exportDirectory().toFile());
            chooser.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == javax.swing.JFileChooser.APPROVE_OPTION) {
                var previous = api.settings().exportDirectory();
                try {
                    api.settings().setExportDirectory(chooser.getSelectedFile().toPath());
                    api.settings().save();
                    exportPath.setText(api.settings().exportDirectory().toString());
                } catch (Exception ex) {
                    api.settings().setExportDirectory(previous);
                    JOptionPane.showMessageDialog(this, ex.getMessage(), "Папка экспорта", JOptionPane.ERROR_MESSAGE);
                }
            }
        });
        exportRow.add(exportFolder);
        exportRow.add(exportPath);
        top.add(exportRow);
        p.add(top, BorderLayout.NORTH);

        JPanel tokens = new JPanel(new BorderLayout(0, 4));
        tokens.add(new JLabel("Токены (значение показывается один раз — при создании):"), BorderLayout.NORTH);
        tokens.add(new JScrollPane(tokensTable), BorderLayout.CENTER);
        JPanel tb = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton create = new JButton("Создать токен");
        create.addActionListener(e -> createToken());
        JButton revoke = new JButton("Отозвать");
        revoke.setToolTipText("Удалить выбранный токен: клиенты с ним перестанут получать доступ сразу");
        revoke.addActionListener(e -> revokeToken());
        tb.add(create);
        tb.add(revoke);
        tokens.add(tb, BorderLayout.SOUTH);
        p.add(tokens, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildCursorsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        javax.swing.JComboBox<AgentVisuals.Mode> mode = new javax.swing.JComboBox<>(AgentVisuals.Mode.values());
        mode.setSelectedItem(AgentVisuals.mode());
        mode.setEnabled(com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.AGENT_VISUALIZER));
        boolean[] resetting = {false};
        mode.addActionListener(e -> {
            if (resetting[0]) return;
            try { AgentVisuals.setMode((AgentVisuals.Mode) mode.getSelectedItem()); }
            catch (IOException ex) {
                resetting[0] = true;
                try { mode.setSelectedItem(AgentVisuals.mode()); } finally { resetting[0] = false; }
                JOptionPane.showMessageDialog(this, "Не удалось сохранить режим курсоров", "Курсоры агентов", JOptionPane.ERROR_MESSAGE);
            }
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row.add(new JLabel("Визуализация:")); row.add(mode); panel.add(row, BorderLayout.NORTH);
        panel.add(new JLabel("<html><body style='width:610px'>"
                + "<b>Цветные курсоры в Сетапе и на блок-схемах</b><br><br>"
                + "У каждого подключённого агента — имя, цвет и подпись операции. Несколько одновременных вызовов "
                + "одного подключения объединяются в один курсор. Одновременно видны до шести курсоров.<br><br>"
                + "Курсор следует за экраном или блоком, указанным в операции. Если объект вне текущего вида "
                + "или конкретная цель неизвестна, подпись показывается у края холста. Мышь, выделение, фокус "
                + "и положение вида инженера не меняются.<br><br>"
                + "«Обдумывает» и процент появляются только по сообщению агента через agent.presence. "
                + "Это короткий публичный этап, а не доступ к внутренним рассуждениям. Если сообщение устарело, "
                + "анимация прекращается; молчание не считается работой или отключением.<br><br>"
                + "Для нескольких независимых агентов задайте отдельные токены с понятными именами. "
                + "Без новых сообщений курсоры скрываются; в экспортные изображения они не входят. "
                + "Модуль «Курсоры агентов» можно отключить в Настройках → Модули.</body></html>"), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildJournalTab() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JTable t = new JTable(journalModel);
        t.setAutoCreateRowSorter(true);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        p.add(new JLabel("Последние 200 вызовов, свежие сверху. Журнал не сохраняется между запусками."),
                BorderLayout.SOUTH);
        return p;
    }

    private void applyServer() {
        try {
            api.settings().setEnabled(enabledBox.isSelected());
            api.settings().setPort(((Number) portSpin.getValue()).intValue());
            api.settings().save();
        } catch (IOException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, "Не удалось сохранить: " + ex.getMessage(), "Внешний API",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        api.applySettings();
        AgentVisuals.attach(api);
        refreshStatus();
    }

    void refreshStatus() {
        String text;
        if (!com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.EXTERNAL_API)) {
            text = "Модуль «Внешний API» выключен (Настройки → Модули).";
        } else if (api.isRunning()) {
            text = "Работает: " + api.baseUrl() + " — проверка: GET " + api.baseUrl() + "capabilities с токеном.";
        } else if (api.lastError() != null) {
            text = "Не запущен: " + api.lastError();
        } else {
            text = "Выключен.";
        }
        status.setText("<html><body style='width:640px'>" + escape(text) + "</body></html>");
    }

    private void refreshTokens() {
        tokensModel.setRowCount(0);
        shownTokens = api.settings().tokens();
        for (ApiSettings.TokenRecord t : shownTokens) {
            tokensModel.addRow(new Object[]{t.name, String.join(", ", t.scopes), shortTime(t.createdAt),
                    t.lastUsedAt == null ? "—" : shortTime(t.lastUsedAt)});
        }
    }

    private void refreshJournal() {
        journalModel.setRowCount(0);
        for (ApiRuntime.JournalEntry e : api.runtime().journal()) {
            journalModel.addRow(new Object[]{shortTime(e.at()), e.caller(), e.operation(), e.status(), e.millis(),
                    e.revision(), e.message() == null ? "" : e.message()});
        }
    }

    private void createToken() {
        JTextField name = new JTextField(24);
        JCheckBox read = new JCheckBox("Чтение (read)", true);
        read.setEnabled(false);
        JCheckBox write = new JCheckBox("Правка проектов (write)");
        JCheckBox export = new JCheckBox("Экспорт файлов (export)");
        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.add(new JLabel("Имя (кто будет пользоваться, например «Claude» или «n8n»):"));
        form.add(name);
        form.add(Box.createVerticalStrut(6));
        form.add(read);
        form.add(write);
        form.add(export);
        if (JOptionPane.showConfirmDialog(this, form, "Новый токен", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        EnumSet<ApiScope> scopes = EnumSet.of(ApiScope.READ);
        if (write.isSelected()) {
            scopes.add(ApiScope.WRITE);
        }
        if (export.isSelected()) {
            scopes.add(ApiScope.EXPORT);
        }
        ApiSettings.NewToken t;
        try {
            t = api.settings().createToken(name.getText(), scopes);
        } catch (IOException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, "Не удалось создать токен: " + ex.getMessage(), "Внешний API",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        refreshTokens();
        showNewToken(t.token());
        if (!enabledBox.isSelected() && JOptionPane.showConfirmDialog(this,
                "Внешний API сейчас выключен — токен не будет работать. Включить?", "Внешний API",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
            enabledBox.setSelected(true);
            applyServer();
        }
    }

    private void showNewToken(String token) {
        JTextField field = new JTextField(token, 48);
        field.setEditable(false);
        JButton copy = new JButton("Копировать");
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(token), null));
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("<html><body style='width:480px'>Скопируйте токен сейчас — повторно его показать нельзя "
                + "(хранится только отпечаток). Передайте его клиенту в заголовке «Authorization: Bearer …».</body></html>"),
                BorderLayout.NORTH);
        p.add(field, BorderLayout.CENTER);
        p.add(copy, BorderLayout.EAST);
        JOptionPane.showMessageDialog(this, p, "Токен создан", JOptionPane.INFORMATION_MESSAGE);
    }

    private void revokeToken() {
        int row = tokensTable.getSelectedRow();
        if (row < 0 || row >= shownTokens.size()) {
            return;
        }
        ApiSettings.TokenRecord t = shownTokens.get(row);
        if (JOptionPane.showConfirmDialog(this, "Отозвать токен «" + t.name + "»? Клиенты с ним потеряют доступ.",
                "Внешний API", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            api.settings().revoke(t.id);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Не удалось сохранить: " + ex.getMessage(), "Внешний API",
                    JOptionPane.ERROR_MESSAGE);
        }
        refreshTokens();
    }

    /** «2026-11-16T10:15:30.123Z» → «2026-11-16 10:15:30». */
    private static String shortTime(String iso) {
        if (iso == null) {
            return "";
        }
        String s = iso.replace('T', ' ');
        int dot = s.indexOf('.');
        return dot > 0 ? s.substring(0, dot) : s.replace("Z", "");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
