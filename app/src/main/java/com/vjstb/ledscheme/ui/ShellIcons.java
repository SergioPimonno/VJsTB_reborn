package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import java.awt.Color;
import java.util.function.Supplier;
import javax.swing.Icon;

/**
 * Иконки обликов: набор Lucide (лицензия ISC) в {@code icons/lucide/*.svg}, перекрашиваются под текущую тему при каждой
 * отрисовке, поэтому одна иконка работает и на тёмном, и на светлом фоне. Если файла нет, возвращается пустая иконка:
 * кнопка остаётся рабочей.
 */
public final class ShellIcons {

    private ShellIcons() {
    }

    /** Иконка цвета обычного текста темы. */
    public static Icon of(String name, int size) {
        return of(name, size, () -> {
            Color c = javax.swing.UIManager.getColor("Label.foreground");
            return c != null ? c : Color.WHITE;
        });
    }

    /** Иконка заданного (меняющегося) цвета, например на акцентной кнопке. */
    public static Icon of(String name, int size, Supplier<Color> color) {
        try {
            FlatSVGIcon icon = new FlatSVGIcon("icons/lucide/" + name + ".svg", size, size);
            icon.setColorFilter(new FlatSVGIcon.ColorFilter(c -> color.get()));
            return icon;
        } catch (RuntimeException e) {
            return new javax.swing.ImageIcon();
        }
    }
}
