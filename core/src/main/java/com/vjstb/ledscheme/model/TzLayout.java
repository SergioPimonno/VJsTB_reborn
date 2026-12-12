package com.vjstb.ledscheme.model;

/** Layout inside the document flow. Horizontal values are percentages of the parent;
 * vertical values are points (1/72 inch), shared by preview, PDF and Word. */
public class TzLayout {
    private double widthPercent = 100;
    private double leftPercent = -1; // automatic: blocks left, pictures centered
    private double heightPt;
    private double beforePt;
    private double afterPt;
    private boolean captionVisible = true;
    private boolean crop;
    public enum VerticalAlign { TOP, CENTER, BOTTOM }
    private boolean besidePrevious;
    private VerticalAlign verticalAlign = VerticalAlign.TOP;
    public boolean isBesidePrevious() { return besidePrevious; }
    public void setBesidePrevious(boolean value) { besidePrevious = value; }
    public VerticalAlign getVerticalAlign() { return verticalAlign == null ? VerticalAlign.TOP : verticalAlign; }
    public void setVerticalAlign(VerticalAlign value) { verticalAlign = value == null ? VerticalAlign.TOP : value; }

    public TzLayout copy() {
        TzLayout c = new TzLayout();
        c.widthPercent = widthPercent; c.leftPercent = leftPercent; c.heightPt = heightPt;
        c.beforePt = beforePt; c.afterPt = afterPt; c.captionVisible = captionVisible; c.crop = crop;
        c.besidePrevious = besidePrevious; c.verticalAlign = getVerticalAlign();
        return c;
    }
    private static double bound(double n, double lo, double hi) { return Double.isFinite(n) ? Math.max(lo, Math.min(hi, n)) : lo; }
    public double getWidthPercent() { return bound(widthPercent, 5, 100); }
    public void setWidthPercent(double n) { widthPercent = bound(n, 5, 100); }
    public double getLeftPercent() { return bound(leftPercent, -1, 95); }
    public void setLeftPercent(double n) { leftPercent = bound(n, -1, 95); }
    public double getHeightPt() { return bound(heightPt, 0, 650); }
    public void setHeightPt(double n) { heightPt = bound(n, 0, 650); }
    public double getBeforePt() { return bound(beforePt, 0, 650); }
    public void setBeforePt(double n) { beforePt = bound(n, 0, 650); }
    public double getAfterPt() { return bound(afterPt, 0, 650); }
    public void setAfterPt(double n) { afterPt = bound(n, 0, 650); }
    public boolean isCaptionVisible() { return captionVisible; }
    public void setCaptionVisible(boolean b) { captionVisible = b; }
    public boolean isCrop() { return crop; }
    public void setCrop(boolean b) { crop = b; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isDefault() { return widthPercent == 100 && leftPercent == -1 && heightPt == 0 && beforePt == 0 && afterPt == 0 && captionVisible && !crop && !besidePrevious && getVerticalAlign() == VerticalAlign.TOP; }
}
