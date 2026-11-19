package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.AppPaths;
import com.vjstb.ledscheme.api.ApiActivity;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.*;

/** Optional multi-agent cursor layer. One shared coalescing timer, no input listeners or synthetic mouse events.
 * Canvas content is cached only while cursors are visible; normal repaint invalidates it. Exports bypass this layer.
 * The cache covers the visible viewport, not the potentially enormous world. API work never waits for animation. */
public final class AgentVisuals {
    private static final String BUNDLE = "agentVisuals";
    public enum Mode {
        ANIMATION, HIGHLIGHT, OFF;
        @Override public String toString() { return SettingsChoices.label(this); }
    }
    static final int MAX_VISIBLE = 6;
    private static final long FINISH_MS = 3500;
    private static final AgentVisuals INSTANCE = new AgentVisuals();
    private final Set<CanvasLayer> layers = Collections.newSetFromMap(new WeakHashMap<>());
    private final javax.swing.Timer timer = new javax.swing.Timer(33, e -> pulse());
    private final AtomicBoolean queued = new AtomicBoolean();
    private final Runnable activityChanged = this::requestPulse;
    private ExternalApi api;
    private Mode mode = Mode.ANIMATION;
    private List<Item> items = List.of();
    private AgentVisuals() { timer.setCoalesce(true); Modules.addChangeListener(this::requestPulse); }
    public static void attach(ExternalApi api) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> attach(api)); return; }
        if (INSTANCE.api != api) {
            if (INSTANCE.api != null) INSTANCE.api.runtime().activity().removeListener(INSTANCE.activityChanged);
            INSTANCE.api = api;
            INSTANCE.mode = readMode(configFile());
            api.runtime().activity().addListener(INSTANCE.activityChanged);
        }
        INSTANCE.pulse();
    }
    public static Mode mode() { return INSTANCE.mode; }
    /** Called only by the user's settings control. Separate file contains only the visualization mode. */
    public static void setMode(Mode value) throws IOException {
        Path file = configFile(); Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "visualizer-", ".tmp");
        try {
            Files.writeString(temporary, value.name());
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
        INSTANCE.mode = value; INSTANCE.pulse();
    }
    private static Path configFile() { return new java.io.File(AppPaths.dataDir(), "api/visualizer-mode.txt").toPath(); }
    static Mode readMode(Path path) {
        try { return Mode.valueOf(Files.readString(path).trim()); }
        catch (IOException | IllegalArgumentException e) { return Mode.ANIMATION; }
    }
    private void requestPulse() {
        if (queued.compareAndSet(false, true)) SwingUtilities.invokeLater(() -> { queued.set(false); pulse(); });
    }
    private boolean enabled() {
        return mode != Mode.OFF && api != null && api.isRunning()
                && Modules.isEnabled(Modules.EXTERNAL_API) && Modules.isEnabled(Modules.AGENT_VISUALIZER);
    }
    private void pulse() {
        items = enabled() ? visible(api.runtime().activity().snapshotForDisplay(UiText.get(BUNDLE, "agent.unnamed"))) : List.of();
        boolean showing = false;
        boolean canAnimate = false;
        synchronized (layers) {
            for (CanvasLayer layer : layers) {
                if (layer.owner.isShowing() && api != null && layer.model == api.runtime().model()) {
                    Window window = SwingUtilities.getWindowAncestor(layer.owner);
                    if (window instanceof Frame frame && (frame.getExtendedState() & Frame.ICONIFIED) != 0) { layer.clear(); continue; }
                    showing = true; canAnimate |= !layer.throttled; layer.overlayRepaint();
                } else layer.clear();
            }
        }
        if (showing && !items.isEmpty()) {
            timer.setDelay(mode == Mode.ANIMATION && canAnimate && items.stream().anyMatch(v -> v.animated() || v.ageMillis() < FINISH_MS) ? 33 : 500);
            if (!timer.isRunning()) timer.start();
        } else timer.stop();
    }
    record Item(String id, String name, String state, String detail, ApiActivity.Target target,
                Integer percent, long elapsedMillis, long ageMillis, boolean animated) { }
    static List<Item> visible(List<ApiActivity.Agent> agents) {
        List<Item> out = new ArrayList<>();
        for (ApiActivity.Agent agent : agents) {
            ApiActivity.Call call = agent.current();
            ApiActivity.Signal signal = agent.signal();
            if (call != null) {
                String state = switch (call.phase()) {
                    case "QUEUED" -> UiText.get(BUNDLE, "call.queued");
                    case "COMPUTING" -> UiText.get(BUNDLE, "call.computing");
                    default -> UiText.get(BUNDLE, "call.running");
                };
                String title = operationTitle(call);
                out.add(new Item(agent.id(), agent.name(), state, agent.activeCalls() > 1
                        ? UiText.get(BUNDLE, "call.more", title, agent.activeCalls() - 1) : title,
                        call.target(), null, call.elapsedMillis(), 0, true));
            } else if (agent.last() != null && agent.last().finishedAgoMillis() < FINISH_MS
                    && (signal == null || agent.last().finishedAgoMillis() < signal.ageMillis())) {
                call = agent.last();
                String state = call.status() < 400 ? UiText.get(BUNDLE, "call.completed")
                        : UiText.get(BUNDLE, call.status() < 500 ? "call.rejected" : "call.failed", call.status());
                out.add(new Item(agent.id(), agent.name(), state, operationTitle(call), call.target(), null,
                        call.elapsedMillis(), call.finishedAgoMillis(), false));
            } else if (signal != null) {
                boolean terminal = Set.of("DONE", "ERROR").contains(signal.state());
                if (terminal && signal.ageMillis() >= FINISH_MS || signal.stale() && signal.ageMillis() >= signal.ttlMillis() + FINISH_MS) continue;
                String state = UiText.get(BUNDLE, signal.stale() ? "signal.stale" : switch (signal.state()) {
                    case "THINKING" -> "signal.thinking";
                    case "WORKING" -> "signal.working";
                    case "WAITING" -> "signal.waiting";
                    case "DONE" -> "signal.done";
                    default -> "signal.error";
                });
                out.add(new Item(agent.id(), agent.name(), state, signal.summary(), signal.target(),
                        signal.stale() ? null : signal.percent(), signal.ageMillis(), signal.ageMillis(),
                        !signal.stale() && Set.of("THINKING", "WORKING").contains(signal.state())));
            }
        }
        out.sort(Comparator.comparing((Item v) -> !v.animated()).thenComparingLong(Item::ageMillis));
        return List.copyOf(out);
    }

    private static String operationTitle(ApiActivity.Call call) {
        // Built-in cursor captions use stable operation IDs. Add-ons supply their own display titles.
        String key = "operation." + call.operation();
        ResourceBundle captions = ResourceBundle.getBundle("i18n." + BUNDLE, UiText.locale());
        return captions.containsKey(key) ? captions.getString(key) : call.title();
    }

    /** A paint-only layer: it cannot steal selection, clicks, focus or the engineer's camera. */
    public static final class CanvasLayer {
        private final JComponent owner;
        private final AppModel model;
        private final Function<ApiActivity.Target, Rectangle2D> targetBounds;
        private BufferedImage cache;
        private Rectangle cachedRegion;
        private double cachedScale;
        private volatile long generation;
        private long cachedGeneration = -1;
        private int theme;
        private boolean overlayRepaint;
        private boolean throttled;
        private Window observedWindow;
        private final java.awt.event.WindowAdapter windowListener = new java.awt.event.WindowAdapter() {
            @Override public void windowIconified(java.awt.event.WindowEvent e) { clear(); INSTANCE.requestPulse(); }
            @Override public void windowDeiconified(java.awt.event.WindowEvent e) { INSTANCE.requestPulse(); }
        };
        private final Map<String, Point2D.Double> positions = new HashMap<>();
        private final Map<ApiActivity.Target, Rectangle2D> resolvedTargets = new HashMap<>();
        private long previousFrame;
        private int basePaints;
        public CanvasLayer(JComponent owner, AppModel model, Function<ApiActivity.Target, Rectangle2D> targetBounds) {
            this.owner = owner; this.model = model; this.targetBounds = targetBounds;
            synchronized (INSTANCE.layers) { INSTANCE.layers.add(this); }
            owner.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.PARENT_CHANGED)) != 0) {
                    if (!owner.isShowing()) clear();
                    Window window = owner.isDisplayable() ? SwingUtilities.getWindowAncestor(owner) : null;
                    if (window != observedWindow) {
                        if (observedWindow != null) observedWindow.removeWindowListener(windowListener);
                        observedWindow = window;
                        if (window != null) window.addWindowListener(windowListener);
                    }
                    INSTANCE.requestPulse();
                }
            });
        }
        /** Called by the canvas's repaint override for all normal edits, gestures, preferences and model refreshes. */
        public void invalidate() { if (!overlayRepaint) generation++; }
        private void overlayRepaint() {
            overlayRepaint = true;
            try { owner.repaint(); } finally { overlayRepaint = false; }
        }
        private void clear() { cache = null; cachedRegion = null; positions.clear(); resolvedTargets.clear(); previousFrame = 0; }
        public void paint(Graphics2D graphics, Consumer<Graphics2D> base) {
            List<Item> visible = INSTANCE.api != null && model == INSTANCE.api.runtime().model() && INSTANCE.enabled()
                    ? INSTANCE.items : List.of();
            paint(graphics, base, visible, INSTANCE.mode, System.nanoTime());
        }
        /** Package entry for deterministic headless rendering/performance tests. */
        void paint(Graphics2D graphics, Consumer<Graphics2D> base, List<Item> visible, Mode mode, long now) {
            if (mode == Mode.OFF || visible.isEmpty()) { clear(); paintUncached(graphics, base); return; }
            Rectangle region = owner.getVisibleRect();
            if (region.isEmpty()) region = new Rectangle(0, 0, owner.getWidth(), owner.getHeight());
            double scale = Math.max(1, Math.min(3, Math.abs(graphics.getTransform().getScaleX())));
            int w = Math.max(1, (int) Math.ceil(region.width * scale)), h = Math.max(1, (int) Math.ceil(region.height * scale));
            int currentTheme = Objects.hash(Palette.BG, Palette.PANEL, Palette.TEXT, Palette.ACCENT, Palette.MUTED, owner.getFont(), owner.getWidth(), owner.getHeight());
            boolean cacheable = (long) w * h <= 4_000_000;
            throttled = !cacheable; // bounded per visible canvas; fall back to static highlight above the cap
            if (!cacheable) {
                clear(); base.accept((Graphics2D) graphics.create()); mode = Mode.HIGHLIGHT;
            } else {
                if (cache == null || cachedGeneration != generation || !region.equals(cachedRegion) || scale != cachedScale || theme != currentTheme) {
                    if (cache == null || cache.getWidth() != w || cache.getHeight() != h) cache = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                    Graphics2D bg = cache.createGraphics(); long before = generation;
                    try { bg.scale(scale, scale); bg.translate(-region.x, -region.y); bg.setClip(region); base.accept(bg); }
                    finally { bg.dispose(); }
                    basePaints++; resolvedTargets.clear(); cachedGeneration = before; cachedRegion = new Rectangle(region); cachedScale = scale; theme = currentTheme;
                }
                graphics.drawImage(cache, region.x, region.y, region.width, region.height, null);
            }
            draw(graphics, visible, mode, region, now);
        }
        private static void paintUncached(Graphics2D graphics, Consumer<Graphics2D> base) {
            Graphics2D copy = (Graphics2D) graphics.create();
            try { base.accept(copy); } finally { copy.dispose(); }
        }
        private void draw(Graphics2D original, List<Item> visible, Mode mode, Rectangle viewport, long now) {
            Graphics2D g = (Graphics2D) original.create();
            try {
                g.clip(viewport); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double ui = Math.max(.8, Math.min(2, owner.getFont().getSize2D() / 13.0));
                float textSize = (float) (11 * ui); g.setFont(owner.getFont().deriveFont(textSize));
                double ease = previousFrame == 0 ? 1 : 1 - Math.exp(-Math.min(.1, (now - previousFrame) / 1e9) * 14);
                previousFrame = now;
                Set<String> live = new HashSet<>(); List<Rectangle> labels = new ArrayList<>();
                for (int i = 0; i < Math.min(MAX_VISIBLE, visible.size()); i++) {
                    Item item = visible.get(i); live.add(item.id()); Color color = color(item.id());
                    if (!resolvedTargets.containsKey(item.target())) {
                        if (resolvedTargets.size() >= 64) resolvedTargets.clear();
                        Rectangle2D resolved;
                        try { resolved = targetBounds.apply(item.target()); } catch (RuntimeException ignored) { resolved = null; }
                        resolvedTargets.put(item.target(), resolved);
                    }
                    Rectangle2D bounds = resolvedTargets.get(item.target());
                    boolean onScreen = bounds != null && bounds.intersects(viewport);
                    double tx = onScreen ? Math.max(viewport.x + 12, Math.min(viewport.getMaxX() - 20, bounds.getX() + 14 + i * 9)) : viewport.x + 20;
                    double ty = onScreen ? Math.max(viewport.y + 16, Math.min(viewport.getMaxY() - 24, bounds.getY() + 16 + i * 9)) : viewport.y + 24 + i * 68 * ui;
                    if (onScreen) {
                        g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 32)); g.fill(bounds);
                        g.setColor(color); g.setStroke(new BasicStroke((float) (2 * ui))); g.draw(bounds);
                    }
                    Point2D.Double point = positions.computeIfAbsent(item.id(), id -> new Point2D.Double(viewport.x + 20, viewport.y + 24));
                    if (mode == Mode.ANIMATION) { point.x += (tx - point.x) * ease; point.y += (ty - point.y) * ease; }
                    else { point.x = tx; point.y = ty; }
                    int x = (int) point.x, y = (int) point.y;
                    if (mode == Mode.ANIMATION) {
                        Path2D cursor = new Path2D.Double(); cursor.moveTo(x, y); cursor.lineTo(x + 5 * ui, y + 23 * ui);
                        cursor.lineTo(x + 10 * ui, y + 15 * ui); cursor.lineTo(x + 21 * ui, y + 14 * ui); cursor.closePath();
                        g.setColor(color); g.fill(cursor); g.setColor(Palette.BG); g.setStroke(new BasicStroke((float) (1.2 * ui))); g.draw(cursor);
                        if (item.animated()) {
                            g.setColor(color); g.setStroke(new BasicStroke((float) (2 * ui)));
                            g.drawArc(x - 8, y - 8, (int) (18 * ui), (int) (18 * ui), (int) ((now / 5_000_000) % 360), 245);
                        }
                    }
                    int width = (int) (260 * ui), height = (int) (57 * ui);
                    width = Math.min(width, Math.max(50, viewport.width - 20));
                    int lx = Math.max(viewport.x + 4, Math.min(x + (int) (23 * ui), viewport.x + viewport.width - width - 4));
                    int ly = Math.max(viewport.y + 4, Math.min(y + 4, viewport.y + viewport.height - height - 4));
                    Rectangle label = new Rectangle(lx, ly, width, height);
                    for (Rectangle previous : labels) if (label.intersects(previous)) label.y = Math.min(viewport.y + viewport.height - height - 4, previous.y + previous.height + 3);
                    labels.add(label);
                    g.setColor(Palette.PANEL); g.fillRoundRect(label.x, label.y, width, height, 9, 9);
                    g.setColor(color); g.setStroke(new BasicStroke(1.5f)); g.drawRoundRect(label.x, label.y, width, height, 9, 9);
                    int line = Math.max(12, g.getFontMetrics().getHeight()); int left = label.x + 8, top = label.y + line;
                    g.setColor(Palette.TEXT); g.drawString(clip(g, item.name() + " · " + duration(item.elapsedMillis()), width - 16), left, top);
                    g.setColor(color); g.drawString(clip(g, item.state() + (item.percent() == null ? "" : " · " + item.percent() + "%"), width - 16), left, top + line);
                    String detail = onScreen ? item.detail() : UiText.get(BUNDLE, "target.outside", item.detail());
                    g.setColor(Palette.MUTED); g.drawString(clip(g, detail, width - 16), left, top + line * 2);
                }
                positions.keySet().retainAll(live);
                if (visible.size() > MAX_VISIBLE) {
                    g.setColor(Palette.PANEL); g.fillRoundRect(viewport.x + 10, viewport.y + viewport.height - 30, 180, 24, 8, 8);
                    g.setColor(Palette.TEXT); g.drawString(UiText.get(BUNDLE, "agents.more", visible.size() - MAX_VISIBLE), viewport.x + 18, viewport.y + viewport.height - 13);
                }
            } finally { g.dispose(); }
        }
        int basePaintCount() { return basePaints; }
        boolean cached() { return cache != null; }
    }
    private static final Map<String, Integer> colorSlots = new LinkedHashMap<>();
    private static int nextColor;
    static synchronized Color color(String id) {
        int[] rgb = {0x58a6ff, 0xf0883e, 0xb887f5, 0x39c5cf, 0xe36c9d, 0x77b83d, 0xd3a62c, 0x6599db};
        if (!colorSlots.containsKey(id)) {
            if (colorSlots.size() >= 64) colorSlots.remove(colorSlots.keySet().iterator().next());
            colorSlots.put(id, nextColor++);
        }
        return new Color(rgb[Math.floorMod(colorSlots.get(id), rgb.length)]);
    }
    private static String duration(long millis) {
        long seconds = millis / 1000;
        return seconds < 60 ? UiText.get(BUNDLE, "time.seconds", seconds)
                : UiText.get(BUNDLE, "time.minutesSeconds", seconds / 60, seconds % 60);
    }
    private static String clip(Graphics2D g, String text, int width) {
        if (g.getFontMetrics().stringWidth(text) <= width) return text;
        int end = text.length(); while (end > 0 && g.getFontMetrics().stringWidth(text.substring(0, end) + "…") > width) end--;
        return text.substring(0, end) + "…";
    }
}
