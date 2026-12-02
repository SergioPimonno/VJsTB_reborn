package com.vjstb.ledscheme.deviceedid;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;

/** Offline entry point. Exit 0: checks pass/equal; 1: issues or differences; 2: input/I/O. */
public final class EdidCli {
    public static void main(String[] args) { System.exit(run(args, System.out, System.err)); }

    public static int run(String[] args, PrintStream out, PrintStream error) {
        try {
            if (args.length == 1 || (args.length == 2 && args[0].equals("inspect"))) {
                var document = EdidFiles.read(Path.of(args[args.length - 1]));
                inspect(document, out);
                return document.checksPassed() ? 0 : 1;
            }
            if (args.length == 3 && args[0].equals("convert")) {
                var document = EdidFiles.read(Path.of(args[1]));
                EdidFiles.writeNew(document, Path.of(args[2]));
                out.println("Exported exact original bytes; checksums were not repaired: " + Path.of(args[2]).toAbsolutePath());
                inspect(document, out);
                return document.checksPassed() ? 0 : 1;
            }
            if (args.length == 3 && args[0].equals("diff")) {
                var before = EdidFiles.read(Path.of(args[1])); var after = EdidFiles.read(Path.of(args[2]));
                var diff = EdidDiff.compare(before, after);
                out.printf("Byte comparison: %s; %d -> %d bytes; changed offsets=%d%n",
                        diff.identical() ? "IDENTICAL" : "DIFFERENT", diff.beforeBytes(), diff.afterBytes(), diff.changes().size());
                out.printf("Implemented checks: before=%s; after=%s; not a conformance result%n", before.checksPassed(), after.checksPassed());
                for (var c : diff.changes().stream().limit(64).toList())
                    out.printf("block=%d offset=%d absolute=%d: %s -> %s%n", c.block(), c.offsetInBlock(), c.offset(), octet(c.before()), octet(c.after()));
                if (diff.changes().size() > 64) out.println("Further changes omitted: " + (diff.changes().size() - 64));
                return diff.identical() && before.checksPassed() && after.checksPassed() ? 0 : 1;
            }
            if (args.length == 15 && args[0].equals("set-dtd")) {
                var source = EdidFiles.read(Path.of(args[1]));
                var timing = new EdidTimingEditor.Timing(Long.parseLong(args[4]), Integer.parseInt(args[5]), Integer.parseInt(args[6]),
                        Integer.parseInt(args[7]), Integer.parseInt(args[8]), Integer.parseInt(args[9]), Integer.parseInt(args[10]),
                        Integer.parseInt(args[11]), Integer.parseInt(args[12]), positive(args[13]), positive(args[14]));
                var result = EdidTimingEditor.replace(source, Integer.parseInt(args[3]), timing);
                EdidFiles.writeNew(result.document(), Path.of(args[2]));
                out.println("Saved calculated DTD; base checksum updated. Other modes/ranges/extensions were preserved, not reconciled.");
                out.println("Changed byte offsets: " + result.diff().changes().stream().map(EdidDiff.Change::offset).toList());
                result.limitations().forEach(out::println); inspect(result.document(), out);
                return result.document().checksPassed() ? 0 : 1;
            }
            error.println("Usage: java -jar edid-reader.jar [inspect] input.bin|input.hex");
            error.println("       java -jar edid-reader.jar convert input.bin|hex output.bin|hex");
            error.println("       java -jar edid-reader.jar diff before.bin|hex after.bin|hex");
            error.println("       java -jar edid-reader.jar set-dtd input.bin|hex output.bin|hex slot clockHz hActive hBlank vActive vBlank hFront hSync vFront vSync hPolarity vPolarity");
            error.println("       slot=0..3; polarity=+ or -; exact 10 kHz clock steps; existing progressive DTD required");
            return 2;
        } catch (IOException | IllegalArgumentException e) {
            error.println("Cannot process EDID: " + e.getMessage());
            return 2;
        }
    }
    private static boolean positive(String text) {
        if (!text.equals("+") && !text.equals("-")) throw new IllegalArgumentException("Polarity must be + or -");
        return text.equals("+");
    }
    private static String octet(Integer value) { return value == null ? "absent" : "%02X".formatted(value); }
    private static void inspect(EdidReader.Document document, PrintStream out) {
        out.printf("EDID %d.%d; blocks=%d; declared extensions=%d%n", document.version(), document.revision(),
                document.blocks().size(), document.declaredExtensions());
        out.println("Implemented checks: " + (document.checksPassed() ? "PASS" : "FAIL")
                + "; partial interpretation, not a conformance or device-compatibility result");
        if (document.identity() != null) out.println("Identity: " + document.identity());
        for (var block : document.blocks()) out.println("Block: " + block);
        for (var timing : document.timings()) out.println("DTD (vertical values as encoded): " + timing);
        for (var extension : document.extensions()) out.println("Extension (partial): " + extension);
        for (var issue : document.issues()) out.println(issue.severity() + ": " + issue.code()
                + " block=" + issue.block() + " offset=" + issue.offset());
    }
    private EdidCli() {}
}
