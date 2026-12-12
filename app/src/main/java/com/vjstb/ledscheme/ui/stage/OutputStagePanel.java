package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.ui.DocumentText;
import com.vjstb.ledscheme.i18n.UiText;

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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import static com.vjstb.ledscheme.ui.OutputPaths.term;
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
    private final java.util.Map<OutputPart, java.util.List<java.awt.Component>> partRows = new java.util.EnumMap<>(OutputPart.class);
    private File chosenFolder;

    public OutputStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        com.vjstb.ledscheme.service.Modules.addChangeListener(this::refreshConnectionMapRow);
        setLayout(new com.vjstb.ledscheme.ui.StageLayerLayout());
        add(new ContextBar(model, false), BorderLayout.NORTH);
        add(buildBody(), BorderLayout.CENTER);
        model.addListener(this::refreshFolderField);
        model.addListener(this::refreshConnectionMapRow);
        refreshFolderField();
        refreshConnectionMapRow();
    }

    /** Показывает строку «Карта подключения модулей», пока в проекте есть модульный экран. */
    private void refreshConnectionMapRow() {
        partRows.forEach((part, row) -> row.forEach(component -> component.setVisible(part.available())));
        boolean visible = OutputPart.CONNECTION_MAP.available() && com.vjstb.ledscheme.ui.receiver.ConnectionMapExport.projectHasModularScreen(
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
        folderField.setText(f != null ? f.getAbsolutePath() : UiText.get("stageOutput", "project.selectHint"));
    }

    private JPanel buildBody() {
        JPanel body = UiKit.vbox();
        body.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel folderRow = new JPanel(new BorderLayout(6, 0));
        folderField.setEditable(false);
        folderField.setText(UiText.get("stageOutput", "folder.none"));
        JButton choose = new JButton(UiText.get("stageOutput", "folder.choose"));
        choose.addActionListener(e -> chooseFolder());
        folderRow.add(folderField, BorderLayout.CENTER);
        folderRow.add(choose, BorderLayout.EAST);
        body.add(UiKit.section(UiText.get("stageOutput", "folder.title"), folderRow));

        body.add(UiKit.vgap(10));
        // Формат/DPI/сжатие — в отдельном окне «Параметры экспорта» (по запросу
        // пользователя; раньше здесь был только выпадающий DPI). Тут — сводка.
        JPanel optionsRow = new JPanel(new BorderLayout(6, 0));
        JButton options = new JButton(UiText.get("stageOutput", "settings.open"));
        options.addActionListener(e -> {
            if (ExportSettingsDialog.show(this, settings)) {
                refreshExportOptionsSummary();
            }
        });
        optionsRow.add(exportOptionsSummary, BorderLayout.CENTER);
        optionsRow.add(options, BorderLayout.EAST);
        refreshExportOptionsSummary();
        body.add(UiKit.section(UiText.get("stageOutput", "settings.title"), optionsRow));

        body.add(UiKit.vgap(10));
        body.add(UiKit.section(UiText.get("stageOutput", "parts.title"), buildPartsTable()));

        body.add(UiKit.vgap(10));
        JButton generate = new JButton(UiText.get("stageOutput", "package.create"));
        generate.setToolTipText(UiText.get("stageOutput", "package.tip"));
        generate.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "output.generate");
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
        table.add(headerCell(UiText.get("stageOutput", "parts.item")), c);
        c.gridx = 1;
        c.weightx = 0;
        c.anchor = java.awt.GridBagConstraints.CENTER;
        c.fill = java.awt.GridBagConstraints.NONE;
        table.add(headerCell(UiText.get("stageOutput", "parts.include")), c);
        c.gridx = 2;
        table.add(headerCell(UiText.get("stageOutput", "parts.single")), c);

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
            check.setToolTipText(UiText.get("stageOutput", "parts.includeTip", part.label()));
            check.addActionListener(e -> saveSelectedParts());
            partChecks.put(part, check);
            c.gridx = 1;
            c.weightx = 0;
            c.anchor = java.awt.GridBagConstraints.CENTER;
            c.fill = java.awt.GridBagConstraints.NONE;
            table.add(check, c);

            JButton export = new JButton(UiText.get("stageOutput", "export"));
            export.addActionListener(e -> runExport(java.util.EnumSet.of(part), true));
            c.gridx = 2;
            c.fill = java.awt.GridBagConstraints.HORIZONTAL;
            table.add(export, c);
            partRows.put(part, java.util.List.of(partLabel, check, export));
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
                    result.add(UiText.get("stageOutput", "warning.power", chainPlace(scene, chain.getCabinetInstanceIds()),
                            chain.getPhase(), ChainLinks.countsText(scene, chain.getCabinetInstanceIds()),
                            UiKit.fmt(st.loadWatts()), UiKit.fmt(st.capacityWatts())));
                }
            }
            // Сигнальная нагрузка на порт контроллера (Task v1.4) — тот же бэкенд, что и
            // для питания выше, просто раньше нигде не вызывался на пути экспорта.
            for (SignalChain chain : scene.getSignalChains()) {
                AppModel.SignalChainLoadStatus st = model.signalChainLoadStatus(scene, chain);
                if (st.blocksExport()) {
                    result.add(UiText.get("stageOutput", "warning.signal", chainPlace(scene, chain.getCabinetInstanceIds()),
                            chain.getPortNumber(),
                            (chain.isBackup() ? UiText.get("stageOutput", "warning.backup") : ""),
                            ChainLinks.countsText(scene, chain.getCabinetInstanceIds()),
                            UiKit.fmt(st.loadPixels()), UiKit.fmt(st.capacityPixels())));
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
        return UiText.get("stageOutput", "warning.screen", scene.getName(), screenName);
    }

    private static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void refreshExportOptionsSummary() {
        var p = settings.activeProfile();
        SchemeImageWriter.Format f = SchemeImageWriter.Format.fromId(p.getDocExportFormat());
        String compression = f.lossy() ? UiText.get("stageOutput", "settings.compression", p.getDocExportQuality()) : "";
        var style = p.getExportSchemaStyle();
        String styleSummary = style == com.vjstb.ledscheme.settings.ExportSchemaStyle.FOLLOW ? ""
                : UiText.get("stageOutput", "settings.style",
                        UiText.get("settingsChoices", "ExportSchemaStyle." + style.name()).toLowerCase(UiText.locale()));
        exportOptionsSummary.setText(UiText.get("stageOutput", "settings.summary", f.name(),
                p.getDocExportDpi(), compression, styleSummary));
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
        fc.setDialogTitle(UiText.get("stageOutput", "folder.prompt"));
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
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "project.select"), UiText.get("stageOutput", "project.missing"), JOptionPane.WARNING_MESSAGE);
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
                list.append(UiText.get("stageOutput", "warning.more", overloads.size() - shown));
            }
            JOptionPane.showMessageDialog(this,
                    UiText.get("stageOutput", "warning.overload", list),
                    UiText.get("stageOutput", "warning.title"), JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return project;
    }

    /** Текстовый отчёт по проекту: сквозные итоги (экраны/сцены/кабинеты/мощность/вес),
     *  затем по каждой сцене и каждому её экрану — нагрузки, веса, разрешение, точки
     *  подвеса (без самих цепочек, см. комментарий у их получения в generate()). Не
     *  зависит от "текущей" сцены модели — используется и внутри пакета документации
     *  (generate()), и отдельной кнопкой «Сформировать сводку по проекту». */
    String buildProjectReport(Project project, boolean kw) {
        return UiText.withExportLanguage(settings.getSettings().getExportTextLanguage(), () -> projectReport(project, kw));
    }

    private String projectReport(Project project, boolean kw) {
        StringBuilder report = new StringBuilder();
        report.append(DocumentText.get("report.title")).append(project.getName()).append('\n');
        report.append(DocumentText.get("report.date")).append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("\n\n");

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

        report.append(DocumentText.get("report.totals")).append('\n');
        report.append(String.format(DocumentText.get("report.counts"),
                totalScreens, project.getScenes().size(), totalCabinets));
        report.append(String.format(DocumentText.get("report.load"),
                UiKit.fmtPower(totalPower, kw), UiKit.fmt(totalWeight)));

        for (Scene scene : project.getScenes()) {
            SceneStats ss = ScreenLogic.sceneStats(scene, model.getWorkspace());
            report.append(DocumentText.get("report.scene")).append(scene.getName()).append('\n');
            report.append(String.format(DocumentText.get("report.sceneCounts"),
                    ss.screenCount(), ss.totalCabinetCount(), UiKit.fmtPower(ss.totalPowerW(), kw),
                    UiKit.fmt(ss.totalWeightKg())));

            for (Screen scr : scene.getScreens()) {
                CabinetType type = model.typeOf(scr);
                ScreenStats st = ScreenLogic.stats(scr, type, model.getWorkspace());
                report.append(DocumentText.get("report.screen")).append(scr.getName()).append("»\n");
                report.append(String.format(DocumentText.get("report.cabinet"),
                        type != null ? type.getName() : "—", scr.getCols(), scr.getRows()));
                double[] physicalMm = ScreenLogic.physicalSizeMm(scr, type, model.getWorkspace());
                report.append(String.format(DocumentText.get("report.size"),
                        st.resolutionWidthPx(), st.resolutionHeightPx(),
                        UiKit.fmt(physicalMm[0]), UiKit.fmt(physicalMm[1])));
                report.append(String.format(DocumentText.get("report.screenLoad"),
                        UiKit.fmtPower(st.totalPowerW(), kw), UiKit.fmt(st.totalWeightKg())));
                report.append(String.format(DocumentText.get("report.points"), scr.getRiggingPointsCount()));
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
                UiText.get("stageOutput", "warning.continue"));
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
        parts = new java.util.HashSet<>(parts);
        parts.removeIf(part -> !part.available());
        if (parts.isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "parts.select"),
                    UiText.get("stageOutput", "parts.empty"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        Project project = requireExportableProject();
        if (project == null) {
            return;
        }
        boolean english = settings.getSettings().isEnglishExportNames();
        String textLanguage = settings.getSettings().getExportTextLanguage();
        File folder = resolveFolder();
        Map<Scene, String> sceneNames = exportNames(project.getScenes(), Scene::getName, english);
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
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "modules.empty"), UiText.get("stageOutput", "parts.empty"),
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
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "controlRoom.empty"), UiText.get("stageOutput", "parts.empty"), JOptionPane.WARNING_MESSAGE);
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
                    ? UiText.get("stageOutput", "progress.part", parts.iterator().next().label()) : UiText.get("stageOutput", "progress.package"), total);
            for (Scene scene : project.getScenes()) {
                if (switchesScene) {
                    model.selectScene(scene);
                }

                // Схемы и маски раньше сохранялись плоско в папку ПРОЕКТА — из-за этого схемы всех сцен
                // смешивались в одном месте. Теперь у каждой сцены своя папка с подпапками по назначению.
                String sceneName = sceneNames.get(scene);
                File sceneFolder = new File(folder, sceneName);
                Map<Screen, String> screenNames = exportNames(scene.getScreens(), Screen::getName, english);
                Map<ContentCanvas, String> canvasNames = exportNames(scene.getCanvases(), ContentCanvas::getName, english);
                Set<String> powerNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                Set<String> signalNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                Set<String> maskNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                File powerFolder = new File(sceneFolder, term(english, "Сила", "Power"));
                File signalFolder = new File(sceneFolder, term(english, "Сигнал", "Signal"));
                File masksFolder = new File(sceneFolder, term(english, "Маски", "Masks"));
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
                            progress.step(UiText.get("stageOutput", "progress.power", scene.getName(), scr.getName()));
                            BufferedImage powerImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings, () -> SchemeRenderer.renderImage(scr, type, true, 120,
                                            model.getWorkspace(), scrPowerChains, scrSignalChains, sceneControllers,
                                            kw, dpiScale));
                            writeScheme(powerImg, powerFolder, english
                                    ? unique(screenNames.get(scr) + " Power", powerNames) : OutputPaths.sanitize(scr.getName() + " Сила"),
                                    docExportDpi);
                            jpegCount++;
                        }
                        if (doSignal) {
                            progress.step(UiText.get("stageOutput", "progress.signal", scene.getName(), scr.getName()));
                            BufferedImage signalImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings, () -> SchemeRenderer.renderImage(scr, type, false, 120,
                                            model.getWorkspace(), scrPowerChains, scrSignalChains, sceneControllers,
                                            kw, dpiScale));
                            writeScheme(signalImg, signalFolder, english
                                    ? unique(screenNames.get(scr) + " Signal", signalNames) : OutputPaths.sanitize(scr.getName() + " Сигнал"),
                                    docExportDpi);
                            jpegCount++;
                        }
                    }

                    if (doMasks) {
                        String maskStep = UiText.get("stageOutput", "progress.mask", scene.getName(), scr.getName());
                        progress.step(maskStep);
                        // 2026-09-30 (решение D7): потоковая запись полосами в фоне (окно не замирает, есть
                        // «Отмена»); маска больше 30000 px не пишется — пользователь видел её в
                        // подтверждении перед экспортом (confirmMaskSizes).
                        com.vjstb.ledscheme.ui.MaskImage maskImg = com.vjstb.ledscheme.ui.MaskImage.screen(scr,
                                type, model.getWorkspace(),
                                PixelGridRenderer.GridRenderOptions.defaultForScreen(scr));
                        if (!com.vjstb.ledscheme.service.MaskLimits.exceedsMax(maskImg.width(), maskImg.height())) {
                            File maskFile = new File(masksFolder, uniqueIfEnglish(screenNames.get(scr) + term(english, "_Маска_", "_Mask_")
                                    + maskImg.width() + "x" + maskImg.height(), maskNames, english) + ".png");
                            progress.runInBackground(maskStep, textLanguage, p -> {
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
                        progress.step(UiText.get("stageOutput", "progress.scene", scene.getName(),
                                (power ? UiText.get("stageOutput", "power") : UiText.get("stageOutput", "signal"))));
                        SceneCanvasPanel overview = new SceneCanvasPanel(model, settings);
                        overview.setScreenFilter(withChains);
                        overview.setDetailMode(true, power, false);
                        Dimension size = overview.getPreferredSize();
                        BufferedImage img = com.vjstb.ledscheme.ui.ExportRendering.run(settings,
                                () -> overview.renderImageWithLegend(size.width, size.height, dpiScale));
                        writeScheme(img, power ? powerFolder : signalFolder, term(english, "_Все экраны сцены", "_All Scene Screens"), docExportDpi);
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
                    List<String> fileNames = english ? List.of()
                            : CurrentSchemeExporter.packageSchemaBaseNames(scene.getName(), schemaMode, sheets);
                    for (int i = 0; i < sheets.size(); i++) {
                        com.vjstb.ledscheme.model.SchemaSheet sheet = sheets.get(i);
                        progress.step(UiText.get("stageOutput", "progress.diagram", scene.getName(),
                                (schemaMode == SchemaMode.POWER ? UiText.get("stageOutput", "diagram.power") : UiText.get("stageOutput", "diagram.signal")),
                                (sheets.size() > 1 ? " «" + sheet.getName() + "»" : "")));
                        model.selectSchemaSheet(sheet);
                        SchemaCanvasPanel schemaCanvas = new SchemaCanvasPanel(model, schemaMode, settings);
                        Dimension size = schemaCanvas.getPreferredSize();
                        String fileName = english
                                ? unique(sceneName + (schemaMode == SchemaMode.POWER ? " Power" : " Signal")
                                        + (sheets.size() > 1 ? " " + OutputPaths.name(sheet.getName(), true) : ""),
                                        schemaMode == SchemaMode.POWER ? powerNames : signalNames)
                                : fileNames.get(i);
                        if (SchemeImageWriter.Format.fromId(settings.activeProfile().getDocExportFormat()) == SchemeImageWriter.Format.PDF) {
                            com.vjstb.ledscheme.ui.ExportRendering.run(settings, () -> {
                                schemaCanvas.writePdfWithMargin(new File(modeFolder,fileName+".pdf"),size.width,size.height,screensAsWiring,dpiScale);
                                return null;
                            });
                        } else {
                            BufferedImage img = com.vjstb.ledscheme.ui.ExportRendering.run(settings,
                                    () -> schemaCanvas.renderImageWithMargin(size.width,size.height,screensAsWiring,dpiScale));
                            writeScheme(img,modeFolder,fileName,docExportDpi);
                        }
                        jpegCount++;
                    }
                }

                if (doMasks) {
                    for (ContentCanvas c : scene.getCanvases()) {
                        String canvasStep = UiText.get("stageOutput", "progress.canvas", scene.getName(), c.getName());
                        progress.step(canvasStep);
                        com.vjstb.ledscheme.ui.MaskImage img =
                                com.vjstb.ledscheme.ui.MaskImage.canvas(c, scene, model, settings);
                        if (!com.vjstb.ledscheme.service.MaskLimits.exceedsMax(img.width(), img.height())) {
                            File canvasFile = new File(masksFolder, uniqueIfEnglish(term(english, "Канвас_", "Canvas_") + canvasNames.get(c)
                                    + "_" + img.width() + "x" + img.height(), maskNames, english) + ".png");
                            progress.runInBackground(canvasStep, textLanguage, p -> {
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
                    File transportFolder = new File(sceneFolder, term(english, "Транспорт", "Transport"));
                    int machineIndex = 0;
                    for (VehicleLoadSection section : loadPlan.getSections()) {
                        machineIndex++;
                        progress.step(UiText.get("stageOutput", "progress.vehicle", scene.getName(), machineIndex));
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
                                    pl.isRotated(), pl.isVertical(), pl.getStackCount(), pl.getNote()));
                        }
                        if (resolved.isEmpty()) {
                            continue;
                        }
                        transportFolder.mkdirs();
                        final int machineNo = machineIndex;
                        BufferedImage transportImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                settings, () -> VehicleLoadSchemaImageWriter.render(vt, resolved,
                                        DocumentText.get("vehicle.title") + machineNo, dpiScale));
                        writeScheme(transportImg, transportFolder,
                                english ? sceneName + " Vehicle " + machineIndex
                                        : OutputPaths.sanitize(scene.getName() + " Машина " + machineIndex), docExportDpi);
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
                            progress::step, english, textLanguage);
                }

                // Планер пультовой: каждая раскладка сцены — выбранные виды картинками и спецификация текстом, в подпапку
                // «Пульт» сцены. Рисуют те же классы, что и окно планера, в оформлении экспорта (экранное/печатное).
                if (doControlRoom && !scene.getControlRoomLayouts().isEmpty()) {
                    File crFolder = new File(sceneFolder, term(english, "Пульт", "Control Room"));
                    Set<String> usedNames = english ? new TreeSet<>(String.CASE_INSENSITIVE_ORDER) : new java.util.HashSet<>();
                    for (com.vjstb.ledscheme.model.ControlRoomLayout layout : scene.getControlRoomLayouts()) {
                        String layoutName = unique(english ? sceneName + " " + OutputPaths.name(layout.getName(), true)
                                : OutputPaths.sanitize(scene.getName() + " " + layout.getName()), usedNames);
                        for (com.vjstb.ledscheme.ui.room.ControlRoomExporter.View view
                                : controlRoomOptions.views()) {
                            if (!view.applicableTo(layout)) {
                                continue; // стоек нет — рисовать нечего
                            }
                            progress.step(UiText.get("stageOutput", "progress.controlRoom", scene.getName(), layout.getName(), view.fileTag()));
                            BufferedImage crImg = com.vjstb.ledscheme.ui.ExportRendering.run(
                                    settings,
                                    () -> com.vjstb.ledscheme.ui.room.ControlRoomExporter.render(model,
                                            scene.getName(), layout, view, dpiScale));
                            crFolder.mkdirs();
                            writeScheme(crImg, crFolder, OutputPaths.sanitize(layoutName + " " + term(english, view.fileTag(), switch (view) {
                                case RACKS_FRONT -> "Racks";
                                case RACKS_TOP -> "Racks Top";
                                case PLAN -> "Plan";
                                case ELEVATION -> "Elevation";
                            })),
                                    docExportDpi);
                            controlRoomCount++;
                        }
                        if (controlRoomOptions.spec()) {
                            progress.step(UiText.get("stageOutput", "progress.controlRoomSpec", scene.getName(), layout.getName()));
                            crFolder.mkdirs();
                            Files.writeString(new File(crFolder, OutputPaths.sanitize(layoutName + term(english, " Спецификация", " Specification"))
                                    + ".txt").toPath(),
                                    UiText.withExportLanguage(settings.getSettings().getExportTextLanguage(),
                                            () -> com.vjstb.ledscheme.ui.room.ControlRoomExporter.specText(model, layout)),
                                    StandardCharsets.UTF_8);
                            controlRoomCount++;
                        }
                    }
                }

                // Таблица экранов сцены (то же, что кнопка «Экспорт экранов» этапа «Настройка»)
                if (doScreens && !scene.getScreens().isEmpty()) {
                    progress.step(UiText.get("stageOutput", "progress.screens", scene.getName()));
                    final ScreensExportOptions tableOptions = screensOptions;
                    sceneFolder.mkdirs();
                    String tableName = english ? sceneName + " Screens" : OutputPaths.sanitize(scene.getName() + " Экраны");
                    if (SchemeImageWriter.Format.fromId(settings.activeProfile().getDocExportFormat()) == SchemeImageWriter.Format.PDF) {
                        com.vjstb.ledscheme.ui.ExportRendering.run(settings, () -> {
                            com.vjstb.ledscheme.service.tz.RigtechPdfWriter.write(new File(sceneFolder,tableName+".pdf"),
                                    scene.getName(),model,scene.getScreens(),dpiScale,tableOptions.legend(),tableOptions.stats(),
                                    tableOptions.trusses(),tableOptions.trussLegend()); return null;
                        });
                    } else {
                    BufferedImage tableImg = com.vjstb.ledscheme.ui.ExportRendering.run(settings,
                            () -> SchemeRenderer.renderScreensOverviewImage(scene.getName(), model,
                                    scene.getScreens(), dpiScale, tableOptions.legend(), tableOptions.stats(),
                                    tableOptions.trusses(), tableOptions.trussLegend()));
                    sceneFolder.mkdirs();
                    writeScheme(tableImg, sceneFolder, english ? sceneName + " Screens" : OutputPaths.sanitize(scene.getName() + " Экраны"),
                            docExportDpi);
                    }
                    screensTableCount++;
                }

                // Пресеты под Resolume и After Effects — по файлу на каждый канвас сцены (то же, что кнопки
                // «Экспорт под …» этапа «Маски»), в подпапку «Пресеты» сцены
                File presetsFolder = new File(sceneFolder, term(english, "Пресеты", "Presets"));
                if (doResolume && !scene.getCanvases().isEmpty()) {
                    progress.step(UiText.get("stageOutput", "progress.resolume", scene.getName()));
                    presetsFolder.mkdirs();
                    for (ContentCanvas c : scene.getCanvases()) {
                        String xml = com.vjstb.ledscheme.ui.ResolumePresetExporter.buildXml(c, scene, model);
                        String fname = "Resolume_" + sceneName + "_"
                                + canvasNames.get(c) + ".xml";
                        Files.writeString(new File(presetsFolder, fname).toPath(), xml, StandardCharsets.UTF_8);
                        resolumeCount++;
                    }
                }
                if (doAfterEffects && !scene.getCanvases().isEmpty()) {
                    progress.step(UiText.get("stageOutput", "progress.afterEffects", scene.getName()));
                    Scene assetScene = english ? aeAssetScene(scene) : scene;
                    com.vjstb.ledscheme.ui.MaskExportSet aeSet = new com.vjstb.ledscheme.ui.MaskExportSet();
                    for (ContentCanvas c : scene.getCanvases()) {
                        ContentCanvas assetCanvas = aeAssetCanvas(c, canvasNames.get(c), english);
                        for (com.vjstb.ledscheme.model.CanvasPlacement pl : c.getPlacements()) {
                            Screen scr = english ? model.screenOrSurfaceById(assetScene, pl.getScreenId())
                                    : findScreen(scene, pl.getScreenId());
                            if (scr == null) {
                                continue; // экран с тех пор удалён из сцены
                            }
                            com.vjstb.ledscheme.ui.MaskImage img = com.vjstb.ledscheme.ui.MaskImage.screen(scr,
                                    model.typeOf(scr), model.getWorkspace(),
                                    PixelGridRenderer.GridRenderOptions.defaultForScreen(scr));
                            aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.maskFilename(sceneName, scr,
                                    img.width(), img.height(), english),
                                    com.vjstb.ledscheme.ui.MaskExportSet.screenLabel(scene, scr, false), img);
                        }
                        aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.gapMaskFilename(sceneName, assetCanvas, english),
                                UiText.get("stageOutput", "mask.gaps", com.vjstb.ledscheme.ui.MaskExportSet.canvasLabel(scene, c, false)),
                                com.vjstb.ledscheme.ui.MaskImage.canvasGap(c, scene, model));
                        aeSet.add(com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.overlayFilename(sceneName, assetCanvas, english),
                                UiText.get("stageOutput", "mask.overlay", com.vjstb.ledscheme.ui.MaskExportSet.canvasLabel(scene, c, false)),
                                com.vjstb.ledscheme.ui.MaskImage.canvasOverlay(c, scene, model));
                    }
                    presetsFolder.mkdirs();
                    // PNG пишутся потоково в фоне со своим окном прогресса и «Отменой» (решение D7)
                    aeSet.writeAll(this, UiText.get("stageOutput", "progress.afterEffects", scene.getName()), presetsFolder, textLanguage);
                    for (ContentCanvas c : scene.getCanvases()) {
                        ContentCanvas assetCanvas = aeAssetCanvas(c, canvasNames.get(c), english);
                        String jsx = com.vjstb.ledscheme.ui.AfterEffectsJsxWriter.buildJsx(assetCanvas, assetScene, model,
                                sceneName, english);
                        String jsxName = "AE_" + sceneName + "_" + canvasNames.get(c) + ".jsx";
                        // BOM обязателен: без него ExtendScript читает файл в системной кодировке, и кириллица
                        // в именах PNG («Маска», «Пустоты») превращается в мусор -> «файл не найден».
                        Files.writeString(new File(presetsFolder, jsxName).toPath(), "\uFEFF" + jsx,
                                StandardCharsets.UTF_8);
                        afterEffectsCount++;
                    }
                }
            }

            if (doReport) {
                progress.step(UiText.get("stageOutput", "part.report"));
                // в пакете файл называется «отчёт», отдельной кнопкой — «сводка» (как и раньше)
                reportFile = new File(folder, OutputPaths.name(project.getName(), english)
                        + (single ? term(english, "_сводка.txt", "_summary.txt") : term(english, "_отчёт.txt", "_report.txt")));
                Files.writeString(reportFile.toPath(), report, StandardCharsets.UTF_8);
            }

            // Спецификация — отдельный файл на КАЖДУЮ сцену, в её папке (запрос 2026-09-30, решение D6);
            // общепроектного <Проект>_спецификация.xlsx больше нет.
            if (doSpec) {
                for (Scene scene : project.getScenes()) {
                    progress.step(UiText.get("stageOutput", "progress.spec", scene.getName()));
                    specFiles.add(writeSceneSpec(project, scene, folder, sceneNames.get(scene), english));
                }
            }

            progress.close();
            StringBuilder done = new StringBuilder(UiText.get("stageOutput", "done"));
            if (doPower || doSignal || doTransport) {
                done.append(UiText.get("stageOutput", "done.diagrams", jpegCount));
            }
            if (doMasks) {
                done.append(UiText.get("stageOutput", "done.masks", maskCount));
            }
            if (doScreens) {
                done.append(UiText.get("stageOutput", "done.screens", screensTableCount));
            }
            if (doConnectionMap) {
                done.append(UiText.get("stageOutput", "done.maps", connectionMapCount));
            }
            if (doControlRoom) {
                done.append(UiText.get("stageOutput", "done.controlRoom", controlRoomCount));
            } else if (controlRoomMissing) {
                done.append(UiText.get("stageOutput", "done.noLayouts"));
            }
            if (doResolume) {
                done.append(UiText.get("stageOutput", "done.resolume", resolumeCount));
            }
            if (doAfterEffects) {
                done.append(UiText.get("stageOutput", "done.afterEffects", afterEffectsCount));
            }
            if (reportFile != null) {
                done.append("\n").append(UiText.get("stageOutput", single ? "done.summary" : "done.report", reportFile.getName()));
            }
            if (doSpec) {
                done.append("\n").append(specFilesSummary(specFiles, folder));
            }
            done.append(UiText.get("stageOutput", "done.openFolder"));
            int answer = JOptionPane.showConfirmDialog(this, done.toString(),
                    single ? UiText.get("stageOutput", "progress.part", parts.iterator().next().label()) : UiText.get("stageOutput", "done.package"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) {
                openFolder(folder);
            }
        } catch (java.util.concurrent.CancellationException cancelled) {
            if (progress != null) {
                progress.close();
            }
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "cancel.message"), UiText.get("stageOutput", "cancel.title"),
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            if (progress != null) {
                progress.close();
            }
            JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "error.export", ex.getMessage()), UiText.get("stageOutput", "error.title"),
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

    private File writeSceneSpec(Project project, Scene scene, File root, String sceneName, boolean english) throws java.io.IOException {
        File specFile = new File(new File(root, sceneName), OutputPaths.sceneSpecFile(root, project, scene, english).getName());
        specFile.getParentFile().mkdirs();
        try (Workbook specWorkbook = buildEquipmentSpecWorkbook(project, scene)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.write(specWorkbook, specFile);
        }
        return specFile;
    }

    /** Строки итогового диалога со всеми файлами спецификаций (относительно папки
     *  экспорта, чтобы было видно, в какой сцене какой). */
    private static String specFilesSummary(List<File> specFiles, File root) {
        StringBuilder sb = new StringBuilder(UiText.get("stageOutput", "done.specs", specFiles.size()));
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
    Workbook buildEquipmentSpecWorkbook(Project project, Scene scene) {
        return UiText.withExportLanguage(settings.getSettings().getExportTextLanguage(),
                () -> new SceneSpecWorkbook(model, settings).build(project, scene));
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

    /** Give the JSX writer and its PNG writer the same screen aliases without renaming project objects.
     *  Projection surfaces participate in the same filename namespace as LED screens. */
    private Scene aeAssetScene(Scene scene) {
        List<Screen> sources = new java.util.ArrayList<>(scene.getScreens());
        for (var surface : scene.getProjectionSurfaces()) {
            sources.add(model.screenOrSurfaceById(scene, surface.getId()));
        }
        Map<Screen, String> names = exportNames(sources, Screen::getName, true);
        Scene assets = new Scene();
        assets.setName(scene.getName());
        for (Screen screen : sources) {
            String name = names.get(screen);
            if (!name.equals(OutputPaths.name(screen.getName(), true))) {
                screen = screen.copy();
                screen.setName(name);
            }
            assets.getScreens().add(screen);
        }
        return assets;
    }

    private static ContentCanvas aeAssetCanvas(ContentCanvas canvas, String name, boolean english) {
        if (!english || name.equals(OutputPaths.name(canvas.getName(), true))) {
            return canvas;
        }
        ContentCanvas alias = canvas.copy();
        alias.setName(name);
        return alias;
    }

    private static <T> Map<T, String> exportNames(List<T> items, Function<T, String> original, boolean english) {
        Map<T, String> names = new IdentityHashMap<>();
        Set<String> used = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (T item : items) {
            names.put(item, uniqueIfEnglish(OutputPaths.name(original.apply(item), english), used, english));
        }
        return names;
    }

    private static String uniqueIfEnglish(String base, Set<String> used, boolean english) {
        return english ? unique(base, used) : base;
    }

    private static String unique(String base, Set<String> used) {
        String candidate = base;
        for (int i = 2; !used.add(candidate); i++) {
            candidate = base + " (" + i + ")";
        }
        return candidate;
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
    @Override public boolean isOptimizedDrawingEnabled() {
        return !com.vjstb.ledscheme.ui.StageLayerLayout.hasLayers(this);
    }
}
