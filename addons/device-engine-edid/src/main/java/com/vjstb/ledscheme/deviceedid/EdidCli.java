package com.vjstb.ledscheme.deviceedid;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Read-only offline entry point. Exit 0: implemented checks pass; 1: detected issue; 2: input/I/O. */
public final class EdidCli {
    public static void main(String[] args) { System.exit(run(args, System.out, System.err)); }

    public static int run(String[] args, PrintStream out, PrintStream error) {
        if (args.length != 1) {
            error.println("Usage: java -jar edid-reader.jar input.bin|input.hex");
            return 2;
        }
        try {
            Path file = Path.of(args[0]);
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            boolean hex = name.endsWith(".hex");
            if (!hex && !name.endsWith(".bin")) throw new IllegalArgumentException("Expected .bin or .hex file");
            if (!Files.isRegularFile(file)) throw new IllegalArgumentException("Expected a regular file");
            int limit = hex ? EdidReader.MAX_HEX_CHARS : EdidReader.MAX_BYTES;
            byte[] data;
            try (var stream = Files.newInputStream(file)) { data = stream.readNBytes(limit + 1); }
            if (data.length > limit) throw new IllegalArgumentException("Input exceeds size limit");
            EdidReader.Document document = hex
                    ? EdidReader.readHex(new String(data, StandardCharsets.US_ASCII)) : EdidReader.read(data);
            out.printf("EDID %d.%d; blocks=%d; declared extensions=%d%n", document.version(), document.revision(),
                    document.blocks().size(), document.declaredExtensions());
            out.println("Implemented checks: " + (document.checksPassed() ? "PASS" : "FAIL")
                    + "; partial interpretation, not a conformance or device-compatibility result");
            if (document.identity() != null) out.println("Identity: " + document.identity());
            for (var block : document.blocks()) out.println("Block: " + block);
            for (var timing : document.timings()) out.println("DTD (vertical values as encoded): " + timing);
            for (var issue : document.issues()) out.println(issue.severity() + ": " + issue.code()
                    + " block=" + issue.block() + " offset=" + issue.offset());
            return document.checksPassed() ? 0 : 1;
        } catch (IOException | IllegalArgumentException e) {
            error.println("Cannot read EDID: " + e.getMessage());
            return 2;
        }
    }
    private EdidCli() {}
}
