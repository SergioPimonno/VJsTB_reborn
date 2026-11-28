package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.StageVizCamera;
import com.vjstb.ledscheme.model.StageVizPlacement;
import java.util.List;

/**
 * Чистая математика 3D-сцены (без GL и Swing): свободная камера, углы экранов, выбор лучом, перетаскивание по
 * плоскостям, подбор камеры «показать всё». Система правая: X вправо, Y вверх, Z к зрителю; всё в миллиметрах.
 * Камера: {@code yaw = 0} смотрит в -Z, положительный yaw поворачивает влево (против часовой сверху);
 * поворот экрана {@code yawDeg} — тем же правилом, ось ширины экрана при yaw = 0 совпадает с +X.
 */
public final class StageVizMath {

    public static final double MAX_PITCH_DEG = 89;
    public static final double MIN_FOV_DEG = 20;
    public static final double MAX_FOV_DEG = 110;

    private StageVizMath() {
    }

    // ---- камера ----

    /** Единичный вектор «вперёд» камеры. */
    public static double[] forward(StageVizCamera c) {
        double y = Math.toRadians(c.getYawDeg());
        double p = Math.toRadians(c.getPitchDeg());
        return new double[]{-Math.sin(y) * Math.cos(p), Math.sin(p), -Math.cos(y) * Math.cos(p)};
    }

    /** Единичный вектор «вправо» камеры (горизонтальный). */
    public static double[] right(StageVizCamera c) {
        double y = Math.toRadians(c.getYawDeg());
        return new double[]{Math.cos(y), 0, -Math.sin(y)};
    }

    /** Движение камеры в её системе координат: вперёд/вправо вдоль взгляда, вверх по вертикали мира. */
    public static void move(StageVizCamera c, double forwardMm, double rightMm, double upMm) {
        double[] f = forward(c);
        double[] r = right(c);
        c.setXMm(c.getXMm() + f[0] * forwardMm + r[0] * rightMm);
        c.setYMm(c.getYMm() + f[1] * forwardMm + upMm);
        c.setZMm(c.getZMm() + f[2] * forwardMm + r[2] * rightMm);
    }

    /** Движение «как в играх»: вперёд идёт по горизонтали (без набора высоты от наклона взгляда). */
    public static void moveHorizontal(StageVizCamera c, double forwardMm, double rightMm, double upMm) {
        double y = Math.toRadians(c.getYawDeg());
        double[] f = {-Math.sin(y), 0, -Math.cos(y)};
        double[] r = right(c);
        c.setXMm(c.getXMm() + f[0] * forwardMm + r[0] * rightMm);
        c.setYMm(c.getYMm() + upMm);
        c.setZMm(c.getZMm() + f[2] * forwardMm + r[2] * rightMm);
    }

    /** Поворот взгляда мышью: {@code dxPx} вправо — поворот вправо, {@code dyPx} вниз — взгляд вниз. */
    public static void look(StageVizCamera c, double dxPx, double dyPx, double degPerPx) {
        c.setYawDeg(normalizeDeg(c.getYawDeg() - dxPx * degPerPx));
        c.setPitchDeg(clamp(c.getPitchDeg() - dyPx * degPerPx, -MAX_PITCH_DEG, MAX_PITCH_DEG));
    }

    /** Орбита вокруг точки (ЛКМ-вращение при зажатом модификаторе/режиме «вокруг цели»). */
    public static void orbit(StageVizCamera c, double[] target, double dxPx, double dyPx, double degPerPx) {
        double dx = c.getXMm() - target[0];
        double dy = c.getYMm() - target[1];
        double dz = c.getZMm() - target[2];
        double dist = Math.max(1, Math.sqrt(dx * dx + dy * dy + dz * dz));
        look(c, dxPx, dyPx, degPerPx);
        double[] f = forward(c);
        c.setXMm(target[0] - f[0] * dist);
        c.setYMm(target[1] - f[1] * dist);
        c.setZMm(target[2] - f[2] * dist);
    }

    /** Сдвиг камеры в плоскости экрана (панорамирование средней кнопкой). */
    public static void pan(StageVizCamera c, double dxPx, double dyPx, double mmPerPx) {
        double[] r = right(c);
        double y = Math.toRadians(c.getYawDeg());
        double p = Math.toRadians(c.getPitchDeg());
        double[] up = {Math.sin(y) * Math.sin(p), Math.cos(p), Math.cos(y) * Math.sin(p)};
        c.setXMm(c.getXMm() - r[0] * dxPx * mmPerPx + up[0] * dyPx * mmPerPx);
        c.setYMm(c.getYMm() + up[1] * dyPx * mmPerPx);
        c.setZMm(c.getZMm() - r[2] * dxPx * mmPerPx + up[2] * dyPx * mmPerPx);
    }

    /** Зум колесом — движение вдоль взгляда. */
    public static void dolly(StageVizCamera c, double mm) {
        move(c, mm, 0, 0);
    }

    /** Камера, направленная на точку с заданного направления (углы) и расстояния. */
    public static StageVizCamera lookAt(String name, double[] target, double yawDeg, double pitchDeg, double distMm) {
        StageVizCamera c = new StageVizCamera(name, 0, 0, 0, yawDeg, pitchDeg);
        double[] f = forward(c);
        c.setXMm(target[0] - f[0] * distMm);
        c.setYMm(target[1] - f[1] * distMm);
        c.setZMm(target[2] - f[2] * distMm);
        return c;
    }

    /** Камера, из которой видны все точки ({@code boundsMm = {minX,minY,minZ,maxX,maxY,maxZ}}), взгляд спереди. */
    public static StageVizCamera frameBounds(double[] boundsMm, double aspect, double fovDeg) {
        double cx = (boundsMm[0] + boundsMm[3]) / 2;
        double cy = (boundsMm[1] + boundsMm[4]) / 2;
        double w = boundsMm[3] - boundsMm[0];
        double h = boundsMm[4] - boundsMm[1];
        double halfV = Math.tan(Math.toRadians(fovDeg) / 2);
        double halfH = halfV * Math.max(0.1, aspect);
        double dist = Math.max(w / 2 / halfH, h / 2 / halfV) * 1.25 + (boundsMm[5] - boundsMm[2]) / 2 + 2000;
        StageVizCamera c = lookAt("Все экраны", new double[]{cx, cy, (boundsMm[2] + boundsMm[5]) / 2}, 0, 0, dist);
        c.setFovDeg(fovDeg);
        return c;
    }

    /** Луч из камеры через точку экрана ({@code nx, ny} в [-1, 1], ny вверх): {@code {ox,oy,oz, dx,dy,dz}}. */
    public static double[] pickRay(StageVizCamera c, double aspect, double nx, double ny) {
        double[] f = forward(c);
        double[] r = right(c);
        double[] u = cross(r, f);
        double t = Math.tan(Math.toRadians(c.getFovDeg()) / 2);
        double[] d = {f[0] + r[0] * nx * t * aspect + u[0] * ny * t,
                f[1] + r[1] * nx * t * aspect + u[1] * ny * t,
                f[2] + r[2] * nx * t * aspect + u[2] * ny * t};
        d = normalize(d);
        return new double[]{c.getXMm(), c.getYMm(), c.getZMm(), d[0], d[1], d[2]};
    }

    // ---- экраны ----

    /** Углы экрана в мире: {@code [нижний-левый, нижний-правый, верхний-правый, верхний-левый]}, каждый {x,y,z}. */
    public static double[][] screenCorners(StageVizPlacement p, double widthMm, double heightMm) {
        double yaw = Math.toRadians(p.getYawDeg());
        double ax = Math.cos(yaw);
        double az = -Math.sin(yaw);
        double hw = widthMm / 2;
        return new double[][]{
                {p.getXMm() - ax * hw, p.getYMm(), p.getZMm() - az * hw},
                {p.getXMm() + ax * hw, p.getYMm(), p.getZMm() + az * hw},
                {p.getXMm() + ax * hw, p.getYMm() + heightMm, p.getZMm() + az * hw},
                {p.getXMm() - ax * hw, p.getYMm() + heightMm, p.getZMm() - az * hw}};
    }

    /**
     * Коробка прямоугольника в плоскости экрана: {@code (x, y, w, h)} в мм относительно ЛЕВОГО ВЕРХНЕГО угла
     * описанного прямоугольника видимых кабинетов ({@code wTot × hTot}), y вниз — как в проекте. Опорная точка
     * размещения — середина нижнего края описанного прямоугольника. Результат — 8 точек: лицевые углы
     * {@code [нижний-левый, нижний-правый, верхний-правый, верхний-левый]} и те же четыре, сдвинутые назад
     * (против нормали экрана) на {@code depthMm}. С {@code depth = 0} первые четыре совпадают с
     * {@link #screenCorners} для всего прямоугольника.
     */
    public static double[][] rectBox(StageVizPlacement p, double wTot, double hTot, double x, double y, double w,
            double h, double depthMm) {
        double yaw = Math.toRadians(p.getYawDeg());
        double ax = Math.cos(yaw);
        double az = -Math.sin(yaw);
        double nx = Math.sin(yaw);
        double nz = Math.cos(yaw);
        double[][] local = {{x, y + h}, {x + w, y + h}, {x + w, y}, {x, y}};
        double[][] r = new double[8][];
        for (int i = 0; i < 4; i++) {
            double lx = local[i][0] - wTot / 2;
            double ly = hTot - local[i][1];
            double fx = p.getXMm() + ax * lx;
            double fy = p.getYMm() + ly;
            double fz = p.getZMm() + az * lx;
            r[i] = new double[]{fx, fy, fz};
            r[i + 4] = new double[]{fx - nx * depthMm, fy, fz - nz * depthMm};
        }
        return r;
    }

    /** Triangular prism: three front vertices followed by their back counterparts. */
    public static double[][] triBox(StageVizPlacement p, double wTot, double hTot, double x, double y,
            double w, double h, double depthMm) {
        double[][] b = rectBox(p, wTot, hTot, x, y, w, h, depthMm);
        return new double[][]{b[3], b[1], b[0], b[7], b[5], b[4]};
    }

    /** Только лицевые четыре угла кабинета (для выбора лучом): {@code rectBox(...)[0..3]}. */
    public static double[][] rectFront(StageVizPlacement p, double wTot, double hTot, double x, double y, double w,
            double h) {
        double[][] b = rectBox(p, wTot, hTot, x, y, w, h, 0);
        return new double[][]{b[0], b[1], b[2], b[3]};
    }

    /** Нормаль лицевой стороны экрана (куда он «смотрит»): при yaw = 0 — +Z, к зрителю. */
    public static double[] screenNormal(StageVizPlacement p) {
        double yaw = Math.toRadians(p.getYawDeg());
        return new double[]{Math.sin(yaw), 0, Math.cos(yaw)};
    }

    /** Расстояние вдоль луча до экрана (обе стороны) или {@code NaN}, если луч мимо. */
    public static double rayHitScreen(double[] ray, double[][] corners) {
        double[] o = {ray[0], ray[1], ray[2]};
        double[] d = {ray[3], ray[4], ray[5]};
        double t = Double.NaN;
        for (int i = 1; i + 1 < corners.length; i++) {
            double hit = hitTriangle(o, d, corners[0], corners[i], corners[i + 1]);
            if (!Double.isNaN(hit) && (Double.isNaN(t) || hit < t)) t = hit;
        }
        return t;
    }

    /** Индекс ближайшего экрана под лучом или -1. */
    public static int pickNearest(double[] ray, List<double[][]> screens) {
        int best = -1;
        double bestT = Double.POSITIVE_INFINITY;
        for (int i = 0; i < screens.size(); i++) {
            double t = rayHitScreen(ray, screens.get(i));
            if (!Double.isNaN(t) && t < bestT) {
                bestT = t;
                best = i;
            }
        }
        return best;
    }

    /** Пересечение луча с горизонтальной плоскостью {@code y = planeY}: точка или {@code null}. */
    public static double[] rayHitHorizontalPlane(double[] ray, double planeY) {
        if (Math.abs(ray[4]) < 1e-9) {
            return null;
        }
        double t = (planeY - ray[1]) / ray[4];
        return t > 0 ? new double[]{ray[0] + ray[3] * t, planeY, ray[2] + ray[5] * t} : null;
    }

    /** Пересечение луча с вертикальной плоскостью через точку с нормалью {@code n} (горизонтальной). */
    public static double[] rayHitPlane(double[] ray, double[] point, double[] n) {
        double denom = ray[3] * n[0] + ray[4] * n[1] + ray[5] * n[2];
        if (Math.abs(denom) < 1e-9) {
            return null;
        }
        double t = ((point[0] - ray[0]) * n[0] + (point[1] - ray[1]) * n[1] + (point[2] - ray[2]) * n[2]) / denom;
        return t > 0 ? new double[]{ray[0] + ray[3] * t, ray[1] + ray[4] * t, ray[2] + ray[5] * t} : null;
    }

    // ---- гизмо (стрелки осей и кольцо поворота) ----

    /**
     * Проекция точки мира на экран: {@code {nx, ny, depth}} — {@code nx, ny} в [-1, 1] (ny вверх, как у
     * {@link #pickRay}), {@code depth} — расстояние вдоль взгляда (≤ 0 — точка за камерой).
     */
    public static double[] project(StageVizCamera c, double aspect, double[] p) {
        double[] f = forward(c);
        double[] r = right(c);
        double[] u = cross(r, f);
        double dx = p[0] - c.getXMm();
        double dy = p[1] - c.getYMm();
        double dz = p[2] - c.getZMm();
        double depth = dx * f[0] + dy * f[1] + dz * f[2];
        if (depth <= 1e-6) {
            return new double[]{0, 0, depth};
        }
        double t = Math.tan(Math.toRadians(c.getFovDeg()) / 2);
        double nx = (dx * r[0] + dy * r[1] + dz * r[2]) / (depth * t * aspect);
        double ny = (dx * u[0] + dy * u[1] + dz * u[2]) / (depth * t);
        return new double[]{nx, ny, depth};
    }

    /** Длина стрелки гизмо в мм: постоянная доля высоты экрана на любом удалении (не меньше 100 мм). */
    public static double gizmoLengthMm(StageVizCamera c, double[] origin) {
        double depth = project(c, 1, origin)[2];
        return Math.max(100, Math.max(depth, 500) * Math.tan(Math.toRadians(c.getFovDeg()) / 2) * 0.28);
    }

    /**
     * Параметр {@code s} точки на оси {@code origin + s * axis} (единичный {@code axis}), ближайшей к лучу;
     * {@link Double#NaN}, если луч параллелен оси. Так ось тянется мышью: смещение = разность параметров.
     */
    public static double closestParamOnAxis(double[] ray, double[] origin, double[] axis) {
        double[] v = {ray[3], ray[4], ray[5]};
        double[] w0 = {origin[0] - ray[0], origin[1] - ray[1], origin[2] - ray[2]};
        double b = axis[0] * v[0] + axis[1] * v[1] + axis[2] * v[2];
        double d = axis[0] * w0[0] + axis[1] * w0[1] + axis[2] * w0[2];
        double e = v[0] * w0[0] + v[1] * w0[1] + v[2] * w0[2];
        double denom = 1 - b * b;
        if (Math.abs(denom) < 1e-6) {
            return Double.NaN;
        }
        return (b * e - d) / denom;
    }

    /** Угол точки {@code hit} вокруг {@code center} на плане, град, против часовой стрелки при взгляде сверху. */
    public static double planAngleDeg(double[] center, double[] hit) {
        return Math.toDegrees(Math.atan2(-(hit[2] - center[2]), hit[0] - center[0]));
    }

    /** Поворот точки на плане вокруг {@code center} на {@code deg} (против часовой при взгляде сверху): {@code {x, z}}. */
    public static double[] rotateOnPlan(double x, double z, double[] center, double deg) {
        double a = Math.toRadians(deg);
        double u = x - center[0];
        double v = -(z - center[2]);
        double u2 = u * Math.cos(a) - v * Math.sin(a);
        double v2 = u * Math.sin(a) + v * Math.cos(a);
        return new double[]{center[0] + u2, center[2] - v2};
    }

    /** Расстояние (px) от точки до отрезка на экране. */
    public static double distToSegmentPx(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax;
        double vy = by - ay;
        double len2 = vx * vx + vy * vy;
        double t = len2 < 1e-9 ? 0 : clamp(((px - ax) * vx + (py - ay) * vy) / len2, 0, 1);
        return Math.hypot(px - (ax + vx * t), py - (ay + vy * t));
    }

    /** Привязка значения к сетке ({@code stepMm <= 0} — без привязки). */
    public static double snap(double v, double stepMm) {
        return stepMm > 0 ? Math.round(v / stepMm) * stepMm : v;
    }

    /** Габариты набора экранов {@code {minX,minY,minZ,maxX,maxY,maxZ}}; пустой набор — единичный куб у нуля. */
    public static double[] bounds(List<double[][]> screens) {
        if (screens.isEmpty()) {
            return new double[]{-1000, 0, -1000, 1000, 2000, 1000};
        }
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[][] s : screens) {
            for (double[] p : s) {
                for (int i = 0; i < 3; i++) {
                    b[i] = Math.min(b[i], p[i]);
                    b[i + 3] = Math.max(b[i + 3], p[i]);
                }
            }
        }
        return b;
    }

    /** Начальная расстановка: экраны в ряд по оси X с зазором, у каждого нижний край на полу, лицом к зрителю. */
    public static void arrangeRow(List<StageVizPlacement> placements, List<Double> widthsMm, double gapMm) {
        double total = 0;
        for (double w : widthsMm) {
            total += w;
        }
        total += gapMm * Math.max(0, widthsMm.size() - 1);
        double x = -total / 2;
        for (int i = 0; i < placements.size(); i++) {
            double w = widthsMm.get(i);
            placements.get(i).setXMm(x + w / 2);
            placements.get(i).setYMm(0);
            placements.get(i).setZMm(0);
            placements.get(i).setYawDeg(0);
            x += w + gapMm;
        }
    }

    public static double normalizeDeg(double deg) {
        double d = deg % 360;
        if (d > 180) {
            d -= 360;
        } else if (d <= -180) {
            d += 360;
        }
        return d;
    }

    public static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---- управление окном: шаги, привязка, перелёты ----

    /** Базовый шаг привязки перетаскивания экрана, мм. */
    public static final double SNAP_MM = 100;

    /**
     * Шаг привязки при перетаскивании: по умолчанию {@link #SNAP_MM}; с зажатым Ctrl привязки нет (0) — тонкая
     * подгонка. Вертикальное перетаскивание (Shift) привязывается так же.
     */
    public static double dragSnapMm(boolean free) {
        return free ? 0 : SNAP_MM;
    }

    /** Шаг поворота экрана колесом: 5°, с Shift — 1° (точная подгонка). */
    public static double rotationStepDeg(boolean fine) {
        return fine ? 1 : 5;
    }

    /** Центр прямоугольника экрана (среднее четырёх углов). */
    public static double[] center(double[][] corners) {
        double[] c = new double[3];
        for (double[] p : corners) {
            for (int i = 0; i < 3; i++) {
                c[i] += p[i] / corners.length;
            }
        }
        return c;
    }

    /**
     * Расстояние от камеры до ближайшей характерной точки (четыре угла и центр) экранов; {@code +∞}, если экранов
     * нет. Нужно, чтобы колесо «мягко подъезжало»: вблизи шаг мелкий, издалека крупный.
     */
    public static double nearestDistanceMm(StageVizCamera c, List<double[][]> screens) {
        double best = Double.POSITIVE_INFINITY;
        for (double[][] s : screens) {
            for (double[] p : s) {
                best = Math.min(best, dist(c, p));
            }
            best = Math.min(best, dist(c, center(s)));
        }
        return best;
    }

    private static double dist(StageVizCamera c, double[] p) {
        double dx = p[0] - c.getXMm();
        double dy = p[1] - c.getYMm();
        double dz = p[2] - c.getZMm();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Шаг колеса (мм на одну «чёлку») вдоль взгляда: 10% расстояния до ближайшего экрана, но не меньше 50 мм и не
     * больше 3 м. Если экранов нет ({@code +∞}) — от высоты камеры (хотя бы 3 м).
     */
    public static double dollyStepMm(double nearestMm, double camHeightMm) {
        double base = Double.isInfinite(nearestMm) || Double.isNaN(nearestMm)
                ? Math.max(Math.abs(camHeightMm), 3000) : nearestMm;
        return clamp(base * 0.1, 50, 3000);
    }

    /** Сколько миллиметров мира приходится на пиксель окна на заданном расстоянии (для панорамирования). */
    public static double mmPerPixel(double distMm, double fovDeg, double viewportHeightPx) {
        return 2 * Math.max(1, distMm) * Math.tan(Math.toRadians(fovDeg) / 2) / Math.max(1, viewportHeightPx);
    }

    /**
     * Нормаль вертикальной плоскости, «повёрнутой к камере» (горизонтальная проекция обратного взгляда): по ней
     * экран тянут вверх/вниз с Shift. Взгляд почти строго вниз вырождается — тогда берётся ось Z.
     */
    public static double[] verticalPlaneNormal(StageVizCamera c) {
        double[] f = forward(c);
        double l = Math.hypot(f[0], f[2]);
        return l < 1e-6 ? new double[]{0, 0, 1} : new double[]{-f[0] / l, 0, -f[2] / l};
    }

    /**
     * Камера спереди экрана (взгляд по нормали к нему, горизонтально, на уровне середины высоты) на расстоянии,
     * с которого экран целиком помещается в кадр — цель «лететь к экрану» двойным кликом.
     */
    public static StageVizCamera frontView(StageVizPlacement p, double widthMm, double heightMm, double aspect,
            double fovDeg) {
        double halfV = Math.tan(Math.toRadians(fovDeg) / 2);
        double halfH = halfV * Math.max(0.1, aspect);
        double dist = Math.max(widthMm / 2 / halfH, heightMm / 2 / halfV) * 1.15 + 500;
        StageVizCamera c = lookAt("Экран", new double[]{p.getXMm(), p.getYMm() + heightMm / 2, p.getZMm()},
                normalizeDeg(p.getYawDeg()), 0, dist);
        c.setFovDeg(fovDeg);
        return c;
    }

    /** Плавное easing 0..1 (smoothstep). */
    public static double smoothstep(double t) {
        double x = clamp(t, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Промежуточная камера между {@code a} и {@code b}, {@code t} в [0, 1]; yaw идёт кратчайшим путём. */
    public static StageVizCamera interpolate(StageVizCamera a, StageVizCamera b, double t) {
        double k = clamp(t, 0, 1);
        StageVizCamera r = new StageVizCamera(b.getName(),
                a.getXMm() + (b.getXMm() - a.getXMm()) * k,
                a.getYMm() + (b.getYMm() - a.getYMm()) * k,
                a.getZMm() + (b.getZMm() - a.getZMm()) * k,
                normalizeDeg(a.getYawDeg() + normalizeDeg(b.getYawDeg() - a.getYawDeg()) * k),
                a.getPitchDeg() + (b.getPitchDeg() - a.getPitchDeg()) * k);
        r.setFovDeg(a.getFovDeg() + (b.getFovDeg() - a.getFovDeg()) * k);
        return r;
    }

    // ---- вектора ----

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] normalize(double[] v) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return l < 1e-12 ? v : new double[]{v[0] / l, v[1] / l, v[2] / l};
    }

    /** Möller–Trumbore без учёта стороны (экран виден и сзади). */
    private static double hitTriangle(double[] o, double[] d, double[] a, double[] b, double[] c) {
        double[] e1 = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        double[] e2 = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        double[] h = cross(d, e2);
        double det = e1[0] * h[0] + e1[1] * h[1] + e1[2] * h[2];
        if (Math.abs(det) < 1e-12) {
            return Double.NaN;
        }
        double inv = 1 / det;
        double[] s = {o[0] - a[0], o[1] - a[1], o[2] - a[2]};
        double u = inv * (s[0] * h[0] + s[1] * h[1] + s[2] * h[2]);
        if (u < 0 || u > 1) {
            return Double.NaN;
        }
        double[] q = cross(s, e1);
        double v = inv * (d[0] * q[0] + d[1] * q[1] + d[2] * q[2]);
        if (v < 0 || u + v > 1) {
            return Double.NaN;
        }
        double t = inv * (e2[0] * q[0] + e2[1] * q[1] + e2[2] * q[2]);
        return t > 1e-9 ? t : Double.NaN;
    }
}
