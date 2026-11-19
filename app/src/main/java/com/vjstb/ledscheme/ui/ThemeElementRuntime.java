package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.VisualTheme.ElementPlacement;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Area;
import java.beans.PropertyChangeListener;
import java.beans.PropertyVetoException;
import java.beans.VetoableChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.JLayeredPane;
import javax.swing.JViewport;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;

/**
 * Places the actual controls without taking them out of their stage, focus traversal cycle,
 * ButtonGroup, viewport or application lookup tree. Swing clips children to their parents,
 * so a transparent component below popups paints the overflow and delivers pointer events to
 * the original controls. Their real screen coordinates also work for popup menus and drag gestures.
 */
public final class ThemeElementRuntime {
    private static final Object INSTALLATION = new Object();
    private static final String BOUNDS = ThemeElementCatalog.ELEMENT_BOUNDS;
    private static final String HIDDEN = ThemeElementCatalog.ELEMENT_HIDDEN;

    private ThemeElementRuntime() {}

    /** Editor baseline in main-content coordinates, including native slots of any moved ancestors. */
    static Rectangle nativeBounds(JFrame frame, Component component) {
        Container content = frame.getContentPane();
        if (component == content) return new Rectangle(0, 0, content.getWidth(), content.getHeight());
        if (!(frame.getRootPane().getClientProperty(INSTALLATION) instanceof Surface s))
            return SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), content);
        Rectangle result = new Rectangle(s.slotOf(component));
        for (Component c = component.getParent(); c != null && c != content; c = c.getParent()) {
            Rectangle local = s.slotOf(c);
            result.translate(local.x, local.y);
        }
        return result;
    }

    public static void install(JFrame frame, Map<String, ElementPlacement> elements) {
        Map<String, ElementPlacement> placements = elements == null ? Map.of() : Map.copyOf(elements);
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(() -> install(frame, placements));
            return;
        }
        var root = frame.getRootPane();
        if (root.getClientProperty(INSTALLATION) instanceof Surface previous) {
            if (previous.placements.equals(placements)) return;
            previous.close();
            root.putClientProperty(INSTALLATION, null);
        }
        if (placements.isEmpty()) return;
        Surface surface = new Surface(frame, placements);
        root.putClientProperty(INSTALLATION, surface);
        frame.getLayeredPane().add(surface, JLayeredPane.DEFAULT_LAYER);
        surface.refresh();
    }

    static Rectangle anchored(Rectangle panel, com.vjstb.ledscheme.theme.VisualTheme.Anchor a) {
        int x = edge(panel.width, a.x()), y = edge(panel.height, a.y());
        return new Rectangle(panel.x+x, panel.y+y, Math.max(1,edge(panel.width,a.x()+a.w())-x),
                Math.max(1,edge(panel.height,a.y()+a.h())-y));
    }

    private static final class Target {
        final JComponent control;
        final Container owner;
        final ElementPlacement placement;
        Rectangle slot;
        Rectangle applied;
        Rectangle destination;
        boolean anchorMissing;
        // Content coordinates that native Swing (or an already projected parent) did not paint.
        Area overflow = new Area();

        Target(JComponent control, ElementPlacement placement) {
            this.control = control;
            this.owner = control.getParent();
            this.placement = placement;
            slot = control.getBounds();
        }

        // A native layout/scene refresh gets first say on the original slot. Remember its latest
        // size and position so scrolling can gate the presentation and removal can restore it.
        void rememberSlot() {
            Rectangle current = control.getBounds();
            if (!current.equals(applied)) slot = current;
        }

        void place(Rectangle bounds) {
            applied = bounds;
            if (bounds.equals(control.getBounds())) return;
            control.setBounds(bounds);
            control.validate();
        }

        void restore() {
            control.putClientProperty(BOUNDS, null);
            control.putClientProperty(HIDDEN, null);
            if (control.getParent() == owner && control.getBounds().equals(applied)) place(slot);
        }
    }

    private static int edge(int extent, int basisPoints) {
        return (int) Math.round((double) extent * basisPoints / ElementPlacement.SCALE);
    }

    /** Swing discards dirty regions beyond a native parent's clip. Mirror those requests before
     * clipping, in addition to the ordinary Swing repaint. Share the hook among themed frames. */
    private static final class DirtyRegions extends RepaintManager {
        private final RepaintManager previous;
        private int users;

        private DirtyRegions(RepaintManager previous) {
            this.previous = previous;
            setDoubleBufferingEnabled(previous.isDoubleBufferingEnabled());
            setDoubleBufferMaximumSize(previous.getDoubleBufferMaximumSize());
        }

        static DirtyRegions attach(Surface s) {
            RepaintManager current = currentManager(s);
            DirtyRegions bridge;
            if (current instanceof DirtyRegions existing) bridge = existing;
            else if (current.getClass() == RepaintManager.class) {
                bridge = new DirtyRegions(current);
                setCurrentManager(bridge);
            } else return null; // The host owns a custom paint pipeline.
            bridge.users++;
            return bridge;
        }

        void detach(Surface s) {
            if (--users == 0 && currentManager(s) == this) setCurrentManager(previous);
        }

        @Override public void addDirtyRegion(JComponent source, int x, int y, int w, int h) {
            if (w > 0 && h > 0 && !(source instanceof Surface)) {
                var root = SwingUtilities.getRootPane(source);
                if (root != null && root.getClientProperty(INSTALLATION) instanceof Surface s) {
                    if (EventQueue.isDispatchThread()) s.dirty(source, x, y, w, h);
                    else EventQueue.invokeLater(() -> s.dirty(source, x, y, w, h));
                }
            }
            super.addDirtyRegion(source, x, y, w, h);
        }
    }

    private static final class Surface extends JComponent implements AWTEventListener {
        private final JFrame frame;
        private final Map<String, ElementPlacement> placements;
        private final Map<JComponent, Target> targets = new IdentityHashMap<>();
        // Ancestors paint first. The reverse order is also the hit-test order.
        private List<Target> order = List.of();
        private boolean pending;
        private boolean closed;
        private DirtyRegions dirtyRegions;
        private final Set<JComponent> observed = Collections.newSetFromMap(new IdentityHashMap<>());
        private final PropertyChangeListener propertyChange = e -> nativeChange((JComponent) e.getSource());
        private final ChangeListener buttonChange = e -> nativeChange((JComponent) e.getSource());
        private Component hover;
        private Component pressed;
        private Component clicked;

        private final VetoableChangeListener focusGate = e -> {
            if (e.getNewValue() instanceof Component next && themeHidden(next))
                throw new PropertyVetoException("Hidden theme element", e);
        };

        Surface(JFrame frame, Map<String, ElementPlacement> placements) {
            this.frame = frame;
            this.placements = placements;
            putClientProperty("ave.theme.overlay", true);
            setFocusable(false);
            enableEvents(AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK
                    | AWTEvent.MOUSE_WHEEL_EVENT_MASK);
        }

        @Override public void addNotify() {
            super.addNotify();
            Toolkit.getDefaultToolkit().addAWTEventListener(this,
                    AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addVetoableChangeListener("focusOwner", focusGate);
            dirtyRegions = DirtyRegions.attach(this);
            schedule();
        }

        @Override public void removeNotify() {
            observe(Set.of());
            if (dirtyRegions != null) dirtyRegions.detach(this);
            dirtyRegions = null;
            Toolkit.getDefaultToolkit().removeAWTEventListener(this);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeVetoableChangeListener("focusOwner", focusGate);
            super.removeNotify();
        }

        void close() {
            closed = true;
            for (Target target : order) target.restore();
            frame.getLayeredPane().remove(this);
            frame.getContentPane().revalidate();
            frame.repaint();
        }

        private Rectangle slotOf(Component c) {
            Target t = targets.get(c);
            return t == null ? c.getBounds() : t.slot;
        }

        @Override public void eventDispatched(AWTEvent e) {
            if (!(e instanceof ComponentEvent event)) return;
            Component source = event.getComponent();
            if (source != frame && !SwingUtilities.isDescendingFrom(source, frame.getContentPane())) return;
            Target changed = targets.get(source);
            if (!(event instanceof ContainerEvent) && changed != null
                    && (e.getID() == ComponentEvent.COMPONENT_MOVED || e.getID() == ComponentEvent.COMPONENT_RESIZED)
                    && source.getBounds().equals(changed.applied)) return;
            schedule();
        }

        private void schedule() {
            if (pending || closed) return;
            pending = true;
            EventQueue.invokeLater(() -> {
                pending = false;
                if (!closed && isDisplayable()) refresh();
            });
        }

        private void dirty(JComponent source, int x, int y, int w, int h) {
            if (closed || !isShowing()) return;
            for (Target t : order) {
                if (t.overflow.isEmpty()) continue;
                if (SwingUtilities.isDescendingFrom(source, t.control)) {
                    Rectangle r = SwingUtilities.convertRectangle(source, new Rectangle(x, y, w, h), this);
                    r = r.intersection(t.destination);
                    if (t.overflow.intersects(r)) repaint(r);
                } else if (SwingUtilities.isDescendingFrom(source, frame.getContentPane())
                        && SwingUtilities.isDescendingFrom(t.control, source)) {
                    // Some panels update several children and repaint the original row once.
                    Rectangle slot = SwingUtilities.convertRectangle(t.owner, t.slot, source);
                    if (slot.intersects(x, y, w, h)) repaint(t.overflow.getBounds());
                }
            }
        }

        // A custom RepaintManager must retain its identity and policy. For that case subscribe
        // to native component/button state changes in the projected subtrees, with no polling.
        private void nativeChange(JComponent source) {
            if (EventQueue.isDispatchThread()) dirty(source, 0, 0, source.getWidth(), source.getHeight());
            else EventQueue.invokeLater(() -> nativeChange(source));
        }

        private void observe(Set<JComponent> next) {
            for (JComponent c : new ArrayList<>(observed)) {
                if (next.contains(c)) continue;
                c.removePropertyChangeListener(propertyChange);
                if (c instanceof AbstractButton b) b.removeChangeListener(buttonChange);
                observed.remove(c);
            }
            for (JComponent c : next) {
                if (!observed.add(c)) continue;
                c.addPropertyChangeListener(propertyChange);
                if (c instanceof AbstractButton b) b.addChangeListener(buttonChange);
            }
        }

        private static void collect(JComponent c, Set<JComponent> set) {
            if (!set.add(c)) return;
            for (Component child : c.getComponents()) if (child instanceof JComponent j) collect(j, set);
        }

        void refresh() {
            Container content = frame.getContentPane();
            Map<Target, Area> previouslyPainted = new IdentityHashMap<>();
            for (Target t : order) if (!t.overflow.isEmpty()) previouslyPainted.put(t, t.overflow);
            setBounds(SwingUtilities.convertRectangle(content.getParent(), content.getBounds(), getParent()));
            var next = new ArrayList<Target>();
            var retained = new IdentityHashMap<JComponent, Target>();
            var items = new ArrayList<>(ThemeElementCatalog.scan(frame));
            // Swing enumerates frontmost siblings first, but paints them last.
            Collections.reverse(items);
            items.sort(Comparator.comparingInt(ThemeElementCatalog.Item::depth));
            for (var item : items) {
                ElementPlacement placement = placements.get(item.id());
                JComponent control = item.component();
                if (placement == null || control == content) continue;
                // A viewport owns its view's x/y as the scroll position. Move the viewport
                // aperture and keep those coordinates and the underlying virtual canvas intact.
                if (control.getParent() instanceof JViewport viewport) control = viewport;
                Target target = targets.get(control);
                if (target == null || target.owner != control.getParent() || !target.placement.equals(placement)) {
                    if (target != null) target.restore();
                    target = new Target(control, placement);
                }
                retained.put(control, target);
                next.add(target);
            }
            for (Target old : order) {
                if (!retained.containsKey(old.control)) old.restore();
            }
            targets.clear();
            targets.putAll(retained);
            order = next;
            var panelIndex = new java.util.HashMap<String,JComponent>();
            for (var item : items) if (item.component() instanceof JPanel || item.component() instanceof JToolBar)
                panelIndex.put(item.id(),item.component());
            for (Target target : next) if (target.placement.anchor() == null) update(target, null);
            for (Target target : next) if (target.placement.anchor() != null)
                update(target, panelIndex.get(target.placement.anchor().panel()));
            List<Target> projected = new ArrayList<>();
            for (Target target : next) {
                target.overflow = presented(target) ? overflow(target, projected) : new Area();
                if (!target.overflow.isEmpty()) projected.add(target);
                Area old = previouslyPainted.remove(target);
                if (!target.overflow.equals(old)) {
                    if (old != null) repaint(old.getBounds());
                    if (!target.overflow.isEmpty()) repaint(target.overflow.getBounds());
                }
            }
            for (Area old : previouslyPainted.values()) repaint(old.getBounds());
            if (isDisplayable() && dirtyRegions == null) {
                Set<JComponent> components = Collections.newSetFromMap(new IdentityHashMap<>());
                for (Target t : projected) collect(t.control, components);
                observe(components);
            }
            Component focus = frame.getFocusOwner();
            if (focus != null && themeHidden(focus)) focus.transferFocus();
        }

        private void update(Target target, JComponent anchor) {
            target.rememberSlot();
            var p = target.placement;
            int left = edge(getWidth(), p.x());
            int top = edge(getHeight(), p.y());
            target.destination = new Rectangle(left, top, edge(getWidth(), p.x() + p.w()) - left,
                    edge(getHeight(), p.y() + p.h()) - top);
            if (anchor != null && target.control instanceof AbstractButton && anchor.isShowing())
                target.destination = anchored(SwingUtilities.convertRectangle(anchor.getParent(), anchor.getBounds(), this),
                        target.placement.anchor());
            target.anchorMissing = p.anchor() != null && target.control instanceof AbstractButton
                    && (anchor == null || !anchor.isShowing() || themeHidden(anchor));
            boolean hidden = p.hidden() || target.anchorMissing;
            boolean active = activeSlot(target);
            target.control.putClientProperty(BOUNDS, active ? new Rectangle(target.destination) : null);
            target.control.putClientProperty(HIDDEN, active && hidden ? Boolean.TRUE : null);
            if (!active) {
                target.place(new Rectangle(target.slot));
            } else if (hidden) {
                // CardLayout and tabs own the visible flag. Overwriting it can select the wrong
                // stage or resurrect an action the application just hid.
                // Keep a printable face for the editor's Restore preview. The negative slot
                // has no intersection with the owner, so Swing cannot paint or hit it there.
                target.place(new Rectangle(-target.slot.width, -target.slot.height, target.slot.width, target.slot.height));
            } else {
                target.place(SwingUtilities.convertRectangle(this, target.destination, target.owner));
            }
        }

        private boolean themeHidden(Component c) {
            for (; c != null && c != frame; c = c.getParent()) {
                Target t = targets.get(c);
                if (t != null && (t.placement.hidden() || t.anchorMissing)) return true;
            }
            return false;
        }

        // Use the logical slot for eligibility. Reading the moved bounds here would make an
        // offscreen action active, or make a button vanish as soon as it crosses its old panel.
        private boolean activeSlot(Target target) {
            if (!target.control.isVisible()) return false;
            Rectangle area = new Rectangle(target.slot);
            for (Container parent = target.owner; parent != null; parent = parent.getParent()) {
                if (!parent.isVisible() || area.isEmpty()) return false;
                area = area.intersection(new Rectangle(0, 0, parent.getWidth(), parent.getHeight()));
                if (area.isEmpty()) return false;
                if (parent == frame.getContentPane()) return true;
                Target ancestor = targets.get(parent);
                if (ancestor != null) {
                    if (ancestor.placement.hidden()) return false;
                    area = new Rectangle(ancestor.slot);
                } else area.translate(parent.getX(), parent.getY());
            }
            return false;
        }

        private boolean presented(Target target) {
            return target.destination != null && !target.placement.hidden() && !target.anchorMissing && activeSlot(target)
                    && target.control.getParent() == target.owner;
        }

        // Subtract pixels that Swing already painted. This matters for a translucent child
        // straddling the edge of a moved panel: drawing it twice creates a visible seam.
        private Area overflow(Target target, List<Target> projected) {
            Area nativePixels = new Area(target.destination);
            Component child = target.control;
            for (Container owner = child.getParent(); owner != null; owner = owner.getParent()) {
                Point origin = SwingUtilities.convertPoint(owner, 0, 0, this);
                Rectangle clip = new Rectangle(origin.x, origin.y, owner.getWidth(), owner.getHeight());
                nativePixels.intersect(new Area(clip));
                for (int i = owner.getComponentZOrder(child) - 1; i >= 0; i--) {
                    Component sibling = owner.getComponent(i);
                    Rectangle bounds = sibling.getBounds();
                    bounds.translate(origin.x, origin.y);
                    if (sibling.isVisible() && nativePixels.intersects(bounds)) nativePixels.subtract(new Area(bounds));
                }
                Target ancestor = targets.get(owner);
                if (nativePixels.isEmpty() || owner == frame.getContentPane()
                        || ancestor != null && !ancestor.overflow.isEmpty()) break;
                child = owner;
            }
            Area missing = new Area(target.destination);
            missing.subtract(nativePixels);
            for (Target earlier : projected) {
                if (!SwingUtilities.isDescendingFrom(target.control, earlier.control)
                        && earlier.overflow.intersects(target.destination)) {
                    Area overlap = new Area(target.destination);
                    overlap.intersect(earlier.overflow);
                    missing.add(overlap);
                }
            }
            return missing;
        }

        @Override protected void paintComponent(Graphics graphics) {
            for (Target target : order) {
                Rectangle r = target.destination;
                if (target.overflow.isEmpty() || !graphics.hitClip(r.x, r.y, r.width, r.height) || !presented(target)) continue;
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.clip(target.overflow);
                    g.translate(r.x, r.y);
                    target.control.paint(g);
                } finally {
                    g.dispose();
                }
            }
        }

        private Component hit(int x, int y) {
            for (int i = order.size() - 1; i >= 0; i--) {
                Target t = order.get(i);
                // Use one dispatcher for the entire face, including its native-painted portion.
                // A drag crossing the old clip must keep the same press/release recipient.
                if (t.overflow.isEmpty() || !t.destination.contains(x, y) || !presented(t)) continue;
                Component child = SwingUtilities.getDeepestComponentAt(t.control, x - t.destination.x, y - t.destination.y);
                if (child != null && !themeHidden(child)) return child;
            }
            return null;
        }

        @Override public boolean contains(int x, int y) {
            return hit(x, y) != null;
        }

        @Override protected void processMouseEvent(MouseEvent e) { route(e); }
        @Override protected void processMouseMotionEvent(MouseEvent e) { route(e); }
        @Override protected void processMouseWheelEvent(MouseWheelEvent e) { route(e); }

        // Swing's lightweight dispatcher sends drag/release to the pressed child, even outside
        // its bounds. Never retarget a release or click into a newly opened stage.
        private void route(MouseEvent e) {
            int id = e.getID();
            Component under = id == MouseEvent.MOUSE_EXITED ? null : hit(e.getX(), e.getY());
            // Swing skips renderer labels and passive children when delivering to a composite
            // widget's mouse handler. Keep the real source under its native action-owning ancestor.
            if (under != null && id != MouseEvent.MOUSE_WHEEL && under.isEnabled()) {
                for (Component c = under; c != null && c != frame; c = c.getParent()) {
                    if (c.getMouseListeners().length > 0 || c.getMouseMotionListeners().length > 0) {
                        under = c;
                        break;
                    }
                    if (targets.containsKey(c)) break;
                }
            }
            if (under != hover) {
                send(hover, e, MouseEvent.MOUSE_EXITED);
                hover = under;
                send(hover, e, MouseEvent.MOUSE_ENTERED);
            }
            switch (id) {
                case MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_EXITED -> { }
                case MouseEvent.MOUSE_PRESSED -> {
                    pressed = under;
                    clicked = null;
                    send(pressed, e, id);
                }
                case MouseEvent.MOUSE_DRAGGED -> send(pressed, e, id);
                case MouseEvent.MOUSE_RELEASED -> {
                    clicked = under == pressed ? pressed : null;
                    if (pressed instanceof AbstractButton button && (pressed != under || !pressed.isShowing()))
                        button.getModel().setArmed(false);
                    send(pressed, e, id);
                    if (pressed instanceof AbstractButton button && button.getModel().isPressed()) {
                        button.getModel().setArmed(false);
                        button.getModel().setPressed(false);
                    }
                    pressed = null;
                }
                case MouseEvent.MOUSE_CLICKED -> send(clicked == under ? under : null, e, id);
                default -> send(under, e, id);
            }
        }

        private void send(Component receiver, MouseEvent original, int id) {
            if (receiver == null || !receiver.isEnabled() || !receiver.isShowing() || themeHidden(receiver)) return;
            boolean crossing = id == MouseEvent.MOUSE_EXITED || id == MouseEvent.MOUSE_ENTERED;
            if (!crossing && !hasActiveTarget(receiver)) return;
            Point p = SwingUtilities.convertPoint(this, original.getPoint(), receiver);
            MouseEvent translated;
            if (original instanceof MouseWheelEvent wheel && id == MouseEvent.MOUSE_WHEEL) {
                translated = new MouseWheelEvent(receiver, id, wheel.getWhen(), wheel.getModifiersEx(),
                        p.x, p.y, wheel.getXOnScreen(), wheel.getYOnScreen(), wheel.getClickCount(),
                        wheel.isPopupTrigger(), wheel.getScrollType(), wheel.getScrollAmount(),
                        wheel.getWheelRotation(), wheel.getPreciseWheelRotation());
            } else {
                translated = new MouseEvent(receiver, id, original.getWhen(), original.getModifiersEx(),
                        p.x, p.y, original.getXOnScreen(), original.getYOnScreen(), crossing ? 0 : original.getClickCount(),
                        !crossing && original.isPopupTrigger(), crossing ? MouseEvent.NOBUTTON : original.getButton());
            }
            receiver.dispatchEvent(translated);
            if (dirtyRegions == null && receiver instanceof JComponent c)
                dirty(c, 0, 0, c.getWidth(), c.getHeight());
            if (translated.isConsumed()) original.consume();
        }

        private boolean hasActiveTarget(Component c) {
            for (; c != null && c != frame; c = c.getParent()) {
                Target t = targets.get(c);
                if (t != null) return presented(t);
            }
            return false;
        }
    }
}
