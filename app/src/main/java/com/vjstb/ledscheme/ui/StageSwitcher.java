package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/** Переключатель этапов работы (Сетап/Питание/Сигнал/Генерация масок/Вывод), по аналогии со страницами DaVinci/Pixera. */
public class StageSwitcher extends JPanel {

    public static final String SETUP = "Сетап";
    public static final String POWER = "Питание";
    public static final String SIGNAL = "Сигнал";
    public static final String VISUALIZATION = "Генерация масок";
    /** v3.0: размещение экранов в 3D-пространстве и рендер превью сцены — между масками и выводом. */
    public static final String SCENE_3D = "3D-сцена";
    public static final String OUTPUT = "Вывод";
    public static final String LIBRARIES = "Библиотеки";
    public static final String[] STAGES = {SETUP, POWER, SIGNAL, VISUALIZATION, SCENE_3D, OUTPUT, LIBRARIES};
    /** Этапы работы над проектом: «Библиотеки» сюда не входят, это вспомогательный раздел с отдельной кнопкой в верхней строке окна. */
    public static final String[] PIPELINE = {SETUP, POWER, SIGNAL, VISUALIZATION, SCENE_3D, OUTPUT};

    private final Map<String, JToggleButton> buttons = new LinkedHashMap<>();
    private final Consumer<String> onSelect;
    private String selected = SETUP;
    private ButtonGroup group = new ButtonGroup();
    private final boolean vertical;

    public StageSwitcher(Consumer<String> onSelect) {
        this(onSelect, defaultStages(), false);
    }

    StageSwitcher(Consumer<String> onSelect, List<String> stages, boolean vertical) {
        this.onSelect = onSelect;
        this.vertical = vertical;
        rebuild(stages);
    }

    /** Stage IDs are stored in workspace profiles. Only their presentation is localized. */
    public static String displayName(String stage) {
        return switch (stage) {
            case SETUP -> UiText.get("stageNavigation", "stage.setup");
            case POWER -> UiText.get("stageNavigation", "stage.power");
            case SIGNAL -> UiText.get("stageNavigation", "stage.signal");
            case VISUALIZATION -> UiText.get("stageNavigation", "stage.masks");
            case SCENE_3D -> UiText.get("stageNavigation", "stage.scene3d");
            case OUTPUT -> UiText.get("stageNavigation", "stage.output");
            case LIBRARIES -> UiText.get("stageNavigation", "stage.libraries");
            default -> stage;
        };
    }

    private static List<String> defaultStages() {
        return List.of(PIPELINE).stream().filter(StageSwitcher::moduleEnabled).toList();
    }

    static boolean moduleEnabled(String stage) {
        String module = switch (stage) {
            case POWER, SIGNAL -> com.vjstb.ledscheme.service.Modules.WIRING;
            case VISUALIZATION -> com.vjstb.ledscheme.service.Modules.MASKS;
            case SCENE_3D -> com.vjstb.ledscheme.service.Modules.SCENE_3D;
            default -> null;
        };
        return module == null || com.vjstb.ledscheme.service.Modules.isEnabled(module);
    }

    void rebuild(List<String> stages) {
        removeAll();
        buttons.clear();
        group = new ButtonGroup(); // при пересборке старые кнопки не должны оставаться в группе
        setLayout(vertical ? new GridLayout(0, 1) : new GridLayout(1, 0));
        setBorder(BorderFactory.createEmptyBorder());
        for (String stage : stages) {
            if (LIBRARIES.equals(stage)) continue;
            JToggleButton b = new JToggleButton(displayName(stage));
            b.putClientProperty("ave.theme.id", StageNavigation.controlId(stage));
            b.setFocusPainted(false);
            if (!vertical) b.setPreferredSize(new Dimension(120, 34));
            b.addActionListener(e -> {
                selected = stage;
                onSelect.accept(stage);
            });
            group.add(b);
            buttons.put(stage, b);
            add(b);
        }
        select(selected);
        revalidate();
        repaint();
    }

    /** Пересобирает кнопки после смены набора модулей; возвращает этап, на котором теперь стоит переключатель (если
     *  выбранный этап исчез вместе с модулем — «Сетап»). */
    public String refreshModules() {
        rebuild(defaultStages());
        if (!LIBRARIES.equals(selected) && !buttons.containsKey(selected)) select(SETUP);
        return selected;
    }

    public void select(String stage) {
        selected = stage;
        JToggleButton b = buttons.get(stage);
        if (b != null) {
            b.setSelected(true);
        } else {
            group.clearSelection(); // открыт вспомогательный раздел («Библиотеки»): ни один этап в полосе не выделен
        }
    }
}
