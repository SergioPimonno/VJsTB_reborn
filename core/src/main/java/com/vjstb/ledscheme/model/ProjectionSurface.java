package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Проекционная плоскость (v3.0, запрос пользователя 2026-11-12): поверхность под проектор — не светодиодный экран и не
 * кабинет, поэтому у неё нет ячеек, цепочек питания и сигнала, а размеры и разрешение задаются прямо в инспекторе
 * Сетапа (по умолчанию 1 м × 1 м). Из них берётся маска. Хранится отдельным списком сцены
 * ({@link Scene#getProjectionSurfaces()}): старые версии приложения неизвестное поле просто пропускают и поверхностей
 * не видят (решение пользователя — осознанно). Какие проекторы светят на поверхность — {@link #getProjectors()}.
 *
 * <p>Остальное приложение (канвасы, маски, экспорты, 3D) работает с «экранами», поэтому поверхность
 * показывается им через временный адаптер {@code service.ProjectionSurfaces#asScreen}: экран из одной ячейки с
 * теми же размерами и разрешением (нигде не сохраняется и в библиотеку не попадает). Единицы — мм и пиксели.
 */
public class ProjectionSurface {

    public static final double DEFAULT_SIZE_MM = 1000;
    public static final double DEFAULT_DEPTH_MM = 20;
    public static final int DEFAULT_RESOLUTION_PX = 1080;

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private double widthMm = DEFAULT_SIZE_MM;
    private double heightMm = DEFAULT_SIZE_MM;
    /** Толщина плиты в 3D-сцене, мм. */
    private double depthMm = DEFAULT_DEPTH_MM;
    private int resolutionWidth = DEFAULT_RESOLUTION_PX;
    private int resolutionHeight = DEFAULT_RESOLUTION_PX;
    /** Положение на плане сцены (Сетап, прериг), мм, y вниз — как у {@link Screen}. */
    private double posXMm;
    private double posYMm;
    private MaskColorPreset background = MaskColorPreset.NORMAL;
    private Integer maskColorA;
    private Integer maskColorB;
    private boolean maskMesh;
    private int maskHeightMultiplier = 2;
    private ScreenTagColor tagColor = ScreenTagColor.NONE;
    private String notes;
    /** Группа плоскостей в дереве Сетапа ({@link SurfaceGroup}), {@code null} — вне групп. */
    private String groupId;
    /** Не рисовать на плане сцены в Сетапе (чтобы не занимала место); на канвасы, в 3D и экспорты не влияет. */
    private boolean hiddenInSetup;
    private List<SurfaceProjector> projectors = new ArrayList<>();

    public ProjectionSurface() {
    }

    public ProjectionSurface(String name) {
        this.name = name;
    }

    public ProjectionSurface copy() {
        ProjectionSurface c = new ProjectionSurface(name);
        c.id = id;
        c.widthMm = widthMm;
        c.heightMm = heightMm;
        c.depthMm = depthMm;
        c.resolutionWidth = resolutionWidth;
        c.resolutionHeight = resolutionHeight;
        c.posXMm = posXMm;
        c.posYMm = posYMm;
        c.background = background;
        c.maskColorA = maskColorA;
        c.maskColorB = maskColorB;
        c.maskMesh = maskMesh;
        c.maskHeightMultiplier = maskHeightMultiplier;
        c.tagColor = tagColor;
        c.notes = notes;
        c.groupId = groupId;
        c.hiddenInSetup = hiddenInSetup;
        for (SurfaceProjector p : projectors) {
            c.projectors.add(p.copy());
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
        this.name = name;
    }

    public double getWidthMm() {
        return widthMm;
    }

    public void setWidthMm(double widthMm) {
        this.widthMm = widthMm;
    }

    public double getHeightMm() {
        return heightMm;
    }

    public void setHeightMm(double heightMm) {
        this.heightMm = heightMm;
    }

    public double getDepthMm() {
        return depthMm;
    }

    public void setDepthMm(double depthMm) {
        this.depthMm = depthMm;
    }

    public int getResolutionWidth() {
        return resolutionWidth;
    }

    public void setResolutionWidth(int resolutionWidth) {
        this.resolutionWidth = resolutionWidth;
    }

    public int getResolutionHeight() {
        return resolutionHeight;
    }

    public void setResolutionHeight(int resolutionHeight) {
        this.resolutionHeight = resolutionHeight;
    }

    public double getPosXMm() {
        return posXMm;
    }

    public void setPosXMm(double posXMm) {
        this.posXMm = posXMm;
    }

    public double getPosYMm() {
        return posYMm;
    }

    public void setPosYMm(double posYMm) {
        this.posYMm = posYMm;
    }

    public MaskColorPreset getBackground() {
        return background;
    }

    public void setBackground(MaskColorPreset background) {
        this.background = background != null ? background : MaskColorPreset.NORMAL;
    }

    public Integer getMaskColorA() {
        return maskColorA;
    }

    public void setMaskColorA(Integer maskColorA) {
        this.maskColorA = maskColorA;
    }

    public Integer getMaskColorB() {
        return maskColorB;
    }

    public void setMaskColorB(Integer maskColorB) {
        this.maskColorB = maskColorB;
    }

    public boolean isMaskMesh() {
        return maskMesh;
    }

    public void setMaskMesh(boolean maskMesh) {
        this.maskMesh = maskMesh;
    }

    public int getMaskHeightMultiplier() {
        return maskHeightMultiplier;
    }

    public void setMaskHeightMultiplier(int maskHeightMultiplier) {
        this.maskHeightMultiplier = Math.max(1, maskHeightMultiplier);
    }

    public ScreenTagColor getTagColor() {
        return tagColor;
    }

    public void setTagColor(ScreenTagColor tagColor) {
        this.tagColor = tagColor != null ? tagColor : ScreenTagColor.NONE;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public boolean isHiddenInSetup() {
        return hiddenInSetup;
    }

    public void setHiddenInSetup(boolean hiddenInSetup) {
        this.hiddenInSetup = hiddenInSetup;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public List<SurfaceProjector> getProjectors() {
        return projectors;
    }

    public void setProjectors(List<SurfaceProjector> projectors) {
        this.projectors = projectors != null ? projectors : new ArrayList<>();
    }
}
