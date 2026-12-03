package com.vjstb.ledscheme.deviceatpg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

/** Verify the user-facing CLI creates the requested file without a GUI or overwrite. */
class AtpgCliTest {
    @TempDir Path temp;
    private int run(String... args) {
        return AtpgCli.run(args, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));
    }
    @Test void exportsUnsignedFrameAndRefusesOverwrite() throws Exception {
        Path png = temp.resolve("frame.png");
        String[] args = {"frame_id", "16", "16", png.toString(), "--cell", "2", "--frame", "18446744073709551615"};
        assertEquals(0, run(args)); var image = ImageIO.read(png.toFile());
        assertEquals(0xffffff, image.getRGB(15, 15) & 0xffffff);
        byte[] before = Files.readAllBytes(png); assertEquals(2, run(args)); assertArrayEquals(before, Files.readAllBytes(png));
    }
    @Test void malformedArgumentsDoNotCreateOutput() {
        String path = temp.resolve("not-created.png").toString();
        assertEquals(2, run()); assertEquals(2, run("unknown", "10", "10", path));
        assertEquals(2, run("red", "-1", "10", path));
        assertEquals(2, run("red", "10", "10", path, "--cell", "0"));
        assertEquals(2, run("red", "10", "10", path, "--cell", "2", "--cell", "3"));
        assertEquals(2, run("red", "10", "10", path, "--frame", "-1"));
        assertEquals(2, run("red", "10", "10", path, "--unknown", "2"));
        assertEquals(2, run("red", "10", "10", temp.getRoot().toString()));
        assertFalse(Files.exists(Path.of(path)));
    }
    @Test void exportsGammaAndRejectsIrrelevantOrInvalidGamma() throws Exception {
        Path png = temp.resolve("gamma.png");
        assertEquals(0, run("gamma_ramp_h", "5", "2", png.toString(), "--gamma", "2"));
        var image = ImageIO.read(png.toFile()); assertEquals(0x808080, image.getRGB(1, 1) & 0xffffff);
        String missing = temp.resolve("missing.png").toString();
        for (String gamma : new String[]{"0", "NaN", "Infinity", "-2", "bad"})
            assertEquals(2, run("gamma_ramp_v", "5", "5", missing, "--gamma", gamma));
        assertEquals(2, run("red", "5", "5", missing, "--gamma", "2.2")); assertFalse(Files.exists(Path.of(missing)));
    }
    @Test void decimalUnsignedLabelIsExportedAndTooSmallFrameRefused() throws Exception {
        Path png = temp.resolve("label.png");
        assertEquals(0, run("frame_label", "238", "14", png.toString(), "--cell", "2", "--frame", "18446744073709551615"));
        var image = ImageIO.read(png.toFile()); assertEquals(0xffffff, image.getRGB(237, 0) & 0xffffff);
        Path shortFile = temp.resolve("short.png");
        assertEquals(2, run("frame_label", "237", "14", shortFile.toString(), "--cell", "2", "--frame", "18446744073709551615"));
        assertFalse(Files.exists(shortFile));
    }
}
