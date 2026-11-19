package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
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

    public StageSwitcher(Consumer<String> onSelect) {
        this.onSelect = onSelect;
        build();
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

    private void build() {
        removeAll();
        buttons.clear();
        group = new ButtonGroup(); // при пересборке старые кнопки не должны оставаться в группе
        boolean with3d = com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.SCENE_3D);
        setLayout(new GridLayout(1, with3d ? PIPELINE.length : PIPELINE.length - 1));
        setBorder(BorderFactory.createEmptyBorder());
        for (String stage : PIPELINE) {
            if (!with3d && SCENE_3D.equals(stage)) {
                continue; // модуль «3D-сцена» выключен — этапа нет
            }
            JToggleButton b = new JToggleButton(displayName(stage));
            b.setFocusPainted(false);
            b.setPreferredSize(new Dimension(120, 34));
            b.addActionListener(e -> {
                selected = stage;
                onSelect.accept(stage);
            });
            group.add(b);
            buttons.put(stage, b);
            add(b);
        }
        JToggleButton cur = buttons.get(selected);
        (cur != null ? cur : buttons.get(SETUP)).setSelected(true);
    }

    /** Пересобирает кнопки после смены набора модулей; возвращает этап, на котором теперь стоит переключатель (если
     *  выбранный этап исчез вместе с модулем — «Сетап»). */
    public String refreshModules() {
        build();
        if (!buttons.containsKey(selected)) {
            selected = SETUP;
            buttons.get(SETUP).setSelected(true);
        }
        revalidate();
        repaint();
        return selected;
    }

    public void select(String stage) {
        JToggleButton b = buttons.get(stage);
        if (b != null) {
            selected = stage;
            b.setSelected(true);
        } else {
            group.clearSelection(); // открыт вспомогательный раздел («Библиотеки»): ни один этап в полосе не выделен
        }
    }
}
