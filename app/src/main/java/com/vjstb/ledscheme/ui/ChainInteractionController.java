package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ChainLinks;
import com.vjstb.ledscheme.service.ChainUnits;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Логика построения цепочки на холсте, общая для питания и сигнала: клик по
 * непрописанному кабинету сразу начинает новую цепочку для текущей выбранной
 * фазы/порта (без отдельного клика по кнопке фазы/порта — тот теперь только
 * выбирает ЦЕЛЬ для следующей цепочки, не запуская её); кабинеты добавляются
 * кликом, протяжкой (зажатая ЛКМ) или стрелками клавиатуры; Esc завершает и
 * сохраняет цепочку (если она не пуста); ПКМ по кабинету во время построения
 * убирает его из строящейся цепочки (не путать с ПКМ по СОХРАНЁННОЙ цепочке —
 * это разрыв связи, отдельная логика в CanvasPanel).
 */
public class ChainInteractionController implements CanvasPanel.Controller {

    /** Решает, можно ли начать новую цепочку с данного кабинета (например, кабинет
     *  уже прописан в другой цепочке — нельзя), и если можно — возвращает обработчик
     *  сохранения новой цепочки для ТЕКУЩЕЙ выбранной фазы/порта. null — начинать нельзя. */
    public interface ChainStarter {
        Consumer<List<String>> startChainFor(String firstCabinetId);
    }

    private final AppModel model;
    /** Откуда брать экран (по умолчанию выбранный в модели; оболочка «Рабочие столы» может закрепить свой). */
    private ScreenSource screens;
    private final Runnable onChange;

    /** Режим звеньев (сигнал — приёмные карты, питание — блоки питания), по которому клик по ячейке превращается в
     *  звено цепочки (D26). {@code null} — перевода нет, id ячейки идёт в цепочку как есть (прежнее поведение). */
    private ChainUnits.Mode unitMode;
    /** Реакция на клик по модулю без карты/блока: панель этапа показывает подсказку, ведущую в нужный вид. */
    private Consumer<ChainUnits.Mode> onModuleWithoutUnit = mode -> { };
    private ChainStarter starter;
    private Predicate<String> occupancyCheck = cabId -> false;
    private Consumer<List<String>> commitHandler;
    private Consumer<String> onCommitError = msg -> { };
    private boolean building;
    private final List<String> activeIds = new ArrayList<>();
    private int cursorRow = -1;
    private int cursorCol = -1;
    private String hoveredCabId;

    public void setScreenSource(ScreenSource source) {
        this.screens = source;
    }

    public ChainInteractionController(AppModel model, Runnable onChange) {
        this.model = model;
        this.screens = new ScreenSource(model);
        this.onChange = onChange;
    }

    /**
     * Включает перевод «клик по ячейке → звено цепочки» (docs/receiver-cards/PLAN.md, D24–D26): на модульном экране
     * клик по модулю добавляет в цепочку его приёмную карту (сигнал) или блок питания (питание); модуль без карты/блока
     * в цепочку не попадает — вместо этого вызывается {@code onModuleWithoutUnit}. Обычные кабинеты и все ячейки
     * немодульного экрана остаются звеньями сами, поэтому на экране без модулей поведение прежнее.
     */
    public void setUnitMode(ChainUnits.Mode mode, Consumer<ChainUnits.Mode> onModuleWithoutUnit) {
        this.unitMode = mode;
        this.onModuleWithoutUnit = onModuleWithoutUnit != null ? onModuleWithoutUnit : m -> { };
    }

    /** Звено для клика по ячейке: {@code null} — клик не должен попасть в цепочку (модуль без карты/блока). */
    private String linkIdFor(Screen owner, String cabId) {
        if (unitMode == null || owner == null) {
            return cabId;
        }
        return ChainLinks.unitIdFor(owner, model.getWorkspace(), unitMode, cabId);
    }

    private Screen screenOfCabinet(String cabId) {
        Screen scr = screens.get();
        if (scr != null && scr.cabinetById(cabId) != null) {
            return scr;
        }
        if (model.getCurrentScene() != null) {
            for (Screen other : model.getCurrentScene().getScreens()) {
                if (other.cabinetById(cabId) != null) {
                    return other;
                }
            }
        }
        return scr;
    }

    /** Регистрирует, как начинать новую цепочку по клику на непрописанный кабинет —
     *  вызывается один раз при создании (PowerStagePanel/SignalStagePanel), а не
     *  на каждый клик, чтобы «текущая фаза/порт» всегда бралась АКТУАЛЬНОЙ на
     *  момент клика, а не той, что была на момент регистрации обработчика. */
    public void setStarter(ChainStarter starter) {
        this.starter = starter;
    }

    /** Регистрирует проверку «этот кабинет уже занят ДРУГОЙ (не строящейся сейчас)
     *  цепочкой» — {@code model::isCabinetWiredForPower}/{@code isCabinetWiredForSignal}
     *  у вызывающей панели. Баг-репорт: "рисовал стрелками, выделение не только
     *  залезло на ячейки из другой цепочки, но и включило их в текущую" — при
     *  СТАРТЕ новой цепочки занятость первого кабинета уже проверялась через
     *  {@link ChainStarter#startChainFor}, но при ПРОДОЛЖЕНИИ (клик/протяжка/стрелки
     *  по уже строящейся цепочке, см. {@link #cabinetClicked}/{@link #moveCursor})
     *  такой проверки не было вовсе — любой кабинет, через который проходил курсор,
     *  включался в текущую цепочку, даже если физически принадлежал ДРУГОЙ, уже
     *  сохранённой. Кабинеты, уже входящие в {@code activeIds} (свою же строящуюся
     *  цепочку, в т.ч. при {@link #resumeEditing}), исключением не считаются —
     *  проверка применяется только к НОВЫМ для activeIds кабинетам. */
    public void setOccupancyCheck(Predicate<String> occupancyCheck) {
        this.occupancyCheck = occupancyCheck != null ? occupancyCheck : cabId -> false;
    }

    /** Колбэк на случай, если сохранение цепочки при завершении бросит исключение
     *  (проверка модели не прошла) — вызывающая панель может показать диалог. Без
     *  этого пользователь просто не мог бы завершить/сохранить цепочку без обратной
     *  связи о причине (см. Task #64: раньше исключение всплывало необработанным и
     *  оставляло контроллер в заблокированном состоянии). */
    public void setOnCommitError(Consumer<String> onCommitError) {
        this.onCommitError = onCommitError != null ? onCommitError : msg -> { };
    }

    /** Начинает (перезапускает) построение новой цепочки для цели (фаза/порт). Прежняя — сохраняется.
     *  Оставлен для программного запуска (не по клику на кабинет) — сейчас не используется
     *  из UI напрямую, но полезен для совместимости/тестов. */
    public void startFor(Consumer<List<String>> commitHandler) {
        if (!commitCurrentSilently()) {
            // Прежняя цепочка не сохранилась (ошибка валидации) — не выбрасываем её
            // молча, оставляем как есть и не переключаемся на новую цель.
            return;
        }
        this.commitHandler = commitHandler;
        activeIds.clear();
        cursorRow = -1;
        cursorCol = -1;
        building = true;
        onChange.run();
    }

    /** Строит и сразу сохраняет цепочку из ГОТОВОГО списка кабинетов одним
     *  действием («Быстрое подключение» — см. CanvasPanel.QuickConnectListener/
     *  ChainPatterns) — как последовательные клики по каждому кабинету списка, но
     *  без пользовательского ввода. Завершает (сохраняет) цепочку, которая
     *  строилась до этого, если такая была. Возвращает текст ошибки, если
     *  построить нельзя (например, для первого кабинета сейчас не выбрана
     *  фаза/порт, либо он уже занят другой цепочкой) — иначе null (успех). */
    public String buildAndCommit(List<String> cellIds) {
        // Область «Быстрого подключения» отдаёт ячейки; на модульном экране они превращаются в звенья — каждая
        // карта/блок один раз, в порядке первого появления (модули без карты/блока выпадают, D26).
        List<String> cabinetIds = new ArrayList<>();
        if (cellIds != null) {
            for (String cell : cellIds) {
                String link = linkIdFor(screenOfCabinet(cell), cell);
                if (link != null && !cabinetIds.contains(link)) {
                    cabinetIds.add(link);
                }
            }
        }
        if (cabinetIds.isEmpty()) {
            return "В выбранной области нет доступных (не скрытых и ещё не занятых) кабинетов";
        }
        finish();
        if (starter == null) {
            return "Не выбрана цель для новой цепочки";
        }
        Consumer<List<String>> handler = starter.startChainFor(cabinetIds.get(0));
        if (handler == null) {
            return "Нельзя начать цепочку с первого кабинета области — он уже занят другой цепочкой,"
                    + " либо не выбрана фаза/порт";
        }
        try {
            handler.accept(new ArrayList<>(cabinetIds));
        } catch (RuntimeException ex) {
            return ex.getMessage();
        }
        onChange.run();
        return null;
    }

    /** Возобновляет построение УЖЕ СУЩЕСТВУЮЩЕЙ цепочки — клик по строке в списке
     *  цепочек (не по «✕», см. Task #11/v1.6): загружает её текущий список
     *  кабинетов, входит в режим построения (клики достраивают с конца/ПКМ убирает
     *  с конца — как при обычной постройке), а завершение (Esc/клик вне) через
     *  updateHandler обновляет ТУ ЖЕ цепочку по id вместо создания новой (id важен —
     *  на цепочку могут ссылаться подтверждение перегрузки/цвет, см. Task #4). Если
     *  редактирование заканчивается пустым списком (все кабинеты убраны ПКМ) —
     *  updateHandler НЕ вызывается (см. commitCurrentSilently), исходная цепочка
     *  остаётся как была, а не удаляется — правка не должна превращаться в
     *  случайное удаление. */
    public void resumeEditing(List<String> existingIds, Consumer<List<String>> updateHandler) {
        if (!commitCurrentSilently()) {
            return;
        }
        this.commitHandler = updateHandler;
        activeIds.clear();
        activeIds.addAll(existingIds);
        cursorRow = -1;
        cursorCol = -1;
        building = true;
        onChange.run();
    }

    /** Esc: завершить построение, сохранив цепочку, если в ней есть кабинеты. */
    public void finish() {
        if (!building) {
            return;
        }
        if (!commitCurrentSilently()) {
            // Ошибка сохранения (например, проверка модели не прошла) — оставляем
            // building=true и текущий commitHandler, чтобы пользователь мог поправить
            // строящуюся цепочку (убрать проблемный кабинет ПКМ) и попробовать
            // завершить снова, а не терял всё построенное без возможности исправить.
            onChange.run();
            return;
        }
        building = false;
        commitHandler = null;
        onChange.run();
    }

    /** Пытается сохранить строящуюся цепочку. true — сохранена (или сохранять было
     *  нечего); false — сохранение бросило исключение (уже сообщено через onCommitError). */
    private boolean commitCurrentSilently() {
        if (building && !activeIds.isEmpty() && commitHandler != null) {
            try {
                commitHandler.accept(new ArrayList<>(activeIds));
            } catch (RuntimeException ex) {
                onCommitError.accept(ex.getMessage());
                return false;
            }
        }
        activeIds.clear();
        return true;
    }

    public String hoveredCabinetId() {
        return hoveredCabId;
    }

    public void moveCursor(int dRow, int dCol) {
        if (!building) {
            return;
        }
        Screen scr = screens.get();
        if (scr == null) {
            return;
        }
        if (cursorRow < 0 || cursorCol < 0) {
            if (!activeIds.isEmpty()) {
                CabinetInstance last = ChainLinks.place(scr, activeIds.get(activeIds.size() - 1));
                cursorRow = last != null ? last.getRowIndex() : 0;
                cursorCol = last != null ? last.getColIndex() : 0;
            } else {
                cursorRow = 0;
                cursorCol = 0;
            }
        } else {
            cursorRow = clamp(cursorRow + dRow, 0, scr.getRows() - 1);
            cursorCol = clamp(cursorCol + dCol, 0, scr.getCols() - 1);
        }
        CabinetInstance cab = scr.cabinetAt(cursorRow, cursorCol);
        if (cab != null && !cab.isHidden()) {
            String link = linkIdFor(scr, cab.getId());
            if (link == null) {
                // стрелка встала на модуль без карты/блока — в цепочку не берём, подсказка ведёт в нужный вид (D26)
                onModuleWithoutUnit.accept(unitMode);
            } else if (!activeIds.contains(link) && !occupancyCheck.test(link)) {
                activeIds.add(link);
            }
        }
        onChange.run();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- CanvasPanel.Controller ----

    @Override
    public boolean isChainBuilding() {
        return building;
    }

    @Override
    public List<String> activeChainCabIds() {
        return activeIds;
    }

    @Override
    public int cursorRow() {
        return cursorRow;
    }

    @Override
    public int cursorCol() {
        return cursorCol;
    }

    @Override
    public void cabinetClicked(String cabId) {
        if (cabId == null) {
            return;
        }
        Screen scr = screens.get();
        CabinetInstance cab = scr != null ? scr.cabinetById(cabId) : null;
        if (cab == null && model.getCurrentScene() != null) {
            // Кабинет может принадлежать ДРУГОМУ экрану сцены — сигнальная цепочка
            // может физически продолжаться на смежный экран (клик пришёл из
            // детального обзора "показать все экраны", см. SceneCanvasPanel).
            for (Screen other : model.getCurrentScene().getScreens()) {
                cab = other.cabinetById(cabId);
                if (cab != null) {
                    break;
                }
            }
        }
        // Скрытый ("удалённый") кабинет не должен становиться частью НОВОЙ
        // цепочки — ни началом, ни продолжением уже строящейся.
        if (cab == null || cab.isHidden()) {
            return;
        }
        // Звено цепочки: на модульном экране клик по модулю = его карта (сигнал) / блок (питание), D26.
        Screen owner = screenOfCabinet(cabId);
        String linkId = linkIdFor(owner, cabId);
        if (linkId == null) {
            onModuleWithoutUnit.accept(unitMode);
            return;
        }
        cabId = linkId;
        if (!building) {
            // Клик по кабинету, когда ничего ещё не строится — начинаем новую
            // цепочку сразу для текущей выбранной фазы/порта, без отдельного
            // клика по кнопке фазы/порта (та теперь только выбирает цель).
            if (starter == null) {
                return;
            }
            Consumer<List<String>> handler = starter.startChainFor(cabId);
            if (handler == null) {
                return; // например, кабинет уже прописан в другой цепочке
            }
            commitHandler = handler;
            activeIds.clear();
            building = true;
        }
        if (!activeIds.contains(cabId) && !occupancyCheck.test(cabId)) {
            activeIds.add(cabId);
        }
        cursorRow = cab.getRowIndex();
        cursorCol = cab.getColIndex();
        onChange.run();
    }

    /** ПКМ по кабинету ПОКА строится цепочка — убирает его из строящейся цепочки
     *  (не из уже сохранённых — для тех разрыв связи делает CanvasPanel отдельно). */
    public void removeFromActive(String cabId) {
        if (!building || cabId == null) {
            return;
        }
        String linkId = linkIdFor(screenOfCabinet(cabId), cabId);
        if (linkId == null || !activeIds.remove(linkId)) {
            return;
        }
        onChange.run();
    }

    @Override
    public void cabinetHovered(String cabId) {
        hoveredCabId = cabId;
    }
}
