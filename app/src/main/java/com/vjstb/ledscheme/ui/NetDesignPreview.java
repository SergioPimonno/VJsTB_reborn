package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.net.NetEdit;
import com.vjstb.ledscheme.net.NetNode;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Draws a network off screen with {@link NetDesignHost} and reports where every node ended up. The designer shows the
 * picture and uses the boxes to select a node by a click and to outline the selected one. The picture is made by the
 * same {@link NetView} that builds the real window, so spacing, stretching and styles are the real ones.
 */
final class NetDesignPreview {
    /** Where a node is in the picture: its path from the root and its bounds in pixels. */
    record Box(List<Integer> path, int x, int y, int w, int h) {}

    record Result(BufferedImage image, List<Box> boxes) {}

    private NetDesignPreview() {}

    static Result render(NetNode root, Map<String, String> palette, int width, int height, String stage) throws Exception {
        var result = new Result[1];
        var failure = new Throwable[1];
        Runnable work = () -> {
            try {
                result[0] = draw(root, palette, width, height, stage);
            } catch (Throwable t) {
                failure[0] = t;
            }
        };
        if (SwingUtilities.isEventDispatchThread()) work.run();
        else SwingUtilities.invokeAndWait(work);
        if (failure[0] != null) throw new IllegalStateException(failure[0]);
        return result[0];
    }

    private static Result draw(NetNode root, Map<String, String> palette, int width, int height, String stage) {
        var runtime = new NetRuntime();
        NetDesignHost.seed(runtime, width, height, stage);
        var view = new NetView(runtime, new NetDesignHost(), palette);
        JComponent content = view.root(root);
        JPanel host = new JPanel(new BorderLayout());
        host.setBackground(palette.get("background") == null ? Color.DARK_GRAY : Color.decode(palette.get("background")));
        host.add(content);
        host.setBounds(0, 0, width, height);
        layout(host);
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        host.paint(g);
        g.dispose();
        var boxes = new ArrayList<Box>();
        collect(root, List.of(), view, host, boxes);
        return new Result(image, boxes);
    }

    /** Components that are not on screen are not laid out by Swing on their own: do it top-down by hand. */
    private static void layout(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) if (child instanceof Container k) layout(k);
    }

    private static void collect(NetNode n, List<Integer> path, NetView view, Container host, List<Box> out) {
        Component c = view.componentOf(n);
        if (c != null && c.getParent() != null) {
            Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), host);
            out.add(new Box(path, r.x, r.y, r.width, r.height));
        }
        for (int i = 0; i < n.children().size(); i++) {
            var next = new ArrayList<>(path);
            next.add(i);
            collect(n.children().get(i), next, view, host, out);
        }
    }

    /** The box of the node at {@code path}, or {@code null}. */
    static Box boxAt(Result r, List<Integer> path) {
        for (Box b : r.boxes()) if (b.path().equals(path)) return b;
        return null;
    }

    /** Deepest box under a point: what a click in the picture selects. */
    static Box hit(Result r, int x, int y) {
        Box best = null;
        for (Box b : r.boxes()) {
            if (x >= b.x() && y >= b.y() && x < b.x() + b.w() && y < b.y() + b.h()
                    && (best == null || b.path().size() >= best.path().size())) best = b;
        }
        return best;
    }

    static NetNode node(NetNode root, List<Integer> path) {
        return NetEdit.get(root, path);
    }
}
