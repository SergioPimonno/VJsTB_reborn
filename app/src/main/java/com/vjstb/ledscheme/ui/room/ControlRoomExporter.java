package com.vjstb.ledscheme.ui.room;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ControlRoomLayout;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.room.RoomSpecText;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Картинки раскладки «Планера пультовой» для этапа «Вывод»: те же виды, что в окне инструмента, но без выбора, ручек
 * и подсказок, с заголовком (сцена, раскладка, вид). Рисуют те же классы, что и окно ({@link PlanView},
 * {@link ElevationView}, {@link RacksPanel}), поэтому картинка в документации совпадает с тем, что видно в планере;
 * оформление — как у остальных схем при экспорте: вызывающий оборачивает вызов в {@code ExportRendering.run}
 * (печатный стиль включает светлую палитру, и темы видов подхватывают её при создании).
 *
 * <p>Размер картинки — от размера площадки: {@link #PX_PER_CM} пикселей на сантиметр при 72 dpi, умноженные на
 * масштаб качества экспорта ({@code dpi / 72}); стойки рисуются по естественному размеру панели, тоже с этим масштабом.
 */
public final class ControlRoomExporter {

    /** Пикселей на сантиметр плана и вида спереди при 72 dpi: 7-метровая площадка ≈ 1100 px шириной. */
    static final double PX_PER_CM = 1.2;

    /** Вид раскладки, который можно выгрузить в картинку. */
    public enum View {
        RACKS_FRONT(UiText.get("room", "export.frontPanels"), UiText.get("room", "export.racks")),
        RACKS_TOP(UiText.get("room", "export.rackDepth"), UiText.get("room", "export.racksTop")),
        PLAN(UiText.get("room", "export.sitePlan"), UiText.get("room", "view.plan")),
        ELEVATION(UiText.get("room", "export.elevation"), UiText.get("room", "export.front"));

        private final String label;
        private final String fileTag;

        View(String label, String fileTag) {
            this.label = label;
            this.fileTag = fileTag;
        }

        /** Название в диалоге выбора. */
        public String label() {
            return label;
        }

        /** Короткая подпись для имени файла и заголовка картинки. */
        public String fileTag() {
            return fileTag;
        }

        /** Есть ли что рисовать: стойки — только если в раскладке есть башни. */
        public boolean applicableTo(ControlRoomLayout layout) {
            return (this != RACKS_FRONT && this != RACKS_TOP) || !layout.getTowers().isEmpty();
        }
    }

    private ControlRoomExporter() {
    }

    /**
     * Картинка одного вида раскладки с заголовком. {@code dpiScale} — качество экспорта ({@code dpi / 72}).
     * Вызывать на потоке интерфейса и в оформлении экспорта (см. описание класса).
     */
    public static BufferedImage render(AppModel model, String sceneName, ControlRoomLayout layout, View view,
                                       double dpiScale) {
        PlannerSession session = PlannerSession.forRendering(model, layout);
        RoomTheme theme = RoomTheme.current();
        double s = PX_PER_CM * Math.max(0.5, dpiScale);
        BufferedImage body = switch (view) {
            case PLAN -> {
                Dimension d = PlanView.sizeFor(layout, s);
                PlanView plan = new PlanView(session);
                yield paint(d, g -> plan.paint(g, d.width, d.height), theme);
            }
            case ELEVATION -> {
                Dimension d = ElevationView.sizeFor(layout, s);
                ElevationView elev = new ElevationView(session);
                yield paint(d, g -> elev.paint(g, d.width, d.height), theme);
            }
            case RACKS_FRONT, RACKS_TOP -> {
                RacksPanel racks = new RacksPanel(session, null);
                racks.setTopView(view == View.RACKS_TOP);
                Dimension natural = racks.getPreferredSize();
                racks.setSize(natural);
                Dimension d = new Dimension((int) Math.ceil(natural.width * Math.max(0.5, dpiScale)),
                        (int) Math.ceil(natural.height * Math.max(0.5, dpiScale)));
                double k = Math.max(0.5, dpiScale);
                yield paint(d, g -> {
                    g.scale(k, k);
                    racks.paint(g);
                }, theme);
            }
        };
        return withTitle(body, sceneName, layout, view, theme, dpiScale);
    }

    /** Спецификация раскладки текстом — то же, что кнопка «Копировать спецификацию» в окне планера. */
    public static String specText(AppModel model, ControlRoomLayout layout) {
        PlannerSession session = PlannerSession.forRendering(model, layout);
        return RoomSpecText.of(layout, session.catalog(), session.calc());
    }

    /** Natural dimensions describe the unbounded image; allocation is only the bounded PNG size. */
    public record Rendered(BufferedImage image, int sourceWidth, int sourceHeight) { }

    /**
     * Draw the same four UI views directly into a bounded image, without allocating a full-size
     * intermediate. All components belong to this rendering session and are never displayed.
     * Print styling is thread-local: the live application palette is never temporarily changed.
     */
    public static Rendered renderBounded(AppModel model, String sceneName, ControlRoomLayout layout, View view,
                                         double dpiScale, int maxWidth, int maxHeight, boolean print,
                                         RoomUnitsFormat.Mode units) {
        if (maxWidth < 1 || maxHeight < 1 || (long) maxWidth * maxHeight > 67_108_864L
                || !Double.isFinite(dpiScale) || dpiScale < 0.5 || dpiScale > 600.0 / 72.0) {
            throw new IllegalArgumentException(UiText.get("room", "export.invalidSize"));
        }
        if (print) return RoomTheme.withPrintTheme(() -> renderBounded(model, sceneName, layout, view,
                dpiScale, maxWidth, maxHeight, false, units));
        PlannerSession session = PlannerSession.forRendering(model, layout);
        session.setUnits(units);
        RoomTheme theme = RoomTheme.current();
        Dimension natural;
        java.util.function.Consumer<Graphics2D> painter;
        switch (view) {
            case PLAN -> {
                natural = PlanView.sizeFor(layout, PX_PER_CM * dpiScale);
                PlanView plan = new PlanView(session);
                Dimension d = natural;
                painter = g -> plan.paint(g, d.width, d.height);
            }
            case ELEVATION -> {
                natural = ElevationView.sizeFor(layout, PX_PER_CM * dpiScale);
                ElevationView elevation = new ElevationView(session);
                Dimension d = natural;
                painter = g -> elevation.paint(g, d.width, d.height);
            }
            default -> {
                RacksPanel racks = new RacksPanel(session, null);
                racks.setTopView(view == View.RACKS_TOP);
                Dimension size = racks.getPreferredSize();
                racks.setSize(size);
                natural = new Dimension((int) Math.ceil(size.width * dpiScale),
                        (int) Math.ceil(size.height * dpiScale));
                painter = g -> { g.scale(dpiScale, dpiScale); racks.paint(g); };
            }
        }
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, (int) Math.round(15 * dpiScale));
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics metrics;
        try { metrics = pg.getFontMetrics(font); } finally { pg.dispose(); }
        int pad = (int) Math.round(10 * dpiScale), bar = metrics.getHeight() + pad * 2;
        if (natural.width < 1 || natural.height < 1 || natural.width > 10_000_000
                || natural.height > 10_000_000 - bar) {
            throw new IllegalArgumentException(UiText.get("room", "export.tooLarge"));
        }
        int sourceWidth = natural.width, sourceHeight = natural.height + bar;
        double scale = Math.min(1, Math.min((double) maxWidth / sourceWidth, (double) maxHeight / sourceHeight));
        Dimension bounded = new Dimension(Math.max(1, (int) Math.floor(sourceWidth * scale)),
                Math.max(1, (int) Math.floor(sourceHeight * scale)));
        BufferedImage image = paint(bounded, g -> {
            g.scale(scale, scale);
            g.setFont(font);
            g.setColor(theme.ink);
            g.drawString(UiText.get("room", "export.title", sceneName, layout.getName(), view.fileTag()),
                    pad, pad + metrics.getAscent());
            g.setColor(theme.line);
            g.drawLine(0, bar - 1, sourceWidth, bar - 1);
            g.translate(0, bar);
            painter.accept(g);
        }, theme);
        return new Rendered(image, sourceWidth, sourceHeight);
    }

    private static BufferedImage paint(Dimension size, java.util.function.Consumer<Graphics2D> body, RoomTheme theme) {
        BufferedImage img = new BufferedImage(Math.max(1, size.width), Math.max(1, size.height),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(theme.panel);
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            body.accept(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Заголовок над картинкой: «Планер пультовой · сцена · раскладка · вид» и сводка расчёта. */
    private static BufferedImage withTitle(BufferedImage body, String sceneName, ControlRoomLayout layout, View view,
                                           RoomTheme theme, double dpiScale) {
        float k = (float) Math.max(0.5, dpiScale);
        int pad = Math.round(10 * k);
        Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, Math.round(15 * k));
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics fm = pg.getFontMetrics(titleFont);
        pg.dispose();
        int bar = fm.getHeight() + pad * 2;
        BufferedImage out = new BufferedImage(body.getWidth(), body.getHeight() + bar, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(theme.panel);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(body, 0, bar, null);
            g.setColor(theme.ink);
            g.setFont(titleFont);
            String title = UiText.get("room", "export.title", sceneName, layout.getName(), view.fileTag());
            g.drawString(title, pad, pad + fm.getAscent());
            g.setColor(theme.line);
            g.drawLine(0, bar - 1, out.getWidth(), bar - 1);
        } finally {
            g.dispose();
        }
        return out;
    }
}
