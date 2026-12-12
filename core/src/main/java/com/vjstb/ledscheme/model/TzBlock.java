package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.i18n.UiText;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Блок шаблона технического задания на контент (см. {@code docs/next-version/TZ_GENERATOR.md}). Один POJO на все типы:
 * какие поля значимы, определяет {@link Type}. Хранится в JSON вместе с шаблоном ({@link TzTemplate}).
 */
public class TzBlock {

    /** Тип блока. */
    public enum Type {
        /** Заголовок: {@link #title}, уровень {@link #level} (1–3). */
        HEADING,
        /** Текст с переменными {@code {имя}}; {@link #bullets} — каждая строка списком. */
        TEXT,
        /** Таблица поверхностей: источник {@link #source}, колонки {@link #columns}, подпись {@link #title}. */
        TABLE,
        /** Картинка: вид {@link #image}, подпись {@link #title}; для масок — по одной на объект ({@link #source}). */
        IMAGE,
        /** Пары «параметр — значение» (спецификация видео и т.п.): строки {@code ключ=значение} в {@link #text}. */
        KEY_VALUE,
        /** Правила именования файлов: шаблон имени {@link #text} и пояснения строками в {@link #notes}. */
        FILE_NAMING,
        /** Разрыв страницы. */
        PAGE_BREAK
    }

    /** Откуда брать строки таблицы / объекты для картинок. */
    public enum Source {
        SCREENS, SURFACES, CANVASES
    }

    /** Что нарисовать в блоке-картинке. */
    public enum Image {
        /** Маска каждого объекта источника ({@link Source}). */
        MASK,
        /** Сводный план: все канвасы одним листом раскладки. */
        CANVAS_PLAN,
        /** Файл, выбранный пользователем ({@link #imagePath}). */
        FILE,
        /** Кадр 3D-сцены: ракурс {@link #previewCamera}, контент или маски, момент {@link #previewTimeSec}. */
        PREVIEW_3D
    }

    /** Колонка таблицы. */
    public enum Column {
        NUMBER("briefColumn.number"), NAME("briefColumn.name"), SURFACE_NAME("briefColumn.surface_name"), RESOLUTION("briefColumn.resolution"),
        WIDTH("briefColumn.width"), HEIGHT("briefColumn.height"), NOTES("briefColumn.notes");

        private final String labelKey;

        Column(String labelKey) {
            this.labelKey = labelKey;
        }

        public String title() {
            return UiText.get("sceneMedia", labelKey);
        }
    }

    private String id = UUID.randomUUID().toString();
    private Type type = Type.TEXT;
    private String title = "";
    private int level = 2;
    private String text = "";
    private boolean bullets;
    private Source source = Source.SCREENS;
    private List<Column> columns = new ArrayList<>(List.of(Column.NUMBER, Column.NAME, Column.SURFACE_NAME, Column.RESOLUTION));
    private Image image = Image.MASK;
    private String imagePath;
    private int imageWidthPercent = 100;
    /** Маски раскладываются по странице автоматически (узкие — в ряд, широкие — на всю ширину), см. TzPictureLayout. */
    private boolean imageAutoLayout = true;
    private String previewCamera = "";
    private boolean previewContent = true;
    private double previewTimeSec;
    private int previewWidthPx = 1600;
    private List<String> notes = new ArrayList<>();
    private boolean enabled = true;
    private TzLayout layout = new TzLayout();
    /** Stable source:id keys keep each mask's settings when objects are renamed or reordered. */
    private java.util.Map<String, TzLayout> imageLayouts = new java.util.LinkedHashMap<>();

    public TzLayout getLayout() { if (layout == null) layout = new TzLayout(); return layout; }
    public void setLayout(TzLayout value) { layout = value == null ? new TzLayout() : value; }
    public java.util.Map<String, TzLayout> getImageLayouts() {
        if (imageLayouts == null) imageLayouts = new java.util.LinkedHashMap<>();
        return imageLayouts;
    }
    public void setImageLayouts(java.util.Map<String, TzLayout> value) {
        imageLayouts = value == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(value);
    }

    public TzBlock() {
    }

    public TzBlock(Type type) {
        this.type = type;
    }

    public TzBlock copy() {
        TzBlock c = new TzBlock(type);
        c.title = title;
        c.level = level;
        c.text = text;
        c.bullets = bullets;
        c.source = source;
        c.columns = new ArrayList<>(columns);
        c.image = image;
        c.imagePath = imagePath;
        c.imageWidthPercent = imageWidthPercent;
        c.imageAutoLayout = imageAutoLayout;
        c.previewCamera = previewCamera;
        c.previewContent = previewContent;
        c.previewTimeSec = previewTimeSec;
        c.previewWidthPx = previewWidthPx;
        c.notes = new ArrayList<>(notes);
        c.enabled = enabled;
        c.layout = getLayout().copy();
        getImageLayouts().forEach((key, value) -> { if (value != null) c.imageLayouts.put(key, value.copy()); });
        return c;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title == null ? "" : title;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = Math.max(1, Math.min(3, level));
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text == null ? "" : text;
    }

    public boolean isBullets() {
        return bullets;
    }

    public void setBullets(boolean bullets) {
        this.bullets = bullets;
    }

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source == null ? Source.SCREENS : source;
    }

    public List<Column> getColumns() {
        return columns;
    }

    public void setColumns(List<Column> columns) {
        this.columns = columns == null ? new ArrayList<>() : new ArrayList<>(columns);
    }

    public Image getImage() {
        return image;
    }

    public void setImage(Image image) {
        this.image = image == null ? Image.MASK : image;
    }

    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public boolean isImageAutoLayout() {
        return imageAutoLayout;
    }

    public void setImageAutoLayout(boolean imageAutoLayout) {
        this.imageAutoLayout = imageAutoLayout;
    }

    public int getImageWidthPercent() {
        return imageWidthPercent;
    }

    public void setImageWidthPercent(int imageWidthPercent) {
        this.imageWidthPercent = Math.max(10, Math.min(100, imageWidthPercent));
    }

    public String getPreviewCamera() {
        return previewCamera;
    }

    public void setPreviewCamera(String previewCamera) {
        this.previewCamera = previewCamera == null ? "" : previewCamera.trim();
    }

    public boolean isPreviewContent() {
        return previewContent;
    }

    public void setPreviewContent(boolean previewContent) {
        this.previewContent = previewContent;
    }

    public double getPreviewTimeSec() {
        return previewTimeSec;
    }

    public void setPreviewTimeSec(double previewTimeSec) {
        this.previewTimeSec = Math.max(0, Math.min(60, previewTimeSec));
    }

    public int getPreviewWidthPx() {
        return previewWidthPx;
    }

    public void setPreviewWidthPx(int previewWidthPx) {
        this.previewWidthPx = Math.max(320, Math.min(3840, previewWidthPx));
    }

    public List<String> getNotes() {
        return notes;
    }

    public void setNotes(List<String> notes) {
        this.notes = notes == null ? new ArrayList<>() : new ArrayList<>(notes);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
