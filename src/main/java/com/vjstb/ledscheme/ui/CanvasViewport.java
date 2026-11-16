package com.vjstb.ledscheme.ui;

import java.awt.Dimension;
import java.awt.Point;

/**
 * Вид холста: единственное место, где живёт масштаб и где экранные координаты переводятся в модельные и обратно
 * (docs/next-version/CANVAS_VIEWPORT.md, этап Р1). Все обработчики мыши холста обязаны ходить через
 * {@link #toModel}/{@link #toScreen}, а не делить на масштаб самостоятельно: так смена модели вида (зум вокруг курсора,
 * растущие границы, панорама) затрагивает один класс, а не десятки мест в панели.
 *
 * <p>Пока это ровно прежнее поведение: масштаб без смещения. Смещение, границы и зум вокруг точки добавляются здесь же
 * на следующих этапах плана; код панели при этом не меняется.
 */
final class CanvasViewport {

    private double scale = 1.0;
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
}
