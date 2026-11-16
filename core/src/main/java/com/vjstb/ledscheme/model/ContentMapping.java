package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Маппинг контента («Маппинг», {@code docs/next-version/MAPPING.md}): именованный список {@link MappingRect} — для каждого
 * экрана задано, какой участок кадра контента он показывает. В отличие от канваса не привязан к выходному кадру и к
 * пикселям: слой в режиме {@link ContentProjection#MAPPING} выбирает маппинг, и им можно проецировать разные файлы.
 * У каждой сцены свой список ({@link Scene#getContentMappings()}).
 */
public class ContentMapping {

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private List<MappingRect> rects = new ArrayList<>();
    /** Разрешение кадра маппинга, px: контент слоя вписывается в него по режиму вписывания слоя, а участки
     *  {@link MappingRect} — доли именно этого кадра (расположение экранов работает соответственно). */
    /** Feed (прямоугольники участков) или Direct (экраны из списка показывают весь контент). */
    private MappingType type = MappingType.FEED;
    private int widthPx = 1920;
    private int heightPx = 1080;
    /** Опорное изображение в редакторе (только подсказка, на результат не влияет): {@code null} — первый канвас сцены,
     *  {@link #REFERENCE_NONE} — без опоры, {@link #REFERENCE_FILE} — файл слоя, иначе id канваса. */
    private String referenceId;

    public static final String REFERENCE_NONE = "none";
    public static final String REFERENCE_FILE = "file";

    public ContentMapping() {
    }

    public ContentMapping(String name) {
        this.name = name;
    }

    public ContentMapping copy() {
        ContentMapping c = new ContentMapping(name);
        c.id = id;
        c.type = type;
        c.widthPx = widthPx;
        c.heightPx = heightPx;
        c.referenceId = referenceId;
        for (MappingRect r : rects) {
            c.rects.add(r.copy());
        }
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

    public MappingType getType() {
        return type;
    }

    public void setType(MappingType type) {
        this.type = type != null ? type : MappingType.FEED;
    }

    public int getWidthPx() {
        return widthPx;
    }

    public void setWidthPx(int widthPx) {
        this.widthPx = Math.max(1, widthPx);
    }

    public int getHeightPx() {
        return heightPx;
    }

    public void setHeightPx(int heightPx) {
        this.heightPx = Math.max(1, heightPx);
    }

    public String getReferenceId() {
        return referenceId;
    }

    public void setReferenceId(String referenceId) {
        this.referenceId = referenceId;
    }

    public List<MappingRect> getRects() {
        return rects;
    }

    public void setRects(List<MappingRect> rects) {
        this.rects = rects != null ? rects : new ArrayList<>();
    }
}
