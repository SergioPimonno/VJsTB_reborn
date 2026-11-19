package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import java.util.ArrayList;
import java.util.List;

/**
 * Столы облика «Рабочие столы»: имя и список этапов (по панели на этап). Хранится в профиле строками {@code "Имя|этап,этап"}
 * ({@link #serialize}/{@link #parse}); нераспознанные этапы (например, отключённого модуля) при чтении отбрасываются, пустой
 * список заменяется столами по умолчанию, чтобы окно никогда не оставалось без раскладок.
 *
 * <p>«Питание» и «Сигнал» можно держать рядом: у каждого холста свой {@code CanvasKind}, а цифровые клавиши и построение
 * цепочек идут через сфокусированную панель ({@link StagePanel}). </p>
 */
public final class WorkspaceDesks {

    public static final int MAX_PANES = 3;

    /** Один стол. Список этапов изменяемый: стол правится на месте, после правки вызывающий сохраняет весь список. */
    public static final class Desk {
        private String name;
        private final List<String> stages;

        public Desk(String name, List<String> stages) {
            this.name = name;
            this.stages = new ArrayList<>(stages);
        }

        public String name() {
            return name;
        }

        public void rename(String name) {
            this.name = name;
        }

        public List<String> stages() {
            return stages;
        }
    }

    /** Этапы, которые можно открыть в нескольких панелях сразу (с закреплёнными разными экранами, см. {@link StagePanel#supportsScreenPin}). */
    public static boolean isPinnable(String stage) {
        return StageSwitcher.POWER.equals(stage) || StageSwitcher.SIGNAL.equals(stage);
    }

    private WorkspaceDesks() {
    }

    public static List<Desk> defaults() {
        List<Desk> d = new ArrayList<>();
        d.add(new Desk(UiText.get("stageNavigation", "desk.screens"), List.of(StageSwitcher.SETUP)));
        d.add(new Desk(UiText.get("stageNavigation", "desk.installation"), List.of(StageSwitcher.SETUP, StageSwitcher.POWER)));
        d.add(new Desk(UiText.get("stageNavigation", "stage.signal"), List.of(StageSwitcher.SIGNAL, StageSwitcher.LIBRARIES)));
        d.add(new Desk(UiText.get("stageNavigation", "desk.wiring"), List.of(StageSwitcher.POWER, StageSwitcher.SIGNAL)));
        d.add(new Desk(UiText.get("stageNavigation", "desk.content"), List.of(StageSwitcher.VISUALIZATION, StageSwitcher.SCENE_3D)));
        d.add(new Desk(UiText.get("stageNavigation", "desk.delivery"), List.of(StageSwitcher.OUTPUT)));
        return d;
    }

    public static List<Desk> parse(List<String> raw) {
        List<Desk> out = new ArrayList<>();
        if (raw != null) {
            for (String line : raw) {
                if (line == null) {
                    continue;
                }
                int bar = line.indexOf('|');
                if (bar <= 0) {
                    continue;
                }
                List<String> stages = new ArrayList<>();
                for (String s : line.substring(bar + 1).split(",")) {
                    String id = s.trim();
                    if (isKnownStage(id) && stages.size() < MAX_PANES
                            && conflict(stages, id) == null) {
                        stages.add(id);
                    }
                }
                if (!stages.isEmpty()) {
                    out.add(new Desk(line.substring(0, bar).trim(), stages));
                }
            }
        }
        return out.isEmpty() ? defaults() : out;
    }

    public static List<String> serialize(List<Desk> desks) {
        List<String> out = new ArrayList<>();
        for (Desk d : desks) {
            out.add(d.name() + "|" + String.join(",", d.stages()));
        }
        return out;
    }

    private static boolean isKnownStage(String id) {
        for (String s : StageSwitcher.STAGES) {
            if (s.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Почему {@code candidate} нельзя добавить на стол с этапами {@code present}, или {@code null}, если можно. */
    public static String conflict(List<String> present, String candidate) {
        if (present.contains(candidate) && !isPinnable(candidate)) {
            return UiText.get("stageNavigation", "desk.stageInUse", StageSwitcher.displayName(candidate));
        }
        return null;
    }
}
