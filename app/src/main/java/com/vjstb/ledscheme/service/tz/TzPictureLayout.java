package com.vjstb.ledscheme.service.tz;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Раскладка картинок по странице ТЗ (To-Do v3.0, п. 4): узкие (портретные) маски ставятся в ряд, сколько влезает по ширине
 * страницы, а широкие растягиваются на всю ширину. Раньше каждая картинка шла отдельной строкой фиксированной ширины:
 * высокие маски съедали страницы, а широкие выходили полосками.
 *
 * <p>Правила (всё в долях ширины области текста): картинка с отношением ширины к высоте не меньше {@link #WIDE_ASPECT}
 * считается широкой — идёт отдельной строкой на всю ширину, но не выше {@link #MAX_HEIGHT} (иначе не помещается на листе).
 * Узкие собираются в ряд, пока высота ряда {@code (1 − зазоры) / Σ(отношений)} не опустилась ниже {@link #MIN_ROW_HEIGHT};
 * одиночная узкая не выше {@link #MAX_HEIGHT}. Ширина каждой картинки в ряду — {@code отношение × высота ряда}.
 */
public final class TzPictureLayout {

    /** Отношение ширины к высоте, с которого картинка «широкая». */
    public static final double WIDE_ASPECT = 1.2;
    /** Зазор между картинками в ряду, % ширины текста. */
    public static final double GAP_PERCENT = 2;
    /** Потолок высоты ряда в долях ширины текста (лист A4: область текста примерно 17 × 24 см). */
    public static final double MAX_HEIGHT = 1.35;
    /** Ниже этой высоты ряда следующую узкую картинку в ряд не добавляем. */
    public static final double MIN_ROW_HEIGHT = 0.45;

    private TzPictureLayout() {
    }

    private static double aspect(TzDocument.Picture p) {
        BufferedImage img = p.image();
        return img == null ? 1 : (double) img.getWidth() / Math.max(1, img.getHeight());
    }

    /** Одна картинка — {@link TzDocument.Picture}, несколько в ряд — {@link TzDocument.PictureRow}. */
    public static List<TzDocument.Element> layout(List<TzDocument.Picture> pictures) {
        List<TzDocument.Element> out = new ArrayList<>();
        int i = 0;
        while (i < pictures.size()) {
            TzDocument.Picture first = pictures.get(i);
            double r = aspect(first);
            if (first.image() == null || r >= WIDE_ASPECT) {
                out.add(new TzDocument.Picture(first.caption(), first.image(),
                        (int) Math.max(10, Math.min(100, Math.round(MAX_HEIGHT * r * 100)))));
                i++;
                continue;
            }
            List<TzDocument.Picture> row = new ArrayList<>(List.of(first));
            double sum = r;
            while (i + row.size() < pictures.size()) {
                TzDocument.Picture next = pictures.get(i + row.size());
                double rn = aspect(next);
                if (next.image() == null || rn >= WIDE_ASPECT) {
                    break;
                }
                double gaps = row.size() * GAP_PERCENT / 100;
                double h = (1 - gaps) / (sum + rn);
                if (h < MIN_ROW_HEIGHT) {
                    break;
                }
                row.add(next);
                sum += rn;
            }
            i += row.size();
            if (row.size() == 1) {
                out.add(new TzDocument.Picture(first.caption(), first.image(),
                        (int) Math.max(10, Math.min(100, Math.round(MAX_HEIGHT * r * 100)))));
                continue;
            }
            double h = Math.min(MAX_HEIGHT, (1 - (row.size() - 1) * GAP_PERCENT / 100) / sum);
            List<TzDocument.Picture> sized = new ArrayList<>();
            for (TzDocument.Picture p : row) {
                sized.add(new TzDocument.Picture(p.caption(), p.image(),
                        (int) Math.max(5, Math.round(aspect(p) * h * 100))));
            }
            out.add(new TzDocument.PictureRow(sized));
        }
        return out;
    }
}
