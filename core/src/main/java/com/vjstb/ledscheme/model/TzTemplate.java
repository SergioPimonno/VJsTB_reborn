package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.model.TzBlock.Column;
import com.vjstb.ledscheme.model.TzBlock.Source;
import com.vjstb.ledscheme.model.TzBlock.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Шаблон технического задания на контент: упорядоченный список блоков {@link TzBlock} и переменные ({@code {fps}},
 * {@code {codec}}…), подставляемые в текст. Инженер пишет только требования («как структурировать и называть контент»);
 * списка эпизодов и файлов у него нет — они не часть шаблона. Базовый шаблон повторяет ТЗ «Экраны ХХС»
 * ({@link #defaultTemplate()}); библиотека шаблонов — серверная (команда), см. {@code TZ_GENERATOR.md}.
 */
public class TzTemplate {

    private String id = UUID.randomUUID().toString();
    private String name = "Новый шаблон ТЗ";
    private String fontName = "Arial";
    private String accentColor = "1F4E79";
    private String logoPath;
    private List<TzBlock> blocks = new ArrayList<>();
    private Map<String, String> variables = new LinkedHashMap<>();

    public TzTemplate() {
    }

    public TzTemplate copy() {
        TzTemplate c = new TzTemplate();
        c.name = name;
        c.fontName = fontName;
        c.accentColor = accentColor;
        c.logoPath = logoPath;
        for (TzBlock b : blocks) {
            c.blocks.add(b.copy());
        }
        c.variables = new LinkedHashMap<>(variables);
        return c;
    }

    @Override
    public String toString() {
        return name;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null || name.isBlank() ? "Шаблон ТЗ" : name.trim();
    }

    public String getFontName() {
        return fontName;
    }

    public void setFontName(String fontName) {
        this.fontName = fontName == null || fontName.isBlank() ? "Arial" : fontName;
    }

    public String getAccentColor() {
        return accentColor;
    }

    public void setAccentColor(String accentColor) {
        this.accentColor = accentColor != null && accentColor.matches("(?i)[0-9a-f]{6}") ? accentColor : "1F4E79";
    }

    public String getLogoPath() {
        return logoPath;
    }

    public void setLogoPath(String logoPath) {
        this.logoPath = logoPath;
    }

    public List<TzBlock> getBlocks() {
        return blocks;
    }

    public void setBlocks(List<TzBlock> blocks) {
        this.blocks = blocks == null ? new ArrayList<>() : new ArrayList<>(blocks);
    }

    public Map<String, String> getVariables() {
        return variables;
    }

    public void setVariables(Map<String, String> variables) {
        this.variables = variables == null ? new LinkedHashMap<>() : new LinkedHashMap<>(variables);
    }

    // ---- базовый шаблон по образцу «ТЗ контент Экраны ХХС» ----

    private static TzBlock heading(String title, int level) {
        TzBlock b = new TzBlock(Type.HEADING);
        b.setTitle(title);
        b.setLevel(level);
        return b;
    }

    private static TzBlock table(String title, Source source) {
        TzBlock b = new TzBlock(Type.TABLE);
        b.setTitle(title);
        b.setSource(source);
        b.setColumns(List.of(Column.NUMBER, Column.NAME, Column.SURFACE_NAME, Column.RESOLUTION));
        return b;
    }

    private static TzBlock maskImages(String title, Source source) {
        TzBlock b = new TzBlock(Type.IMAGE);
        b.setImage(TzBlock.Image.MASK);
        b.setSource(source);
        b.setTitle(title);
        b.setImageWidthPercent(60);
        return b;
    }

    private static TzBlock text(String text, boolean bullets) {
        TzBlock b = new TzBlock(Type.TEXT);
        b.setText(text);
        b.setBullets(bullets);
        return b;
    }

    /** Базовый шаблон: структура и тексты ТЗ ХХС; всё, что у заказчиков отличается, вынесено в переменные. */
    public static TzTemplate defaultTemplate() {
        TzTemplate t = new TzTemplate();
        t.setName("ТЗ на видеоконтент (как ХХС)");
        t.variables.put("codec", "Hap (если нет alpha-канала); Hap Alpha (если есть alpha-канал)");
        t.variables.put("container", "QT .mov, normal quality, {fps} fps, square pixel (1,0), progressive scan");
        t.variables.put("fps", "25");
        t.variables.put("still", ".png; .jpeg, RGB, 72 dpi");
        t.variables.put("audio", ".wav, uncompressed stereo, 16 bit, 48 kHz; дорожка, если есть, вшита в видеофайл");
        t.variables.put("deadlineFinal", "24 часа");
        t.variables.put("deadlineFixes", "4 часа");

        TzBlock title = heading("Техническое задание на производство видеоконтента", 1);
        t.blocks.add(title);

        // превью 3D-сцены в начале (маски на экранах; режим и ракурс меняются в блоке)
        TzBlock shot = new TzBlock(Type.IMAGE);
        shot.setImage(TzBlock.Image.PREVIEW_3D);
        shot.setPreviewContent(false);
        shot.setTitle("Сцена в 3D");
        t.blocks.add(shot);

        t.blocks.add(heading("Отображающие поверхности", 2));
        t.blocks.add(table("Экраны", Source.SCREENS));
        t.blocks.add(table("Канвасы", Source.CANVASES));
        t.blocks.add(table("Проекция", Source.SURFACES));
        t.blocks.add(text("Маски для всех поверхностей находятся в архиве с данным техническим заданием.", false));

        // подписанные картинки каждого объекта; любой блок можно отключить («Включён в документ»)
        t.blocks.add(maskImages("Маска экрана", Source.SCREENS));
        t.blocks.add(maskImages("Канвас", Source.CANVASES));
        t.blocks.add(maskImages("Проекционная поверхность", Source.SURFACES));
        TzBlock plan = new TzBlock(Type.IMAGE);
        plan.setImage(TzBlock.Image.CANVAS_PLAN);
        plan.setTitle("Раскладка канвасов");
        plan.setEnabled(false);
        t.blocks.add(plan);

        TzBlock spec = new TzBlock(Type.KEY_VALUE);
        spec.setTitle("Видео и звук");
        spec.setText("Кодек={codec}\nКонтейнер={container}\nСтатичные файлы={still}\nАудио={audio}");
        t.blocks.add(spec);
        t.blocks.add(text("Для достижения наилучшего результата следует избегать малоконтрастные изображения в тёмной "
                + "цветовой гамме.", false));

        t.blocks.add(heading("Общие требования к файлам", 2));
        t.blocks.add(text("Все файлы должны быть предоставлены на USB 3.0 HDD или Flash накопителе, отформатированном в "
                + "файловую систему NTFS или exFAT.\n"
                + "Ссылки на файлообменные ресурсы не принимаются.\n"
                + "Все файлы должны быть сгруппированы по папкам в соответствии с названиями эпизодов.\n"
                + "Если один и тот же видеофайл используется одновременно на нескольких поверхностях, это необходимо "
                + "обозначить в имени файла (см. «Структура названия файлов»).\n"
                + "Контент не должен представлять из себя модель для сборки (один файл для сцены).\n"
                + "Финальные версии контента должны быть предоставлены не позднее чем за {deadlineFinal} до начала "
                + "мероприятия.\n"
                + "Внесение правок и предоставление обновлённых версий допускается не позднее чем за {deadlineFixes} "
                + "до начала мероприятия.", true));

        TzBlock naming = new TzBlock(Type.FILE_NAMING);
        naming.setTitle("Структура названия файлов");
        naming.setText("###_Name_Surface_V###.mov");
        naming.setNotes(new ArrayList<>(List.of(
                "### — трёхзначный порядковый номер файла.",
                "Name — краткое название сцены. Имя должно оставаться неизменным при смене версий и желательно "
                        + "совпадать с названием в техническом сценарии мероприятия (intro, loop и т.д.).",
                "Surface — название поверхности, для которой предназначен файл (см. таблицы выше). Если файл "
                        + "предназначен для нескольких поверхностей, можно указать диапазон по нумерации, например "
                        + "001_intro_vw_v003.mov.",
                "V### — трёхзначный номер версии файла; номер версии всегда в конце имени.")));
        t.blocks.add(naming);
        return t;
    }
}
