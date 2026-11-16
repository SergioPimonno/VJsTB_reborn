package com.vjstb.ledscheme.model;

import java.util.UUID;

/**
 * Слой контента на таймлайне сцены (v3.0, «Маппинг», {@code docs/next-version/MAPPING.md}): файл с тестовым контентом
 * (картинка, GIF, позже видео до минуты), выведенный на один из канвасов сцены. Экраны, размещённые на этом канвасе,
 * «видят» свой участок этого контента ({@link CanvasPlacement}); если экран входит в несколько канвасов, итог — композиция
 * всех слоёв, которые его касаются, снизу вверх с учётом альфа-канала контента и {@link #getOpacity()} слоя.
 *
 * <p>Файл хранится ссылкой по пути (решение пользователя 2026-11-12): проект не раздувается, а на другом компьютере путь
 * переуказывается. Порядок в {@link Scene#getContentLayers()}: индекс 0 — нижний слой (порядок рисования), последний —
 * верхний; в интерфейсе список показывается сверху вниз, как таймлайн.
 */
public class ContentLayer {

    private String id = UUID.randomUUID().toString();
    private String name = "";
    /** Абсолютный путь к файлу контента на этом компьютере. */
    private String sourcePath = "";
    /** Канвас сцены, на который выведен слой; {@code null} — слой никуда не выведен. */
    private String canvasId;
    private ContentFit fit = ContentFit.FIT;
    /** Как слой ложится на экраны: по канвасу ({@link #canvasId}), по маске или по маппингу ({@link #mappingId}). */
    private ContentProjection projection = ContentProjection.CANVAS;
    /** Маппинг сцены для {@link ContentProjection#MAPPING}; {@code null} — не выбран (слой ничего не показывает). */
    private String mappingId;
    /** Непрозрачность слоя, 0–100 %. */
    private int opacity = 100;
    private boolean visible = true;
    /** Когда слой начинает играть на таймлайне, секунды. */
    private double startSec = 0;
    /** Длина клипа на таймлайне, секунды; {@code 0} — до конца таймлайна. */
    private double durationSec = 0;
    /** Сколько секунд начала источника отрезано (обрезка слева у клипа). */
    private double trimInSec = 0;
    /** Зацикливать анимированный контент (GIF, видео); иначе после конца остаётся последний кадр. */
    private boolean loop = true;

    public ContentLayer() {
    }

    public ContentLayer(String name, String sourcePath, String canvasId) {
        this.name = name;
        this.sourcePath = sourcePath;
        this.canvasId = canvasId;
    }

    public ContentLayer copy() {
        ContentLayer c = new ContentLayer(name, sourcePath, canvasId);
        c.id = id;
        c.fit = fit;
        c.projection = projection;
        c.mappingId = mappingId;
        c.opacity = opacity;
        c.visible = visible;
        c.startSec = startSec;
        c.durationSec = durationSec;
        c.trimInSec = trimInSec;
        c.loop = loop;
        return c;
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
        this.name = name != null ? name : "";
    }

    public String getSourcePath() {
        return sourcePath;
    }

    public void setSourcePath(String sourcePath) {
        this.sourcePath = sourcePath != null ? sourcePath : "";
    }

    public String getCanvasId() {
        return canvasId;
    }

    public void setCanvasId(String canvasId) {
        this.canvasId = canvasId;
    }

    public ContentFit getFit() {
        return fit;
    }

    public void setFit(ContentFit fit) {
        this.fit = fit != null ? fit : ContentFit.FIT;
    }

    public ContentProjection getProjection() {
        return projection;
    }

    public void setProjection(ContentProjection projection) {
        this.projection = projection != null ? projection : ContentProjection.CANVAS;
    }

    public String getMappingId() {
        return mappingId;
    }

    public void setMappingId(String mappingId) {
        this.mappingId = mappingId;
    }

    public int getOpacity() {
        return opacity;
    }

    public void setOpacity(int opacity) {
        this.opacity = Math.max(0, Math.min(100, opacity));
    }

    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public double getStartSec() {
        return startSec;
    }

    public void setStartSec(double startSec) {
        this.startSec = Math.max(0, startSec);
    }

    public double getDurationSec() {
        return durationSec;
    }

    public void setDurationSec(double durationSec) {
        this.durationSec = Math.max(0, durationSec);
    }

    public double getTrimInSec() {
        return trimInSec;
    }

    public void setTrimInSec(double trimInSec) {
        this.trimInSec = Math.max(0, trimInSec);
    }

    /** Момент таймлайна, когда клип заканчивается; {@code +∞}, если длительность не задана (до конца таймлайна). */
    public double endSec() {
        return durationSec > 0 ? startSec + durationSec : Double.POSITIVE_INFINITY;
    }

    public boolean isLoop() {
        return loop;
    }

    public void setLoop(boolean loop) {
        this.loop = loop;
    }
}
