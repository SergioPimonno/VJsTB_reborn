package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.tz.TzPdfWriter;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;

/** PDF pages with selection and gesture overlays. A gesture changes the template once, on release. */
final class TzPreviewCanvas extends JComponent implements Scrollable {
    record Gesture(TzPdfWriter.Hit hit, double dx, double dy, boolean resize) { }
    private TzPdfWriter.Preview document = new TzPdfWriter.Preview(List.of(), List.of());
    private String block = "", key = "";
    private Point press, pointer;
    private TzPdfWriter.Hit grabbed;
    private boolean resizing, editable = true;
    Consumer<TzPdfWriter.Hit> selection = h -> { };
    Consumer<Gesture> commit = g -> { };
    TzPreviewCanvas() {
        setName("tz.preview"); setFocusable(true);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                requestFocusInWindow();
                TzPdfWriter.Hit selected = selectedHit(e.getPoint());
                boolean handle = selected != null && handle(rect(selected)).contains(e.getPoint());
                TzPdfWriter.Hit hit = handle ? selected : hitAt(e.getPoint());
                if (hit == null) return;
                select(hit.blockId(), hit.imageKey(), false); selection.accept(hit);
                if (!editable) return;
                grabbed = hit; press = pointer = e.getPoint(); resizing = handle;
            }
            @Override public void mouseDragged(MouseEvent e) { if (grabbed != null) { pointer = e.getPoint(); repaint(); } }
            @Override public void mouseReleased(MouseEvent e) {
                if (grabbed == null) return;
                Gesture gesture = new Gesture(grabbed, (e.getX() - press.x) / scale(), (e.getY() - press.y) / scale(), resizing);
                grabbed = null; press = pointer = null; repaint();
                if (Math.abs(gesture.dx()) + Math.abs(gesture.dy()) > 2) commit.accept(gesture);
            }
            @Override public void mouseMoved(MouseEvent e) {
                TzPdfWriter.Hit h = selectedHit(e.getPoint());
                setCursor(Cursor.getPredefinedCursor(editable && h != null && handle(rect(h)).contains(e.getPoint())
                        ? Cursor.SE_RESIZE_CURSOR : hitAt(e.getPoint()) != null ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
            }
        };
        addMouseListener(mouse); addMouseMotionListener(mouse);
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
        getActionMap().put("cancel", new AbstractAction() { public void actionPerformed(ActionEvent e) { grabbed = null; repaint(); } });
    }
    void setDocument(TzPdfWriter.Preview value) { document = value; revalidate(); repaint(); }
    void setEditable(boolean value) { editable = value; }
    TzPdfWriter.Preview document() { return document; }
    void select(String blockId, String imageKey, boolean scroll) {
        block = blockId == null ? "" : blockId; key = imageKey == null ? "" : imageKey;
        repaint();
        if (scroll) for (var h : document.hits()) if (matches(h)) {
            Rectangle r = rect(h); r.height = Math.min(r.height, Math.max(50, getVisibleRect().height - 24));
            r.grow(10, 10); scrollRectToVisible(r); break;
        }
    }
    private boolean matches(TzPdfWriter.Hit h) { return block.equals(h.blockId()) && key.equals(h.imageKey()); }
    private double scale() { return Math.min(1.5, Math.max(.25, (getWidth() - 32) / 595.276)); }
    private int pageTop(int page) { return 16 + (int) Math.round(page * (841.89 * scale() + 20)); }
    Rectangle rect(TzPdfWriter.Hit h) {
        double s = scale();
        return new Rectangle(16 + (int) Math.round(h.x() * s), pageTop(h.page()) + (int) Math.round(h.y() * s),
                Math.max(1, (int) Math.round(h.width() * s)), Math.max(1, (int) Math.round(h.height() * s)));
    }
    private Rectangle handle(Rectangle r) { return new Rectangle(r.x + r.width - 6, r.y + r.height - 6, 12, 12); }
    private TzPdfWriter.Hit selectedHit(Point p) {
        for (var h : document.hits()) if (matches(h) && (rect(h).contains(p) || handle(rect(h)).contains(p))) return h;
        return null;
    }
    private TzPdfWriter.Hit hitAt(Point p) {
        // Image hits are recorded before their containing block.
        for (var h : document.hits()) if (rect(h).contains(p)) return h;
        return null;
    }
    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(UIManager.getColor("Panel.background")); g.fillRect(0, 0, getWidth(), getHeight());
            double s = scale();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            for (int i = 0; i < document.pages().size(); i++) {
                int y = pageTop(i), h = (int) Math.round(841.89 * s);
                if (g.getClipBounds() == null || g.getClipBounds().intersects(0, y, getWidth(), h))
                    g.drawImage(document.pages().get(i), 16, y, (int) Math.round(595.276 * s), h, null);
            }
            Color accent = UIManager.getColor("Component.focusColor");
            if (accent == null) accent = UIManager.getColor("List.selectionBackground");
            g.setColor(accent); g.setStroke(new BasicStroke(2));
            for (var hit : document.hits()) if (matches(hit)) { Rectangle r = rect(hit); g.draw(r); if (editable) g.fill(handle(r)); }
            if (grabbed != null && pointer != null) {
                Rectangle r = rect(grabbed); int dx = pointer.x - press.x, dy = pointer.y - press.y;
                if (resizing) { r.width = Math.max(10, r.width + dx); r.height = Math.max(10, r.height + dy); }
                else r.translate(dx, dy);
                g.setStroke(new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{6, 4}, 0)); g.draw(r);
            }
        } finally { g.dispose(); }
    }
    @Override public Dimension getPreferredSize() { return new Dimension(650, Math.max(200, pageTop(document.pages().size()))); }
    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(650, 600); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(24, r.height - 24); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
