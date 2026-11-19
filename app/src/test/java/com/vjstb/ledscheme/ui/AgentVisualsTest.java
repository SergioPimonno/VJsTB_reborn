package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.api.ApiActivity;
import com.vjstb.ledscheme.api.ApiCaller;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Paint-only agent cursors must leave input/model/view untouched, cache unchanged large canvases,
 * respect target coordinates and stop claiming work after the agent's report expires. All checks are headless. */
class AgentVisualsTest {
    @TempDir Path dir;
    AgentVisuals.Item item(String id, String name, String state, String detail) {
        return new AgentVisuals.Item(id, name, state, detail, new ApiActivity.Target("scene", id, null, null), null, 1200, 0, true);
    }
    List<AgentVisuals.Item> items() {
        return List.of(item("a", "Планировщик", "Обдумывает · сообщил агент", "Сопоставляю условия ТЗ"),
                item("b", "Схемотехник", "Выполняет", "Добавить блок"),
                item("c", "Проверка", "Вычисляет", "Проверить нагрузку"));
    }
    static class Canvas extends JPanel {
        AgentVisuals.CanvasLayer layer;
        @Override public void repaint(long tm, int x, int y, int w, int h) { if (layer != null) layer.invalidate(); super.repaint(tm, x, y, w, h); }
    }
    @Test void cachedAnimationDoesNotRepaintThousandsOfObjectsAndDoesNotInterceptClicks() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Canvas canvas = new Canvas(); canvas.setSize(1000, 600); canvas.setFont(new Font("Dialog", Font.PLAIN, 13));
            AtomicInteger clicks = new AtomicInteger(), base = new AtomicInteger();
            canvas.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { clicks.incrementAndGet(); } });
            int listeners = canvas.getMouseListeners().length;
            canvas.layer = new AgentVisuals.CanvasLayer(canvas, null, t -> new Rectangle2D.Double(300, 220, 220, 150));
            BufferedImage image = new BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            long start = System.nanoTime();
            try {
                for (int frame = 0; frame < 90; frame++) canvas.layer.paint(graphics, g -> {
                    base.incrementAndGet(); g.setColor(Palette.BG); g.fillRect(0, 0, 1000, 600);
                    for (int i = 0; i < 5000; i++) { g.setColor(Palette.BORDER); g.drawRect(i % 100 * 10, i / 100 * 10, 8, 8); }
                }, items(), AgentVisuals.Mode.ANIMATION, 1_000_000_000L + frame * 33_000_000L);
                assertEquals(1, base.get(), "cursor-only frames must reuse canvas content");
                assertTrue(canvas.layer.cached()); assertEquals(listeners, canvas.getMouseListeners().length);
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_CLICKED, 0, 0, 330, 235, 1, false, MouseEvent.BUTTON1));
                assertEquals(1, clicks.get());
                canvas.repaint();
                canvas.layer.paint(graphics, g -> base.incrementAndGet(), items(), AgentVisuals.Mode.ANIMATION, 5_000_000_000L);
                assertEquals(2, base.get(), "normal UI repaint must invalidate the cached model content");
                canvas.layer.paint(graphics, g -> base.incrementAndGet(), items(), AgentVisuals.Mode.OFF, 6_000_000_000L);
                assertFalse(canvas.layer.cached()); assertEquals(3, base.get());
            } finally { graphics.dispose(); }
            System.out.println("AgentVisuals: 90 cached frames, 5000 objects, " + (System.nanoTime() - start) / 1_000_000 + " ms; base painted once; click delivered");
        });
    }
    @Test void viewportSizeAndDpiChangeInvalidateCacheAndHugeWorldDoesNotAllocateHugeImage() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Canvas canvas = new Canvas(); canvas.setSize(500, 400); canvas.setFont(new Font("Dialog", Font.PLAIN, 13));
            canvas.layer = new AgentVisuals.CanvasLayer(canvas, null, t -> null);
            BufferedImage image = new BufferedImage(1000, 800, BufferedImage.TYPE_INT_RGB); Graphics2D g = image.createGraphics();
            try {
                canvas.layer.paint(g, b -> { }, items(), AgentVisuals.Mode.HIGHLIGHT, 0);
                int count = canvas.layer.basePaintCount();
                g.scale(2, 2); canvas.layer.paint(g, b -> { }, items(), AgentVisuals.Mode.HIGHLIGHT, 0);
                assertEquals(count + 1, canvas.layer.basePaintCount());
                canvas.setSize(10000, 10000); canvas.layer.paint(g, b -> { }, items(), AgentVisuals.Mode.ANIMATION, 0);
                assertFalse(canvas.layer.cached(), "large unbounded viewport must use static fallback, not allocate a world-sized bitmap");
            } finally { g.dispose(); }
        });
    }
    @Test void silentAndExpiredAgentsAreNotInventedAsThinking() {
        var target = ApiActivity.Target.NONE;
        assertTrue(AgentVisuals.visible(List.of(new ApiActivity.Agent("a", "A", null, null, null, 0))).isEmpty());
        var thinking = new ApiActivity.Signal("THINKING", "Сравниваю варианты", 20, target, 300, 90000, false);
        var display = AgentVisuals.visible(List.of(new ApiActivity.Agent("a", "A", null, null, thinking, 0))).getFirst();
        assertTrue(display.animated()); assertTrue(display.state().contains("сообщил агент"));
        var stale = new ApiActivity.Signal("THINKING", "Сравниваю варианты", 20, target, 91000, 90000, true);
        display = AgentVisuals.visible(List.of(new ApiActivity.Agent("a", "A", null, null, stale, 0))).getFirst();
        assertFalse(display.animated()); assertNull(display.percent()); assertEquals("Нет новых сообщений", display.state());
        var expired = new ApiActivity.Signal("THINKING", "Сравниваю варианты", null, target, 100000, 90000, true);
        assertTrue(AgentVisuals.visible(List.of(new ApiActivity.Agent("a", "A", null, null, expired, 0))).isEmpty());
        var conflict = new ApiActivity.Call(1, "screen.update", "Правка экрана", "REJECTED", target, 5, 100, 409, "revision_conflict");
        display = AgentVisuals.visible(List.of(new ApiActivity.Agent("a", "A", null, conflict, null, 0))).getFirst();
        assertEquals("Запрос отклонён (409)", display.state()); assertFalse(display.animated());
    }
    @Test void localizedCursorsPreserveNamesReportsAndMachineActivity() {
        var activity = new ApiActivity();
        var named = new ApiCaller("Агент", "named", java.util.Set.of());
        var unnamed = new ApiCaller(null, "unnamed", java.util.Set.of());
        var target = ApiActivity.Target.NONE;
        activity.report(named, "THINKING", "Проверяю {1}", 20, target, 90);
        var first = activity.begin(unnamed, "model.state", "Состояние", target);
        var ticket = activity.begin(unnamed, "screen.update", "Изменить экран", target);
        String previous = UiText.locale().getLanguage();
        try {
            for (String language : List.of("en", "ru")) {
                UiText.initialize(language);
                boolean english = UiText.en();
                var agents = activity.snapshotForDisplay(UiText.get("agentVisuals", "agent.unnamed"));
                var signal = AgentVisuals.visible(List.of(agents.getFirst())).getFirst();
                assertEquals("Агент", signal.name());
                assertEquals("Проверяю {1}", signal.detail());
                assertEquals(english ? "Thinking · reported by agent" : "Обдумывает · сообщил агент", signal.state());
                var call = AgentVisuals.visible(List.of(agents.getLast())).getFirst();
                assertEquals(english ? "Agent" : "Агент", call.name());
                assertEquals(english ? "Edit screen · 1 more" : "Изменить экран · ещё 1", call.detail());
                assertEquals(english ? "Waiting for the app" : "Ожидает приложение", call.state());
                assertEquals(english ? "Animated cursors" : "Анимация", AgentVisuals.Mode.ANIMATION.toString());
                assertEquals("ANIMATION", AgentVisuals.Mode.ANIMATION.name());
                var machine = activity.snapshot(unnamed).getFirst();
                assertEquals("Агент", machine.name());
                assertEquals("screen.update", machine.current().operation());
                assertEquals("Изменить экран", machine.current().title());
                assertEquals("QUEUED", machine.current().phase());
            }
            UiText.initialize("en");
            activity.finish(first, 200, null);
            activity.finish(ticket, 409, "revision_conflict");
            var rejected = AgentVisuals.visible(activity.snapshot(unnamed)).getFirst();
            assertEquals("Request rejected (409)", rejected.state());
            assertEquals("Edit screen", rejected.detail());
            var extension = new ApiCaller("Extension", "addon", java.util.Set.of());
            var addon = activity.begin(extension, "addon.custom", "Custom · {1}", target);
            activity.finish(addon, 503, "busy");
            var last = AgentVisuals.visible(activity.snapshot(extension)).getFirst();
            assertEquals("Call failed (503)", last.state());
            assertEquals("Custom · {1}", last.detail());
        } finally {
            UiText.initialize(previous);
        }
    }
    @Test void anchorsFollowZoomAndRejectOtherScenesOrSheetsWithoutChangingSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S"));
            CabinetType type = new CabinetType(); type.setName("Fixture"); type.setWidthMm(500); type.setHeightMm(500);
            type.setResolutionWidth(100); type.setResolutionHeight(100); model.addCabinetType(type);
            Screen screen = model.addScreen("Screen", type.getId(), 2, 2, 0, 0);
            Scene scene = model.getCurrentScene();
            SchemaNode node = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SERVER, "Server", 100, 120, null);
            var sheet = model.currentSchemaSheet(SchemaMode.SIGNAL);
            SceneCanvasPanel setup = new SceneCanvasPanel(model, settings); setup.setSize(900, 600);
            SchemaCanvasPanel schema = new SchemaCanvasPanel(model, SchemaMode.SIGNAL, settings); schema.setSize(900, 600);
            int depth = model.undoDepth(); Screen selected = model.getCurrentScreen();
            var target = new ApiActivity.Target(scene.getId(), screen.getId(), null, null);
            assertNotNull(setup.agentTargetBounds(target));
            assertNull(setup.agentTargetBounds(new ApiActivity.Target("other", screen.getId(), null, null)));
            target = new ApiActivity.Target(scene.getId(), null, sheet.getId(), node.getId());
            Rectangle2D first = schema.agentTargetBounds(target); assertEquals(100, first.getX());
            schema.view.setScale(2); Rectangle2D zoomed = schema.agentTargetBounds(target);
            assertEquals(200, zoomed.getX()); assertEquals(first.getWidth() * 2, zoomed.getWidth());
            assertNull(schema.agentTargetBounds(new ApiActivity.Target(scene.getId(), null, "other", node.getId())));
            assertSame(selected, model.getCurrentScreen()); assertSame(sheet, model.currentSchemaSheet(SchemaMode.SIGNAL)); assertEquals(depth, model.undoDepth());
            assertEquals(2, schema.view.scale());
        });
    }
    @Test void rendersThreeIndependentCursorsWithoutWindowsAndUsesDistinctStableColors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Canvas canvas = new Canvas(); canvas.setSize(1100, 640); canvas.setFont(new Font("Dialog", Font.PLAIN, 13));
            canvas.layer = new AgentVisuals.CanvasLayer(canvas, null, t -> switch (t.screenId()) {
                case "a" -> new Rectangle2D.Double(110, 190, 210, 180);
                case "b" -> new Rectangle2D.Double(450, 230, 200, 130);
                default -> new Rectangle2D.Double(790, 185, 170, 220);
            });
            BufferedImage image = new BufferedImage(1100, 640, BufferedImage.TYPE_INT_RGB); Graphics2D g = image.createGraphics();
            try {
                canvas.layer.paint(g, base -> {
                    base.setColor(Palette.BG); base.fillRect(0, 0, 1100, 640);
                    base.setColor(Palette.BORDER); for (int x = 0; x < 1100; x += 30) base.drawLine(x, 0, x, 640);
                    for (int y = 0; y < 640; y += 30) base.drawLine(0, y, 1100, y);
                    base.setColor(Palette.TEXT); base.setFont(canvas.getFont().deriveFont(20f)); base.drawString("Курсоры агентов · синтетический стенд", 30, 45);
                    base.setFont(canvas.getFont().deriveFont(15f));
                    for (var item : items()) { Rectangle2D b = switch (item.id()) {
                        case "a" -> new Rectangle2D.Double(110, 190, 210, 180);
                        case "b" -> new Rectangle2D.Double(450, 230, 200, 130);
                        default -> new Rectangle2D.Double(790, 185, 170, 220);
                    }; base.setColor(Palette.PANEL); base.fill(b); base.setColor(Palette.BORDER); base.draw(b); base.setColor(Palette.TEXT); base.drawString("Объект " + item.id(), (int)b.getX()+20, (int)b.getMaxY()-20); }
                }, items(), AgentVisuals.Mode.ANIMATION, 2_000_000_000L);
            } finally { g.dispose(); }
            assertNotEquals(AgentVisuals.color("a"), AgentVisuals.color("b")); assertNotEquals(AgentVisuals.color("b"), AgentVisuals.color("c"));
            assertEquals(AgentVisuals.color("a"), AgentVisuals.color("a"));
            String output = System.getProperty("ave.test.exportTmp");
            if (output != null) try { Files.createDirectories(Path.of(output)); javax.imageio.ImageIO.write(image, "png", Path.of(output, "agent-visualizer-preview.png").toFile()); }
            catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
    }
    @Test void sharedTimerStopsForHiddenCanvasAndResumesOnlyWhenVisible() throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("timing-workspace.json").toFile()));
        var api = new com.vjstb.ledscheme.api.ExternalApi(model,
                new com.vjstb.ledscheme.api.ApiSettings(dir.resolve("api.json").toFile()), true);
        assertTrue(api.start(0));
        try {
            SwingUtilities.invokeAndWait(() -> {
                class VisibilityCanvas extends Canvas { boolean shown; @Override public boolean isShowing() { return shown; } }
                VisibilityCanvas canvas = new VisibilityCanvas(); canvas.setSize(800, 500);
                canvas.layer = new AgentVisuals.CanvasLayer(canvas, model, t -> null);
                api.runtime().activity().report(new com.vjstb.ledscheme.api.ApiCaller("Agent", "synthetic", java.util.Set.of(com.vjstb.ledscheme.api.ApiScope.READ)),
                        "THINKING", "Планирую", null, ApiActivity.Target.NONE, 90);
                AgentVisuals.attach(api);
                try {
                    var instanceField = AgentVisuals.class.getDeclaredField("INSTANCE"); instanceField.setAccessible(true);
                    Object controller = instanceField.get(null);
                    var modeField = AgentVisuals.class.getDeclaredField("mode"); modeField.setAccessible(true);
                    Object oldMode = modeField.get(controller); modeField.set(controller, AgentVisuals.Mode.ANIMATION);
                    var timerField = AgentVisuals.class.getDeclaredField("timer"); timerField.setAccessible(true);
                    javax.swing.Timer timer = (javax.swing.Timer) timerField.get(controller);
                    assertFalse(timer.isRunning(), "hidden surfaces do not animate");
                    canvas.shown = true; AgentVisuals.attach(api); assertTrue(timer.isRunning());
                    canvas.shown = false; AgentVisuals.attach(api); assertFalse(timer.isRunning());
                    modeField.set(controller, oldMode);
                } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
            });
        } finally { api.stop(); SwingUtilities.invokeAndWait(() -> AgentVisuals.attach(api)); }
    }

}
