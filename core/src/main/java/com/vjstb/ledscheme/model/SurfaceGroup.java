package com.vjstb.ledscheme.model;

import java.util.UUID;

/**
 * Именованная группа проекционных плоскостей одной сцены в дереве Сетапа (запрос 2026-11-12). Отдельный класс и
 * отдельный список {@link Scene#getSurfaceGroups()}, а не {@link ScreenGroup}: группы экранов завязаны на порядок
 * экранов и сквозную нумерацию портов, к плоскостям это не относится, а смешивать их в одной группе пользователь не
 * захотел. Плоскость ссылается на группу по {@link ProjectionSurface#getGroupId()}. Цвет группы проставляется как метка
 * всем её плоскостям (как у групп экранов).
 */
public class SurfaceGroup {

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private ScreenTagColor tagColor = ScreenTagColor.NONE;
    private boolean collapsed;

    public SurfaceGroup() {
    }

    public SurfaceGroup(String name) {
        this.name = name;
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
        this.name = name;
    }

    public ScreenTagColor getTagColor() {
        return tagColor != null ? tagColor : ScreenTagColor.NONE;
    }

    public void setTagColor(ScreenTagColor tagColor) {
        this.tagColor = tagColor != null ? tagColor : ScreenTagColor.NONE;
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    public void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
    }

    public SurfaceGroup copy() {
        SurfaceGroup g = new SurfaceGroup(name);
        g.id = id;
        g.tagColor = tagColor;
        g.collapsed = collapsed;
        return g;
    }
}
