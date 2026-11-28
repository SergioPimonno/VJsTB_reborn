package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.Container;
import java.util.List;
import javax.swing.JPanel;

/**
 * Облик главного окна: рама вокруг панелей этапов ({@link UiShellKind}). Оболочка может переставлять, группировать и
 * показывать этапы по-своему и вести пользователя по ним, но расчёты, данные и сами панели остаются прежними. Создаёт
 * оболочку {@link UiShells#create}; окно только вызывает {@link #install} и {@link #showStage}.
 */
public interface UiShell {

    /** Что окно даёт оболочке для работы. */
    interface Context {
        /** Рамка окна ({@code BorderLayout}); оболочка добавляет центр и боковые части. */
        Container frame();

        /** Верхняя полоса окна (справа уже стоят «Отменить», «Руководство»). */
        JPanel topBar();

        /** Собственное действие окна по имени ({@code shortcuts}); {@code null}, если такого нет. Нужно оболочке из сети, чтобы кнопки верхней полосы были её узлами. */
        default Runnable action(String name) { return null; }

        /** Контекстное меню окна по имени ({@code undo.history}) в точке {@code (x, y)} компонента. */
        default void popup(String name, java.awt.Component invoker, int x, int y) { }

        /** Нижняя полоса окна (строка состояния уже внизу). */
        JPanel southBar();

        /** Панели этапов, доступные при установленных модулях, в порядке показа. */
        List<StagePanel> panels();

        SettingsManager settings();

        /** Модель проекта: оболочка может по ней показывать готовность этапов. */
        com.vjstb.ledscheme.service.AppModel model();

        /** Общие команды приложения (те же, что в палитре Ctrl+K): оболочка может вывести их кнопками. */
        List<AppCommands.Command> commands();

        /** Resolves against the current menu and the modules enabled at the instant of invocation. */
        default javax.swing.JMenuItem availableThemeAction(String action) { return null; }

        /** Открывает палитру команд Ctrl+K. */
        void openPalette();

        /** Прячет верхнюю полосу окна, если оболочка рисует свою шапку. */
        void hideTopBar();

        /** Оболочка сообщает, что текущим этапом стал {@code stage}: окно завершит построение цепочек на других этапах. */
        void activate(String stage);

        /** Как {@link #activate(String)}, но для конкретной панели: у этапа может быть несколько экземпляров. */
        void activatePanel(StagePanel panel);

        /** Новый экземпляр панели этапа для второй панели того же этапа; {@code null}, если этап этого не умеет. */
        StagePanel createExtra(String stage);
        default void releaseExtra(StagePanel panel) { }
    }

    /** Размещает рамку и панели в окне; вызывается один раз при создании. */
    void install(Context ctx);

    /** Переход на этап из меню, подсказок или кнопок приложения. */
    void showStage(String stage);

    /** Набор модулей изменился (в окне «Модули» что-то включили или выключили): оболочка обновляет список этапов; панели
     *  уже пересчитаны в {@link Context#panels()}. По умолчанию — ничего. */
    default void modulesChanged() {
    }
}
