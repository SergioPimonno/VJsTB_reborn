package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ReceiverCardChecks;
import com.vjstb.ledscheme.service.ScreenModules;
import java.util.ArrayList;
import java.util.List;

/**
 * Фаза 1: расчёты и проверки сцены без правок — нагрузки цепочек питания/сигнала и список проблем, которые инженер
 * увидел бы в окне (перегрузы, экран без типа кабинета, модули без приёмной карты). Числа — те же методы
 * {@code AppModel}/{@code service}, что рисуют окно, а не своя арифметика.
 */
public final class CalcOps {

    private CalcOps() {
    }

    /** Звено цепочки по порядку прокладки: кабинет (экран, строка, столбец от 0) или звено модульного экрана
     *  (приёмная карта/блок питания — тогда row/col — его место). Нужен ИИ, чтобы проверить, КАК легла цепочка,
     *  а не только сколько в ней звеньев (запрос 2026-11-17: «читать обратно результат подробно»). */
    public record Link(String id, String screenId, Integer row, Integer col) {
    }

    public record ChainLoad(String id, String kind, Integer phase, Integer port, int links, double load,
                            double capacity, boolean capacityKnown, boolean overloaded, boolean acknowledged,
                            String unit, List<Link> path) {
    }

    public record Issue(String severity, String code, String screenId, String screenName, String message) {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("calc.chains", ApiScope.READ)
                .title("Нагрузка цепочек")
                .description("Цепочки питания (нагрузка Вт к допустимой на линию, фаза) и сигнала (пиксели к ёмкости "
                        + "порта, номер порта) сцены: число звеньев, перегруз, подтверждён ли перегруз пользователем.")
                .params(ApiJson.object().string("sceneId", "id сцены; не задан — текущая", false).build())
                .handler((ctx, p) -> chains(ctx.model(), scene(ctx.model(), ApiJson.optText(p, "sceneId")))));

        r.register(ApiOperation.op("check.scene", ApiScope.READ)
                .title("Проверка сцены")
                .description("Список проблем сцены: error — перегруженные цепочки (не подтверждённые пользователем), "
                        + "экраны без известного типа кабинета, приёмные карты с превышением выходов/разрешения; "
                        + "warning — модули модульных экранов без приёмной карты, подтверждённые перегрузы. "
                        + "Пустой список — проблем, которые видит эта проверка, нет (это не полная экспертиза).")
                .params(ApiJson.object().string("sceneId", "id сцены; не задан — текущая", false).build())
                .handler((ctx, p) -> issues(ctx.model(), scene(ctx.model(), ApiJson.optText(p, "sceneId")))));
    }

    private static Scene scene(AppModel m, String id) {
        if (id != null) {
            return ProjectOps.scene(m, id);
        }
        if (m.getCurrentScene() == null) {
            throw new ApiException(409, "invalid_state", "Сцена не выбрана — передайте sceneId");
        }
        return m.getCurrentScene();
    }

    static List<ChainLoad> chains(AppModel m, Scene s) {
        List<ChainLoad> out = new ArrayList<>();
        for (PowerChain c : s.getPowerChains()) {
            AppModel.ChainLoadStatus st = m.powerChainLoadStatus(s, c);
            out.add(new ChainLoad(c.getId(), "power", c.getPhase(), null, c.getCabinetInstanceIds().size(),
                    st.loadWatts(), st.capacityWatts(), st.capacityKnown(), st.overloaded(), st.acknowledged(), "W",
                    path(s, c.getCabinetInstanceIds())));
        }
        for (SignalChain c : s.getSignalChains()) {
            AppModel.SignalChainLoadStatus st = m.signalChainLoadStatus(s, c);
            out.add(new ChainLoad(c.getId(), "signal", null, c.getPortNumber(), c.getCabinetInstanceIds().size(),
                    st.loadPixels(), st.capacityPixels(), st.capacityKnown(), st.overloaded(), st.acknowledged(), "px",
                    path(s, c.getCabinetInstanceIds())));
        }
        return out;
    }

    static List<Link> path(Scene scene, List<String> ids) {
        List<Link> out = new ArrayList<>();
        for (String id : ids) {
            Screen owner = com.vjstb.ledscheme.service.ChainLinks.screenOf(scene, id);
            com.vjstb.ledscheme.model.CabinetInstance place = owner == null ? null
                    : com.vjstb.ledscheme.service.ChainLinks.place(owner, id);
            out.add(new Link(id, owner == null ? null : owner.getId(),
                    place == null ? null : place.getRowIndex(), place == null ? null : place.getColIndex()));
        }
        return out;
    }

    static List<Issue> issues(AppModel m, Scene s) {
        List<Issue> out = new ArrayList<>();
        for (ChainLoad c : chains(m, s)) {
            if (c.overloaded()) {
                out.add(new Issue(c.acknowledged() ? "warning" : "error", "chain_overload", null, null,
                        ("power".equals(c.kind()) ? "Цепочка питания" : "Цепочка сигнала") + " " + c.id()
                                + " перегружена: " + Math.round(c.load()) + " " + c.unit() + " из "
                                + Math.round(c.capacity()) + (c.acknowledged() ? " (подтверждено пользователем)" : "")));
            }
        }
        for (Screen sc : s.getScreens()) {
            if (m.typeOf(sc) == null) {
                out.add(new Issue("error", "unknown_cabinet_type", sc.getId(), sc.getName(),
                        "Тип кабинета " + sc.getCabinetTypeId() + " не найден в библиотеке"));
                continue;
            }
            if (!ScreenModules.of(sc, m.getWorkspace()).isModular()) {
                continue;
            }
            ReceiverCardChecks.Result rc = ReceiverCardChecks.check(sc, m.getWorkspace());
            if (!rc.modulesWithoutCard().isEmpty()) {
                out.add(new Issue("warning", "modules_without_card", sc.getId(), sc.getName(),
                        "Модулей без приёмной карты: " + rc.modulesWithoutCard().size()));
            }
            for (ReceiverCardChecks.CardCheck cc : rc.cards()) {
                if (cc.hasProblem()) {
                    out.add(new Issue("error", "receiver_card_problem", sc.getId(), sc.getName(),
                            "Приёмная карта " + cc.cardId() + ": превышены выходы или разрешение"));
                }
            }
        }
        return out;
    }
}
