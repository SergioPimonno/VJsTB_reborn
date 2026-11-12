package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentFit;
import com.vjstb.ledscheme.model.ContentLayer;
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
        int outW = Math.max(1, (int) Math.round(dw * scale));
        int outH = Math.max(1, (int) Math.round(dh * scale));
        BufferedImage out = null;
        Graphics2D g = null;
        try {
            for (ContentLayer layer : layers) {
                if (!layer.isVisible() || layer.getOpacity() <= 0 || layer.getCanvasId() == null
                        || tSec < layer.getStartSec()) {
                    continue;
                }
                ContentCanvas canvas = canvases.apply(layer.getCanvasId());
                if (canvas == null) {
                    continue;
                }
                ContentSource src = null;
                BufferedImage frame = null;
                for (CanvasPlacement pl : canvas.getPlacements()) {
                    if (!screenId.equals(pl.getScreenId())) {
                        continue;
                    }
                    if (src == null) {
                        src = sources.get(layer.getSourcePath());
                        if (src == null) {
                            break;
                        }
                        frame = src.frame(tSec - layer.getStartSec(), layer.isLoop());
                    }
                    if (out == null) {
                        out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
                        g = out.createGraphics();
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    }
                    drawLayer(g, frame, layer, canvas, pl, dw, dh, outW, outH);
                }
            }
        } finally {
            if (g != null) {
                g.dispose();
            }
        }
        return out;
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
