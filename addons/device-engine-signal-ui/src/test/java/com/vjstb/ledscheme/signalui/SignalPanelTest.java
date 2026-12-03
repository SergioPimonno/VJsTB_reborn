package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.devicesignal.CapabilityProfileJson;
import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.service.VideoTimingCalc.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Guard the user workflow: invalid input must never retain a green result or outlive a closed addon. */
class SignalPanelTest {
    @TempDir Path temp;
    final List<SignalPanel> panels = new ArrayList<>();
    static <T> T edt(Callable<T> code) throws Exception {
        var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get();
    }
    @AfterEach void close() throws Exception { edt(() -> { panels.forEach(SignalPanel::close); return null; }); }
    static Component find(Container parent, String name) {
        for (var c : parent.getComponents()) {
            if (name.equals(c.getName())) return c;
            if (c instanceof Container child) { Component found = find(child, name); if (found != null) return found; }
        }
        return null;
    }
    static JTextField field(SignalPanel p, String name) { return (JTextField) Objects.requireNonNull(find(p, name), name); }
    static String area(SignalPanel p, String name) { return ((JTextArea) find(p, name)).getText(); }
    static void click(SignalPanel p, String name) { ((JButton) find(p, name)).doClick(0); }
    static Profile fixture() {
        var e = new Evidence("fixture://signal-ui", "1", Provenance.SYNTHETIC);
        var limits = new EnumMap<Metric, Range>(Metric.class);
        limits.put(Metric.WIDTH, new Range(1, 1920, e)); limits.put(Metric.HEIGHT, new Range(1, 1080, e));
        limits.put(Metric.H_TOTAL, new Range(1, 2400, e)); limits.put(Metric.V_TOTAL, new Range(1, 1200, e));
        limits.put(Metric.PIXEL_CLOCK_HZ, new Range(1, 150e6, e)); limits.put(Metric.REFRESH_HZ, new Range(24, 60, e));
        var mode = new ModeLimits(limits, new TimingPolicy(ModePolicy.CONTINUOUS_WITHIN_LIMITS, Set.of(), e),
                new PayloadBudget(4e9, PayloadModel.CONTINUOUS_444_COMPONENTS, e));
        return new Profile(new Scope("Fixture", "Processor", "A", "input/HDMI-1", "fixture-1"),
                Map.of(new Format(ColorFormat.RGB_444, 8, Scan.PROGRESSIVE), mode), false, e);
    }
    SignalPanel panel(Locale locale) throws Exception {
        Path file = temp.resolve("profile.json"); Files.write(file, CapabilityProfileJson.encode(fixture()));
        SignalPanel p = edt(() -> new SignalPanel(locale, owner -> file)); panels.add(p); return p;
    }
    void load(SignalPanel p) throws Exception { edt(() -> { click(p, "open"); return null; }); settle(p); }
    static void settle(SignalPanel p) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (edt(p::busy) && System.nanoTime() < end) Thread.sleep(5);
        assertFalse(edt(p::busy), "File worker did not finish");
    }
    @Test void loadsFromButtonAndCalculatesAllThreeOutcomes() throws Exception {
        SignalPanel p = panel(Locale.ENGLISH); load(p);
        edt(() -> {
            assertEquals(fixture(), p.profile()); click(p, "calculate");
            assertEquals(Outcome.WITHIN_KNOWN_LIMITS, p.result().outcome());
            assertTrue(area(p, "source").contains("fixture://signal-ui"));
            field(p, "width").setText("1921"); assertNull(p.result());
            assertEquals(0, ((JTable) find(p, "findings")).getRowCount()); click(p, "calculate");
            assertEquals(Outcome.NOT_SUPPORTED, p.result().outcome());
            field(p, "depth").setText("10"); click(p, "calculate");
            assertEquals(Outcome.INSUFFICIENT_DATA, p.result().outcome()); return null;
        });
    }
    @Test void supportsExpressionsCommaAndCtrlZWithoutMutatingProfile() throws Exception {
        SignalPanel p = panel(Locale.forLanguageTag("ru")); load(p);
        edt(() -> {
            field(p, "width").setText("128*15"); field(p, "refresh").setText("59,94"); click(p, "calculate");
            assertEquals(Outcome.WITHIN_KNOWN_LIMITS, p.result().outcome());
            field(p, "width").setText("2000"); click(p, "calculate"); assertEquals(Outcome.NOT_SUPPORTED, p.result().outcome());
            Object action = p.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control Z"));
            p.getActionMap().get(action).actionPerformed(new ActionEvent(p, 0, "undo"));
            click(p, "undo"); // setText is a document removal followed by insertion, each has its own undo edit.
            assertEquals("128*15", field(p, "width").getText()); assertNull(p.result());
            assertEquals(fixture(), p.profile()); return null;
        });
    }
    @ParameterizedTest @ValueSource(strings = {"1920.5", "1/0", "NaN", "1920px", "", "0", "-1", "65536", "(1+2", "overlong"})
    void rejectsInvalidPixelsWithoutKeepingAResult(String input) throws Exception {
        SignalPanel p = panel(Locale.ENGLISH); load(p);
        edt(() -> {
            click(p, "calculate"); assertNotNull(p.result()); field(p, "width").setText(input.equals("overlong") ? "1" + "0".repeat(128) : input); click(p, "calculate");
            assertNull(p.result()); assertTrue(area(p, "status").contains("Width")); assertTrue(area(p, "outcome").isEmpty()); return null;
        });
    }
    @Test void cvtDisablesCustomBlanksAndUndoRestoresManualMode() throws Exception {
        SignalPanel p = panel(Locale.ENGLISH); load(p);
        edt(() -> {
            field(p, "hBlank").setText("invalid");
            var box = (JComboBox<?>) find(p, "standard"); box.setSelectedItem(Standard.CVT_RB);
            assertFalse(field(p, "hBlank").isEnabled()); click(p, "calculate"); assertNotNull(p.result());
            click(p, "undo"); assertEquals(Standard.CUSTOM, box.getSelectedItem()); assertTrue(field(p, "hBlank").isEnabled());
            assertNull(p.result()); click(p, "calculate"); assertTrue(area(p, "status").contains("H blank")); return null;
        });
    }
    @Test void malformedFileClearsPreviousProfileAndResult() throws Exception {
        SignalPanel p = panel(Locale.ENGLISH); load(p);
        edt(() -> { click(p, "calculate"); return null; });
        Files.writeString(temp.resolve("bad.json"), "{}"); edt(() -> { p.load(temp.resolve("bad.json")); return null; }); settle(p);
        edt(() -> {
            assertNull(p.profile()); assertNull(p.result()); assertTrue(area(p, "status").contains("Invalid capability"));
            assertFalse(((JButton) find(p, "calculate")).isEnabled()); return null;
        });
    }
    @Test void boundsActualFileReadAndRejectsDirectory() throws Exception {
        Path huge = temp.resolve("huge.json"); Files.write(huge, new byte[CapabilityProfileJson.MAX_BYTES + 1]);
        assertThrows(IllegalArgumentException.class, () -> SignalPanel.readProfile(huge));
        assertThrows(java.io.IOException.class, () -> SignalPanel.readProfile(temp));
    }
    @Test void closeDuringLoadDiscardsCompletionAndPreventsNewWork() throws Exception {
        var started = new CountDownLatch(1); var released = new CountDownLatch(1); var finished = new CountDownLatch(1);
        SignalPanel p = edt(() -> new SignalPanel(Locale.ENGLISH, owner -> temp.resolve("ignored"), path -> {
            started.countDown(); try { released.await(); return fixture(); } finally { finished.countDown(); }
        })); panels.add(p);
        edt(() -> { click(p, "open"); return null; }); assertTrue(started.await(2, TimeUnit.SECONDS));
        edt(() -> { p.close(); p.load(temp.resolve("again")); return null; }); released.countDown();
        assertTrue(finished.await(2, TimeUnit.SECONDS)); settle(p);
        edt(() -> { assertNull(p.profile()); assertNull(p.result()); assertFalse(((JButton) find(p, "open")).isEnabled()); return null; });
    }
    @Test void optionalAddonStartsNoThreadsWindowsOrOperations() throws Exception {
        long before = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("AVE-Signal-file") && t.isAlive()).count();
        try (var addon = new SignalInspectorAddon()) { addon.initialize(null); assertEquals("signal-inspector", addon.id()); assertTrue(addon.operations().isEmpty()); }
        assertEquals(before, Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("AVE-Signal-file") && t.isAlive()).count());
        assertEquals(0, Window.getWindows().length);
    }
    @Test void localesDoNotFallBackToOperatingSystemAndAllInputLabelsArePresent() throws Exception {
        SignalPanel en = panel(Locale.ENGLISH), ru = panel(Locale.forLanguageTag("ru"));
        edt(() -> {
            assertEquals("Open profile", ((JButton) find(en, "open")).getText()); assertEquals("Открыть профиль", ((JButton) find(ru, "open")).getText());
            for (String key : List.of("width", "height", "refresh", "hBlank", "vBlank", "depth", "color", "standard"))
                assertFalse(((JComponent) find(ru, key)).getAccessibleContext().getAccessibleName().isBlank());
            return null;
        });
    }
}
