package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.model.ContentProjection;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Таймлайн слоёв контента («Маппинг», v3.0): транспорт (пуск/пауза/стоп, зацикливание, длина), линейка времени с
 * указателем, дорожка на слой (верхний слой сверху) и клип на дорожке. Клип тащится по времени, края растягивают
 * (правый — длительность, левый — обрезка начала). Клик по линейке/пустой дорожке перематывает. Глазок в заголовке
 * дорожки включает/выключает слой; двойной клик и ПКМ → «Свойства слоя…» (полная форма {@link ContentLayersPanel}).
 * Панель сворачивается кнопкой в заголовке (по умолчанию открыта). Часы общие для всех слоёв; текущее время сообщается
 * через {@code onTime} (3D-сцена перерисовывает текстуры). Ключей и кривых нет: это превью, не медиасервер.
 */
public class TimelinePanel extends JPanel {

    private static final int HEADER_W = 210;
    private static final int RULER_H = 24;
    private static final int ROW_H = 32;
    private static final int EDGE = 7;
    private static final int MAX_VISIBLE_ROWS = 4;

    private final AppModel model;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;
    private final Supplier<ContentCanvas> preferredCanvas;
    private final DoubleConsumer onTime;
    private final Lanes lanes = new Lanes();
    private final JScrollPane scroll = new JScrollPane(lanes);
    private final JPanel body = new JPanel(new BorderLayout());
    private final JButton playBtn = new JButton(UiText.get("sceneMediaUi", "timeline.play"));
    private final JLabel timeLabel = new JLabel("00:00.0");
    private final JCheckBox loopCheck = new JCheckBox(UiText.get("sceneMediaUi", "timeline.loop"), true);
    private final JSpinner durationSpin = new JSpinner(new SpinnerNumberModel(30.0, 1.0, 60.0, 1.0));
    private final JButton toggleBtn = new JButton(UiText.get("sceneMediaUi", "timeline.expanded"));
    private final Timer clock;
    private JDialog propsDialog;
    private ContentLayersPanel propsPanel;
    private boolean syncing;
    private boolean playing;
    private double timeSec;
    private long lastNanos;
    private String selectedLayerId;

    public TimelinePanel(AppModel model, Supplier<ContentCanvas> preferredCanvas, DoubleConsumer onTime) {
        this(model, null, preferredCanvas, onTime);
    }

    public TimelinePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings,
                         Supplier<ContentCanvas> preferredCanvas, DoubleConsumer onTime) {
        super(new BorderLayout());
        this.settings = settings;
        this.model = model;
        this.preferredCanvas = preferredCanvas;
        this.onTime = onTime != null ? onTime : t -> { };
        clock = new Timer(40, e -> tick());
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.BORDER));

        toggleBtn.setFocusPainted(false);
        toggleBtn.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        toggleBtn.addActionListener(e -> setExpanded(!body.isVisible()));
        add(toggleBtn, BorderLayout.NORTH);

        JPanel bar = UiKit.wrappingRow(FlowLayout.LEFT, 8, 3);
        playBtn.addActionListener(e -> setPlaying(!playing));
        JButton stop = new JButton("■");
        stop.setToolTipText(UiText.get("sceneMediaUi", "timeline.stopHint"));
        stop.addActionListener(e -> {
            setPlaying(false);
            setTime(0);
        });
        // моноширинный шрифт и фиксированная ширина: иначе текст времени меняет ширину на каждом кадре, панель
        // перекладывается заново, и 3D-вид/кнопки мерцают во время воспроизведения
        timeLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, timeLabel.getFont().getSize()));
        java.awt.FontMetrics tfm = timeLabel.getFontMetrics(timeLabel.getFont());
        timeLabel.setPreferredSize(new Dimension(tfm.stringWidth("00:00.0 / 00:00.0") + 12, tfm.getHeight() + 4));
        timeLabel.setMinimumSize(timeLabel.getPreferredSize());
        JButton add = new JButton(UiText.get("sceneMediaUi", "timeline.add"));
        add.addActionListener(e -> {
            ContentLayer l = ContentLayersPanel.addFromChooser(this, model, preferredCanvas);
            if (l != null) {
                selectedLayerId = l.getId();
                lanes.repaint();
            }
        });
        JButton props = new JButton(UiText.get("sceneMediaUi", "timeline.properties"));
        props.addActionListener(e -> openProperties());
        MathFields.enableExpressions(durationSpin);
        durationSpin.setToolTipText(UiText.get("sceneMediaUi", "timeline.durationHint"));
        durationSpin.addChangeListener(e -> {
            if (!syncing && model.getCurrentScene() != null) {
                model.setTimelineDurationSec(((Number) durationSpin.getValue()).doubleValue());
            }
        });
        bar.add(playBtn);
        bar.add(stop);
        bar.add(timeLabel);
        bar.add(loopCheck);
        bar.add(new JLabel(UiText.get("sceneMediaUi", "timeline.duration")));
        bar.add(durationSpin);
        bar.add(add);
        bar.add(props);
        body.add(bar, BorderLayout.NORTH);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        body.add(scroll, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);

        model.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        refresh();
    }

    // ---- состояние ----

    /** Раскрытием управляет внешняя панель, дорожки должны быть видны при её открытии. */
    public void useDockHeader() {
        toggleBtn.setVisible(false);
        setExpanded(true);
    }

    public void setExpanded(boolean expanded) {
        if (!expanded && !toggleBtn.isVisible()) return;
        body.setVisible(expanded);
        toggleBtn.setText((expanded ? "▾ " : "▸ ") + UiText.get("sceneMediaUi", "timeline.title"));
        revalidate();
        repaint();
    }

    public boolean isExpanded() {
        return body.isVisible();
    }

    public double getTimeSec() {
        return timeSec;
    }

    private double duration() {
        Scene s = model.getCurrentScene();
        return s != null ? s.getTimelineDurationSec() : 30;
    }

    public void setTime(double t) {
        timeSec = Math.max(0, Math.min(duration(), t));
        timeLabel.setText(format(timeSec) + " / " + format(duration()));
        lanes.repaintPlayhead();
        onTime.accept(timeSec);
    }

    private static String format(double s) {
        return String.format("%02d:%04.1f", (int) (s / 60), s % 60).replace(',', '.');
    }

    public void setPlaying(boolean play) {
        playing = play;
        playBtn.setText(play ? UiText.get("sceneMediaUi", "timeline.pause") : UiText.get("sceneMediaUi", "timeline.play"));
        if (play) {
            if (timeSec >= duration()) {
                timeSec = 0;
            }
            lastNanos = System.nanoTime();
            clock.start();
        } else {
            clock.stop();
        }
    }

    private void tick() {
        long now = System.nanoTime();
        double dt = (now - lastNanos) / 1e9;
        lastNanos = now;
        double t = timeSec + dt;
        double dur = duration();
        if (t >= dur) {
            if (loopCheck.isSelected()) {
                t = t % dur;
            } else {
                setTime(dur);
                setPlaying(false);
                return;
            }
        }
        setTime(t);
    }

    /** Перечитать сцену: длина таймлайна, дорожки, высота панели. */
    public void refresh() {
        syncing = true;
        try {
            durationSpin.setValue(duration());
        } finally {
            syncing = false;
        }
        int rows = Math.max(1, model.contentLayers().size());
        int h = RULER_H + Math.min(rows, MAX_VISIBLE_ROWS) * ROW_H + 4;
        scroll.setPreferredSize(new Dimension(100, h));
        timeLabel.setText(format(timeSec) + " / " + format(duration()));
        revalidate();
        lanes.repaint();
    }

    private ContentLayer selectedLayer() {
        for (ContentLayer l : model.contentLayers()) {
            if (l.getId().equals(selectedLayerId)) {
                return l;
            }
        }
        return null;
    }

    private void openProperties() {
        Window owner = SwingUtilities.getWindowAncestor(this);
        if (propsDialog == null) {
            propsPanel = new ContentLayersPanel(model, preferredCanvas, settings);
            propsDialog = new JDialog(owner, UiText.get("sceneMediaUi", "timeline.layerProperties"), java.awt.Dialog.ModalityType.MODELESS);
            propsDialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
            JScrollPane sp = new JScrollPane(propsPanel, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                    JScrollPane.HORIZONTAL_SCROLLBAR_NEVER); // содержимое подстраивается под ширину окна, не наоборот
            propsDialog.getContentPane().add(sp, BorderLayout.CENTER);
            propsDialog.setSize(400, 800);
            propsDialog.setLocationRelativeTo(owner);
        }
        propsPanel.refresh();
        propsPanel.selectLayer(selectedLayer());
        propsDialog.setVisible(true);
        propsDialog.toFront();
    }

    // ---- дорожки ----

    private final class Lanes extends JComponent {
        private static final int NONE = 0;
        private static final int SCRUB = 1;
        private static final int MOVE = 2;
        private static final int RIGHT = 3;
        private static final int LEFT = 4;

        private int mode;
        private ContentLayer dragLayer;
        private double s0;
        private double d0;
        private double rawDur0;
        private double t0;
        private double pressTime;
        private boolean moved;
        private int pressX;

        Lanes() {
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    press(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    drag(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    release(e);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    setCursor(java.awt.Cursor.getPredefinedCursor(cursorFor(e.getX(), e.getY())));
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        private int lastPlayheadX = -1;

        /** Перерисовывает только узкую полосу вокруг старого и нового положения плейхеда (а не весь таймлайн). */
        void repaintPlayhead() {
            int nx = xOf(timeSec);
            if (lastPlayheadX >= 0) {
                repaint(lastPlayheadX - 8, 0, 16, getHeight());
            }
            repaint(nx - 8, 0, 16, getHeight());
            lastPlayheadX = nx;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(400, RULER_H + Math.max(1, model.contentLayers().size()) * ROW_H);
        }

        private double pps() {
            return Math.max(1, getWidth() - HEADER_W - 10) / duration();
        }

        private double timeAt(int x) {
            return (x - HEADER_W) / pps();
        }

        private int xOf(double t) {
            return HEADER_W + (int) Math.round(t * pps());
        }

        /** Слои сверху вниз (верхний слой списка — первая дорожка). */
        private List<ContentLayer> rows() {
            List<ContentLayer> r = new ArrayList<>(model.contentLayers());
            java.util.Collections.reverse(r);
            return r;
        }

        private int rowAt(int y) {
            return y < RULER_H ? -1 : (y - RULER_H) / ROW_H;
        }

        private double effectiveDuration(ContentLayer l) {
            return l.getDurationSec() > 0 ? l.getDurationSec() : Math.max(0.1, duration() - l.getStartSec());
        }

        private int cursorFor(int x, int y) {
            ContentLayer l = layerAtRow(y);
            if (l != null && x > HEADER_W) {
                int x0 = xOf(l.getStartSec());
                int x1 = xOf(l.getStartSec() + effectiveDuration(l));
                if (Math.abs(x - x0) <= EDGE || Math.abs(x - x1) <= EDGE) {
                    return java.awt.Cursor.E_RESIZE_CURSOR;
                }
                if (x > x0 && x < x1) {
                    return java.awt.Cursor.MOVE_CURSOR;
                }
            }
            return java.awt.Cursor.DEFAULT_CURSOR;
        }

        private ContentLayer layerAtRow(int y) {
            int row = rowAt(y);
            List<ContentLayer> r = rows();
            return row >= 0 && row < r.size() ? r.get(row) : null;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            g.setColor(Palette.BG);
            g.fillRect(0, 0, w, getHeight());
            g.setFont(getFont().deriveFont(11f));
            FontMetrics fm = g.getFontMetrics();
            // линейка
            g.setColor(Palette.MUTED);
            double dur = duration();
            double step = 1;
            for (double c : new double[]{1, 2, 5, 10, 15, 30}) {
                step = c;
                if (c * pps() >= 48) {
                    break;
                }
            }
            for (double t = 0; t <= dur + 1e-9; t += step) {
                int x = xOf(t);
                g.drawLine(x, RULER_H - 8, x, RULER_H);
                g.drawString(UiText.get("sceneMediaUi", "timeline.tick", (int) t), x + 3, RULER_H - 9);
            }
            g.drawLine(HEADER_W, RULER_H, w, RULER_H);
            // дорожки
            List<ContentLayer> rows = rows();
            if (rows.isEmpty()) {
                g.setColor(Palette.MUTED);
                g.drawString(UiText.get("sceneMediaUi", "timeline.empty"), HEADER_W + 12, RULER_H + 20);
            }
            for (int i = 0; i < rows.size(); i++) {
                ContentLayer l = rows.get(i);
                int y = RULER_H + i * ROW_H;
                boolean sel = l.getId().equals(selectedLayerId);
                g.setColor(sel ? new Color(255, 255, 255, 18) : new Color(0, 0, 0, i % 2 == 0 ? 0 : 25));
                g.fillRect(0, y, w, ROW_H);
                g.setColor(Palette.BORDER);
                g.drawLine(0, y + ROW_H - 1, w, y + ROW_H - 1);
                // заголовок дорожки
                g.setFont(getFont().deriveFont(Font.BOLD, 12f));
                g.setColor(l.isVisible() ? Color.WHITE : Palette.MUTED);
                String name = l.getName().isBlank() ? UiText.get("sceneMediaUi", "timeline.layer") : l.getName();
                g.drawString(clip(name, g.getFontMetrics(), HEADER_W - 40), 8, y + 14);
                g.setFont(getFont().deriveFont(10f));
                g.setColor(Palette.MUTED);
                g.drawString(clip(sub(l), g.getFontMetrics(), HEADER_W - 40) + "  ·  " + l.getOpacity() + "%", 8, y + 27);
                g.setFont(getFont().deriveFont(14f));
                g.setColor(l.isVisible() ? Palette.ACCENT : Palette.MUTED);
                g.drawString(l.isVisible() ? "●" : "○", HEADER_W - 22, y + 20);
                // клип
                int x0 = xOf(l.getStartSec());
                int x1 = Math.min(w - 4, xOf(l.getStartSec() + effectiveDuration(l)));
                Color c = switch (l.getProjection()) {
                    case CANVAS -> new Color(0x185FA5);
                    case MASK -> new Color(0x0F6E56);
                    case MAPPING -> new Color(0x854F0B);
                };
                g.setColor(l.isVisible() ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), 90));
                g.fillRoundRect(x0, y + 4, Math.max(4, x1 - x0), ROW_H - 9, 6, 6);
                g.setColor(sel ? Color.WHITE : new Color(255, 255, 255, 70));
                g.setStroke(new BasicStroke(sel ? 2f : 1f));
                g.drawRoundRect(x0, y + 4, Math.max(4, x1 - x0), ROW_H - 9, 6, 6);
                g.setStroke(new BasicStroke(1f));
                g.setFont(getFont().deriveFont(11f));
                g.setColor(Color.WHITE);
                // на клипе — имя файла, который лежит в слое (название слоя остаётся в заголовке дорожки)
                String fileName = l.getSourcePath().isBlank() ? name : new java.io.File(l.getSourcePath()).getName();
                g.drawString(clip(fileName, g.getFontMetrics(), Math.max(10, x1 - x0 - 12)), x0 + 6, y + ROW_H / 2 + 4);
            }
            // указатель
            int px = xOf(timeSec);
            g.setColor(new Color(0xE2, 0x4B, 0x4A));
            g.setStroke(new BasicStroke(2f));
            g.drawLine(px, 0, px, getHeight());
            g.fillPolygon(new int[]{px - 5, px + 5, px}, new int[]{0, 0, 8}, 3);
            g.setColor(Palette.BORDER);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(HEADER_W, 0, HEADER_W, getHeight());
            g.dispose();
        }

        private String sub(ContentLayer l) {
            Scene s = model.getCurrentScene();
            return switch (l.getProjection()) {
                case MASK -> UiText.get("sceneMediaUi", "timeline.byMask");
                case MAPPING -> {
                    var m = s != null ? s.contentMappingById(l.getMappingId()) : null;
                    yield m != null ? UiText.get("sceneMediaUi", "timeline.mappingName", m.getName()) : UiText.get("sceneMediaUi", "timeline.noMapping");
                }
                case CANVAS -> {
                    if (s != null) {
                        for (ContentCanvas c : s.getCanvases()) {
                            if (c.getId().equals(l.getCanvasId())) {
                                yield UiText.get("sceneMediaUi", "timeline.canvasName", c.getName());
                            }
                        }
                    }
                    yield UiText.get("sceneMediaUi", "timeline.noCanvas");
                }
            };
        }

        private String clip(String s, FontMetrics fm, int maxW) {
            if (fm.stringWidth(s) <= maxW) {
                return s;
            }
            String t = s;
            while (t.length() > 1 && fm.stringWidth(t + "…") > maxW) {
                t = t.substring(0, t.length() - 1);
            }
            return t + "…";
        }

        private void press(MouseEvent e) {
            requestFocusInWindow();
            mode = NONE;
            moved = false;
            pressX = e.getX();
            ContentLayer l = layerAtRow(e.getY());
            if (SwingUtilities.isRightMouseButton(e)) {
                if (l != null) {
                    selectedLayerId = l.getId();
                    repaint();
                    popup(e, l);
                }
                return;
            }
            if (e.getY() < RULER_H && e.getX() > HEADER_W) {
                mode = SCRUB;
                setTime(timeAt(e.getX()));
                return;
            }
            if (l == null) {
                if (e.getX() > HEADER_W) {
                    mode = SCRUB;
                    setTime(timeAt(e.getX()));
                }
                return;
            }
            selectedLayerId = l.getId();
            if (e.getClickCount() == 2) {
                openProperties();
                return;
            }
            if (e.getX() <= HEADER_W) {
                if (e.getX() >= HEADER_W - 30) {
                    model.updateContentLayer(l, UiText.get("sceneMediaUi", "timeline.visibility"), () -> l.setVisible(!l.isVisible()));
                }
                repaint();
                return;
            }
            int x0 = xOf(l.getStartSec());
            int x1 = xOf(l.getStartSec() + effectiveDuration(l));
            dragLayer = l;
            s0 = l.getStartSec();
            d0 = effectiveDuration(l);
            rawDur0 = l.getDurationSec();
            t0 = l.getTrimInSec();
            pressTime = timeAt(e.getX());
            if (Math.abs(e.getX() - x1) <= EDGE) {
                mode = RIGHT;
            } else if (Math.abs(e.getX() - x0) <= EDGE) {
                mode = LEFT;
            } else if (e.getX() > x0 && e.getX() < x1) {
                mode = MOVE;
            } else {
                mode = SCRUB;
                dragLayer = null;
                setTime(timeAt(e.getX()));
            }
            repaint();
        }

        private void drag(MouseEvent e) {
            if (mode == SCRUB) {
                setTime(timeAt(e.getX()));
                return;
            }
            if (dragLayer == null || mode == NONE) {
                return;
            }
            if (!moved && Math.abs(e.getX() - pressX) < 3) {
                return;
            }
            moved = true;
            double dt = timeAt(e.getX()) - pressTime;
            if (!e.isAltDown()) {
                dt = Math.round(dt * 10) / 10.0; // шаг 0,1 с, Alt — без привязки
            }
            switch (mode) {
                case MOVE -> dragLayer.setStartSec(Math.max(0, s0 + dt));
                case RIGHT -> dragLayer.setDurationSec(Math.max(0.1, d0 + dt));
                case LEFT -> {
                    double ns = Math.max(Math.max(0, s0 - t0), Math.min(s0 + d0 - 0.1, s0 + dt));
                    dragLayer.setStartSec(ns);
                    dragLayer.setTrimInSec(t0 + (ns - s0));
                    dragLayer.setDurationSec(d0 - (ns - s0));
                }
                default -> {
                }
            }
            repaint();
            onTime.accept(timeSec);
        }

        private void release(MouseEvent e) {
            if (dragLayer != null && moved) {
                ContentLayer l = dragLayer;
                double fs = l.getStartSec();
                double fd = l.getDurationSec();
                double ft = l.getTrimInSec();
                l.setStartSec(s0);
                l.setTrimInSec(t0);
                l.setDurationSec(rawDur0); // вернуть исходное, чтобы запись отмены снялась с прежнего состояния
                model.updateContentLayer(l, mode == MOVE ? UiText.get("sceneMediaUi", "timeline.move") : UiText.get("sceneMediaUi", "timeline.resize"), () -> {
                    l.setStartSec(fs);
                    l.setDurationSec(fd);
                    l.setTrimInSec(ft);
                });
            }
            dragLayer = null;
            mode = NONE;
        }

        private void popup(MouseEvent e, ContentLayer l) {
            JPopupMenu m = new JPopupMenu();
            addItem(m, UiText.get("sceneMediaUi", "timeline.propertiesMenu"), TimelinePanel.this::openProperties);
            addItem(m, l.isVisible() ? UiText.get("sceneMediaUi", "timeline.hide") : UiText.get("sceneMediaUi", "timeline.show"),
                    () -> model.updateContentLayer(l, UiText.get("sceneMediaUi", "timeline.visibility"), () -> l.setVisible(!l.isVisible())));
            addItem(m, UiText.get("sceneMediaUi", "timeline.duplicate"), () -> selectedLayerId = model.duplicateContentLayer(l).getId());
            addItem(m, UiText.get("sceneMediaUi", "timeline.raise"), () -> model.moveContentLayer(l, 1));
            addItem(m, UiText.get("sceneMediaUi", "timeline.lower"), () -> model.moveContentLayer(l, -1));
            m.addSeparator();
            addItem(m, UiText.get("sceneMediaUi", "timeline.delete"), () -> model.deleteContentLayer(l));
            m.show(this, e.getX(), e.getY());
        }

        private void addItem(JPopupMenu m, String text, Runnable r) {
            JMenuItem it = new JMenuItem(text);
            it.addActionListener(e -> r.run());
            m.add(it);
        }
    }
}
