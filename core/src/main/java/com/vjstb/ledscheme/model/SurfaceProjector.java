package com.vjstb.ledscheme.model;

/**
 * Проектор, светящий на {@link ProjectionSurface}: тип из библиотеки оборудования (категория «Проекторы» — пресет
 * {@code EquipmentPreset} с категорией {@code CUSTOM} и названием категории {@link #LIBRARY_CATEGORY}), выбранная
 * линза (её «карты» — {@code SchemaCard} пресета; решение пользователя 2026-11-12) и количество.
 */
public class SurfaceProjector {

    /** Название пользовательской категории оборудования, в которой лежат проекторы. */
    public static final String LIBRARY_CATEGORY = "Проекторы";

    private String presetId;
    /** Линза — id карты ({@code SchemaCard}) выбранного пресета; {@code null} — линза не выбрана. */
    private String lensCardId;
    private int count = 1;
    private String note;

    public SurfaceProjector() {
    }

    public SurfaceProjector(String presetId, String lensCardId, int count) {
        this.presetId = presetId;
        this.lensCardId = lensCardId;
        this.count = Math.max(1, count);
    }

    public SurfaceProjector copy() {
        SurfaceProjector c = new SurfaceProjector(presetId, lensCardId, count);
        c.note = note;
        return c;
    }

    public String getPresetId() {
        return presetId;
    }

    public void setPresetId(String presetId) {
        this.presetId = presetId;
    }

    public String getLensCardId() {
        return lensCardId;
    }

    public void setLensCardId(String lensCardId) {
        this.lensCardId = lensCardId;
    }

    public int getCount() {
        return count;
    }

    public void setCount(int count) {
        this.count = Math.max(1, count);
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
