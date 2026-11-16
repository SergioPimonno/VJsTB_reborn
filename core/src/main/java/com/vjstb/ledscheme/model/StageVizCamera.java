package com.vjstb.ledscheme.model;

import java.util.UUID;

/**
 * Свободная камера 3D-сцены: положение (мм) и углы. Используется и как текущая камера окна, и как сохранённый
 * ракурс раскладки ({@link StageVizLayout#getCameras()}). {@code yawDeg = 0} — камера смотрит в сторону -Z
 * (от зрителя к сцене), положительный yaw поворачивает влево; {@code pitchDeg} &gt; 0 — вверх.
 */
public class StageVizCamera {

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private double xMm;
    private double yMm = 1700;
    private double zMm = 15000;
    private double yawDeg;
    private double pitchDeg;
    private double fovDeg = 60;

    public StageVizCamera() {
    }

    public StageVizCamera(String name, double xMm, double yMm, double zMm, double yawDeg, double pitchDeg) {
        this.name = name;
        this.xMm = xMm;
        this.yMm = yMm;
        this.zMm = zMm;
        this.yawDeg = yawDeg;
        this.pitchDeg = pitchDeg;
    }

    public StageVizCamera copy() {
        StageVizCamera c = new StageVizCamera(name, xMm, yMm, zMm, yawDeg, pitchDeg);
        c.fovDeg = fovDeg;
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

    public double getPitchDeg() {
        return pitchDeg;
    }

    public void setPitchDeg(double pitchDeg) {
        this.pitchDeg = pitchDeg;
    }

    public double getFovDeg() {
        return fovDeg;
    }

    public void setFovDeg(double fovDeg) {
        this.fovDeg = fovDeg;
    }
}
