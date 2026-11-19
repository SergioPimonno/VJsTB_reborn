package com.vjstb.ledscheme.service.room;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ControlRoomLayout;
import com.vjstb.ledscheme.model.RoomFurniture;
import com.vjstb.ledscheme.model.RoomLooseItem;
import com.vjstb.ledscheme.model.RoomRackItem;
import com.vjstb.ledscheme.model.RoomRun;
import com.vjstb.ledscheme.model.RoomSegment;
import com.vjstb.ledscheme.model.RoomTower;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Текст спецификации раскладки для копирования («Копировать спецификацию», порт {@code specText()}
 * прототипа): итоги, по башням содержимое кофров сверху вниз, пол из станков, мониторы, мелочь по
 * трассам и кейс мелочёвки. Чистая функция от раскладки, каталога и результата расчёта.
 */
public final class RoomSpecText {

    private RoomSpecText() {
    }

    public static String of(ControlRoomLayout layout, RoomCatalog cat, RoomPlanCalc.Result calc) {
        List<String> out = new ArrayList<>();
        RoomPlanCalc.Totals tot = calc.totals();
        out.add(UiText.get("roomService", "spec.header",
                RoomUnits.num(layout.getRoomWidthCm() / 100, 1), RoomUnits.num(layout.getRoomDepthCm() / 100, 1)));
        out.add(UiText.get("roomService", "spec.totals",
                tot.towers(), tot.unitsUsed(), tot.unitsTotal(), tot.cases(), RoomUnits.num(tot.kg(), 0), RoomUnits.num(tot.powerW() / 1000, 2), RoomUnits.num(tot.powerW() / 230, 1)));
        for (RoomTowerCalc c : calc.towers()) {
            RoomTower t = c.tower();
            out.add("");
            out.add(UiText.get("roomService", "spec.tower",
                    t.getTag(), t.getName(), c.unitsTotal(), RoomUnits.num(c.heightCm(), 0), RoomUnits.num(c.widthCm(), 0), RoomUnits.num(c.depthCm(), 0), RoomUnits.num(c.weightKg(), 0)));
            List<RoomSegment> top = new ArrayList<>(t.getSegments());
            Collections.reverse(top);
            for (RoomSegment seg : top) {
                if (seg.isStack()) {
                    out.add(UiText.get("roomService", "spec.stack"));
                    List<RoomRackItem> items = new ArrayList<>(seg.getItems());
                    Collections.reverse(items);
                    for (RoomRackItem it : items) {
                        RoomItemSpec s = cat.resolve(it.getRef());
                        out.add(UiText.get("roomService", "spec.stackItem", s.name(), dim(s)));
                    }
                    continue;
                }
                RoomItemSpec k = cat.resolve(seg.getCaseRef());
                out.add(UiText.get("roomService", "spec.case", k.rackUnits(), dim(k)));
                List<RoomRackItem> items = new ArrayList<>(seg.getItems());
                items.sort(Comparator.comparingInt(RoomRackItem::getU0));
                for (RoomRackItem it : items) {
                    RoomItemSpec s = cat.resolve(it.getRef());
                    String rows = "U" + (it.getU0() + 1) + (s.rackUnits() > 1 ? "–" + (it.getU0() + s.rackUnits()) : "");
                    String frac = fraction(s.widthTwelfths());
                    out.add(UiText.get("roomService", "spec.caseItem",
                            rows, s.name(), s.rackUnits(), (frac.isEmpty() ? "" : " " + frac), RoomUnits.num(s.depthCm(), 1)));
                }
            }
        }
        deckLines(layout, cat, calc, out);
        monitorLines(layout, cat, out);
        deviceLines(layout, cat, out);
        out.add("");
        out.add(UiText.get("roomService", "spec.accessories"));
        for (RoomRun r : layout.getRuns()) {
            List<RoomLooseItem> onRun = new ArrayList<>();
            for (RoomLooseItem l : layout.getLoose()) {
                if (l.getMode() == RoomLooseItem.Mode.RUN && r.getId().equals(l.getRunId())) {
                    onRun.add(l);
                }
            }
            onRun.sort(Comparator.comparingDouble(l -> l.getSCm() != null ? l.getSCm() : 0));
            for (RoomLooseItem l : onRun) {
                out.add(UiText.get("roomService", "spec.onRun",
                        r.getName(), RoomUnits.num((l.getSCm() != null ? l.getSCm() : 0) / 100, 1), cat.resolve(l.getRef()).name()));
            }
        }
        for (RoomLooseItem l : layout.getLoose()) {
            if (l.getMode() == RoomLooseItem.Mode.FREE) {
                out.add(UiText.get("roomService", "spec.free", cat.resolve(l.getRef()).name()));
            }
        }
        for (RoomLooseItem l : layout.getLoose()) {
            if (l.getMode() == RoomLooseItem.Mode.BOX) {
                out.add(UiText.get("roomService", "spec.boxed", cat.resolve(l.getRef()).name()));
            }
        }
        RoomPlanCalc.BoxCalc box = calc.box();
        if (box.count() > 0) {
            out.add(UiText.get("roomService", "spec.accessoryCase",
                    (box.pick() != null
                    ? UiText.get("roomService", "spec.caseDimensions",
                            (int) box.pick()[0], (int) box.pick()[1], (int) box.pick()[2])
                    : UiText.get("roomService", "spec.tooLarge"))));
        }
        return String.join("\n", out);
    }

    private static void deckLines(ControlRoomLayout layout, RoomCatalog cat, RoomPlanCalc.Result calc, List<String> out) {
        Map<String, Integer> decks = new LinkedHashMap<>();
        for (RoomFurniture f : layout.getFurniture()) {
            RoomItemSpec s = RoomGeometry.effective(f, cat);
            if (s.type() == RoomItemSpec.Type.DECK) {
                decks.merge(UiText.get("roomService", "spec.deckHeight", s.name(), RoomUnits.num(s.heightCm(), 0)), 1, Integer::sum);
            }
        }
        RoomGeometry.DeckInfo di = calc.totals().deck();
        if (di != null && di.count() > 0) {
            out.add("");
            out.add(UiText.get("roomService", "spec.deckFloor",
                    RoomUnits.num(di.widthCm() / 100, 1), RoomUnits.num(di.depthCm() / 100, 1), RoomUnits.num(di.areaM2(), 1), di.count()));
            decks.forEach((k, n) -> out.add("  " + n + " × " + k));
        }
    }

    /** Отдельно стоящее оборудование («Установка → Отдельно»): пульты, ноутбуки и т. п. */
    private static void deviceLines(ControlRoomLayout layout, RoomCatalog cat, List<String> out) {
        Map<String, Integer> dev = new LinkedHashMap<>();
        for (RoomFurniture f : layout.getFurniture()) {
            RoomItemSpec s = RoomGeometry.effective(f, cat);
            if (s.type() == RoomItemSpec.Type.DEVICE) {
                dev.merge(s.name(), 1, Integer::sum);
            }
        }
        if (!dev.isEmpty()) {
            out.add("");
            out.add(UiText.get("roomService", "spec.devices"));
            dev.forEach((k, n) -> out.add("  " + n + " × " + k));
        }
    }

    private static void monitorLines(ControlRoomLayout layout, RoomCatalog cat, List<String> out) {
        Map<String, Integer> mon = new LinkedHashMap<>();
        for (RoomFurniture f : layout.getFurniture()) {
            RoomItemSpec s = RoomGeometry.effective(f, cat);
            if (s.type() == RoomItemSpec.Type.MONITOR) {
                mon.merge(s.name(), 1, Integer::sum);
            }
        }
        if (!mon.isEmpty()) {
            out.add("");
            out.add(UiText.get("roomService", "spec.monitors"));
            mon.forEach((k, n) -> out.add("  " + n + " × " + k));
        }
    }

    /** Размеры «ширина×высота×глубина», см. */
    static String dim(RoomItemSpec s) {
        return RoomUnits.num(s.widthCm(), 1) + "×" + RoomUnits.num(s.heightCm(), 1) + "×" + RoomUnits.num(s.depthCm(), 1);
    }

    /** Доля ширины стойки словами: 12/12 — пусто. */
    static String fraction(int twelfths) {
        return switch (twelfths) {
            case 6 -> "1/2";
            case 4 -> "1/3";
            case 3 -> "1/4";
            default -> "";
        };
    }
}
