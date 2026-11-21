package com.vjstb.ledscheme.startup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The load indicator must not stand at "99%" while the heavy stage runs, must not jump back, and must follow the real
 * time shares after a few starts. A fake clock replays starts with known stage durations.
 */
class StartupProgressTest {
    private static final class Clock {
        long nanos;
        void ms(double ms) { nanos += (long) (ms * 1e6); }
    }

    /** One start with the given stage durations; returns the bar value at each stage boundary. */
    private static List<Double> run(Path file, Clock clock, Map<String, Double> real, boolean skipBake) {
        var p = new StartupProgress(file, () -> clock.nanos);
        if (skipBake) p.skip("bake");
        var boundaries = new java.util.ArrayList<Double>();
        double last = -1;
        for (var stage : StartupProgress.STAGES) {
            if (skipBake && stage.id().equals("bake")) continue;
            p.begin(stage.id(), stage.id());
            boundaries.add(p.fraction());
            double step = real.get(stage.id()) / 4;
            for (int i = 0; i < 4; i++) {
                clock.ms(step);
                double f = p.fraction();
                assertTrue(f >= last, "never goes back");
                assertTrue(f < 1, "never full before finish");
                last = f;
            }
        }
        p.finish();
        assertEquals(1.0, p.fraction());
        return boundaries;
    }

    @Test
    void theBarFollowsTheRealShareOfTimeAfterAFewStarts(@TempDir Path dir) {
        Path file = dir.resolve("startup-calibration.json");
        var clock = new Clock();
        // a slow machine: the panels stage takes 5 s instead of the default 2.5 s, windows opens in 1.5 s
        Map<String, Double> real = Map.of("settings", 300.0, "theme", 500.0, "workspace", 1500.0,
                "panels", 5000.0, "bake", 0.0, "show", 1500.0);
        List<Double> boundaries = List.of();
        for (int start = 0; start < 8; start++) boundaries = run(file, clock, real, true);
        double total = 300 + 500 + 1500 + 5000 + 1500, before = 0;
        double[] ms = {300, 500, 1500, 5000, 1500};
        for (int i = 0; i < ms.length; i++) {
            assertEquals(before / total, boundaries.get(i), 0.03, "stage " + i + " starts where its share of time begins");
            before += ms[i];
        }
    }

    @Test
    void aSkippedStageDoesNotTakeSpaceOnTheBar(@TempDir Path dir) {
        var clock = new Clock();
        var p = new StartupProgress(dir.resolve("c.json"), () -> clock.nanos);
        p.skip("bake");
        double expectedTotal = p.expectedMs().values().stream().mapToDouble(Double::doubleValue).sum() - p.expectedMs().get("bake");
        for (String stage : List.of("settings", "theme", "workspace", "panels")) p.begin(stage, stage);
        p.begin("show", "x"); // bake was never entered: jumping over a stage also leaves it out
        // all stages before "show" count as done, and bake is not part of the total
        assertEquals((expectedTotal - p.expectedMs().get("show")) / expectedTotal, p.fraction(), 1e-9);
    }

    @Test
    void aBrokenCalibrationFileMeansDefaultWeights(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("c.json");
        Files.writeString(file, "{not json");
        var p = new StartupProgress(file, () -> 0);
        assertEquals(2500.0, p.expectedMs().get("panels"));
        Files.writeString(file, "{\"ms\":{\"panels\":-5,\"theme\":\"x\"}}");
        assertEquals(2500.0, new StartupProgress(file, () -> 0).expectedMs().get("panels"));
    }

    @Test
    void theRunningStageCannotReachItsEndBeforeItFinishes() {
        var clock = new Clock();
        var p = new StartupProgress(null, () -> clock.nanos);
        p.begin("panels", "x");
        clock.ms(60_000); // far longer than expected
        assertTrue(p.fraction() < 0.99);
        p.begin("bake", "y");
        double afterPanels = p.fraction();
        assertTrue(afterPanels >= 0.5, "panels count fully once the next stage begins");
    }

    @Test
    void detailAndStageAreReadableByTheWindow() {
        var p = new StartupProgress(null, () -> 0);
        p.begin("panels", "Building panel A");
        assertEquals("panels", p.stage());
        p.detail("Building panel B");
        assertEquals("Building panel B", p.description());
        p.begin("settings", "back"); // going back is ignored
        assertEquals("panels", p.stage());
    }
}
