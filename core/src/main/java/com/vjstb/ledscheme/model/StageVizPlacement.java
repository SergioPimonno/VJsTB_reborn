package com.vjstb.ledscheme.model;

/**
 * Положение одного экрана проекта в 3D-сцене ({@link StageVizLayout}). Размеры, цвета и маска экрана в
 * размещении НЕ хранятся — они берутся из самого {@link Screen} (решение пользователя 2026-11-12), здесь только
 * где экран стоит и как повёрнут. Координаты — миллиметры, система правая: X вправо, Y вверх, Z к зрителю.
 * Опорная точка — середина НИЖНЕГО края экрана ({@code yMm} — высота нижнего края над полом, у напольного экрана 0).
 * Поворот {@code yawDeg} — вокруг вертикали, против часовой стрелки при взгляде сверху.
 */
public class StageVizPlacement {

    private String screenId;
    private double xMm;
    private double yMm;
    private double zMm;
    private double yawDeg;
    private boolean visible = true;

    public StageVizPlacement() {
    }

    public StageVizPlacement(String screenId, double xMm, double yMm, double zMm, double yawDeg) {
        this.screenId = screenId;
        this.xMm = xMm;
        this.yMm = yMm;
        this.zMm = zMm;
        this.yawDeg = yawDeg;
    }

    public StageVizPlacement copy() {
        StageVizPlacement c = new StageVizPlacement(screenId, xMm, yMm, zMm, yawDeg);
        c.visible = visible;
        return c;
    }

    public String getScreenId() {
        return screenId;
    }

    public void setScreenId(String screenId) {
        this.screenId = screenId;
    }

    public double getXMm() {
        return xMm;
    }

    public void setXMm(double xMm) {
        this.xMm = xMm;
    }

    public double getYMm() {
        return yMm;
    }

    public void setYMm(double yMm) {
        this.yMm = yMm;
    }

    public double getZMm() {
        return zMm;
    }

    public void setZMm(double zMm) {
        this.zMm = zMm;
    }

    public double getYawDeg() {
        return yawDeg;
    }

    public void setYawDeg(double yawDeg) {
        this.yawDeg = yawDeg;
    }

    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }
}
