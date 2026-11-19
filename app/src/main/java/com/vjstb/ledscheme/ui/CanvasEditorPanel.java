package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.MaskGeometry;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/**
 * Холст канваса — виртуального выходного кадра (как Advanced Output в Resolume):
 * прямоугольник размером с сам канвас (масштабируется под окно), внутри — размещённые
 * экраны сцены на своих пиксельных позициях, перетаскиваются мышью. Shift во время
 * перетаскивания — прилипание к краям уже размещённых экранов и краям канваса
 * (и, опционально, к центру канваса — см. «Персонализация»).
 *
 * <p>2026-09-30 (запрос пользователя): размеры размещения берутся из
 * {@link MaskGeometry} (экран-«сетка» занимает на канвасе маску выше в N раз — отрисовка,
 * hit-test, прилипание и подпись показывают именно её), а часть маски, вылезающая за край
 * канваса (такая в экспорте будет молча обрезана, см. {@link CanvasFit}), закрашивается
 * красной штриховкой с красной обводкой.
 */
public class CanvasEditorPanel extends JPanel {

    private static final int PADDING = 24;

    private final AppModel model;
    private final SettingsManager settings;
    private ContentCanvas canvas;
    private Runnable onChanged = () -> { };

    /** «Маппинг» (v3.0): вместо масок показывать контент слоёв так, как он ложится на размещённые экраны; вне экранов —
     *  чёрное поле (там контента нет). */
    private boolean showContent;
    /** Момент таймлайна, по которому рисуется контент (анимированные источники), секунды. */
    private double contentTimeSec;

    private CanvasPlacement dragging;
    private double dragOffXpx, dragOffYpx;
    private CanvasPlacement selected;
    /** Экранные px направляющей (см. snap()/drawSnapGuides) — null, если сейчас
     *  прилипания по этой оси нет (свободное перетаскивание или цель не найдена). */
    private Integer snapGuideScreenX;
    private Integer snapGuideScreenY;

    /** Кэш отрендеренных масок по id РАЗМЕЩЕНИЯ (не экрана — у каждого размещения
     *  своя настройка маски, см. CanvasPlacement) — тот же PixelGridRenderer.renderMask,
     *  что и настоящий экспорт (превью не «похоже», а РОВНО то же изображение,
     *  просто уменьшенное), но пересчитывать его на каждый repaint() было бы
     *  расточительно во время перетаскивания размещения мышью (repaint() при
     *  drag не проходит через setCanvas — см. ниже, поэтому кэш переживает
     *  drag не инвалидируясь, и пересчитывается только когда снаружи реально
     *  могло что-то измениться).
     *
     *  <p>2026-09-30 (запрос «убрать ограничение 16k», решение D7): маска размещения может
     *  быть до 30000×30000 px, и держать её здесь в ПОЛНОМ разрешении больше нельзя. Теперь
     *  маска рисуется в масштабе пресета «Разрешение превью» ({@link MaskPreviewResolution},
     *  как в After Effects; «Авто» — ровно в размере отображения), ключ кэша — id размещения
     *  + фактический масштаб рендера; кэш сбрасывается при смене пресета, а в «Авто» — и при
     *  смене масштаба окна ({@link #cacheEpoch}). */
    private final Map<String, CachedMask> maskCache = new HashMap<>();

    /** Отрендеренная маска превью и то, как был выбран её масштаб (для пометки о понижении). */
    private record CachedMask(BufferedImage image, MaskPreviewResolution.Choice choice) {
    }

    /** «Эпоха» кэша масок: пресет (+ масштаб окна для «Авто») на момент заполнения. Сменилась —
     *  кэш сбрасывается целиком, чтобы не копить картинки старых масштабов. */
    private String cacheEpoch;

    public CanvasEditorPanel(AppModel model, SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        setBackground(Palette.BG);
        setFocusable(true);
        // Лого маски — настройка профиля пользователя (см. UserProfile.maskLogoImagePath),
        // не самого канваса/модели — без этого смена лого в «Предпочтениях» не была бы
        // видна на уже открытом холсте, пока не произойдёт какое-то ДРУГОЕ изменение
        // модели (случайно сбрасывающее maskCache целиком, см. setCanvas()).
        settings.addListener(() -> {
            maskCache.clear();
            repaint();
        });

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (canvas == null) {
                    return;
                }
                CanvasPlacement hit = placementAt(e.getPoint());
                selected = hit;
                if (hit != null) {
                    double scale = scale();
                    Screen scr = screenById(hit.getScreenId());
                    double px = PADDING + hit.getX() * scale;
                    double py = PADDING + hit.getY() * scale;
                    dragOffXpx = e.getX() - px;
                    dragOffYpx = e.getY() - py;
                    dragging = hit;
                }
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragging == null || canvas == null) {
                    return;
                }
                double scale = scale();
                int nx = (int) Math.max(0, Math.round((e.getX() - dragOffXpx - PADDING) / scale));
                int ny = (int) Math.max(0, Math.round((e.getY() - dragOffYpx - PADDING) / scale));
                if (e.isShiftDown()) {
                    Screen scr = screenById(dragging.getScreenId());
                    if (scr != null) {
                        MaskGeometry geo = geometry(scr);
                        int[] snapped = snap(nx, ny, geo.width(), geo.height(), scale);
                        nx = snapped[0];
                        ny = snapped[1];
                    }
                } else {
                    snapGuideScreenX = null;
                    snapGuideScreenY = null;
                }
                dragging.setX(nx);
                dragging.setY(ny);
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                snapGuideScreenX = null;
                snapGuideScreenY = null;
                if (dragging != null) {
                    model.movePlacement(dragging, dragging.getX(), dragging.getY());
                    dragging = null;
                    onChanged.run();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    /** Обновляет отображаемый канвас. ВАЖНО: раньше безусловно сбрасывал selected —
     *  это ломало выделение при КАЖДОМ вызове, включая refreshCanvasSide() после
     *  mouseReleased (клик/перетаскивание экрана вызывает onChanged → setCanvas(тот
     *  же канвас) → выделение мгновенно терялось, поэтому кнопка «Убрать выбранный
     *  экран из канваса» не работала). Сбрасываем selected только при смене самого
     *  канваса или если выбранное размещение реально исчезло (удалено). */
    public void setCanvas(ContentCanvas canvas) {
        if (this.canvas != canvas) {
            this.selected = null;
        } else if (selected != null && (canvas == null || !canvas.getPlacements().contains(selected))) {
            this.selected = null;
        }
        this.canvas = canvas;
        // setCanvas() вызывается снаружи при КАЖДОМ изменении модели (см.
        // VisualizationStagePanel.refreshCanvasSide — общий слушатель модели), в
        // отличие от repaint() внутри mouseDragged (там снаружи ничего не менялось,
        // кроме позиции самого перетаскиваемого размещения) — поэтому кэш здесь
        // безопасно сбросить целиком: неважно, что именно изменилось (цвет маски,
        // состав кабинетов, что угодно), картинка должна быть пересчитана заново.
        maskCache.clear();
        repaint();
    }

    public void setShowContent(boolean showContent) {
        this.showContent = showContent;
        repaint();
    }

    public boolean isShowContent() {
        return showContent;
    }

    public void setContentTimeSec(double contentTimeSec) {
        this.contentTimeSec = contentTimeSec;
        if (showContent) {
            repaint();
        }
    }

    public void setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged != null ? onChanged : () -> { };
    }

    /** Прилипание (nx,ny) — верхнего левого угла перетаскиваемого размещения (w×h px
     *  канваса) — к ближайшим краям других размещений и краям канваса, и опционально
     *  к центру канваса (настройка профиля). Порог и сила — из «Предпочтений»
     *  (единые для всех канвасов с прилипанием), порог задан в экранных пикселях
     *  редактора и переводится в px канваса через текущий scale. Побочный эффект —
     *  выставляет snapGuideScreenX/Y (в экранных px, для drawSnapGuides). */
    private int[] snap(int nx, int ny, int w, int h, double scale) {
        snapGuideScreenX = null;
        snapGuideScreenY = null;
        double thresholdCanvasPx = settings.activeProfile().getSnapThresholdPx() / scale;
        List<Integer> xTargets = new ArrayList<>();
        List<Integer> yTargets = new ArrayList<>();
        xTargets.add(0);
        xTargets.add(canvas.getWidthPx() - w);
        yTargets.add(0);
        yTargets.add(canvas.getHeightPx() - h);
        if (settings.activeProfile().isCanvasSnapToCenter()) {
            xTargets.add((canvas.getWidthPx() - w) / 2);
            yTargets.add((canvas.getHeightPx() - h) / 2);
        }
        for (CanvasPlacement pl : canvas.getPlacements()) {
            if (pl == dragging) {
                continue;
            }
            Screen other = screenById(pl.getScreenId());
            if (other == null) {
                continue;
            }
            MaskGeometry ogeo = geometry(other);
            int ow = ogeo.width();
            int oh = ogeo.height();
            xTargets.add(pl.getX());
            xTargets.add(pl.getX() + ow);
            xTargets.add(pl.getX() + ow - w);
            xTargets.add(pl.getX() - w);
            yTargets.add(pl.getY());
            yTargets.add(pl.getY() + oh);
            yTargets.add(pl.getY() + oh - h);
            yTargets.add(pl.getY() - h);
        }
        int strength = settings.activeProfile().getSnapStrengthPercent();
        int snappedX = closest(nx, xTargets, thresholdCanvasPx, strength, true, scale);
        int snappedY = closest(ny, yTargets, thresholdCanvasPx, strength, false, scale);
        return new int[]{snappedX, snappedY};
    }

    private int closest(int value, List<Integer> targets, double threshold, int strengthPercent,
                         boolean isXAxis, double scale) {
        int best = value;
        double bestDist = threshold;
        Integer bestTarget = null;
        for (int t : targets) {
            double d = Math.abs(t - value);
            if (d < bestDist) {
                bestDist = d;
                bestTarget = t;
            }
        }
        if (bestTarget != null) {
            best = (int) Math.round(SnapMath.blend(value, bestTarget, strengthPercent));
            int guideScreenPx = (int) Math.round(PADDING + bestTarget * scale);
            if (isXAxis) {
                snapGuideScreenX = guideScreenPx;
            } else {
                snapGuideScreenY = guideScreenPx;
            }
        }
        return best;
    }

    private Screen screenById(String id) {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return null;
        }
        return model.screenOrSurfaceById(scene, id);
    }

    /** Пресет «Разрешение превью» из профиля (см. {@link MaskPreviewResolution}); смена
     *  пресета приходит через слушатель настроек (сброс кэша + repaint). */
    private MaskPreviewResolution previewResolution() {
        return MaskPreviewResolution.fromName(settings.activeProfile().getMaskPreviewResolution());
    }

    /** Размер маски размещения в px канваса — см. class-javadoc. */
    private MaskGeometry geometry(Screen scr) {
        return MaskGeometry.of(scr, model.typeOf(scr), model.getWorkspace());
    }

    private double scale() {
        if (canvas == null) {
            return 1;
        }
        double availW = Math.max(50, getWidth() - PADDING * 2);
        double availH = Math.max(50, getHeight() - PADDING * 2);
        return Math.max(0.01, Math.min(availW / canvas.getWidthPx(), availH / canvas.getHeightPx()));
    }

    private CanvasPlacement placementAt(Point p) {
        if (canvas == null) {
            return null;
        }
        double scale = scale();
        for (int i = canvas.getPlacements().size() - 1; i >= 0; i--) {
            CanvasPlacement pl = canvas.getPlacements().get(i);
            Screen scr = screenById(pl.getScreenId());
            if (scr == null) {
                continue;
            }
            MaskGeometry geo = geometry(scr);
            int x = (int) (PADDING + pl.getX() * scale);
            int y = (int) (PADDING + pl.getY() * scale);
            int w = (int) Math.max(2, geo.width() * scale);
            int h = (int) Math.max(2, geo.height() * scale);
            if (p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h) {
                return pl;
            }
        }
        return null;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        if (canvas == null) {
            g2.setColor(Palette.MUTED);
            g2.setFont(getFont().deriveFont(14f));
            String msg = UiText.get("sceneMediaUi", "canvasEditor.empty");
            g2.drawString(msg, PADDING, PADDING + 20);
            g2.dispose();
            return;
        }

        double scale = scale();
        int cw = (int) (canvas.getWidthPx() * scale);
        int ch = (int) (canvas.getHeightPx() * scale);

        g2.setColor(new Color(0, 0, 0, 255));
        g2.fillRect(PADDING, PADDING, cw, ch);
        g2.setColor(Palette.ACCENT);
        g2.setStroke(new BasicStroke(2f));
        g2.drawRect(PADDING, PADDING, cw, ch);

        Font labelFont = getFont().deriveFont(Font.BOLD, 12f);
        Font metaFont = getFont().deriveFont(10f);
        MaskPreviewResolution preset = previewResolution();
        String epoch = preset == MaskPreviewResolution.AUTO ? preset + "@" + scale : preset.name();
        if (!epoch.equals(cacheEpoch)) {
            maskCache.clear();
            cacheEpoch = epoch;
        }
        int downgradedTo = 0;
        for (CanvasPlacement pl : canvas.getPlacements()) {
            Screen scr = screenById(pl.getScreenId());
            if (scr == null) {
                continue;
            }
            CabinetType type = model.typeOf(scr);
            MaskGeometry geo = MaskGeometry.of(scr, type, model.getWorkspace());
            int x = (int) (PADDING + pl.getX() * scale);
            int y = (int) (PADDING + pl.getY() * scale);
            int w = (int) Math.max(2, geo.width() * scale);
            int h = (int) Math.max(2, geo.height() * scale);

            boolean isSelected = pl == selected;
            // Настоящая маска (тот же PixelGridRenderer, что и экспорт), просто
            // отмасштабированная под текущий вид канваса — вместо плоского
            // прямоугольника-заглушки видно реальный чек-борд, цвет пресета,
            // сетку и подписи кабинетов, как это будет выглядеть у контентщика.
            // 2026-09-30: рисуется в масштабе пресета «Разрешение превью» (см. maskCache), а
            // не в полном разрешении; при превышении бюджета памяти — с понижением дроби.
            if (showContent) {
                // чёрная подложка (контента нет) и контент слоёв поверх неё с учётом альфы
                g2.setColor(Color.BLACK);
                g2.fillRect(x, y, w, h);
                BufferedImage content = model.contentFrame(scr, contentTimeSec, Math.min(1.0, scale));
                if (content != null) {
                    g2.drawImage(content, x, y, w, h, null);
                }
            } else {
                MaskPreviewResolution.Choice choice = MaskPreviewResolution.choose(preset, scale,
                        geo.width(), geo.height());
                CachedMask cached = maskCache.computeIfAbsent(pl.getId() + "@" + choice.scale(),
                        id -> new CachedMask(MaskImage.screen(scr, type, model.getWorkspace(),
                                PixelGridRenderer.GridRenderOptions.of(scr, pl, canvas, settings))
                                .render(choice.scale()), choice));
                if (cached.choice().downgraded()) {
                    downgradedTo = Math.max(downgradedTo, cached.choice().divisor());
                }
                g2.drawImage(cached.image(), x, y, w, h, null);
            }
            g2.setColor(isSelected ? Color.WHITE : Palette.BORDER);
            g2.setStroke(new BasicStroke(isSelected ? 2.5f : 1.4f));
            g2.drawRect(x, y, w, h);
            drawOverflow(g2, pl, geo, scale, x, y, w, h, cw, ch);

            // Мелкий HUD-лейбл поверх маски в углу — крупная подпись уже вписана
            // renderMask-ом по центру, но при сильном уменьшении масштаба канваса
            // (много экранов сразу) она нечитаема; этот всегда виден.
            String resLabel = geo.sizeLabel();
            g2.setFont(labelFont);
            int nameW = g2.getFontMetrics().stringWidth(scr.getName());
            g2.setFont(metaFont);
            int resW = g2.getFontMetrics().stringWidth(resLabel);
            g2.setColor(new Color(0, 0, 0, 170));
            g2.fillRect(x, y, Math.max(nameW, resW) + 8, 32);
            g2.setColor(isSelected ? Palette.ACCENT : new Color(0xc0, 0xc8, 0xd0));
            g2.setFont(labelFont);
            g2.drawString(scr.getName(), x + 4, y + 16);
            g2.setColor(Palette.MUTED);
            g2.setFont(metaFont);
            g2.drawString(resLabel, x + 4, y + 30);
        }

        g2.setColor(Palette.MUTED);
        g2.setFont(metaFont);
        g2.drawString(canvas.getName() + " — " + canvas.getWidthPx() + "×" + canvas.getHeightPx() + " px",
                PADDING, PADDING + ch + 16);
        if (downgradedTo > 0) {
            // Пометка в углу холста (решение D7): превью какого-то размещения не влезло в
            // бюджет памяти при выбранной дроби и нарисовано грубее, чем выбрано.
            String note = UiText.get("sceneMediaUi", "canvasEditor.reduced", downgradedTo);
            g2.setFont(metaFont);
            int nw = g2.getFontMetrics().stringWidth(note);
            g2.setColor(new Color(0, 0, 0, 190));
            g2.fillRect(PADDING + cw - nw - 12, PADDING + 4, nw + 8, 16);
            g2.setColor(Palette.WARN);
            g2.drawString(note, PADDING + cw - nw - 8, PADDING + 16);
        }

        drawSnapGuides(g2, PADDING, PADDING, cw, ch);

        g2.dispose();
    }

    /** Красная штриховка и обводка части маски, вылезающей за правый/нижний край канваса
     *  (запрос пользователя 2026-09-30: «предупреждение, если канвас меньше размещённых в
     *  нём масок» — такую часть экспорт канваса молча обрежет). Условие то же, что в
     *  {@link CanvasFit}: размещение вылезает, если x+ширина_маски &gt; W или
     *  y+высота_маски &gt; H (в px канваса); здесь — в экранных px. */
    private void drawOverflow(Graphics2D g2, CanvasPlacement pl, MaskGeometry geo, double scale,
                              int x, int y, int w, int h, int cw, int ch) {
        boolean overX = pl.getX() + geo.width() > canvas.getWidthPx();
        boolean overY = pl.getY() + geo.height() > canvas.getHeightPx();
        if (!overX && !overY) {
            return;
        }
        int canvasRight = PADDING + cw;
        int canvasBottom = PADDING + ch;
        Graphics2D gh = (Graphics2D) g2.create();
        gh.setColor(new Color(0xff, 0x30, 0x30, 120));
        if (overX) {
            hatch(gh, canvasRight, y, x + w - canvasRight, h);
        }
        if (overY) {
            hatch(gh, x, canvasBottom, w, y + h - canvasBottom);
        }
        gh.setColor(new Color(0xff, 0x30, 0x30));
        gh.setStroke(new BasicStroke(2.5f));
        gh.drawRect(x, y, w, h);
        gh.dispose();
    }

    private static void hatch(Graphics2D g, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        Graphics2D gc = (Graphics2D) g.create();
        gc.clipRect(x, y, w, h);
        gc.fillRect(x, y, w, h);
        gc.setColor(new Color(0xff, 0x30, 0x30));
        gc.setStroke(new BasicStroke(1f));
        for (int d = -h; d < w; d += 8) {
            gc.drawLine(x + d, y + h, x + d + h, y);
        }
        gc.dispose();
    }

    /** Направляющие линии Shift-прилипания (см. snap()) — тот же стиль, что и в
     *  SchemaCanvasPanel ("как в yEd Graph Editor"), но в границах видимого канваса,
     *  а не всего компонента (вокруг канваса есть поля с подписями). */
    private void drawSnapGuides(Graphics2D g2, int left, int top, int width, int height) {
        if (snapGuideScreenX == null && snapGuideScreenY == null) {
            return;
        }
        g2.setColor(Color.MAGENTA);
        g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{4, 4}, 0));
        if (snapGuideScreenX != null) {
            g2.drawLine(snapGuideScreenX, top, snapGuideScreenX, top + height);
        }
        if (snapGuideScreenY != null) {
            g2.drawLine(left, snapGuideScreenY, left + width, snapGuideScreenY);
        }
    }
}
