package com.vjstb.ledscheme.ui;

import java.awt.Dimension;
import java.awt.Point;

/**
 * Вид холста: единственное место, где живёт масштаб и где экранные координаты переводятся в модельные и обратно
 * (docs/next-version/CANVAS_VIEWPORT.md, этап Р1). Все обработчики мыши холста обязаны ходить через
 * {@link #toModel}/{@link #toScreen}, а не делить на масштаб самостоятельно: так смена модели вида (зум вокруг курсора,
 * растущие границы, панорама) затрагивает один класс, а не десятки мест в панели.
 *
 * <p>Этап С1: к масштабу добавлены РАСТУЩИЕ границы мира и математика зума вокруг точки. Границы только растут (кратно,
 * как arraylist) и сжимаются лишь по явной команде {@link #resetWorld()} («Вписать», смена листа): размер холста больше не
 * зависит от того, куда сейчас подвинули крайний блок, поэтому вид не «летает».
 */
final class CanvasViewport {

    /** Apply size and scroll together on the EDT. Deferring only the scroll lets the next wheel event
     *  combine the new scale with the old position and moves the zoom anchor. */
    static void position(javax.swing.JComponent canvas, javax.swing.JViewport viewport, Point position) {
        Dimension size = canvas.getPreferredSize();
        Dimension extent = viewport.getExtentSize();
        size = new Dimension(Math.max(size.width, extent.width), Math.max(size.height, extent.height));
        viewport.setViewSize(size);
        viewport.setViewPosition(new Point(
                Math.max(0, Math.min(position.x, size.width - extent.width)),
                Math.max(0, Math.min(position.y, size.height - extent.height))));
    }

    /** Стартовый (и минимальный) размер мира, модельные единицы. */
    static final double MIN_WORLD_W = 800;
    static final double MIN_WORLD_H = 500;
    /** Во сколько раз растёт мир, когда содержимое подошло к границе. */
    static final double GROWTH = 1.5;

    private double scale = 1.0;
    private double worldW = MIN_WORLD_W;
    private double worldH = MIN_WORLD_H;
    private final double minScale;
    private final double maxScale;

    CanvasViewport(double minScale, double maxScale) {
        this.minScale = minScale;
        this.maxScale = maxScale;
    }

    double scale() {
        return scale;
    }

    /** Задаёт масштаб с зажимом в допустимый диапазон; {@code true} — масштаб действительно изменился. */
    boolean setScale(double newScale) {
        double clamped = Math.max(minScale, Math.min(maxScale, newScale));
        if (clamped == scale) {
            return false;
        }
        scale = clamped;
        return true;
    }

    /** Прибавляет {@code delta} к масштабу (шаг колеса Ctrl+колесо); {@code true} — масштаб изменился. */
    boolean zoomBy(double delta) {
        return setScale(scale + delta);
    }

    /** Экранная точка компонента → модельная. */
    Point toModel(Point screenPt) {
        return new Point((int) Math.round(screenPt.x / scale), (int) Math.round(screenPt.y / scale));
    }

    /** Модельная точка → экранная точка компонента. */
    Point toScreen(Point modelPt) {
        return new Point((int) Math.round(modelPt.x * scale), (int) Math.round(modelPt.y * scale));
    }

    /** Размер компонента в экранных px для модельной области {@code modelW × modelH}. */
    Dimension screenSize(double modelW, double modelH) {
        return new Dimension((int) Math.round(modelW * scale), (int) Math.round(modelH * scale));
    }

    /** Ширина/высота компонента в модельных единицах (для {@code paint(...)} в масштабированной графике). */
    int logicalSize(int screenSize) {
        return (int) Math.ceil(screenSize / scale);
    }

    /** Растит границы мира (кратно {@link #GROWTH}), пока они не вмещают {@code needW × needH}; никогда не сжимает. */
    void growToContain(double needW, double needH) {
        while (worldW < needW) {
            worldW *= GROWTH;
        }
        while (worldH < needH) {
            worldH *= GROWTH;
        }
    }

    /** Возвращает границы мира к минимуму — следующий {@link #growToContain} подгонит их под содержимое. Только по
     *  явной команде («Вписать», другой лист), не по каждому движению блока. */
    void resetWorld() {
        worldW = MIN_WORLD_W;
        worldH = MIN_WORLD_H;
    }

    double worldWidth() {
        return worldW;
    }

    double worldHeight() {
        return worldH;
    }

    /** Размер компонента в экранных px: весь мир при текущем масштабе. */
    Dimension worldScreenSize() {
        return screenSize(worldW, worldH);
    }

    /** Умножает масштаб на {@code factor} (шаг колеса); {@code true} — масштаб изменился. */
    boolean zoomByFactor(double factor) {
        return setScale(scale * factor);
    }

    /**
     * Положение вьюпорта (левый верхний угол видимой области в px компонента) после смены масштаба так, чтобы модельная
     * точка {@code (modelX, modelY)} осталась под тем же местом окна ({@code cursorInView} — курсор относительно окна).
     * Зажимается в неотрицательные значения; верхний предел — забота прокрутки.
     */
    Point viewPositionKeeping(double modelX, double modelY, Point cursorInView) {
        int x = (int) Math.round(modelX * scale - cursorInView.x);
        int y = (int) Math.round(modelY * scale - cursorInView.y);
        return new Point(Math.max(0, x), Math.max(0, y));
    }

    /** Масштаб, при котором содержимое {@code contentW × contentH} целиком влезает в окно {@code viewW × viewH};
     *  не больше {@code maxScale} (мелкую схему не раздуваем) и в допустимых пределах. */
    double fitScale(double contentW, double contentH, double viewW, double viewH, double maxScale) {
        double s = Math.min(viewW / Math.max(1, contentW), viewH / Math.max(1, contentH));
        return Math.max(minScale, Math.min(maxScale, s));
    }
}
