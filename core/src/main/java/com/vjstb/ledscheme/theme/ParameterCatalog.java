package com.vjstb.ledscheme.theme;

import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.service.NovaLctScrWriter;
import com.vjstb.ledscheme.settings.ArrowPlacement;
import com.vjstb.ledscheme.theme.ThemeParameter.Choice;
import com.vjstb.ledscheme.theme.ThemeParameter.Scope;
import com.vjstb.ledscheme.theme.ThemeParameter.Type;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * The one list of values the theme designer can bind: drag-and-drop from a panel, the "choose a parameter" search
 * and the readers of {@code BoundInstrument} all go through it. The base set is declared here; a module adds its
 * own with {@link #register(Supplier)}, and a value whose module is switched off stays in the list (so a theme
 * can still name it) but {@link #installed()} leaves it out of searches.
 */
public final class ParameterCatalog {
    private static final List<Supplier<List<ThemeParameter>>> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final List<ThemeParameter> BASE = base();

    private ParameterCatalog() {}

    /** Adds a module's values. Call once at start-up; ids must be unique and stable across releases. */
    public static void register(Supplier<List<ThemeParameter>> provider) { PROVIDERS.add(provider); }
    public static void unregister(Supplier<List<ThemeParameter>> provider) { PROVIDERS.remove(provider); }

    public static List<ThemeParameter> all() {
        var all = new ArrayList<>(BASE);
        for (var provider : PROVIDERS) all.addAll(provider.get());
        return all;
    }

    /** Values of modules that are installed (enabled) now. */
    public static List<ThemeParameter> installed() {
        return all().stream().filter(p -> p.module() == null || Modules.isEnabled(p.module())).toList();
    }

    public static ThemeParameter find(String id) {
        if (id == null) return null;
        for (var p : all()) if (p.id().equals(id)) return p;
        return null;
    }

    /** Installed values that suit the view, matching every word of the query in any language. */
    public static List<ThemeParameter> search(String query, String kind) {
        String[] words = query == null ? new String[0] : query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        return installed().stream().filter(p -> kind == null || p.views().contains(kind)).filter(p -> {
            String haystack = (p.display(false) + " " + p.display(true) + " " + p.id()).toLowerCase(Locale.ROOT);
            for (String w : words) if (!w.isEmpty() && !haystack.contains(w)) return false;
            return true;
        }).toList();
    }

    private static Label l(String ru, String en) { return new Label(ru, en); }

    private static ThemeParameter number(String id, Scope scope, String unit, Label name, Label path, Double min, Double max,
                                         Double step, boolean integer, boolean gauge, String empty,
                                         java.util.function.Function<ParameterContext, Object> read, ThemeParameter.Writer write) {
        return new ThemeParameter(id, null, scope, Type.NUMBER, unit, name, path, min, max, step, integer, gauge,
                List.of(), empty, read, write);
    }

    private static List<ThemeParameter> base() {
        Label scene = l("Сцена", "Scene"), screen = l("Экран", "Screen"), prerig = l("Экран → Прериг", "Screen → Prerig"),
                phase = l("Экран → Питание", "Screen → Power"), snap = l("Привязка", "Snapping"), view = l("Вид", "View");
        var out = new ArrayList<ThemeParameter>();
        out.add(number("scene.screens", Scope.SCENE, "", l("Экранов", "Screens"), scene, null, null, null, true, false, null,
                c -> (double) c.scene().getScreens().size(), null));
        out.add(number("scene.cabinets", Scope.SCENE, "", l("Кабинетов", "Cabinets"), scene, null, null, null, true, false, null,
                c -> (double) c.sceneStats().totalCabinetCount(), null));
        out.add(number("scene.power", Scope.SCENE, "Вт", l("Мощность", "Power"), scene, null, null, null, false, false, null,
                c -> c.sceneStats().totalPowerW(), null));
        out.add(number("scene.weight", Scope.SCENE, "кг", l("Вес", "Weight"), scene, null, null, null, false, false, null,
                c -> c.sceneStats().totalWeightKg(), null));
        out.add(number("screen.patched", Scope.SCREEN, "%", l("Подключено к портам сигнала", "Patched to signal ports"), screen,
                0d, 100d, null, false, true, "value.noCabinets",
                c -> NovaLctScrWriter.patchedPercent(c.screen(), c.scene(), c.model().getWorkspace()), null));
        out.add(number("screen.cabinets", Scope.SCREEN, "", l("Кабинетов", "Cabinets"), screen, null, null, null, true, false, null,
                c -> (double) c.screenStats().activeCabinetCount(), null));
        out.add(number("screen.power", Scope.SCREEN, "Вт", l("Мощность", "Power"), screen, null, null, null, false, false, null,
                c -> c.screenStats().totalPowerW(), null));
        out.add(number("screen.weight", Scope.SCREEN, "кг", l("Вес", "Weight"), screen, null, null, null, false, false, null,
                c -> c.screenStats().totalWeightKg(), null));
        for (int i = 1; i <= 3; i++) {
            int phaseIndex = i;
            out.add(number("screen.phase" + i, Scope.SCREEN, "Вт", l("Мощность L" + i, "L" + i + " power"), phase, null, null, null,
                    false, false, null, c -> c.screenStats().phasePowerW()[phaseIndex], null));
        }
        // readiness of the channels, the numbers of a console strip (read only)
        Label channels = l("Экран → Каналы", "Screen → Channels");
        out.add(number("screen.power.patched", Scope.SCREEN, "%", l("Подключено к питанию", "Patched to power"), channels, 0d, 100d,
                null, false, true, "value.noCabinets", c -> ScreenChannels.powerPatchedPercent(c.screen(), c.scene()), null));
        out.add(number("screen.power.load", Scope.SCREEN, "%", l("Загрузка цепей питания", "Power circuit load"), channels, 0d, 100d,
                null, false, true, "value.noCircuits",
                c -> ScreenChannels.powerLoadPercent(c.screen(), c.scene(), c.screenStats().totalPowerW()), null));
        out.add(number("screen.signal.load", Scope.SCREEN, "%", l("Загрузка портов сигнала", "Signal port load"), channels, 0d, 100d,
                null, false, true, "value.noPorts",
                c -> ScreenChannels.signalLoadPercent(c.screen(), c.scene(),
                        (double) c.screenStats().resolutionWidthPx() * c.screenStats().resolutionHeightPx()), null));
        out.add(new ThemeParameter("screen.powered", null, Scope.SCREEN, Type.BOOLEAN, "", l("Питание подключено полностью", "Fully powered"),
                channels, null, null, null, false, false, List.of(), "value.noCabinets",
                c -> {
                    Double p = ScreenChannels.powerPatchedPercent(c.screen(), c.scene());
                    return p == null ? null : (Object) (p >= 99.999);
                }, null));
        out.add(new ThemeParameter("screen.chained", null, Scope.SCREEN, Type.BOOLEAN, "", l("Сигнал подключён полностью", "Fully patched"),
                channels, null, null, null, false, false, List.of(), "value.noCabinets",
                c -> {
                    Double p = NovaLctScrWriter.patchedPercent(c.screen(), c.scene(), c.model().getWorkspace());
                    return p == null ? null : (Object) (p >= 99.999);
                }, null));
        out.add(new ThemeParameter("screen.mask.ready", null, Scope.SCREEN, Type.BOOLEAN, "", l("Экран есть на холсте масок", "Screen is on a mask canvas"),
                channels, null, null, null, false, false, List.of(), "value.noCabinets",
                c -> {
                    if (c.scene() == null) return null;
                    for (var canvas : c.scene().getCanvases())
                        for (var pl : canvas.getPlacements())
                            if (c.screen().getId().equals(pl.getScreenId())) return true;
                    return false;
                }, null));
        out.add(number("screen.x", Scope.SCREEN, "мм", l("X", "X"), prerig, -10000d, 10000d, 1d, false, false, null,
                c -> c.screen().getPosXMm(),
                (c, v) -> c.model().updateScreenPosition(c.screen(), (Double) v, c.screen().getPosYMm())));
        out.add(number("screen.y", Scope.SCREEN, "мм", l("Y", "Y"), prerig, -10000d, 10000d, 1d, false, false, null,
                c -> c.screen().getPosYMm(),
                (c, v) -> c.model().updateScreenPosition(c.screen(), c.screen().getPosXMm(), (Double) v)));
        out.add(number("profile.snap.strength", Scope.PROFILE, "%", l("Сила прилипания", "Snap strength"), snap, 0d, 100d, 1d,
                true, true, null, c -> (double) c.settings().activeProfile().getSnapStrengthPercent(),
                (c, v) -> c.settings().setSnapStrengthPercent(((Double) v).intValue())));
        out.add(number("profile.snap.distance", Scope.PROFILE, "px", l("Порог прилипания", "Snap distance"), snap, 2d, 40d, 1d,
                true, false, null, c -> (double) c.settings().activeProfile().getSnapThresholdPx(),
                (c, v) -> c.settings().setSnapThresholdPx(((Double) v).intValue())));
        out.add(new ThemeParameter("profile.snap.center", null, Scope.PROFILE, Type.BOOLEAN, "",
                l("Прилипание к центру", "Snap to centre"), snap, null, null, null, false, false, List.of(), null,
                c -> c.settings().activeProfile().isCanvasSnapToCenter(),
                (c, v) -> c.settings().setCanvasSnapToCenter((Boolean) v)));
        out.add(new ThemeParameter("profile.schema.arrow", null, Scope.PROFILE, Type.ENUM, "",
                l("Стрелка связи", "Link arrow"), view, null, null, null, false, false,
                List.of(new Choice(ArrowPlacement.TARGET.name(), l("У приёмника", "At the receiver")),
                        new Choice(ArrowPlacement.SEGMENTS.name(), l("На каждом отрезке", "On every segment"))), null,
                c -> c.settings().activeProfile().getSchemaArrowPlacement().name(),
                (c, v) -> c.settings().setSchemaArrowPlacement(ArrowPlacement.valueOf((String) v))));
        return List.copyOf(out);
    }
}
