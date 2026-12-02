package com.vjstb.ledscheme.deviceedid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class EdidCliTest {
    @TempDir Path temp;
    private int run(String... args) {
        return EdidCli.run(args, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));
    }
    @Test void readsBinAndHexWithoutChangingInput() throws Exception {
        byte[] bytes = EdidReaderTest.fixture();
        Path bin = temp.resolve("source.bin"), hex = temp.resolve("source.HEX");
        Files.write(bin, bytes); Files.writeString(hex, EdidReader.read(bytes).hex());
        assertEquals(0, run(bin.toString())); assertEquals(0, run(hex.toString()));
        assertArrayEquals(bytes, Files.readAllBytes(bin));
    }
    @Test void reportsDetectedChecksumFailure() throws Exception {
        byte[] bytes = EdidReaderTest.fixture(); bytes[127] ^= 1;
        Path file = temp.resolve("bad.bin"); Files.write(file, bytes);
        assertEquals(1, run(file.toString())); assertArrayEquals(bytes, Files.readAllBytes(file));
    }
    @Test void refusesMissingMalformedAndOversizedInputs() throws Exception {
        assertEquals(2, run()); assertEquals(2, run("a", "b"));
        assertEquals(2, run(temp.resolve("missing.bin").toString()));
        assertEquals(2, run(temp.toString()));
        Path shortFile = temp.resolve("short.bin"); Files.write(shortFile, new byte[127]);
        assertEquals(2, run(shortFile.toString()));
        Path largeFile = temp.resolve("large.hex"); Files.writeString(largeFile, " ".repeat(EdidReader.MAX_HEX_CHARS + 1));
        assertEquals(2, run(largeFile.toString()));
        assertEquals(2, run(temp.getRoot().toString()));
    }
    @Test void convertsBinHexAndComparesWithoutChangingSource() throws Exception {
        Path source = temp.resolve("source.bin"), hex = temp.resolve("out.hex"), back = temp.resolve("back.bin");
        byte[] bytes = EdidReaderTest.fixture(); Files.write(source, bytes);
        assertEquals(0, run("inspect", source.toString()));
        assertEquals(0, run("convert", source.toString(), hex.toString()));
        assertEquals(0, run("convert", hex.toString(), back.toString()));
        assertArrayEquals(bytes, Files.readAllBytes(back)); assertArrayEquals(bytes, Files.readAllBytes(source));
        assertEquals(0, run("diff", source.toString(), hex.toString()));
        assertEquals(2, run("convert", source.toString(), source.toString()));
        assertArrayEquals(bytes, Files.readAllBytes(source));
    }
    @Test void damagedConversionIsExplicitlyReportedAndNotRepaired() throws Exception {
        Path source = temp.resolve("damaged.bin"), output = temp.resolve("damaged.hex");
        byte[] bytes = EdidReaderTest.fixture(); bytes[127] ^= 1; Files.write(source, bytes);
        assertEquals(1, run("convert", source.toString(), output.toString()));
        assertArrayEquals(bytes, EdidFiles.read(output).bytes());
        assertEquals(1, run("diff", source.toString(), output.toString()));
    }
    @Test void differenceOutputIsBoundedAndReportsAbsentBytes() throws Exception {
        Path left = temp.resolve("before.bin"), right = temp.resolve("after.bin");
        byte[] a = EdidReaderTest.fixture(), b = java.util.Arrays.copyOf(a, 256);
        b[126] = 1; EdidReaderTest.checksum(b, 0); b[128] = 2; EdidReaderTest.checksum(b, 1);
        Files.write(left, a); Files.write(right, b);
        var output = new ByteArrayOutputStream(); var error = new ByteArrayOutputStream();
        assertEquals(1, EdidCli.run(new String[]{"diff", left.toString(), right.toString()}, new PrintStream(output), new PrintStream(error)));
        String text = output.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.contains("absent ->")); assertTrue(text.contains("Further changes omitted:"));
        assertTrue(text.lines().count() <= 67); assertEquals(0, error.size());
    }
}
