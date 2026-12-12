package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.model.TzBlock;
import com.vjstb.ledscheme.model.TzTemplate;

import com.vjstb.ledscheme.model.TzBlock.Column;
import com.vjstb.ledscheme.service.tz.TzDataSource.Item;
import com.vjstb.ledscheme.service.tz.TzDocument.Element;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Собирает {@link TzDocument} из шаблона и данных сцены: подставляет переменные, строит таблицы поверхностей и
 * картинки. Не рисует и не пишет файлы — это делают {@code TzDocxWriter}/PDF-писатель и превью.
 */
public final class TzDocumentBuilder {

    /** Максимальная сторона картинки в документе, px (для .docx/.pdf достаточно; крупнее раздувает файл). */
    public static final int IMAGE_MAX_SIDE = 1400;

    private static final Pattern VAR = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");

    private TzDocumentBuilder() {
    }

    /** Подставляет {@code {имя}} из переменных (вложенные — до трёх проходов); неизвестные остаются как есть. */
    public static String substitute(String text, Map<String, String> vars) {
        String cur = text == null ? "" : text;
        for (int pass = 0; pass < 3; pass++) {
            Matcher m = VAR.matcher(cur);
            StringBuilder sb = new StringBuilder();
            boolean changed = false;
            while (m.find()) {
                String v = vars.get(m.group(1));
                if (v != null) {
                    changed = true;
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(v != null ? v : m.group()));
            }
            m.appendTail(sb);
            cur = sb.toString();
            if (!changed) {
                break;
            }
        }
        return cur;
    }

    public static TzDocument build(TzTemplate template, TzDataSource data) {
        Map<String, String> vars = new LinkedHashMap<>(data.builtinVariables());
        vars.putAll(template.getVariables());
        List<Element> out = new ArrayList<>();
        List<TzDocument.Section> sections = new ArrayList<>();
        int index = 0;
        for (TzBlock b : template.getBlocks()) {
            if (index++ == template.getLogoIndex()) addLogo(sections, template);
            if (!b.isEnabled()) {
                continue;
            }
            List<Element> elements = new ArrayList<>();
            addBlock(elements, b, vars, data);
            out.addAll(elements);
            sections.add(new TzDocument.Section(b.getId(), b.getLayout().copy(), elements));
        }
        if (template.getLogoIndex() == template.getBlocks().size()) addLogo(sections, template);
        return new TzDocument(template.getFontName(), template.getAccentColor(), template.getLogoPath(), out,
                sections, template.getLogoLayout().copy(), template.isPageNumbers());
    }

    private static void addLogo(List<TzDocument.Section> sections, TzTemplate template) {
        if (!template.hasLogo()) return;
        var image = readFile(template.getLogoPath());
        var layout = template.getLogoLayout().copy();
        var frame = new com.vjstb.ledscheme.model.TzLayout();
        frame.setHeightPt(layout.getHeightPt()); frame.setCrop(layout.isCrop()); frame.setCaptionVisible(false);
        List<Element> content = image == null ? List.of(new TzDocument.Paragraph(
                com.vjstb.ledscheme.i18n.UiText.get("sceneMediaUi", "brief.logoReadFailed"), false))
                : List.of(new TzDocument.Picture("", image, 100, "logo", frame));
        sections.add(new TzDocument.Section("logo", layout, content));
    }

    private static void addBlock(List<Element> out, TzBlock b, Map<String, String> vars, TzDataSource data) {
        switch (b.getType()) {
            case HEADING -> out.add(new TzDocument.Heading(substitute(b.getTitle(), vars), b.getLevel()));
            case TEXT -> addText(out, substitute(b.getText(), vars), b.isBullets());
            case TABLE -> addTable(out, b, vars, data);
            case IMAGE -> addImages(out, b, vars, data);
            case KEY_VALUE -> {
                List<String[]> rows = new ArrayList<>();
                for (String line : substitute(b.getText(), vars).split("\\R")) {
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        rows.add(new String[]{line.substring(0, eq).trim(), line.substring(eq + 1).trim()});
                    }
                }
                if (!rows.isEmpty()) {
                    out.add(new TzDocument.KeyValue(substitute(b.getTitle(), vars), rows));
                }
            }
            case FILE_NAMING -> {
                if (!b.getTitle().isBlank()) {
                    out.add(new TzDocument.Heading(substitute(b.getTitle(), vars), 3));
                }
                if (!b.getText().isBlank()) {
                    out.add(new TzDocument.Paragraph(substitute(b.getText(), vars), true));
                }
                List<String> notes = new ArrayList<>();
                for (String n : b.getNotes()) {
                    notes.add(substitute(n, vars));
                }
                if (!notes.isEmpty()) {
                    out.add(new TzDocument.Bullets(notes));
                }
            }
            case PAGE_BREAK -> out.add(new TzDocument.PageBreak());
        }
    }

    private static void addText(List<Element> out, String text, boolean bullets) {
        List<String> lines = new ArrayList<>();
        for (String l : text.split("\\R")) {
            if (!l.isBlank()) {
                lines.add(l.trim());
            }
        }
        if (lines.isEmpty()) {
            return;
        }
        if (bullets) {
            out.add(new TzDocument.Bullets(lines));
        } else {
            for (String l : lines) {
                out.add(new TzDocument.Paragraph(l, false));
            }
        }
    }

    private static void addTable(List<Element> out, TzBlock b, Map<String, String> vars, TzDataSource data) {
        List<Item> items = data.items(b.getSource());
        if (items.isEmpty() || b.getColumns().isEmpty()) {
            return; // пустую таблицу не выводим: например, в сцене нет проекционных плоскостей
        }
        List<String> header = new ArrayList<>();
        for (Column c : b.getColumns()) {
            header.add(c.title());
        }
        List<List<String>> rows = new ArrayList<>();
        int n = 0;
        for (Item it : items) {
            n++;
            List<String> row = new ArrayList<>();
            for (Column c : b.getColumns()) {
                row.add(switch (c) {
                    case NUMBER -> String.valueOf(n);
                    case NAME -> it.name();
                    case SURFACE_NAME -> it.surfaceName();
                    case RESOLUTION -> it.widthPx() + "x" + it.heightPx();
                    case WIDTH -> String.valueOf(it.widthPx());
                    case HEIGHT -> String.valueOf(it.heightPx());
                    case NOTES -> it.notes() == null ? "" : it.notes();
                });
            }
            rows.add(row);
        }
        out.add(new TzDocument.Table(substitute(b.getTitle(), vars), header, rows));
    }

    private static void addImages(List<Element> out, TzBlock b, Map<String, String> vars, TzDataSource data) {
        String caption = substitute(b.getTitle(), vars);
        switch (b.getImage()) {
            case CANVAS_PLAN -> {
                java.awt.image.BufferedImage img = data.canvasPlan(IMAGE_MAX_SIDE);
                if (img != null) {
                    out.add(picture(b, "image", caption, img));
                }
            }
            case MASK -> {
                List<TzDocument.Picture> pics = new java.util.ArrayList<>();
                for (Item it : data.items(b.getSource())) {
                    java.awt.image.BufferedImage img = data.mask(b.getSource(), it, IMAGE_MAX_SIDE);
                    if (img != null) {
                        String cap = (caption.isBlank() ? "" : caption + ": ") + it.name() + " — " + it.widthPx() + "x" + it.heightPx();
                        pics.add(picture(b, b.getSource().name() + ":" + it.id(), cap, img));
                    }
                }
                if (b.isImageAutoLayout()) {
                    out.addAll(TzPictureLayout.layout(pics)); // узкие маски в ряд, широкие на всю ширину (п. 4)
                } else {
                    out.addAll(pics);
                }
            }
            case PREVIEW_3D -> {
                java.awt.image.BufferedImage img = data.preview3d(b.getPreviewCamera(), b.isPreviewContent(),
                        b.getPreviewTimeSec(), b.getPreviewWidthPx());
                if (img != null) {
                    out.add(picture(b, "image", caption, img));
                }
            }
            case FILE -> {
                java.awt.image.BufferedImage img = readFile(b.getImagePath());
                if (img != null) {
                    out.add(picture(b, "image", caption, img));
                }
            }
        }
    }

    private static TzDocument.Picture picture(TzBlock block, String key, String caption, java.awt.image.BufferedImage image) {
        var style = block.getImageLayouts().get(key);
        return new TzDocument.Picture(caption, image, block.getImageWidthPercent(), key, style == null ? null : style.copy());
    }

    private static java.awt.image.BufferedImage readFile(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            return javax.imageio.ImageIO.read(new java.io.File(path));
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
}
