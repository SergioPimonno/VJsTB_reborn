package com.vjstb.ledscheme.service.tz;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Готовое к выводу содержимое ТЗ: нейтральный список элементов, одинаковый для .docx, .pdf и живого превью — переменные
 * уже подставлены, таблицы и картинки собраны из сцены ({@link TzDocumentBuilder}).
 */
public record TzDocument(String fontName, String accentColor, String logoPath, List<Element> elements,
                         List<Section> sections, com.vjstb.ledscheme.model.TzLayout logoLayout, boolean pageNumbers) {
    public TzDocument(String fontName, String accentColor, String logoPath, List<Element> elements) {
        this(fontName, accentColor, logoPath, elements, List.of(), defaultLogoLayout(), false);
    }
    private static com.vjstb.ledscheme.model.TzLayout defaultLogoLayout() {
        var l = new com.vjstb.ledscheme.model.TzLayout(); l.setWidthPercent(25); return l;
    }
    public record Section(String id, com.vjstb.ledscheme.model.TzLayout layout, List<Element> elements) { }

    /** Элемент документа. */
    public sealed interface Element permits Heading, Paragraph, Bullets, Table, KeyValue, Picture, PictureRow, PageBreak {
    }

    public record Heading(String text, int level) implements Element {
    }

    public record Paragraph(String text, boolean monospace) implements Element {
    }

    public record Bullets(List<String> items) implements Element {
    }

    /** Таблица с подписью (может быть пустой) и строками; пустая таблица не выводится сборщиком. */
    public record Table(String caption, List<String> header, List<List<String>> rows) implements Element {
    }

    public record KeyValue(String caption, List<String[]> rows) implements Element {
    }

    /** Картинка шириной {@code widthPercent} % области текста; {@code image} может быть {@code null} (нет данных). */
    public record Picture(String caption, BufferedImage image, int widthPercent, String key,
                          com.vjstb.ledscheme.model.TzLayout layout) implements Element {
        public Picture(String caption, BufferedImage image, int widthPercent) { this(caption, image, widthPercent, "", null); }
        public Picture withWidth(int width) { return new Picture(caption, image, width, key, layout); }
    }

    /** Несколько картинок в один ряд; {@code widthPercent} каждой — её доля ширины области текста (с зазорами ряд
     *  помещается в 100 %), см. {@link TzPictureLayout}. */
    public record PictureRow(List<Picture> pictures) implements Element {
    }

    public record PageBreak() implements Element {
    }
}
