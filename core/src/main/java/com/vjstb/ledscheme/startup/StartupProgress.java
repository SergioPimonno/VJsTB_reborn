package com.vjstb.ledscheme.startup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Progress of the application start: which stage runs, what it is doing, and how far the bar should be. The bar is
 * calibrated: every start records how long each stage really took and the next start weighs the stages by those times
 * (a moving average), so the bar reaches the middle when about half of the time has passed instead of jumping with the
 * stage count. Within a running stage the bar advances with elapsed time but never reaches the end of the stage before
 * it finishes, and the value never decreases.
 *
 * <p>No Swing here: the window only reads {@link #fraction()} and {@link #description()}.</p>
 */
public final class StartupProgress {
    /** Stage id with the time (ms) used when no measurement exists yet. */
    public record Stage(String id, double defaultMs) {}

    public static final List<Stage> STAGES = List.of(
            new Stage("settings", 150), new Stage("theme", 250), new Stage("workspace", 600),
            new Stage("panels", 2500), new Stage("bake", 200), new Stage("show", 500));
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final double LIVE_CAP = 0.97;

    private static volatile StartupProgress current;

    private final Path calibrationFile;
    private final LongSupplier clock;
    private final Map<String, Double> expected = new LinkedHashMap<>();
    private final Map<String, Double> measured = new LinkedHashMap<>();
    private final List<String> skipped = new ArrayList<>();
    private int index = -1;
    private long stageStart;
    private String description = "";
    private double shown;
    private boolean finished;

    public StartupProgress(Path calibrationFile, LongSupplier nanoClock) {
        this.calibrationFile = calibrationFile;
        this.clock = nanoClock;
        for (Stage s : STAGES) expected.put(s.id(), s.defaultMs());
        load();
    }

    /** Starts tracking for the running application; {@code null} calibration file means "do not persist". */
    public static StartupProgress start(Path calibrationFile) {
        current = new StartupProgress(calibrationFile, System::nanoTime);
        return current;
    }

    /** The running tracker, or {@code null} once the start has finished or in tests that do not start one. */
    public static StartupProgress current() {
        return current;
    }

    /** Convenience for code that is not sure a tracker exists. */
    public static void note(String description) {
        StartupProgress p = current;
        if (p != null) p.detail(description);
    }

    public static void enter(String stage, String description) {
        StartupProgress p = current;
        if (p != null) p.begin(stage, description);
    }

    private void load() {
        if (calibrationFile == null || !Files.isRegularFile(calibrationFile)) return;
        try {
            JsonNode ms = JSON.readTree(Files.readString(calibrationFile, StandardCharsets.UTF_8)).path("ms");
            for (Stage s : STAGES) {
                JsonNode v = ms.path(s.id());
                if (v.isNumber() && v.doubleValue() >= 0 && v.doubleValue() < 600_000) expected.put(s.id(), v.doubleValue());
            }
        } catch (IOException | RuntimeException e) {
            // a broken calibration file only means default weights
        }
    }

    public synchronized void begin(String stageId, String text) {
        int next = indexOf(stageId);
        if (finished || next < 0 || next < index) return; // never goes back
        closeStage();
        for (int i = index + 1; i < next; i++) skip(STAGES.get(i).id());
        index = next;
        stageStart = clock.getAsLong();
        description = text == null ? "" : text;
    }

    /** Marks a stage that this start does not have (for example baking, when the theme has no network). */
    public synchronized void skip(String stageId) {
        if (!skipped.contains(stageId)) skipped.add(stageId);
    }

    public synchronized void detail(String text) {
        if (!finished) description = text == null ? "" : text;
    }

    public synchronized String description() {
        return description;
    }

    public synchronized String stage() {
        return index < 0 ? null : STAGES.get(index).id();
    }

    private int indexOf(String id) {
        for (int i = 0; i < STAGES.size(); i++) if (STAGES.get(i).id().equals(id)) return i;
        return -1;
    }

    private void closeStage() {
        if (index >= 0) measured.put(STAGES.get(index).id(), (clock.getAsLong() - stageStart) / 1e6);
    }

    /** Bar position 0..1: finished stages count fully, the running one by elapsed time, capped below its end. */
    public synchronized double fraction() {
        if (finished) return 1;
        double total = 0, done = 0;
        for (int i = 0; i < STAGES.size(); i++) {
            String id = STAGES.get(i).id();
            if (skipped.contains(id)) continue;
            double weight = expected.get(id);
            total += weight;
            if (i < index) done += weight;
            else if (i == index) {
                double elapsed = (clock.getAsLong() - stageStart) / 1e6;
                done += weight == 0 ? 0 : Math.min(weight * LIVE_CAP, elapsed);
            }
        }
        double value = total == 0 ? 0 : Math.min(0.99, done / total);
        shown = Math.max(shown, value);
        return shown;
    }

    /** Ends the start: the bar is full and the measured times become the next calibration. */
    public synchronized void finish() {
        if (finished) return;
        closeStage();
        finished = true;
        shown = 1;
        for (Stage s : STAGES) {
            double previous = expected.get(s.id());
            double now = skipped.contains(s.id()) || !measured.containsKey(s.id()) ? 0 : measured.get(s.id());
            // half old, half new: one slow start does not wreck the weights, a changed theme settles in a few starts
            expected.put(s.id(), 0.5 * previous + 0.5 * now);
        }
        save();
        if (current == this) current = null;
    }

    private void save() {
        if (calibrationFile == null) return;
        try {
            ObjectNode doc = JSON.createObjectNode().put("version", 1);
            ObjectNode ms = doc.putObject("ms");
            expected.forEach((k, v) -> ms.put(k, Math.round(v * 10) / 10.0));
            Files.createDirectories(calibrationFile.toAbsolutePath().getParent());
            Files.writeString(calibrationFile, JSON.writeValueAsString(doc), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            // calibration is a nicety; failing to write it must never fail the start
        }
    }

    /** Expected stage times (ms) that the next fraction will use; tests and the window read them. */
    public synchronized Map<String, Double> expectedMs() {
        return Map.copyOf(expected);
    }
}
