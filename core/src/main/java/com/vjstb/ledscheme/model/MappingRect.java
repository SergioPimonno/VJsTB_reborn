package com.vjstb.ledscheme.model;

/**
 * Одно вхождение экрана (или проекционной плоскости) в {@link ContentMapping}: какой участок кадра контента он
 * показывает. Область-источник — в долях кадра (0–1), поэтому маппинг не зависит от разрешения файла. Поворот по часовой
 * стрелке 0/90/180/270° и зеркало применяются к показываемому участку. Один экран может входить в маппинг несколько раз.
 */
public class MappingRect {

    private String screenId;
    private double x;
    private double y;
    private double w = 1;
    private double h = 1;
    private int rotation;
    private boolean flipX;
    private boolean flipY;

    public MappingRect() {
    }

    public MappingRect(String screenId, double x, double y, double w, double h) {
        this.screenId = screenId;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    public MappingRect copy() {
        MappingRect r = new MappingRect(screenId, x, y, w, h);
        r.rotation = rotation;
        r.flipX = flipX;
        r.flipY = flipY;
        return r;
    }

    public String getScreenId() {
        return screenId;
    }

    public void setScreenId(String screenId) {
        this.screenId = screenId;
    }

    public double getX() {
        return x;
    }

    public void setX(double x) {
        this.x = x;
    }

    public double getY() {
        return y;
    }

    public void setY(double y) {
        this.y = y;
    }

    public double getW() {
        return w;
    }

    public void setW(double w) {
        this.w = w;
    }

    public double getH() {
        return h;
    }

    public void setH(double h) {
        this.h = h;
    }

    public int getRotation() {
        return rotation;
    }

    /** Приводится к ближайшему из 0/90/180/270. */
    public void setRotation(int rotation) {
        int r = ((rotation % 360) + 360) % 360;
        this.rotation = (int) (Math.round(r / 90.0) % 4) * 90;
    }

    public boolean isFlipX() {
        return flipX;
    }

    public void setFlipX(boolean flipX) {
        this.flipX = flipX;
    }

    public boolean isFlipY() {
        return flipY;
    }

    public void setFlipY(boolean flipY) {
        this.flipY = flipY;
    }
}
