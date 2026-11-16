package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentFit;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.model.ContentMapping;
import com.vjstb.ledscheme.model.MappingRect;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Function;

/**
 * Собирает кадр контента для одного экрана (v3.0, «Маппинг», {@code docs/next-version/MAPPING.md}): слои снизу вверх,
 * каждый вписывается в свой канвас, из него вырезается участок размещения экрана, применяются масштаб/поворот/зеркало
 * размещения, и результат накладывается с учётом альфа-канала контента и непрозрачности слоя (SrcOver). Всё одной
 * цепочкой аффинных преобразований без промежуточной картинки канваса, поэтому стоит дёшево и в полном разрешении, и в
 * уменьшенном превью.
 *
 * <p>Чистая логика без доступа к модели приложения: слои, канвасы и источники приходят аргументами — тестируется
 * напрямую. Экран, которого не касается ни один слой, даёт {@code null} (контента нет — на экране чёрное); прозрачные
 * места результата — тоже «контента нет».
 */
public final class ContentCompositor {

    /** Источник контента по пути файла (в приложении — {@link ContentLibrary}). */
    public interface SourceProvider {
        /** {@code null} — файл не открылся (слой пропускается). */
        ContentSource get(String path);
    }

    private ContentCompositor() {
    }

    /**
     * Кадр экрана {@code screenId}.
     *
     * @param layers   слои сцены, индекс 0 — нижний
     * @param canvases канвас по id
     * @param dw       ширина маски экрана на канвасе, px (размер результата при {@code scale = 1})
     * @param dh       высота маски экрана, px
     * @param tSec     момент таймлайна, секунды
     * @param scale    масштаб результата (превью), например 0,25
     * @return картинка {@code round(dw*scale) × round(dh*scale)} (ARGB) или {@code null}, если ни один слой экран не касается
     */
    public static BufferedImage renderScreen(List<ContentLayer> layers, Function<String, ContentCanvas> canvases,
                                             SourceProvider sources, String screenId, int dw, int dh, double tSec,
                                             double scale) {
        return renderScreen(layers, canvases, id -> null, sources, screenId, dw, dh, tSec, scale);
    }

    /**
     * То же с маппингами: слой в режиме {@code MAPPING} берёт участки контента из маппинга по {@code mappingId}, в режиме
     * {@code MASK} — растягивает файл на экран целиком, в режиме {@code CANVAS} — как раньше по канвасу.
     */
    public static BufferedImage renderScreen(List<ContentLayer> layers, Function<String, ContentCanvas> canvases,
                                             Function<String, ContentMapping> mappings, SourceProvider sources,
                                             String screenId, int dw, int dh, double tSec, double scale) {
        int outW = Math.max(1, (int) Math.round(dw * scale));
        int outH = Math.max(1, (int) Math.round(dh * scale));
        BufferedImage out = null;
        Graphics2D g = null;
        try {
            for (ContentLayer layer : layers) {
                if (!layer.isVisible() || layer.getOpacity() <= 0 || tSec < layer.getStartSec()
                        || tSec >= layer.endSec()) {
                    continue;
                }
                // участки: что и как рисует этот слой на данном экране
                ContentSource src = null;
                BufferedImage frame = null;
                ContentCanvas canvas = null;
                ContentMapping mappingRef = null;
                List<MappingRect> rects = List.of();
                switch (layer.getProjection()) {
                    case CANVAS -> {
                        canvas = layer.getCanvasId() != null ? canvases.apply(layer.getCanvasId()) : null;
                        if (canvas == null) {
                            continue;
                        }
                    }
                    case MAPPING -> {
                        ContentMapping m = layer.getMappingId() != null ? mappings.apply(layer.getMappingId()) : null;
                        if (m == null) {
                            continue;
                        }
                        rects = m.getRects();
                        mappingRef = m;
                    }
                    default -> {
                    }
                }
                boolean touches = layer.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MASK;
                if (canvas != null) {
                    for (CanvasPlacement p : canvas.getPlacements()) {
                        touches |= screenId.equals(p.getScreenId());
                    }
                }
                for (MappingRect r : rects) {
                    touches |= screenId.equals(r.getScreenId());
                }
                if (!touches) {
                    continue;
                }
                src = sources.get(layer.getSourcePath());
                if (src == null) {
                    continue;
                }
                frame = src.frame(tSec - layer.getStartSec() + layer.getTrimInSec(), layer.isLoop());
                if (out == null) {
                    out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
                    g = out.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                }
                switch (layer.getProjection()) {
                    case CANVAS -> {
                        for (CanvasPlacement pl : canvas.getPlacements()) {
                            if (screenId.equals(pl.getScreenId())) {
                                drawLayer(g, frame, layer, canvas, pl, dw, dh, outW, outH);
                            }
                        }
                    }
                    case MAPPING -> {
                        if (mappingRef.getType() == com.vjstb.ledscheme.model.MappingType.DIRECT) {
                            // Direct: экран из списка показывает весь контент (список — состав, прямоугольники не нужны)
                            drawWholeFrame(g, frame, layer, outW, outH);
                        } else {
                            for (MappingRect r : rects) {
                                if (screenId.equals(r.getScreenId())) {
                                    drawMappingRect(g, frame, layer, r, mappingRef, outW, outH);
                                }
                            }
                        }
                    }
                    default -> drawWholeFrame(g, frame, layer, outW, outH);
                }
            }
        } finally {
            if (g != null) {
                g.dispose();
            }
        }
        return out;
    }

    /** Режим «по маске»: весь кадр контента вписывается в экран по режиму вписывания слоя. */
    private static void drawWholeFrame(Graphics2D g, BufferedImage frame, ContentLayer layer, int outW, int outH) {
        double iw = frame.getWidth();
        double ih = frame.getHeight();
        double[] fit = fitSize(layer.getFit(), iw, ih, outW, outH);
        AffineTransform t = new AffineTransform();
        t.translate((outW - fit[0]) / 2, (outH - fit[1]) / 2);
        t.scale(fit[0] / iw, fit[1] / ih);
        Graphics2D gl = (Graphics2D) g.create();
        try {
            gl.clipRect(0, 0, outW, outH);
            gl.setComposite(AlphaComposite.SrcOver.derive(layer.getOpacity() / 100f));
            gl.drawImage(frame, t, null);
        } finally {
            gl.dispose();
        }
    }

    /** Режим «по маппингу»: участок {@code r} кадра контента (в долях кадра) → экран с поворотом и зеркалом. */
    private static void drawMappingRect(Graphics2D g, BufferedImage frame, ContentLayer layer, MappingRect r,
                                        ContentMapping mapping, int outW, int outH) {
        double iw = frame.getWidth();
        double ih = frame.getHeight();
        double mw = mapping.getWidthPx();
        double mh = mapping.getHeightPx();
        double rw = Math.max(1e-6, r.getW());
        double rh = Math.max(1e-6, r.getH());
        // кадр маппинга (mw × mh px): контент вписан в него по режиму вписывания слоя, участок — доли этого кадра
        double[] fit = fitSize(layer.getFit(), iw, ih, mw, mh);
        AffineTransform t = unitToDest(r.getRotation(), r.isFlipX(), r.isFlipY(), outW, outH);
        t.scale(1 / (rw * mw), 1 / (rh * mh));
        t.translate(-r.getX() * mw, -r.getY() * mh);
        Graphics2D gl = (Graphics2D) g.create();
        try {
            gl.clip(t.createTransformedShape(new Rectangle2D.Double(0, 0, mw, mh)));
            t.translate((mw - fit[0]) / 2, (mh - fit[1]) / 2);
            t.scale(fit[0] / iw, fit[1] / ih);
            gl.setComposite(AlphaComposite.SrcOver.derive(layer.getOpacity() / 100f));
            gl.drawImage(frame, t, null);
        } finally {
            gl.dispose();
        }
    }

    /** Размер контента {@code iw × ih} внутри области {@code cw × ch} по режиму вписывания. */
    private static double[] fitSize(ContentFit fit, double iw, double ih, double cw, double ch) {
        return switch (fit) {
            case STRETCH -> new double[]{cw, ch};
            case ORIGINAL -> new double[]{iw, ih};
            default -> {
                double k = fit == ContentFit.FILL ? Math.max(cw / iw, ch / ih) : Math.min(cw / iw, ch / ih);
                yield new double[]{iw * k, ih * k};
            }
        };
    }

    /** Единичный квадрат → пиксели результата: зеркало, затем поворот по часовой стрелке, затем масштаб. */
    private static AffineTransform unitToDest(int rot, boolean flipX, boolean flipY, int outW, int outH) {
        AffineTransform t = new AffineTransform();
        t.scale(outW, outH);
        t.concatenate(rotation(rot));
        if (flipX) {
            t.concatenate(new AffineTransform(-1, 0, 0, 1, 1, 0));
        }
        if (flipY) {
            t.concatenate(new AffineTransform(1, 0, 0, -1, 0, 1));
        }
        return t;
    }

    private static void drawLayer(Graphics2D g, BufferedImage frame, ContentLayer layer, ContentCanvas canvas,
                                  CanvasPlacement pl, int dw, int dh, int outW, int outH) {
        int rot = pl.getRotation();
        boolean swap = rot == 90 || rot == 270;
        // Участок канваса, который видит экран: по умолчанию размер маски экрана (при повороте на 90/270 стороны меняются)
        double sw = pl.getSrcW() != null ? pl.getSrcW() : (swap ? dh : dw);
        double sh = pl.getSrcH() != null ? pl.getSrcH() : (swap ? dw : dh);

        // канвас -> единичный квадрат участка -> зеркало -> поворот -> пиксели результата
        AffineTransform toDest = new AffineTransform();
        toDest.scale(outW, outH);
        toDest.concatenate(rotation(rot));
        if (pl.isFlipX()) {
            toDest.concatenate(new AffineTransform(-1, 0, 0, 1, 1, 0));
        }
        if (pl.isFlipY()) {
            toDest.concatenate(new AffineTransform(1, 0, 0, -1, 0, 1));
        }
        toDest.scale(1 / sw, 1 / sh);
        toDest.translate(-pl.getX(), -pl.getY());

        Shape canvasArea = toDest.createTransformedShape(
                new Rectangle2D.Double(0, 0, canvas.getWidthPx(), canvas.getHeightPx()));

        // контент -> канвас по режиму вписывания
        double iw = frame.getWidth();
        double ih = frame.getHeight();
        double cw = canvas.getWidthPx();
        double ch = canvas.getHeightPx();
        double fw;
        double fh;
        switch (layer.getFit()) {
            case STRETCH -> {
                fw = cw;
                fh = ch;
            }
            case ORIGINAL -> {
                fw = iw;
                fh = ih;
            }
            default -> {
                double k = layer.getFit() == ContentFit.FILL ? Math.max(cw / iw, ch / ih) : Math.min(cw / iw, ch / ih);
                fw = iw * k;
                fh = ih * k;
            }
        }
        AffineTransform t = new AffineTransform(toDest);
        t.translate((cw - fw) / 2, (ch - fh) / 2);
        t.scale(fw / iw, fh / ih);

        Graphics2D gl = (Graphics2D) g.create();
        try {
            gl.clip(canvasArea);
            gl.setComposite(AlphaComposite.SrcOver.derive(layer.getOpacity() / 100f));
            gl.drawImage(frame, t, null);
        } finally {
            gl.dispose();
        }
    }

    /** Поворот единичного квадрата по часовой стрелке на 0/90/180/270°. */
    private static AffineTransform rotation(int deg) {
        return switch (deg) {
            case 90 -> new AffineTransform(0, 1, -1, 0, 1, 0);
            case 180 -> new AffineTransform(-1, 0, 0, -1, 1, 1);
            case 270 -> new AffineTransform(0, -1, 1, 0, 0, 1);
            default -> new AffineTransform();
        };
    }
}
