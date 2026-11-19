package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import java.util.ArrayList;
import java.util.List;

/**
 * Проверка «канвас не вмещает маски» (запрос 2026-09-30): размещение вылезает за
 * канвас, если его маска (с учётом множителя экрана-сетки, см. {@link MaskGeometry})
 * заходит за любой край, включая отрицательные X/Y — такой экран в экспорте канваса был бы молча
 * обрезан.
 */
public final class CanvasFit {

    private CanvasFit() {
    }

    /** Одно вылезающее размещение: на сколько px маска выходит за канвас по X/Y. */
    public record Overflow(CanvasPlacement placement, Screen screen, int overflowX, int overflowY) {
    }

    public static List<Overflow> overflows(ContentCanvas canvas, Scene scene, AppModel model) {
        return overflows(canvas, canvas.getWidthPx(), canvas.getHeightPx(), scene, model);
    }

    /** То же для ПРЕДПОЛАГАЕМОГО размера канваса (проверка до «Применить размер»). */
    public static List<Overflow> overflows(ContentCanvas canvas, int widthPx, int heightPx, Scene scene,
                                           AppModel model) {
        List<Overflow> out = new ArrayList<>();
        if (canvas == null || scene == null) {
            return out;
        }
        for (CanvasPlacement pl : canvas.getPlacements()) {
            Screen scr = model.screenOrSurfaceById(scene, pl.getScreenId());
            if (scr == null) {
                continue;
            }
            MaskGeometry g = MaskGeometry.of(scr, model.typeOf(scr), model.getWorkspace());
            int ox = Math.max(Math.max(0, -pl.getX()), pl.getX() + g.width() - widthPx);
            int oy = Math.max(Math.max(0, -pl.getY()), pl.getY() + g.height() - heightPx);
            if (ox > 0 || oy > 0) {
                out.add(new Overflow(pl, scr, ox, oy));
            }
        }
        return out;
    }

    /** Короткий текст для предупреждения — по строке на экран. */
    public static String describe(List<Overflow> overflows) {
        StringBuilder sb = new StringBuilder();
        for (Overflow o : overflows) {
            if (sb.length() > 0) {
                sb.append("\n");
            }
            sb.append("«").append(o.screen().getName()).append("» — ");
            List<String> parts = new ArrayList<>();
            if (o.overflowX() > 0) {
                parts.add(UiText.get("sceneMedia", "canvasFit.widthOverflow", o.overflowX()));
            }
            if (o.overflowY() > 0) {
                parts.add(UiText.get("sceneMedia", "canvasFit.heightOverflow", o.overflowY()));
            }
            sb.append(String.join(", ", parts));
        }
        return sb.toString();
    }

    /** Многострочный отчёт по одному канвасу для подтверждения перед экспортом: заголовок
     *  «[Сцена — ]Канвас «имя» (W×H px):» и строки {@link #describe}. {@code null}, если
     *  ничего не вылезает. Запрос 2026-09-30: перед «Экспорт масок», «Экспорт текущего
     *  канваса», Resolume и After Effects пользователь должен узнать, что маски обрежет. */
    public static String report(ContentCanvas canvas, Scene scene, AppModel model, boolean includeSceneName) {
        List<Overflow> over = overflows(canvas, scene, model);
        if (over.isEmpty()) {
            return null;
        }
        String head = (includeSceneName ? scene.getName() + " — " : "") + UiText.get("sceneMedia", "canvasFit.canvas", canvas.getName(), canvas.getWidthPx(), canvas.getHeightPx());
        return head + "\n" + describe(over).replaceAll("(?m)^", "    ");
    }

    /** Отчёт {@link #report(ContentCanvas, Scene, AppModel, boolean)} по всем канвасам
     *  {@code scenes} (только {@code onlyThese}, если не {@code null}) — одним текстом, или
     *  {@code null}, если ничего не вылезает. Вынесено из {@code VisualizationStagePanel}
     *  (2026-09-30): то же подтверждение нужно и пакету документации {@code OutputStagePanel},
     *  где оно объединено с предупреждением о стороне ≥ 16k в ОДИН диалог. */
    public static String report(List<Scene> scenes, List<ContentCanvas> onlyThese, AppModel model,
                                boolean includeSceneName) {
        StringBuilder sb = new StringBuilder();
        for (Scene sc : scenes) {
            for (ContentCanvas c : sc.getCanvases()) {
                if (onlyThese != null && !onlyThese.contains(c)) {
                    continue;
                }
                String r = report(c, sc, model, includeSceneName);
                if (r != null) {
                    if (sb.length() > 0) {
                        sb.append("\n");
                    }
                    sb.append(r);
                }
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static Screen screenById(Scene scene, String id) {
        for (Screen s : scene.getScreens()) {
            if (s.getId().equals(id)) {
                return s;
            }
        }
        return null;
    }
}
