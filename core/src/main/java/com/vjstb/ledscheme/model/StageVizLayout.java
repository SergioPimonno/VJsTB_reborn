package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Раскладка 3D-сцены — размещение экранов проекта в пространстве и сохранённые ракурсы (этап «3D-сцена»,
 * {@code docs/next-version/3D_VISUALIZER.md}). У каждой сцены проекта свой список раскладок
 * ({@link Scene#getStageVizLayouts()}), как у планера пультовой. Хранится простой Jackson-формой, чтобы позже её
 * мог читать веб-просмотрщик из облачной копии проекта.
 */
public class StageVizLayout {

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private int orderIndex = 0;
    private List<StageVizPlacement> placements = new ArrayList<>();
    /** Connections belong to a spatial variant, just like its placements. */
    public record Attachment(String referenceId, boolean right, double angleDeg, boolean toward) { }
    private java.util.Map<String, Attachment> attachments = new java.util.LinkedHashMap<>();

    public java.util.Map<String, Attachment> getAttachments() { return attachments; }
    public void setAttachments(java.util.Map<String, Attachment> value) {
        attachments = value == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(value);
    }
    private List<StageVizCamera> cameras = new ArrayList<>();
    /** Как рисовать экран: {@code false} — чистые кабинеты из сетапа (с метками других типов кабинетов),
     *  {@code true} — поверх кабинетов маска этого экрана (запрос 2026-11-12). */
    private boolean maskOverlay = false;
    /** «Маппинг» (v3.0): вместо кабинетов/маски на экранах показан контент слоёв сцены ({@code ContentLayer}); имеет
     *  приоритет над {@link #maskOverlay}. Чёрное — там, где контента нет. */
    private boolean contentMode = false;
    /** Подписи «имя + разрешение» над экранами. */
    private boolean showLabels = true;
    /** Ширина и глубина пола-сетки, мм. */
    private double floorWidthMm = 24000;
    private double floorDepthMm = 16000;
    /** Последняя камера окна (чтобы при возврате на этап вид не терялся); {@code null} — подобрать по сцене. */
    private StageVizCamera lastCamera;

    public StageVizLayout() {
    }

    public StageVizLayout(String name) {
        this.name = name;
    }

    public StageVizPlacement placementFor(String screenId) {
        for (StageVizPlacement p : placements) {
            if (p.getScreenId() != null && p.getScreenId().equals(screenId)) {
                return p;
            }
        }
        return null;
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

    public int getOrderIndex() {
        return orderIndex;
    }

    public void setOrderIndex(int orderIndex) {
        this.orderIndex = orderIndex;
    }

    public List<StageVizPlacement> getPlacements() {
        return placements;
    }

    public void setPlacements(List<StageVizPlacement> placements) {
        this.placements = placements != null ? placements : new ArrayList<>();
    }

    public List<StageVizCamera> getCameras() {
        return cameras;
    }

    public void setCameras(List<StageVizCamera> cameras) {
        this.cameras = cameras != null ? cameras : new ArrayList<>();
    }

    public boolean isMaskOverlay() {
        return maskOverlay;
    }

    public void setMaskOverlay(boolean maskOverlay) {
        this.maskOverlay = maskOverlay;
    }

    public boolean isContentMode() {
        return contentMode;
    }

    public void setContentMode(boolean contentMode) {
        this.contentMode = contentMode;
    }

    public boolean isShowLabels() {
        return showLabels;
    }

    public void setShowLabels(boolean showLabels) {
        this.showLabels = showLabels;
    }

    public double getFloorWidthMm() {
        return floorWidthMm;
    }

    public void setFloorWidthMm(double floorWidthMm) {
        this.floorWidthMm = floorWidthMm;
    }

    public double getFloorDepthMm() {
        return floorDepthMm;
    }

    public void setFloorDepthMm(double floorDepthMm) {
        this.floorDepthMm = floorDepthMm;
    }

    public StageVizCamera getLastCamera() {
        return lastCamera;
    }

    public void setLastCamera(StageVizCamera lastCamera) {
        this.lastCamera = lastCamera;
    }
}
