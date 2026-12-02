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
    }
}
