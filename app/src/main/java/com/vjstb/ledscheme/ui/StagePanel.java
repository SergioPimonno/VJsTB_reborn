package com.vjstb.ledscheme.ui;

import javax.swing.JComponent;

/**
 * Контракт панели этапа (ветка {@code avetb_visuals}, {@code docs/avetb-visuals/REFACTOR_PLAN.md}, шаг 2). Главное окно и
 * оболочки ({@link UiShell}) работают с панелями только через него: окно не знает, что «Питание» умеет строить цепочки, а
 * «Сигнал» выбирает порт цифрой, оно спрашивает у текущей панели. Благодаря этому новый облик или новый этап не требует
 * правок в {@code MainFrame}, а прежние {@code if (этап == ПИТАНИЕ)} из обработки клавиш исчезли.
 *
 * <p>Контракт ничего не добавляет к работе панелей: все методы с умолчаниями повторяют прежнее поведение для этапов, у
 * которых нет цепочек или схемы.</p>
 */
public interface StagePanel {

    /** Идентификатор этапа, одна из констант {@link StageSwitcher} («Сетап», «Питание», …). */
    String stageId();

    /** Сама панель для вставки в рамку окна; по умолчанию — объект, реализующий контракт. */
    default JComponent component() {
        return (JComponent) this;
    }

    /** Модуль установщика, без которого этапа нет ({@code Modules.*}); {@code null} — этап базовый. */
    default String requiredModule() {
        return null;
    }

    /** Построитель цепочек этапа ({@code null}, если на этапе цепочек нет). Нужен для горячих клавиш и для завершения построения при уходе с этапа. */
    default ChainInteractionController chainController() {
        return null;
    }

    /** Панель общей схемы этапа, если она сейчас показана ({@code null}, если нет схемы или открыто расключение экрана). */
    default SchemaPanel schemaPanelIfActive() {
        return null;
    }

    /** Умеет ли панель показывать закреплённый экран, не меняя выбранный в модели (нужно для второй панели того же этапа). */
    default boolean supportsScreenPin() {
        return false;
    }

    /** Закрепляет показ за экраном {@code screen}; {@code null} — снова следовать за выбранным в модели экраном. */
    default void setScreenOverride(java.util.function.Supplier<com.vjstb.ledscheme.model.Screen> screen) {
    }

    /**
     * Оболочка (облик) сообщает панели, в каком облике она показана. Панель может перестроить своё расположение под него
     * (например, «Сетап» убирает дерево проекта в выдвижную панель). Классический облик ничего не меняет; по умолчанию
     * панель не делает ничего.
     */
    default void adaptForShell(UiShellKind kind) {
    }

    /** Цифровая горячая клавиша этапа (фаза питания, порт сигнала); {@code true}, если клавиша обработана. */
    default boolean handleDigitHotkey(int digit) {
        return false;
    }
}
