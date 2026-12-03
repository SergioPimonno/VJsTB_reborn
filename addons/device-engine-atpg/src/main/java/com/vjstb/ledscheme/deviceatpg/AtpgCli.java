package com.vjstb.ledscheme.deviceatpg;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.CancellationException;

/** Headless single-PNG export; no playback, frame clock or SDK is started. */
public final class AtpgCli {
    public static void main(String[] args) { System.exit(run(args, System.out, System.err)); }
    public static int run(String[] args, PrintStream out, PrintStream error) {
        if (args.length < 4 || (args.length - 4) % 2 != 0) {
            error.println("Usage: AtpgCli PATTERN width height output.png [--cell n] [--bar n] [--step n] [--frame unsigned64] [--gamma value]");
            return 2;
        }
        try {
            var pattern = PatternFrame.Pattern.valueOf(args[0].toUpperCase(Locale.ROOT));
            int width = Integer.parseInt(args[1]), height = Integer.parseInt(args[2]);
            Path output = Path.of(args[3]);
            if (output.getFileName() == null || !output.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                throw new IllegalArgumentException("Output must have .png extension");
            int cell = pattern == PatternFrame.Pattern.FRAME_LABEL ? 4 : 32, bar = Math.min(16, width), step = 1; long frameId = 0; double gamma = 2.2;
            var seen = new HashSet<String>();
            for (int i = 4; i < args.length; i += 2) {
                if (!seen.add(args[i])) throw new IllegalArgumentException("Repeated option: " + args[i]);
                switch (args[i]) {
                    case "--cell" -> cell = Integer.parseInt(args[i + 1]);
                    case "--bar" -> bar = Integer.parseInt(args[i + 1]);
                    case "--step" -> step = Integer.parseInt(args[i + 1]);
                    case "--frame" -> frameId = Long.parseUnsignedLong(args[i + 1]);
                    case "--gamma" -> gamma = Double.parseDouble(args[i + 1]);
                    default -> throw new IllegalArgumentException("Unknown option: " + args[i]);
                }
            }
            if (seen.contains("--gamma") && pattern != PatternFrame.Pattern.GAMMA_RAMP_H && pattern != PatternFrame.Pattern.GAMMA_RAMP_V)
                throw new IllegalArgumentException("--gamma requires GAMMA_RAMP_H or GAMMA_RAMP_V");
            var spec = new PatternFrame.Spec(pattern, width, height, cell, bar, step, frameId, gamma);
            new PatternFrame(spec, PatternFrame.Budget.DEFAULT).writePng(output, () -> false);
            out.printf("PNG %dx%d %s, frame %s: %s%n", width, height, pattern, Long.toUnsignedString(frameId), output.toAbsolutePath());
            return 0;
        } catch (IOException | IllegalArgumentException | CancellationException e) {
            error.println("Cannot export pattern: " + e.getMessage());
            return 2;
        }
    }
    private AtpgCli() {}
}
