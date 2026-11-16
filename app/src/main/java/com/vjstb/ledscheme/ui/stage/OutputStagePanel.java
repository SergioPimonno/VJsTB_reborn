package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.model.CaseType;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.model.VehicleLoadPlacement;
import com.vjstb.ledscheme.model.VehicleLoadPlan;
import com.vjstb.ledscheme.model.VehicleLoadSection;
import com.vjstb.ledscheme.model.VehicleType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ChainLinks;
import com.vjstb.ledscheme.service.SceneStats;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.ui.ContextBar;
import com.vjstb.ledscheme.ui.ExportProgressDialog;
import com.vjstb.ledscheme.ui.ExportSettingsDialog;
import com.vjstb.ledscheme.ui.OutputPaths;
import com.vjstb.ledscheme.ui.PixelGridRenderer;
import com.vjstb.ledscheme.ui.SceneCanvasPanel;
import com.vjstb.ledscheme.ui.SchemaCanvasPanel;
import com.vjstb.ledscheme.ui.SchemeImageWriter;
import com.vjstb.ledscheme.ui.SchemeRenderer;
import com.vjstb.ledscheme.ui.UiKit;
import com.vjstb.ledscheme.ui.VehicleLoadSchemaImageWriter;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/**
 * Этап «Вывод»: выбор папки и формирование пакета документации проекта —
 * JPEG-схемы (питание/сигнал) всех экранов + отчёт (текстовый, нагрузки/веса/точки
 * подвеса, без цепочек) и спецификации (табличные, .xlsx, только количество
 * оборудования — по файлу на каждую сцену, см. {@link #buildEquipmentSpecWorkbook}).
 */
public class OutputStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    private final AppModel model;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;
    private final JTextField folderField = new JTextField();
    private final JLabel exportOptionsSummary = new JLabel();
    /** Галочки «В общий вывод» таблицы «Состав вывода» — по одной на часть {@link OutputPart}. */
    private final java.util.Map<OutputPart, javax.swing.JCheckBox> partChecks =
            new java.util.EnumMap<>(OutputPart.class);
    /** Элементы строки «Карта подключения модулей» таблицы вывода: видны, только если в проекте есть модульный экран
     *  (docs/receiver-cards/PLAN.md, раздел 7) — для немодульных проектов таблица остаётся прежней. */
    private final java.util.List<java.awt.Component> connectionMapRow = new java.util.ArrayList<>();
    private File chosenFolder;

    public OutputStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        setLayout(new BorderLayout());
        add(new ContextBar(model, false), BorderLayout.NORTH);
        add(buildBody(), BorderLayout.CENTER);
        model.addListener(this::refreshFolderField);
        model.addListener(this::refreshConnectionMapRow);
        refreshFolderField();
        refreshConnectionMapRow();
    }

    /** Показывает строку «Карта подключения модулей», пока в проекте есть модульный экран. */
    private void refreshConnectionMapRow() {
        boolean visible = com.vjstb.ledscheme.ui.receiver.ConnectionMapExport.projectHasModularScreen(
                model.getCurrentProject(), model.getWorkspace());
        for (java.awt.Component c : connectionMapRow) {
            c.setVisible(visible);
        }
    }

    /** Папка вывода: явно выбранная пользователем — если её ещё не выбирали,
     *  подставляется дефолтная ~/Documents/Video/{проект} (без блокирующего
     *  «сначала выберите папку» — путь создаётся автоматически при необходимости). */
    private File resolveFolder() {
        if (chosenFolder != null) {
            return chosenFolder;
        }
        Project project = model.getCurrentProject();
        return project != null ? OutputPaths.defaultFolder(project, null, settings) : null;
    }

    private void refreshFolderField() {
        File f = resolveFolder();
        folderField.setText(f != null ? f.getAbsolutePath() : "(сначала выберите проект)");
    }

    private JPanel buildBody() {
        JPanel body = UiKit.vbox();
        body.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel folderRow = new JPanel(new BorderLayout(6, 0));
        folderField.setEditable(false);
        folderField.setText("(не выбрана)");
        JButton choose = new JButton("Выбрать папку");
        choose.addActionListener(e -> chooseFolder());
        folderRow.add(folderField, BorderLayout.CENTER);
        folderRow.add(choose, BorderLayout.EAST);
        body.add(UiKit.section("Папка вывода", folderRow));

        body.add(UiKit.vgap(10));
        // Формат/DPI/сжатие — в отдельном окне «Параметры экспорта» (по запросу
        // пользователя; раньше здесь был только выпадающий DPI). Тут — сводка.
        JPanel optionsRow = new JPanel(new BorderLayout(6, 0));
        JButton options = new JButton("Параметры экспорта");
        options.addActionListener(e -> {
            if (ExportSettingsDialog.show(this, settings)) {
                refreshExportOptionsSummary();
            }
        });
        optionsRow.add(exportOptionsSummary, BorderLayout.CENTER);
        optionsRow.add(options, BorderLayout.EAST);
        refreshExportOptionsSummary();
        body.add(UiKit.section("Параметры экспорта схем", optionsRow));

        body.add(UiKit.vgap(10));
        body.add(UiKit.section("Состав вывода", buildPartsTable()));

        body.add(UiKit.vgap(10));
        JButton generate = new JButton("Сформировать пакет документации проекта (отмеченное галочками)");
        generate.setToolTipText("Выгружает только части, отмеченные в таблице «Состав вывода» галочкой «В общий"
                + " вывод». Выбор запоминается.");
        generate.addActionListener(e -> runExport(selectedParts(), false));
        body.add(generate);

        body.add(javax.swing.Box.createVerticalGlue());

        return body;
    }

    /** Таблица «Состав вывода» (запрос 2026-10-05): слева название части вывода, затем галочка «В общий
     *  вывод» (входит ли часть в пакет документации; выбор запоминается в профиле) и кнопка отдельного
     *  экспорта этой части. И пакет, и отдельные кнопки идут через один {@link #runExport}. */
    private JPanel buildPartsTable() {
        JPanel table = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.insets = new java.awt.Insets(3, 6, 3, 6);
        c.gridy = 0;
        c.gridx = 0;
        c.weightx = 1;
        c.anchor = java.awt.GridBagConstraints.WEST;
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        table.add(headerCell("Этап"), c);
        c.gridx = 1;
        c.weightx = 0;
        c.anchor = java.awt.GridBagConstraints.CENTER;
        c.fill = java.awt.GridBagConstraints.NONE;
        table.add(headerCell("В общий вывод"), c);
        c.gridx = 2;
        table.add(headerCell("Отдельно"), c);

        c.gridy = 1;
        c.gridx = 0;
        c.gridwidth = 3;
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        table.add(new javax.swing.JSeparator(), c);
        c.gridwidth = 1;

        java.util.Set<OutputPart> selected = OutputPart.fromNames(settings.activeProfile().getOutputParts());
        int row = 2;
        for (OutputPart part : OutputPart.values()) {
            c.gridy = row++;
            c.gridx = 0;
            c.weightx = 1;
            c.anchor = java.awt.GridBagConstraints.WEST;
            c.fill = java.awt.GridBagConstraints.HORIZONTAL;
            JLabel partLabel = new JLabel(part.label());
            table.add(partLabel, c);

            javax.swing.JCheckBox check = new javax.swing.JCheckBox();
            check.setSelected(selected.contains(part));
            check.setToolTipText("Включать «" + part.label() + "» в пакет документации");
            check.addActionListener(e -> saveSelectedParts());
            partChecks.put(part, check);
            c.gridx = 1;
            c.weightx = 0;
            c.anchor = java.awt.GridBagConstraints.CENTER;
            c.fill = java.awt.GridBagConstraints.NONE;
            table.add(check, c);

            JButton export = new JButton("Экспортировать");
            export.addActionListener(e -> runExport(java.util.EnumSet.of(part), true));
            c.gridx = 2;
            c.fill = java.awt.GridBagConstraints.HORIZONTAL;
            table.add(export, c);
            if (part == OutputPart.CONNECTION_MAP) {
                connectionMapRow.add(partLabel);
                connectionMapRow.add(check);
                connectionMapRow.add(export);
            }
        }
        return table;
    }

    private static JLabel headerCell(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD));
        return label;
    }

    private java.util.Set<OutputPart> selectedParts() {
        java.util.Set<OutputPart> parts = java.util.EnumSet.noneOf(OutputPart.class);
        for (var e : partChecks.entrySet()) {
            if (e.getValue().isSelected()) {
                parts.add(e.getKey());
            }
        }
        return parts;
    }

    private void saveSelectedParts() {
        settings.setOutputParts(OutputPart.toNames(selectedParts()));
    }

    /** Цепочки проекта (любой сцены) с превышением ёмкости, ещё не подтверждённые
     *  кнопкой «Я знаю» (Task #81) — по строке на цепочку («сцена · экран · что»);
     *  пустой список — экспорт разрешён. Баг-репорт: раньше тут был просто boolean, и
     *  диалог говорил лишь «проверьте цепочки, отмеченные ⚠» — а ⚠ в списке цепочек
     *  остаётся и ПОСЛЕ «Я знаю», плюс цепочки другой сцены/экрана не видны, пока их
     *  не выбрать. Пользователь «везде прожал», а экспорт всё равно стоял, и найти
     *  виновника было нечем — теперь диалог называет его явно. */
    private List<String> unacknowledgedOverloads(Project project) {
        List<String> result = new java.util.ArrayList<>();
        for (Scene scene : project.getScenes()) {
            for (PowerChain chain : scene.getPowerChains()) {
                AppModel.ChainLoadStatus st = model.powerChainLoadStatus(scene, chain);
                if (st.blocksExport()) {
                    result.add(chainPlace(scene, chain.getCabinetInstanceIds()) + " · питание L" + chain.getPhase()
                            + ", " + ChainLinks.countsText(scene, chain.getCabinetInstanceIds()) + " · "
                            + UiKit.fmt(st.loadWatts()) + " Вт при допустимых " + UiKit.fmt(st.capacityWatts()) + " Вт");
                }
            }
            // Сигнальная нагрузка на порт контроллера (Task v1.4) — тот же бэкенд, что и
            // для питания выше, просто раньше нигде не вызывался на пути экспорта.
            for (SignalChain chain : scene.getSignalChains()) {
                AppModel.SignalChainLoadStatus st = model.signalChainLoadStatus(scene, chain);
                if (st.blocksExport()) {
                    result.add(chainPlace(scene, chain.getCabinetInstanceIds()) + " · сигнал, порт "
                            + chain.getPortNumber() + (chain.isBackup() ? " (бэкап)" : "") + ", "
                            + ChainLinks.countsText(scene, chain.getCabinetInstanceIds()) + " · "
                            + UiKit.fmt(st.loadPixels()) + " px при допустимых " + UiKit.fmt(st.capacityPixels()) + " px");
                }
            }
        }
        return result;
    }

    /** «Сцена · Экран» для цепочки — экран первого её кабинета (там, где цепочку видно
     *  в списке этапа «Питание»/«Сигнал»). */
    private static String chainPlace(Scene scene, List<String> cabinetIds) {
        String screenName = "?";
        if (!cabinetIds.isEmpty()) {
            for (Screen s : scene.getScreens()) {
                if (ChainLinks.owns(s, cabinetIds.get(0))) {
                    screenName = s.getName();
                    break;
                }
            }
        }
        return "«" + scene.getName() + "» · экран «" + screenName + "»";
    }

    private static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void refreshExportOptionsSummary() {
        var p = settings.activeProfile();
        SchemeImageWriter.Format f = SchemeImageWriter.Format.fromId(p.getDocExportFormat());
        exportOptionsSummary.setText("Формат: " + f.name() + " · " + p.getDocExportDpi() + " DPI"
                + (f.lossy() ? " · сжатие " + p.getDocExportQuality() + "%" : "")
                + (p.getExportSchemaStyle() == com.vjstb.ledscheme.settings.ExportSchemaStyle.FOLLOW
                        ? "" : " · " + p.getExportSchemaStyle().getLabel().toLowerCase() + " стиль"));
    }

    /** Схема в выбранном формате: {@code dir/baseName.<ext>} (см. {@link SchemeImageWriter}). */
    private void writeScheme(BufferedImage img, File dir, String baseName, int dpi) throws java.io.IOException {
        var p = settings.activeProfile();
        SchemeImageWriter.write(img, dir, baseName, SchemeImageWriter.Format.fromId(p.getDocExportFormat()),
                dpi, p.getDocExportQuality());
    }

    private void chooseFolder() {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Выберите папку вывода");
        // Баг-репорт: с настроенной папкой экспорта по умолчанию в «Предпочтения →
        // Экспорт» диалог всё равно открывался в Documents — chosenFolder тут пуст,
        // пока пользователь ХОТЬ РАЗ не выбрал папку САМ в этой сессии, поэтому
        // resolveFolder() (которая как раз учитывает настройку) не подставлялась
        // вообще. Стартуем от неё же, не только от уже явно выбранной раньше.
        File initial = chosenFolder != null ? chosenFolder : resolveFolder();
        if (initial != null) {
            fc.setCurrentDirectory(initial);
        }
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            chosenFolder = fc.getSelectedFile();
            folderField.setText(chosenFolder.getAbsolutePath());
        }
    }

    /** Общая проверка перед любым экспортом (пакет целиком и все отдельные кнопки ниже):
     *  проект выбран, и, если включено отслеживание нагрузки, нет неподтверждённых
     *  перегрузок цепочек. Показывает предупреждающий диалог сама и возвращает {@code
     *  null}, если экспортировать сейчас нельзя. */
    private Project requireExportableProject() {
        Project project = model.getCurrentProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите проект", "Нет проекта", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        List<String> overloads = settings.activeProfile().isLoadTrackingEnabled()
                ? unacknowledgedOverloads(project) : List.of();
        if (!overloads.isEmpty()) {
            StringBuilder list = new StringBuilder();
            int shown = Math.min(overloads.size(), 15);
            for (int i = 0; i < shown; i++) {
                list.append("<br>• ").append(escapeHtml(overloads.get(i)));
            }
            if (overloads.size() > shown) {
                list.append("<br>… и ещё ").append(overloads.size() - shown);
            }
            JOptionPane.showMessageDialog(this,
                    "<html>В проекте есть цепочки питания или сигнала с неподтверждённым превышением ёмкости"
                            + " (разъёма кабинета — для питания, порта контроллера — для сигнала):"
                            + list
                            + "<br><br>Откройте этап «Питание»/«Сигнал» этой сцены, выберите указанный экран и"
                            + " подтвердите цепочку кнопкой «Я знаю» (или измените коммутацию).<br>Экспорт"
                            + " остановлен, пока такие цепочки есть. Проверку можно отключить в Предпочтениях"
                            + " («Контроль электрической нагрузки»).</html>",
                    "Перегрузка цепочек", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return project;
    }

    /** Текстовый отчёт по проекту: сквозные итоги (экраны/сцены/кабинеты/мощность/вес),
     *  затем по каждой сцене и каждому её экрану — нагрузки, веса, разрешение, точки
     *  подвеса (без самих цепочек, см. комментарий у их получения в generate()). Не
     *  зависит от "текущей" сцены модели — используется и внутри пакета документации
     *  (generate()), и отдельной кнопкой «Сформировать сводку по проекту». */
    private String buildProjectReport(Project project, boolean kw) {
        StringBuilder report = new StringBuilder();
        report.append("Отчёт по проекту: ").append(project.getName()).append('\n');
        report.append("Дата: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("\n\n");

        // --- итоги по проекту (сквозные по всем сценам) ---
        int totalScreens = 0;
        int totalCabinets = 0;
        double totalPower = 0;
        double totalWeight = 0;

        for (Scene scene : project.getScenes()) {
            for (Screen scr : scene.getScreens()) {
                CabinetType defaultType = model.typeOf(scr);
                totalScreens++;
                for (com.vjstb.ledscheme.model.CabinetInstance c : scr.getCabinets()) {
                    if (c.isHidden()) {
                        continue;
                    }
                    CabinetType effective = defaultType;
                    if (c.getCabinetTypeId() != null) {
                        CabinetType override = model.getWorkspace().cabinetTypeById(c.getCabinetTypeId());
                        if (override != null) {
                            effective = override;
                        }
                    }
                    totalCabinets++;
                    if (effective != null) {
                        totalPower += effective.getPowerConsumptionW();
                        totalWeight += effective.getWeightKg();
                    }
                }
                // Модульный экран: вес и потребление приёмных карт и блоков питания (без них итоги проекта расходились
                // бы с итогами по экрану ниже)
                totalPower += com.vjstb.ledscheme.service.ModularLoad.powerW(scr, model.getWorkspace());
                totalWeight += com.vjstb.ledscheme.service.ModularLoad.weightKg(scr, model.getWorkspace());
            }
        }

        report.append("=== ИТОГО ПО ПРОЕКТУ ===\n");
        report.append(String.format("Экранов: %d, сцен: %d, кабинетов: %d%n",
                totalScreens, project.getScenes().size(), totalCabinets));
        report.append(String.format("Суммарная мощность: %s, суммарный вес: %s кг%n%n",
                UiKit.fmtPower(totalPower, kw), UiKit.fmt(totalWeight)));

        for (Scene scene : project.getScenes()) {
            SceneStats ss = ScreenLogic.sceneStats(scene, model.getWorkspace());
            report.append("Сцена: ").append(scene.getName()).append('\n');
            report.append(String.format("  Экранов: %d, кабинетов: %d, мощность: %s, вес: %s кг%n",
                    ss.screenCount(), ss.totalCabinetCount(), UiKit.fmtPower(ss.totalPowerW(), kw),
                    UiKit.fmt(ss.totalWeightKg())));

            for (Screen scr : scene.getScreens()) {
                CabinetType type = model.typeOf(scr);
                ScreenStats st = ScreenLogic.stats(scr, type, model.getWorkspace());
                report.append("  Экран «").append(scr.getName()).append("»\n");
                report.append(String.format("    Кабинет: %s, сетка: %d×%d%n",
                        type != null ? type.getName() : "—", scr.getCols(), scr.getRows()));
                double[] physicalMm = ScreenLogic.physicalSizeMm(scr, type, model.getWorkspace());
                report.append(String.format("    Разрешение: %d×%d px, физический размер: %s×%s мм%n",
                        st.resolutionWidthPx(), st.resolutionHeightPx(),
                        UiKit.fmt(physicalMm[0]), UiKit.fmt(physicalMm[1])));
                report.append(String.format("    Мощность: %s, вес: %s кг%n",
                        UiKit.fmtPower(st.totalPowerW(), kw), UiKit.fmt(st.totalWeightKg())));
                report.append(String.format("    Точек подвеса: %d%n", scr.getRiggingPointsCount()));
                report.append('\n');
            }
            report.append('\n');
        }
        return report.toString();
    }

    /** Перед пакетом документации — ОДНО общее подтверждение по маскам (запросы пользователя
     *  2026-09-30): маски, которые канвас обрежет ({@code CanvasFit}; раньше это подтверждение
     *  было только на этапе «Генерация масок»), маски/канвасы со стороной ≥ 16384 и маски
     *  экранов больше 30000 px, которые не будут записаны (решение D7, {@code MaskLimits}).
     *  Размеры масок экранов — через {@code MaskGeometry} (с множителем «сетки»). {@code true} —
     *  продолжать. Классы — полными именами, чтобы не трогать общий блок импортов (файл
     *  параллельно правят треки C2/C3). */
    private boolean confirmMaskSizes(Project project, boolean includeScreens) {
        com.vjstb.ledscheme.ui.MaskExportSet sizes = new com.vjstb.ledscheme.ui.MaskExportSet();
        for (Scene scene : project.getScenes()) {
            for (Screen scr : includeScreens ? scene.getScreens() : List.<Screen>of()) {
                com.vjstb.ledscheme.service.MaskGeometry geo =
                        com.vjstb.ledscheme.service.MaskGeometry.of(scr, model.typeOf(scr), model.getWorkspace());
                sizes.addSizeOnly(com.vjstb.ledscheme.ui.MaskExportSet.screenLabel(scene, scr, true),
                        geo.width(), geo.height());
            }
            for (ContentCanvas c : scene.getCanvases()) {
                sizes.addSizeOnly(com.vjstb.ledscheme.ui.MaskExportSet.canvasLabel(scene, c, true),
                        c.getWidthPx(), c.getHeightPx());
            }
        }
        String crop = com.vjstb.ledscheme.service.CanvasFit.report(project.getScenes(), null, model, true);
        return com.vjstb.ledscheme.ui.MaskExportSet.confirm(this, crop, sizes,
                "Всё равно продолжить экспорт?");
    }

    private static Screen findScreen(Scene scene, String id) {
        if (id == null) {
            return null;
        }
        for (Screen s : scene.getScreens()) {
            if (s.getId().equals(id)) {
                return s;
            }
        }
        return null;
    }

    /** Выгрузка выбранных частей вывода ({@link OutputPart}) по всему проекту. Пакет документации —
     *  все отмеченные галочкой части ({@code single == false}), кнопка строки таблицы — одна часть
     *  ({@code single == true}, для таблицы экранов спрашивает, что печатать). Структура папок общая:
     *  <Сцена>/Сила, /Сигнал, /Маски, /Транспорт, /Пресеты; сводка лежит в корне папки вывода,
     *  спецификации — в папках сцен.
     *
     *  <p>Рендер схемы сцены целиком ({@code SceneCanvasPanel}) и общих схем читает «текущую» сцену модели,
     *  поэтому для питания/сигнала сцена на время экспорта переключается и потом возвращается (побочный
     *  эффект {@code AppModel.selectScene} — очистка стека undo, как при ручном переключении). Для остальных
     *  частей выбор сцены не трогается: {@code PixelGridRenderer.renderCanvasMask} и прочие берут сцену
     *  параметром (баг-репорт 2026-09-30 «общий экспорт масок не отрисовывает канвасы другой сцены»). */
    private void runExport(java.util.Set<OutputPart> parts, boolean single) {
        if (parts.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Отметьте галочками, что включать в общий вывод",
                    "Нечего экспортировать", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Project project = requireExportableProject();
        if (project == null) {
            return;
        }
        File folder = resolveFolder();
        // Качество схем (питание/сигнал/блок-схема/обзор сцены/экраны), НЕ масок — см.
        // ExportSettingsDialog/UserProfile#getDocExportDpi. 1.0 = 72dpi = прежнее поведение.
        int docExportDpi = settings.activeProfile().getDocExportDpi();
        double dpiScale = docExportDpi / 72.0;
        boolean kw = settings.activeProfile().isPowerUnitKw();

        boolean doPower = parts.contains(OutputPart.POWER);
        boolean doSignal = parts.contains(OutputPart.SIGNAL);
        boolean doMasks = parts.contains(OutputPart.MASKS);
        boolean doTransport = parts.contains(OutputPart.TRANSPORT);
        boolean doScreens = parts.contains(OutputPart.SCREENS);
        boolean doResolume = parts.contains(OutputPart.RESOLUME);
        boolean doAfterEffects = parts.contains(OutputPart.AFTER_EFFECTS);
        boolean doReport = parts.contains(OutputPart.REPORT);
        boolean doSpec = parts.contains(OutputPart.SPEC);
        boolean doConnectionMap = parts.contains(OutputPart.CONNECTION_MAP);
        // Имена К1…КN / БП1…БПn на схемах расключения и в «Карте подключения» — по Предпочтениям («Нумерация приёмных
        // карт»); статический рендер схем сам настроек не знает, а холст «Вывода» его не выставляет.
        com.vjstb.ledscheme.ui.UnitOverlayPainter.setNumbering(settings.activeProfile().getReceiverCardNumbering());
        if (doConnectionMap && single && !com.vjstb.ledscheme.ui.receiver.ConnectionMapExport
                .projectHasModularScreen(project, model.getWorkspace())) {
            JOptionPane.showMessageDialog(this, "В проекте нет модульных экранов (тип кабинета с флагом «Приёмная"
                    + " карта отдельно»), карты подключения строить не из чего.", "Нечего экспортировать",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Планер пультовой: раскладки хранятся в сценах; если их в проекте нет, кнопка части говорит об этом, а в пакете
        // документации часть тихо пропускается (строка в итоговом сообщении)
        int controlRoomLayouts = 0;
        for (Scene sc : project.getScenes()) {
            controlRoomLayouts += sc.getControlRoomLayouts().size();
        }
        final boolean doControlRoom = parts.contains(OutputPart.CONTROL_ROOM) && controlRoomLayouts > 0;
        final boolean controlRoomMissing = parts.contains(OutputPart.CONTROL_ROOM) && controlRoomLayouts == 0;
        if (controlRoomMissing && single) {
            JOptionPane.showMessageDialog(this, "В проекте нет раскладок Планера пультовой. Создайте раскладку: "
                    + "«Инструменты → Планер пультовой…».", "Нечего экспортировать", JOptionPane.WARNING_MESSAGE);
            return;
        }
        ControlRoomExportOptions controlRoomOptions = null;
        if (doControlRoom) {
            controlRoomOptions = single ? ControlRoomExportOptions.ask(this, settings)
                    : ControlRoomExportOptions.fromProfile(settings);
            if (controlRoomOptions == null) {
                return;
            }
        }

        ScreensExportOptions screensOptions = null;
        if (doScreens) {
            screensOptions = single ? ScreensExportOptions.ask(this, settings)
                    : ScreensExportOptions.fromProfile(settings);
            if (screensOptions == null) {
                return;
            }
        }
        String report = doReport ? buildProjectReport(project, kw) : null;
        // Одно общее подтверждение по маскам (канвас обрежет, сторона ≥ 16384, больше 30000 px) — для
        // масок, пресетов After Effects (они кладут рядом PNG-маски) и канвасов Resolume
        if ((doMasks || doResolume || doAfterEffects) && !confirmMaskSizes(project, doMasks || doAfterEffects)) {
            return;
        }

        boolean switchesScene = doPower || doSignal;
        Scene origScene = model.getCurrentScene();
        Screen origScreen = model.getCurrentScreen();
        // Экспорт общих схем переключает текущую схему режима (см. ниже), поэтому запоминаем выбранные
        // до него, чтобы вернуть (запрос 2026-09-30, несколько схем на сцену).
        com.vjstb.ledscheme.model.SchemaSheet origPowerSheet = model.currentSchemaSheet(SchemaMode.POWER);
        com.vjstb.ledscheme.model.SchemaSheet origSignalSheet = model.currentSchemaSheet(SchemaMode.SIGNAL);

        int jpegCount = 0;
        int maskCount = 0;
        int screensTableCount = 0;
        int connectionMapCount = 0;
        int resolumeCount = 0;
        int controlRoomCount = 0;
        int afterEffectsCount = 0;
        File reportFile = null;
        List<File> specFiles = new java.util.ArrayList<>();
        ExportProgressDialog progress = null;
        try {
            int total = (doReport ? 1 : 0) + (doSpec ? project.getScenes().size() : 0);
            for (Scene scene : project.getScenes()) {
                int n = scene.getScreens().size();
                if (doPower) {
                    total += n + (screenIdsWithChains(scene, true).size() > 1 ? 1 : 0)
                            + model.schemaSheets(scene, SchemaMode.POWER).size();
                }
                if (doSignal) {
                    total += n + (screenIdsWithChains(scene, false).size() > 1 ? 1 : 0)
                            + model.schemaSheets(scene, SchemaMode.SIGNAL).size();
                }
                if (doMasks) {
                    total += n + scene.getCanvases().size();
                }
                if (doTransport && scene.getVehicleLoadPlan() != null) {
                    total += scene.getVehicleLoadPlan().getSections().size();
                }
                if (doScreens && n > 0) {
                    total++;
                }
                if (doConnectionMap) {
                    total += com.vjstb.ledscheme.ui.receiver.ConnectionMapExport.stepsFor(scene, model.getWorkspace());
                }
                if (doControlRoom) {
                    for (com.vjstb.ledscheme.model.ControlRoomLayout l : scene.getControlRoomLayouts()) {
                        for (com.vjstb.ledscheme.ui.room.ControlRoomExporter.View v
                                : controlRoomOptions.views()) {
                            total += v.applicableTo(l) ? 1 : 0;
                        }
                        total += controlRoomOptions.spec() ? 1 : 0;
                    }
                }
                if (doResolume && !scene.getCanvases().isEmpty()) {
                    total++;
                }
                if (doAfterEffects && !scene.getCanvases().isEmpty()) {
                    total++;
                }
            }
            progress = new ExportProgressDialog(this, single
                    ? "Экспорт: " + parts.iterator().next().label() : "Формирование пакета документации", total);
            for (Scene scene : project.getScenes()) {
                if (switchesScene) {
                    model.selectScene(scene);
                }

                // Схемы и маски раньше сохранялись плоско в папку ПРОЕКТА — из-за этого схемы всех сцен
                // смешивались в одном месте. Теперь у каждой сцены своя папка с подпапками по назначению.
                File sceneFolder = new File(folder, OutputPaths.sanitize(scene.getName()));
                File powerFolder = new File(sceneFolder, "Сила");
                File signalFolder = new File(sceneFolder, "Сигнал");
                File masksFolder = new File(sceneFolder, "Маски");
                if (doPower) {
                    powerFolder.mkdirs();
                }
                if (doSignal) {
                    signalFolder.mkdirs();
                }
                if (doMasks) {
                    masksFolder.mkdirs();
                }

                for (Screen scr : scene.getScreens()) {
                    CabinetType type = model.typeOf(scr);

                    // Цепочки хранятся на уровне сцены (Task #78), а не экрана — берём только те, что
                    // физически затрагивают кабинеты ЭТОГО экрана (цепочка может начинаться на другом
                    // экране сцены и продолжаться сюда). Нужны только для рендера схем ниже — сам список
                    // цепочек в отчёт не входит (см. Task v1.4: отчёт — только нагрузки/веса/точки подвеса).
                    if (doPower || doSignal) {
                        List<PowerChain> scrPowerChains = model.powerChainsTouchingScreen(scr);
                        List<SignalChain> scrSignalChains = model.signalChainsTouchingScreen(scr);
                        List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers =
                                model.controllersInScene(scr);
                        if (doPower) {
                            progress.step(scene.getName() + " · " + scr.getName() + " · схема питания");
                            BufferedImage powerImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings.activeProfile(), () -> SchemeRenderer.renderImage(scr, type, true, 120,
                                            model.getWorkspace(), scrPowerChains, scrSignalChains, sceneControllers,
                                            kw, dpiScale));
                            writeScheme(powerImg, powerFolder, OutputPaths.sanitize(scr.getName() + " Сила"),
                                    docExportDpi);
                            jpegCount++;
                        }
                        if (doSignal) {
                            progress.step(scene.getName() + " · " + scr.getName() + " · схема сигнала");
                            BufferedImage signalImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings.activeProfile(), () -> SchemeRenderer.renderImage(scr, type, false, 120,
                                            model.getWorkspace(), scrPowerChains, scrSignalChains, sceneControllers,
                                            kw, dpiScale));
                            writeScheme(signalImg, signalFolder, OutputPaths.sanitize(scr.getName() + " Сигнал"),
                                    docExportDpi);
                            jpegCount++;
                        }
                    }

                    if (doMasks) {
                        String maskStep = scene.getName() + " · " + scr.getName() + " · маска";
                        progress.step(maskStep);
                        // 2026-09-30 (решение D7): потоковая запись полосами в фоне (окно не замирает, есть
                        // «Отмена»); маска больше 30000 px не пишется — пользователь видел её в
                        // подтверждении перед экспортом (confirmMaskSizes).
                        com.vjstb.ledscheme.ui.MaskImage maskImg = com.vjstb.ledscheme.ui.MaskImage.screen(scr,
                                type, model.getWorkspace(),
                                PixelGridRenderer.GridRenderOptions.defaultForScreen(scr));
                        if (!com.vjstb.ledscheme.service.MaskLimits.exceedsMax(maskImg.width(), maskImg.height())) {
                            File maskFile = new File(masksFolder, OutputPaths.sanitize(scr.getName()) + "_Маска_"
                                    + maskImg.width() + "x" + maskImg.height() + ".png");
                            progress.runInBackground(maskStep, p -> {
                                maskImg.writePng(maskFile,
                                        com.vjstb.ledscheme.ui.MaskImage.defaultStripRows(maskImg.width()), p);
                                return null;
                            });
                            maskCount++;
                        }
                    }
                }

                // Схема сцены ЦЕЛИКОМ (все экраны сразу, как «Показать все экраны сцены») — если цепочка
                // проходит через пару экранов, по отдельным схемам экранов этого не видно вовсе, только по
                // этой общей схеме. Экраны БЕЗ цепочек этого режима на схеме не рисуются (запрос
                // 2026-10-05) — файл строится только по экранам с цепочками, и если их меньше двух, он
                // лишний (повторял бы схему единственного экрана).
                for (boolean power : new boolean[]{true, false}) {
                    if (power ? !doPower : !doSignal) {
                        continue;
                    }
                    java.util.Set<String> withChains = screenIdsWithChains(scene, power);
                    if (withChains.size() > 1) {
                        progress.step(scene.getName() + " · все экраны сцены · " + (power ? "питание" : "сигнал"));
                        SceneCanvasPanel overview = new SceneCanvasPanel(model, settings);
                        overview.setScreenFilter(withChains);
                        overview.setDetailMode(true, power, false);
                        Dimension size = overview.getPreferredSize();
                        BufferedImage img = com.vjstb.ledscheme.ui.ExportRendering.run(settings.activeProfile(),
                                () -> overview.renderImage(size.width, size.height, dpiScale));
                        writeScheme(img, power ? powerFolder : signalFolder, "_Все экраны сцены", docExportDpi);
                        jpegCount++;
                    }
                }

                // Общая нарисованная блок-схема площадки («Общая схема питания/сигнала» из редактора):
                // на ней размечена вся коммутация оборудования (щиты/дистрибьюторы/конвертеры/
                // медиасерверы/контроллеры), а не только сами экраны. Экраны в общей схеме рисуются блоком
                // или схемой расключения — по тому же переключателю Персонализации, что и в живом
                // редакторе схемы (см. Task #83/#84/v1.4). На сцене может быть несколько общих схем одного
                // режима (запрос 2026-09-30, пункт 8) — каждая отдельным файлом с её именем (см.
                // CurrentSchemeExporter#packageSchemaBaseNames). Холст рисует ТЕКУЩУЮ схему режима, поэтому
                // перед каждым рендером она выбирается.
                boolean screensAsWiring = settings.activeProfile().isSchemaScreensAsWiringDiagram();
                for (SchemaMode schemaMode : SchemaMode.values()) {
                    if (schemaMode == SchemaMode.POWER ? !doPower : !doSignal) {
                        continue;
                    }
                    File modeFolder = schemaMode == SchemaMode.POWER ? powerFolder : signalFolder;
                    List<com.vjstb.ledscheme.model.SchemaSheet> sheets = model.schemaSheets(scene, schemaMode);
                    List<String> fileNames = CurrentSchemeExporter.packageSchemaBaseNames(scene.getName(),
                            schemaMode, sheets);
                    for (int i = 0; i < sheets.size(); i++) {
                        com.vjstb.ledscheme.model.SchemaSheet sheet = sheets.get(i);
                        progress.step(scene.getName() + " · общая схема "
                                + (schemaMode == SchemaMode.POWER ? "питания" : "сигнала")
                                + (sheets.size() > 1 ? " «" + sheet.getName() + "»" : ""));
                        model.selectSchemaSheet(sheet);
                        SchemaCanvasPanel schemaCanvas = new SchemaCanvasPanel(model, schemaMode, settings);
                        Dimension size = schemaCanvas.getPreferredSize();
                        BufferedImage img = com.vjstb.ledscheme.ui.ExportRendering.run(settings.activeProfile(),
                                () -> schemaCanvas.renderImageWithMargin(size.width, size.height, screensAsWiring,
                                        dpiScale));
                        writeScheme(img, modeFolder, fileNames.get(i), docExportDpi);
                        jpegCount++;
                    }
                }

                if (doMasks) {
                    for (ContentCanvas c : scene.getCanvases()) {
                        String canvasStep = scene.getName() + " · маска канваса «" + c.getName() + "»";
                        progress.step(canvasStep);
                        com.vjstb.ledscheme.ui.MaskImage img =
                                com.vjstb.ledscheme.ui.MaskImage.canvas(c, scene, model, settings);
                        if (!com.vjstb.ledscheme.service.MaskLimits.exceedsMax(img.width(), img.height())) {
                            File canvasFile = new File(masksFolder, "Канвас_" + OutputPaths.sanitize(c.getName())
                                    + "_" + img.width() + "x" + img.height() + ".png");
                            progress.runInBackground(canvasStep, p -> {
                                img.writePng(canvasFile,
                                        com.vjstb.ledscheme.ui.MaskImage.defaultStripRows(img.width()), p);
                                return null;
                            });
                            maskCount++;
                        }
                    }
                }

                // Схема загрузки машины(-) кофрами (см. ui.VehicleLoadVisualizerDialog, персистится в
                // Scene.vehicleLoadPlan) — по прямому запросу пользователя: «рендер схемы размещения
                // аналогично рендеру схем расключения». Только если визуализатор для этой сцены вообще
                // открывали и там что-то размещено — не создаём папку/файлы для сцен без раскладки.
                VehicleLoadPlan loadPlan = scene.getVehicleLoadPlan();
                if (doTransport && loadPlan != null && !loadPlan.getSections().isEmpty()) {
                    File transportFolder = new File(sceneFolder, "Транспорт");
                    int machineIndex = 0;
                    for (VehicleLoadSection section : loadPlan.getSections()) {
                        machineIndex++;
                        progress.step(scene.getName() + " · схема загрузки машины " + machineIndex);
                        VehicleType vt = model.getWorkspace().vehicleTypeById(section.getVehicleTypeId());
                        if (vt == null || section.getPlacements().isEmpty()) {
                            continue; // машина удалена из библиотеки или пуста — рисовать нечего
                        }
                        List<VehicleLoadSchemaImageWriter.PlacedCase> resolved = new java.util.ArrayList<>();
                        for (VehicleLoadPlacement pl : section.getPlacements()) {
                            CaseType ct = model.getWorkspace().caseTypeById(pl.getCaseTypeId());
                            if (ct == null) {
                                continue; // тип кофра удалён из библиотеки — пропускаем эту позицию
                            }
                            resolved.add(new VehicleLoadSchemaImageWriter.PlacedCase(ct, pl.getXMm(), pl.getYMm(),
                                    pl.isRotated(), pl.getStackCount(), pl.getNote()));
                        }
                        if (resolved.isEmpty()) {
                            continue;
                        }
                        transportFolder.mkdirs();
                        final int machineNo = machineIndex;
                        BufferedImage transportImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                settings.activeProfile(), () -> VehicleLoadSchemaImageWriter.render(vt, resolved,
                                        "Машина " + machineNo, dpiScale));
                        writeScheme(transportImg, transportFolder,
                                OutputPaths.sanitize(scene.getName() + " Машина " + machineIndex), docExportDpi);
                        jpegCount++;
                    }
                }

                // Карта подключения модулей: на каждый модульный экран картинки «Приёмные карты» и «Блоки питания»
                // (формат — как у схем расключения) и одна таблица .xlsx на сцену; сцена без модульных экранов
                // ничего не даёт
                if (doConnectionMap) {
                    connectionMapCount +=com.vjstb.ledscheme.ui.receiver.ConnectionMapExport.export(scene,
                            model.getWorkspace(), settings.activeProfile().getReceiverCardNumbering(),
                            settings.activeProfile().getModuleNumberFormat(), sceneFolder, dpiScale,
                            (img, dir, baseName) -> writeScheme(img, dir, baseName, docExportDpi),
                            progress::step);
                }

                // Планер пультовой: каждая раскладка сцены — выбранные виды картинками и спецификация текстом, в подпапку
                // «Пульт» сцены. Рисуют те же классы, что и окно планера, в оформлении экспорта (экранное/печатное).
                if (doControlRoom && !scene.getControlRoomLayouts().isEmpty()) {
                    File crFolder = new File(sceneFolder, "Пульт");
                    java.util.Set<String> usedNames = new java.util.HashSet<>();
                    for (com.vjstb.ledscheme.model.ControlRoomLayout layout : scene.getControlRoomLayouts()) {
                        String layoutName = OutputPaths.sanitize(scene.getName() + " " + layout.getName());
                        for (int k = 2; !usedNames.add(layoutName); k++) {
                            layoutName = OutputPaths.sanitize(scene.getName() + " " + layout.getName()) + " (" + k + ")";
                        }
                        for (com.vjstb.ledscheme.ui.room.ControlRoomExporter.View view
                                : controlRoomOptions.views()) {
                            if (!view.applicableTo(layout)) {
                                continue; // стоек нет — рисовать нечего
                            }
                            progress.step(scene.getName() + " · пульт «" + layout.getName() + "» · "
                                    + view.fileTag());
                            BufferedImage crImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings.activeProfile(),
                                    () -> com.vjstb.ledscheme.ui.room.ControlRoomExporter.render(model,
                                            scene.getName(), layout, view, dpiScale));
                            crFolder.mkdirs();
                            writeScheme(crImg, crFolder, OutputPaths.sanitize(layoutName + " " + view.fileTag()),
                                    docExportDpi);
                            controlRoomCount++;
                        }
                        if (controlRoomOptions.spec()) {
                            progress.step(scene.getName() + " · пульт «" + layout.getName() + "» · спецификация");
                            crFolder.mkdirs();
                            Files.writeString(new File(crFolder, OutputPaths.sanitize(layoutName + " Спецификация")
                                    + ".txt").toPath(),
                                    com.vjstb.ledscheme.ui.room.ControlRoomExporter.specText(model, layout),
                                    StandardCharsets.UTF_8);
                            controlRoomCount++;
                        }
                    }
                }

                // Таблица экранов сцены (то же, что кнопка «Экспорт экранов» этапа «Настройка»)
                if (doScreens && !scene.getScreens().isEmpty()) {
                    progress.step(scene.getName() + " · таблица экранов");
                    final ScreensExportOptions tableOptions = screensOptions;
                    BufferedImage tableImg = com.vjstb.ledscheme.ui.ExportRendering.run(settings.activeProfile(),
                            () -> SchemeRenderer.renderScreensOverviewImage(scene.getName(), model,
                                    scene.getScreens(), dpiScale, tableOptions.legend(), tableOptions.stats(),
                                    tableOptions.trusses(), tableOptions.trussLegend()));
                    sceneFolder.mkdirs();
                    writeScheme(tableImg, sceneFolder, OutputPaths.sanitize(scene.getName() + " Экраны"),
                            docExportDpi);
                    screensTableCount++;
                }

                // Пресеты под Resolume и After Effects — по файлу на каждый канвас сцены (то же, что кнопки
                // «Экспорт под …» этапа «Маски»), в подпапку «Пресеты» сцены
                File presetsFolder = new File(sceneFolder, "Пресеты");
                if (doResolume && !scene.getCanvases().isEmpty()) {
                    progress.step(scene.getName() + " · пресеты Resolume");
                    presetsFolder.mkdirs();
                    for (ContentCanvas c : scene.getCanvases()) {
                        String xml = com.vjstb.ledscheme.ui.ResolumePresetExporter.buildXml(c, scene, model);
                        String fname = "Resolume_" + OutputPaths.sanitize(scene.getName()) + "_"
                                + OutputPaths.sanitize(c.getName()) + ".xml";
                        Files.writeString(new File(presetsFolder, fname).toPath(), xml, StandardCharsets.UTF_8);
                        resolumeCount++;
                    }
                }
                if (doAfterEffects && !scene.getCanvases().isEmpty()) {
                    progress.step(scene.getName() + " · пресеты After Effects");
                    String sceneName = OutputPaths.sanitize(scene.getName());
                    com.vjstb.ledscheme.ui.MaskExportSet aeSet = new com.vjstb.ledscheme.ui.MaskExportSet();
                    for (ContentCanvas c : scene.getCanvases()) {
                        for (com.vjstb.ledscheme.model.CanvasPlacement pl : c.getPlacements()) {
                            Screen scr = findScreen(scene, pl.getScreenId());
                            if (scr == null) {
                                continue; // экран с тех пор удалён из сцены
                            }
                            com.vjstb.ledscheme.ui.MaskImage img = com.vjstb.ledscheme.ui.MaskImage.screen(scr,
                                    model.typeOf(scr), model.getWorkspace(),
                                    PixelGridRenderer.GridRenderOptions.defaultForScreen(scr));
                            aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.maskFilename(sceneName, scr,
                                    img.width(), img.height()),
                                    com.vjstb.ledscheme.ui.MaskExportSet.screenLabel(scene, scr, false), img);
                        }
                        aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.gapMaskFilename(sceneName, c),
                                com.vjstb.ledscheme.ui.MaskExportSet.canvasLabel(scene, c, false) + " (пустоты)",
                                com.vjstb.ledscheme.ui.MaskImage.canvasGap(c, scene, model));
                        aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.overlayFilename(sceneName, c),
                                com.vjstb.ledscheme.ui.MaskExportSet.canvasLabel(scene, c, false) + " (разметка)",
                                com.vjstb.ledscheme.ui.MaskImage.canvasOverlay(c, scene, model));
                    }
                    presetsFolder.mkdirs();
                    // PNG пишутся потоково в фоне со своим окном прогресса и «Отменой» (решение D7)
                    aeSet.writeAll(this, "Экспорт под After Effects — " + scene.getName(), presetsFolder);
                    for (ContentCanvas c : scene.getCanvases()) {
                        String jsx = com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.buildJsx(c, scene, model,
                                sceneName);
                        String jsxName = "AE_" + sceneName + "_" + OutputPaths.sanitize(c.getName()) + ".jsx";
                        // BOM обязателен: без него ExtendScript читает файл в системной кодировке, и кириллица
                        // в именах PNG («Маска», «Пустоты») превращается в мусор -> «файл не найден».
                        Files.writeString(new File(presetsFolder, jsxName).toPath(), "\uFEFF" + jsx,
                                StandardCharsets.UTF_8);
                        afterEffectsCount++;
                    }
                }
            }

            if (doReport) {
                progress.step("Сводка по проекту");
                // в пакете файл называется «отчёт», отдельной кнопкой — «сводка» (как и раньше)
                reportFile = new File(folder, OutputPaths.sanitize(project.getName())
                        + (single ? "_сводка.txt" : "_отчёт.txt"));
                Files.writeString(reportFile.toPath(), report, StandardCharsets.UTF_8);
            }

            // Спецификация — отдельный файл на КАЖДУЮ сцену, в её папке (запрос 2026-09-30, решение D6);
            // общепроектного <Проект>_спецификация.xlsx больше нет.
            if (doSpec) {
                for (Scene scene : project.getScenes()) {
                    progress.step(scene.getName() + " · спецификация оборудования");
                    specFiles.add(writeSceneSpec(project, scene, folder));
                }
            }

            progress.close();
            StringBuilder done = new StringBuilder("Готово.");
            if (doPower || doSignal || doTransport) {
                done.append("\nСхем сохранено: ").append(jpegCount);
            }
            if (doMasks) {
                done.append("\nМасок сохранено: ").append(maskCount);
            }
            if (doScreens) {
                done.append("\nТаблиц экранов: ").append(screensTableCount);
            }
            if (doConnectionMap) {
                done.append("\nФайлов карты подключения модулей: ").append(connectionMapCount);
            }
            if (doControlRoom) {
                done.append("\nФайлов Планера пультовой: ").append(controlRoomCount);
            } else if (controlRoomMissing) {
                done.append("\nПланер пультовой: раскладок в проекте нет");
            }
            if (doResolume) {
                done.append("\nФайлов Resolume: ").append(resolumeCount);
            }
            if (doAfterEffects) {
                done.append("\nСкриптов After Effects: ").append(afterEffectsCount);
            }
            if (reportFile != null) {
                done.append("\n").append(single ? "Сводка: " : "Отчёт: ").append(reportFile.getName());
            }
            if (doSpec) {
                done.append("\n").append(specFilesSummary(specFiles, folder));
            }
            done.append("\n\nОткрыть папку?");
            int answer = JOptionPane.showConfirmDialog(this, done.toString(),
                    single ? "Экспорт: " + parts.iterator().next().label() : "Пакет документации сформирован",
                    JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) {
                openFolder(folder);
            }
        } catch (java.util.concurrent.CancellationException cancelled) {
            if (progress != null) {
                progress.close();
            }
            JOptionPane.showMessageDialog(this, "Экспорт отменён — недописанный файл удалён.", "Отменено",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            if (progress != null) {
                progress.close();
            }
            JOptionPane.showMessageDialog(this, "Ошибка экспорта: " + ex.getMessage(), "Ошибка",
                    JOptionPane.ERROR_MESSAGE);
        } finally {
            if (progress != null) {
                progress.close();
            }
            if (switchesScene) {
                model.selectScene(origScene);
                model.selectScreen(origScreen);
                model.selectSchemaSheet(origPowerSheet);
                model.selectSchemaSheet(origSignalSheet);
            }
        }
    }

    /** Пишет спецификацию одной сцены в {@code <папка>/<Сцена>/<Проект>_<Сцена>_
     *  спецификация.xlsx} ({@link OutputPaths#sceneSpecFile}) и возвращает файл. Сцена без
     *  экранов и схем тоже даёт файл (пустые листы) — набор файлов предсказуем: по одному
     *  на каждую сцену проекта. */
    /** Строки спецификации «не из схемы»: карты/блоки питания модульных экранов и проекторы с линзами проекционных
     *  плоскостей (v3.0) — они стоят на экране/поверхности, а не в схеме, поэтому идут отдельным столбцом. */
    private List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> sceneExtraSpecRows(Scene scene) {
        List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> rows = new java.util.ArrayList<>(
                com.vjstb.ledscheme.service.ModularSpecCalc.rows(scene, model.getWorkspace()));
        rows.addAll(com.vjstb.ledscheme.service.ProjectorSpecCalc.rows(scene, model::equipmentPresetById));
        return rows;
    }

    private File writeSceneSpec(Project project, Scene scene, File root) throws java.io.IOException {
        File specFile = OutputPaths.sceneSpecFile(root, project, scene);
        specFile.getParentFile().mkdirs();
        try (Workbook specWorkbook = buildEquipmentSpecWorkbook(project, scene)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.write(specWorkbook, specFile);
        }
        return specFile;
    }

    /** Строки итогового диалога со всеми файлами спецификаций (относительно папки
     *  экспорта, чтобы было видно, в какой сцене какой). */
    private static String specFilesSummary(List<File> specFiles, File root) {
        StringBuilder sb = new StringBuilder("Спецификации (" + specFiles.size() + "):");
        java.nio.file.Path rootPath = root.toPath();
        for (File f : specFiles) {
            sb.append("\n  ").append(rootPath.relativize(f.toPath()).toString().replace('\\', '/'));
        }
        return sb.toString();
    }

    /** Второй файл пакета документации — "сколько чего понадобится" ДЛЯ ОДНОЙ СЦЕНЫ:
     *  кабинеты (по типу, из фактического состава экранов), оборудование схем (по типу
     *  узла + подписи, БЕЗ узлов-экранов — это ссылки, не отдельное оборудование)
     *  и спецификация коммутации (см. {@link #addWiringSheets}). Никаких нагрузок/
     *  весов/цепочек здесь — это в отчёте (см. generate()) — тут только количества.
     *  Табличный формат (.xlsx, лист на раздел) вместо plain-text — спецификацию
     *  удобно открыть/отфильтровать/досчитать прямо в Excel.
     *
     *  <p>Запрос пользователя 2026-09-30 (решения D1/D6): раньше это был ОДИН файл на
     *  весь проект, складывавший все сцены; теперь все листы считаются только по сцене
     *  {@code scene}, а оборудование и коммутация внутри неё разнесены по колонкам-схемам
     *  (агрегация — {@link com.vjstb.ledscheme.service.SceneSpecCalc}, без «Итого»). */
    Workbook buildEquipmentSpecWorkbook(Project project, Scene scene) { // package-private ради теста
        Workbook wb = com.vjstb.ledscheme.service.SpecXlsxWriter.newWorkbook();

        Sheet info = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Инфо", "Параметр", "Значение");
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, "Проект", project.getName());
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, "Сцена", scene.getName());
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, "Дата",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(info, 2);

        // Схемы сцены (питание, затем сигнал, по порядку листов) — колонки оборудования и
        // коммутации, решение D1; кабинеты/конструктив/фермы от схем не зависят.
        List<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData> sheets =
                com.vjstb.ledscheme.service.SceneSpecCalc.sheetsOf(model, scene);
        List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns =
                com.vjstb.ledscheme.service.SceneSpecCalc.columns(sheets);

        java.util.Map<CabinetType, Integer> cabinets =
                com.vjstb.ledscheme.service.SceneSpecCalc.cabinetCounts(model, scene);
        // Заголовок и числовые ячейки мощности переключаются вместе (Вт<->кВт) --
        // единица в заголовке обязана совпадать с тем, что реально лежит в ячейках,
        // иначе таблица врёт молча (в отличие от текстовых мест выше, здесь нельзя
        // просто использовать UiKit.fmtPower -- ячейка должна остаться числом для
        // формул/сортировки в Excel, не строкой с суффиксом единицы).
        boolean xlsxKw = settings.activeProfile().isPowerUnitKw();
        double powerScale = xlsxKw ? 1.0 / 1000.0 : 1.0;
        String powerUnit = xlsxKw ? "кВт" : "Вт";
        Sheet cabinetsSheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Кабинеты",
                "Тип", "Кол-во, шт", "Мощность, " + powerUnit + "/шт", "Мощность всего, " + powerUnit,
                "Вес, кг/шт", "Вес всего, кг",
                "Линий питания, шт/кабинет", "Линий питания всего", "Линий сигнала, шт/кабинет", "Линий сигнала всего");
        for (var entry : cabinets.entrySet()) {
            CabinetType t = entry.getKey();
            int qty = entry.getValue();
            // Линии питания/сигнала на кабинет (CabinetType#powerConnectorsNeeded/
            // signalConnectorsNeeded, 0 = встроено/сквозная коммутация) — раньше в
            // спецификацию не попадали вообще, хотя это параметр каждого типа кабинета
            // (баг-репорт 2026-09-25, проект «Бармицва»: все кабинеты Dicolor с 1 линией
            // питания и 1 линией сигнала, а в спецификации про линки ни слова).
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(cabinetsSheet, t.getName(), qty,
                    t.getPowerConsumptionW() * powerScale, t.getPowerConsumptionW() * qty * powerScale,
                    t.getWeightKg(), t.getWeightKg() * qty,
                    t.getPowerConnectorsNeeded(), t.getPowerConnectorsNeeded() * qty,
                    t.getSignalConnectorsNeeded(), t.getSignalConnectorsNeeded() * qty);
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(cabinetsSheet, 10);

        // Оборудование общей схемы (щиты/дистрибьюторы/конвертеры/медиасерверы/
        // контроллеры/прочее) — узлы-экраны не считаются: это ссылка на уже
        // посчитанный выше экран, а не отдельная физическая единица оборудования.
        // Группируется по (режим схемы, тип узла, подпись) — одинаково подписанные
        // узлы одного типа считаются одной моделью оборудования; каждая схема сцены —
        // отдельная колонка (запрос 2026-09-30, решение D1, см. SceneSpecCalc#equipment).
        List<com.vjstb.ledscheme.service.SceneSpecCalc.EquipmentRow> equipment =
                com.vjstb.ledscheme.service.SceneSpecCalc.equipment(sheets, model::categoryLabel);
        // Модульные экраны (docs/receiver-cards/PLAN.md, раздел 7): приёмные карты, блоки питания, шлейфы и кабели
        // питания по моделям. Они стоят на ЭКРАНЕ, а не в схеме, поэтому для них отдельный последний столбец
        // «Экраны сцены»; в сцене без модульных экранов столбца нет и лист прежний.
        List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> modularRows = sceneExtraSpecRows(scene);
        String[] equipmentHeaders = schemaColumnHeaders(columns, "Схема", "Тип узла", "Подпись");
        if (!modularRows.isEmpty()) {
            equipmentHeaders = java.util.Arrays.copyOf(equipmentHeaders, equipmentHeaders.length + 1);
            equipmentHeaders[equipmentHeaders.length - 1] = "Экраны сцены";
        }
        Sheet equipmentSheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Оборудование",
                equipmentHeaders);
        for (var row : equipment) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(equipmentSheet,
                    specRow(new Object[]{row.modeLabel(), row.typeLabel(), row.label()}, row.counts()));
        }
        for (var m : modularRows) {
            Object[] cells = new Object[equipmentHeaders.length];
            cells[0] = m.modeLabel();
            cells[1] = m.category();
            cells[2] = m.label();
            cells[equipmentHeaders.length - 1] = m.count();
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(equipmentSheet, cells);
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(equipmentSheet, equipmentHeaders.length);

        java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
                com.vjstb.ledscheme.model.SchemaEdge, Integer> edgeColor = unlabeledEdgeColorResolver();
        com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring = com.vjstb.ledscheme.service.SceneSpecCalc.wiring(
                sheets, model::cableLengthProfileByName, wireType -> {
                    com.vjstb.ledscheme.model.CableType adapter = model.cableTypeByLabel(wireType);
                    return adapter == null ? null : adapter.getFixedLengthM();
                }, edgeColor);
        addWiringSheets(wb, wiring, columns);
        addStructureSheet(wb, scene);
        addFloorSheet(wb, scene);
        addTrussSheet(wb, scene);
        addOverallEquipmentSheet(wb, scene, cabinets, equipment, wiring, sheets, edgeColor, columns);
        // Лист "Общий список" физически создаётся последним (нужны уже посчитанные
        // выше карты/агрегаты остальных листов), но по прямому запросу пользователя
        // должен идти визуально СРАЗУ ПОСЛЕ "Инфо" — переставляем позицию листа в
        // книге отдельно от порядка его заполнения (POI: индекс 0 = "Инфо").
        wb.setSheetOrder("Общий список", 1);
        return wb;
    }

    /** Цвет линии связи БЕЗ подписи для спецификации (RGB) — тот же, которым она нарисована на
     *  схеме: свой цвет связи, иначе цвет роли гнезда-источника (сигнал) / номинала разъёма
     *  (питание) активного пресета оформления ({@code SchemaCanvasPanel#edgeDefaultColor}).
     *  {@code null} — линия цвета пресета по умолчанию (зависит от темы, в спецификацию не
     *  выносится). */
    private java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
            com.vjstb.ledscheme.model.SchemaEdge, Integer> unlabeledEdgeColorResolver() {
        com.vjstb.ledscheme.ui.SchemaStyle style = com.vjstb.ledscheme.ui.SchemaStyle
                .forPreset(settings.activeProfile().effectiveExportSchemaStylePreset());
        return (sheet, edge) -> {
            if (edge.getColor() != null) {
                return edge.getColor() & 0xFFFFFF;
            }
            com.vjstb.ledscheme.model.SchemaNode from = null;
            for (com.vjstb.ledscheme.model.SchemaNode n : sheet.nodes()) {
                if (n.getId().equals(edge.getFromNodeId())) {
                    from = n;
                    break;
                }
            }
            java.awt.Color c;
            if (sheet.mode() == com.vjstb.ledscheme.model.SchemaMode.POWER) {
                c = style.powerNominalLineColor(model.edgeSourceConnectorType(from, edge.getFromPortId()));
            } else {
                var role = model.edgeSourceRole(from, edge.getFromPortId());
                c = role != null ? style.roleLineColor(role) : null;
            }
            return c != null ? c.getRGB() & 0xFFFFFF : null;
        };
    }

    /** Заголовки листа: фиксированные колонки + по колонке на схему сцены (названия схем
     *  уже разведены в {@code SceneSpecCalc#columns}), опционально завершающие. */
    private static String[] schemaColumnHeaders(
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns, String... fixed) {
        String[] headers = new String[fixed.length + columns.size()];
        System.arraycopy(fixed, 0, headers, 0, fixed.length);
        for (int i = 0; i < columns.size(); i++) {
            headers[fixed.length + i] = columns.get(i).title();
        }
        return headers;
    }

    /** Значения строки: фиксированные ячейки + число по каждой схеме ({@code 0} — пустая
     *  ячейка: позиции нет в этой схеме). */
    private static Object[] specRow(Object[] fixed, int[] counts) {
        Object[] row = new Object[fixed.length + counts.length];
        System.arraycopy(fixed, 0, row, 0, fixed.length);
        for (int i = 0; i < counts.length; i++) {
            row[fixed.length + i] = com.vjstb.ledscheme.service.SceneSpecCalc.cell(counts, i);
        }
        return row;
    }

    /** Спецификация наземного конструктива (см. {@code service.StructureCalc},
     *  STRUCTURE_CALC_NOTES.md) — по одной строке на КАЖДЫЙ экран сцены с {@code mountType ==
     *  STRUCTURE}, посчитанной от РЕАЛЬНО расставленных в 3D деталей ({@code
     *  StructureCalc.compute}, тот же вызов, что и {@code SetupStagePanel
     *  #buildStructureSpec} — единственный источник правды, не отдельно
     *  накапливаемый список). Экранов без этого способа монтажа просто нет в списке —
     *  лист может остаться пустым (только заголовок), это нормально для сцены без
     *  ни одного конструктива.
     *
     * <p>Столбец «Рам, шт» — ОБЩЕЕ число (вертикальные + перемычки + секции базы, см.
     * {@code StructureCalc.Result#totalFrameCount} javadoc), не три отдельных столбца, как
     * раньше — по прямому указанию пользователя (2026-08-20): это физически один и тот же
     * каталожный тип рамы. */
    private void addStructureSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Конструктив",
                "Сцена", "Экран", "Рам, шт", "Стаканов, шт", "Болтов, шт", "Требуемый балласт, кг",
                "Отгрузов, шт");
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE) {
                continue;
            }
            CabinetType type = model.typeOf(scr);
            com.vjstb.ledscheme.service.StructureCalc.Result r =
                    com.vjstb.ledscheme.service.StructureCalc.compute(scr, type, model.getWorkspace());
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    r.totalFrameCount(), r.cupCount(), r.boltCount(), r.requiredBallastKg(),
                    r.ballastContainerCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 7);
    }

    /** Название рамы/стакана пола для спецификации: запись библиотеки не выбрана (или
     *  удалена) — явная пометка, а не пустая ячейка, чтобы позиция не потерялась в закупке. */
    private static String floorFrameLabel(com.vjstb.ledscheme.service.FloorCalc.Result r) {
        return r.frameTypeName() != null ? r.frameTypeName() : "Рама (не выбрана в библиотеке)";
    }

    private static String floorCupLabel(com.vjstb.ledscheme.service.FloorCalc.Result r) {
        return r.cupTypeName() != null ? r.cupTypeName() : "Стакан (не выбран в библиотеке)";
    }

    /** Спецификация напольного каркаса (см. {@code service.FloorCalc}, запрос 2026-10-01) —
     *  по строке на каждый экран сцены с {@code mountType == FLOOR}, тот же {@code
     *  FloorCalc.compute}, что и «Рассчитать пол» в «Сетапе». ОТДЕЛЬНЫЙ лист, а не строки в
     *  «Конструктиве»: у башен свои столбцы (балласт/отгрузы), у пола — ножки/зубы, смешение в
     *  одной таблице давало бы пустые столбцы у половины строк, а сумма «Рам» по листу
     *  складывала бы башенные и напольные рамы, которые считаются по разным правилам.
     *
     * <p>Только ПОЗИЦИИ закупки — рамы, стаканы, болты, ножки, зубы. Число стыков и
     * неопёртые кабинеты сюда сознательно не выводятся (правка пользователя 2026-10-01: это
     * вспомогательная информация калькулятора, она есть в окне «Рассчитать пол»). */
    private void addFloorSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Напольный каркас",
                "Сцена", "Экран", "Рама", "Рам, шт", "Стакан", "Стаканов, шт", "Болтов, шт", "Ножек, шт",
                "Зубов, шт");
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.FLOOR) {
                continue;
            }
            com.vjstb.ledscheme.service.FloorCalc.Result r =
                    com.vjstb.ledscheme.service.FloorCalc.compute(scr, model.typeOf(scr), model.getWorkspace());
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    floorFrameLabel(r), r.frameCount(), floorCupLabel(r), r.cupCount(), r.boltCount(),
                    r.legCount(), r.toothCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 9);
    }

    /** Спецификация фермы подвеса (см. {@code service.TrussCalc}, RIGGING_CALC_NOTES.md) —
     *  по одной строке на каждый экран сцены с {@code mountType == RIGGED} и выбранным {@code
     *  riggingTrussProfileId} (по образцу {@link #addStructureSheet} — экраны без выбранного
     *  профиля просто отсутствуют в списке, лист может остаться пустым). Тот же {@code
     *  TrussCalc.compute}, что и {@code SetupStagePanel#buildTrussSpec} — единственный
     *  источник правды. */
    private void addTrussSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Фермы",
                "Сцена", "Экран", "Тип фермы", "Целевая длина, мм", "Отступ слева, мм", "Отступ справа, мм",
                "Комплект", "Сегментов, шт", "Стыков, шт", "Пальцев, шт", "Шпилек, шт",
                "Бобышек, шт (в комплекте фермы)");
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingTrussProfileId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.TrussProfile profile =
                    model.getWorkspace().trussProfileById(scr.getRiggingTrussProfileId());
            com.vjstb.ledscheme.service.TrussCalc.Result r = com.vjstb.ledscheme.service.TrussCalc.compute(
                    scr, model.typeOf(scr), model.getWorkspace());
            String kitText = r.pieces() == null ? "каталог пуст"
                    : r.pieces().stream()
                            .map(p -> UiKit.fmt(p.lengthM()) + "м × " + p.count())
                            .collect(java.util.stream.Collectors.joining(", "));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    profile != null ? profile.getName() : "(запись удалена)", r.targetLengthMm(),
                    r.leftOffsetMm(), r.rightOffsetMm(), kitText, r.totalPieceCount(), r.jointCount(),
                    r.pinCount(), r.clipCount(), r.spigotCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 12);
    }

    /** Лист «Общий список» — по прямому запросу пользователя, ОДНА сводная таблица
     *  абсолютно всего оборудования сцены сразу, а не по отдельным листам ниже
     *  (Кабинеты/Оборудование/Конструктив/Коммутация — те остаются, это ДОПОЛНИТЕЛЬНЫЙ
     *  обзорный лист, не замена). Каждая категория — те же данные, что и в
     *  соответствующем детальном листе, просто агрегированные в одну плоскую таблицу
     *  «Категория / Наименование / Кол-во / Ед.»; строки «Оборудование» и «Коммутация»
     *  зависят от схем, поэтому для них «Кол-во» пусто, а числа лежат в колонках-схемах
     *  справа (запрос 2026-09-30, решение D1: одна позиция разных схем — одна строка,
     *  «Итого» нет — не знаем, какие блоки схем общие):
     *  <ul>
     *  <li>Кабинеты — из уже посчитанной карты {@code cabinets} (см. вызывающий метод);</li>
     *  <li>Оборудование общей схемы — из {@code equipment} (те же строки, что у листа
     *  «Оборудование»);</li>
     *  <li>Такелаж — лебёдки/тали (по {@code riggingHoistTypeId}), количество = сумма
     *  {@code riggingPointsCount} экранов сцены с этой моделью (одна лебёдка на точку подвеса);</li>
     *  <li>Конструктив — просуммированные по ВСЕМ экранам сцены с {@code mountType == STRUCTURE}
     *  счётчики {@code StructureCalc.compute} (детализация по экранам — на листе
     *  «Конструктив»);</li>
     *  <li>Напольный каркас — экраны с {@code mountType == FLOOR}, {@code FloorCalc.compute}:
     *  рамы и стаканы по названию из библиотеки, болты/ножки/зубы суммами (детализация — лист
     *  «Напольный каркас»; стыки не выводятся);</li>
     *  <li>Коммутация — по типу провода и длине куска количество кусков по схемам (с учётом
     *  сплайсовки, как на листе «Коммутация — сводная»; состав сплайсованных линий — на
     *  листе «Коммутация — сплайсовка»).</li>
     *  </ul>
     */
    private void addOverallEquipmentSheet(Workbook wb, Scene scene,
            java.util.Map<CabinetType, Integer> cabinets,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.EquipmentRow> equipment,
            com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData> sheets,
            java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
                    com.vjstb.ledscheme.model.SchemaEdge, Integer> edgeColor,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Общий список",
                schemaColumnHeaders(columns, "Категория", "Наименование", "Кол-во", "Ед."));
        int schemaCols = columns.size();

        for (var entry : cabinets.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Кабинеты", entry.getKey().getName(),
                    entry.getValue(), "шт");
        }
        // Линки кабинетов (число отдельных линий питания/сигнала, которые нужно развести
        // на каждый тип кабинета) — по строке на тип, где они заданы (0 = встроено, не
        // считаем); см. лист «Кабинеты».
        for (var entry : cabinets.entrySet()) {
            CabinetType t = entry.getKey();
            if (t.getPowerConnectorsNeeded() > 0) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Линки",
                        "Линии питания: " + t.getName(), t.getPowerConnectorsNeeded() * entry.getValue(), "шт");
            }
            if (t.getSignalConnectorsNeeded() > 0) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Линки",
                        "Линии сигнала: " + t.getName(), t.getSignalConnectorsNeeded() * entry.getValue(), "шт");
            }
        }
        for (var row : equipment) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specRow(
                    new Object[]{"Оборудование", row.typeLabel() + ": " + row.label() + " (" + row.modeLabel() + ")",
                            null, "шт"}, row.counts()));
        }

        // Модульные экраны: карты, блоки питания, шлейфы и кабели питания (см. лист «Оборудование»)
        for (var m : sceneExtraSpecRows(scene)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, m.category(), m.label(), m.count(), "шт");
        }

        java.util.LinkedHashMap<String, Integer> hoists = new java.util.LinkedHashMap<>();
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingHoistTypeId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.HoistType hoist =
                    model.getWorkspace().hoistTypeById(scr.getRiggingHoistTypeId());
            if (hoist != null) {
                hoists.merge(hoist.getName(), scr.getRiggingPointsCount(), Integer::sum);
            }
        }
        for (var entry : hoists.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Такелаж", entry.getKey(), entry.getValue(),
                    "шт");
        }

        // Фермы -- сегменты/крепёж стыков, просуммированные по каждому профилю библиотеки
        // (см. addTrussSheet за детализацией по экранам). Сегменты -- отдельная строка НА
        // КАЖДУЮ длину куска (см. trussSegmentsByLength), не одна общая сумма -- общее число
        // сегментов бесполезно для закупки, нужно знать именно сколько кусков какой длины
        // (баг-репорт 2026-09-16 "важно видеть количества по длинам сегментов"). Крепёж -- 3
        // отдельные строки, не одна: бобышки обычно уже установлены в торцах фермы заводом
        // (не закупаются отдельно), а пальцы/шпильки -- расходники, которые нужно добрать
        // (см. javadoc TrussCalc.SPIGOTS_PER_JOINT/PINS_PER_JOINT/CLIPS_PER_JOINT).
        java.util.LinkedHashMap<String, int[]> trusses = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, java.util.LinkedHashMap<Double, Integer>> trussSegmentsByLength =
                new java.util.LinkedHashMap<>();
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingTrussProfileId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.TrussProfile profile =
                    model.getWorkspace().trussProfileById(scr.getRiggingTrussProfileId());
            if (profile == null) {
                continue;
            }
            com.vjstb.ledscheme.service.TrussCalc.Result r = com.vjstb.ledscheme.service.TrussCalc.compute(
                    scr, model.typeOf(scr), model.getWorkspace());
            if (r.pieces() == null) {
                continue;
            }
            trusses.merge(profile.getName(),
                    new int[]{r.pinCount(), r.clipCount(), r.spigotCount()},
                    (a, bb) -> new int[]{a[0] + bb[0], a[1] + bb[1], a[2] + bb[2]});
            java.util.LinkedHashMap<Double, Integer> byLength =
                    trussSegmentsByLength.computeIfAbsent(profile.getName(), k -> new java.util.LinkedHashMap<>());
            for (com.vjstb.ledscheme.service.CableSpecCalc.Piece piece : r.pieces()) {
                byLength.merge(piece.lengthM(), piece.count(), Integer::sum);
            }
        }
        for (var entry : trusses.entrySet()) {
            String trussName = entry.getKey();
            for (var lenEntry : trussSegmentsByLength.get(trussName).entrySet()) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Фермы",
                        trussName + " — сегментов " + UiKit.fmt(lenEntry.getKey()) + "м", lenEntry.getValue(), "шт");
            }
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Фермы", trussName + " — пальцев",
                    entry.getValue()[0], "шт");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Фермы", trussName + " — шпилек",
                    entry.getValue()[1], "шт");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Фермы",
                    trussName + " — бобышек (в комплекте фермы)", entry.getValue()[2], "шт");
        }

        // Рамы -- ОДНО общее число (вертикальные + перемычки + секции базы), не три строки, по
        // прямому указанию пользователя (2026-08-20, см. StructureCalc.Result#totalFrameCount
        // javadoc) -- физически один и тот же каталожный тип рамы.
        int structureFrames = 0;
        int structureCups = 0;
        int structureBolts = 0;
        int structureBallastContainers = 0;
        double structureBallastKg = 0;
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE) {
                continue;
            }
            com.vjstb.ledscheme.service.StructureCalc.Result r = com.vjstb.ledscheme.service.StructureCalc
                    .compute(scr, model.typeOf(scr), model.getWorkspace());
            structureFrames += r.totalFrameCount();
            structureCups += r.cupCount();
            structureBolts += r.boltCount();
            structureBallastContainers += r.ballastContainerCount();
            structureBallastKg += r.requiredBallastKg();
        }
        if (structureFrames + structureCups + structureBolts + structureBallastContainers > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Конструктив", "Рамы", structureFrames, "шт");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Конструктив", "Стаканы", structureCups, "шт");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Конструктив", "Болты", structureBolts, "шт");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Конструктив", "Отгрузы",
                    structureBallastContainers, "шт (" + UiKit.fmt(structureBallastKg) + " кг балласта)");
        }

        // Напольный каркас (FLOOR, см. addFloorSheet) -- своя категория, НЕ слита с
        // «Конструктивом»: башенные рамы выше считаются по другим правилам, и пользователь
        // должен видеть, сколько рам уходит именно под пол. Рамы и стаканы -- по названию
        // записи библиотеки (у разных экранов могут быть разные), болты/ножки/зубы -- общими
        // суммами. Стыки не выводятся (правка пользователя 2026-10-01, см. addFloorSheet).
        java.util.LinkedHashMap<String, Integer> floorFrames = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Integer> floorCups = new java.util.LinkedHashMap<>();
        int floorBolts = 0;
        int floorLegs = 0;
        int floorTeeth = 0;
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.FLOOR) {
                continue;
            }
            com.vjstb.ledscheme.service.FloorCalc.Result r =
                    com.vjstb.ledscheme.service.FloorCalc.compute(scr, model.typeOf(scr), model.getWorkspace());
            if (r.frameCount() > 0) {
                floorFrames.merge(floorFrameLabel(r), r.frameCount(), Integer::sum);
            }
            if (r.cupCount() > 0) {
                floorCups.merge(floorCupLabel(r), r.cupCount(), Integer::sum);
            }
            floorBolts += r.boltCount();
            floorLegs += r.legCount();
            floorTeeth += r.toothCount();
        }
        for (var entry : floorFrames.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Напольный каркас", "Рамы: " + entry.getKey(),
                    entry.getValue(), "шт");
        }
        for (var entry : floorCups.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Напольный каркас",
                    "Стаканы: " + entry.getKey(), entry.getValue(), "шт");
        }
        if (floorBolts > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Напольный каркас", "Болты", floorBolts, "шт");
        }
        if (floorLegs > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Напольный каркас", "Ножки", floorLegs, "шт");
        }
        if (floorTeeth > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, "Напольный каркас", "Зубы", floorTeeth, "шт");
        }

        // Кабель с каталогом длин — итоговое количество кусков по длинам (с учётом сплайсовки),
        // как на листе «Коммутация — сводная»; без каталога — число линий (запрос 2026-10-04).
        for (var row : com.vjstb.ledscheme.service.SceneSpecCalc.wireSpecRows(wiring, sheets,
                model::cableLengthProfileByName, edgeColor)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specRow(
                    new Object[]{"Коммутация", row.label(), null, row.unit()}, row.counts()));
        }

        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 4 + schemaCols);
    }

    /** Спецификация коммутации: провода/линии, подписанные структурированно (N×тип)
     *  на стрелках общих схем питания/сигнала СЦЕНЫ. Два листа: «Коммутация — сводная»
     *  (минимально необходимый комплект кусков кабеля каждой длины) и «Коммутация —
     *  сплайсовка» (какие именно линии не покрылись одним куском и из чего собран их
     *  комплект — для наглядности). Каждая схема сцены — своя колонка, комплект кусков
     *  считается по схеме отдельно (запрос 2026-09-30, решение D1; расчёт — {@link
     *  com.vjstb.ledscheme.service.SceneSpecCalc#wiring}). Для типа провода с каталогом
     *  длин в библиотеке (см. model.CableLengthProfile — однородный кабель) связь
     *  комплектуется минимально необходимым набором кусков каталога, иначе, если это
     *  зарегистрированный переходник (см. model.CableType) с фиксированной длиной,
     *  показывается она; иначе — свободный текст, просто количество и метраж. */
    private void addWiringSheets(Workbook wb,
            com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns) {
        int n = columns.size();

        String[] purchaseHeaders = new String[3 + n + 1];
        purchaseHeaders[0] = "Схема";
        purchaseHeaders[1] = "Тип провода";
        purchaseHeaders[2] = "Длина куска, м";
        for (int i = 0; i < n; i++) {
            purchaseHeaders[3 + i] = columns.get(i).title();
        }
        purchaseHeaders[3 + n] = "Примечание";
        Sheet purchase = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Коммутация — сводная",
                purchaseHeaders);
        Sheet splices = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, "Коммутация — сплайсовка",
                schemaColumnHeaders(columns, "Схема", "Тип провода", "Требуемая длина линии, м", "Состав комплекта"));

        for (var row : wiring.purchase()) {
            Object[] cells = new Object[3 + n + 1];
            cells[0] = row.modeLabel();
            cells[1] = row.wireType();
            cells[2] = row.lengthM();
            for (int i = 0; i < n; i++) {
                cells[3 + i] = com.vjstb.ledscheme.service.SceneSpecCalc.cell(row.counts(), i);
            }
            cells[3 + n] = row.note();
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(purchase, cells);
        }
        for (var row : wiring.splices()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(splices, specRow(
                    new Object[]{row.modeLabel(), row.wireType(), row.rawLengthM(), row.kit()}, row.lineCounts()));
        }

        if (wiring.uncountedEdges() > 0) {
            Object[] cells = new Object[3 + n + 1];
            cells[3 + n] = wiring.uncountedEdges() + " связей без структурированной подписи не учтены в подсчёте";
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(purchase, cells);
        }

        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(purchase, 4 + n);
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(splices, 4 + n);
    }

    /** id экранов сцены, через которые проходит хотя бы одна непустая цепочка выбранного режима
     *  (питание/сигнал) — только они рисуются в файле «_Все экраны сцены» (запрос 2026-10-05). Цепочка,
     *  идущая на соседний экран, делает «затронутыми» оба. */
    private java.util.Set<String> screenIdsWithChains(Scene scene, boolean power) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Screen scr : scene.getScreens()) {
            boolean touched = power
                    ? model.powerChainsTouchingScreen(scr).stream().anyMatch(c -> !c.getCabinetInstanceIds().isEmpty())
                    : model.signalChainsTouchingScreen(scr).stream().anyMatch(c -> !c.getCabinetInstanceIds().isEmpty());
            if (touched) {
                ids.add(scr.getId());
            }
        }
        return ids;
    }

    private void openFolder(File dir) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir);
            }
        } catch (Exception ignored) {
            // не критично
        }
    }

    @Override
    public String stageId() {
        return com.vjstb.ledscheme.ui.StageSwitcher.OUTPUT;
    }
}
