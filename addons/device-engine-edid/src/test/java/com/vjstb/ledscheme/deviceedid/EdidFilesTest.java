package com.vjstb.ledscheme.deviceedid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

/** Preserve unknown/damaged bytes across files and distinguish absence from a zero byte in diffs. */
class EdidFilesTest {
    @TempDir Path temp;
    private static byte[] extended() throws Exception {
        byte[] bytes = Arrays.copyOf(EdidReaderTest.fixture(), 256);
        bytes[126] = 1; EdidReaderTest.checksum(bytes, 0);
        bytes[128] = (byte) 0xf0; bytes[137] = (byte) 0x9a; EdidReaderTest.checksum(bytes, 1);
        return bytes;
    }
    @ParameterizedTest @ValueSource(strings = {"bin", "hex"})
    void preservesUnknownExtensionsAndDamagedChecksum(String extension) throws Exception {
        byte[] bytes = extended(); bytes[255] ^= 1;
        var document = EdidReader.read(bytes); assertFalse(document.checksPassed());
        Path target = temp.resolve("copy." + extension); EdidFiles.writeNew(document, target);
        var copy = EdidFiles.read(target);
        assertArrayEquals(bytes, copy.bytes()); assertFalse(copy.checksPassed());
        assertTrue(EdidDiff.compare(document, copy).identical());
    }
    @Test void refusesExistingTargetAndMissingOutputDirectory() throws Exception {
        var document = EdidReader.read(EdidReaderTest.fixture());
        Path target = temp.resolve("keep.bin"); Files.writeString(target, "keep");
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> EdidFiles.writeNew(document, target));
        assertEquals("keep", Files.readString(target));
        assertThrows(java.io.IOException.class, () -> EdidFiles.writeNew(document, temp.resolve("missing/out.bin")));
        try (var files = Files.list(temp)) { assertEquals(1, files.count()); }
    }
    @Test void validatesExtensionsRootDirectoryAndInputSize() throws Exception {
        var document = EdidReader.read(EdidReaderTest.fixture());
        assertThrows(IllegalArgumentException.class, () -> EdidFiles.read(temp.getRoot()));
        assertThrows(IllegalArgumentException.class, () -> EdidFiles.writeNew(document, temp.getRoot()));
        assertThrows(IllegalArgumentException.class, () -> EdidFiles.writeNew(document, temp.resolve("out.txt")));
        Path huge = temp.resolve("huge.bin"); Files.write(huge, new byte[EdidReader.MAX_BYTES + 1]);
        assertThrows(IllegalArgumentException.class, () -> EdidFiles.read(huge));
        Path dir = temp.resolve("directory.bin"); Files.createDirectory(dir);
        assertThrows(IllegalArgumentException.class, () -> EdidFiles.read(dir));
    }
    @Test void changedBytesReportExactOffsetsAndUnsignedValues() throws Exception {
        byte[] original = EdidReaderTest.fixture(), changed = original.clone();
        changed[10] = (byte) 0xfe; EdidReaderTest.checksum(changed, 0);
        var diff = EdidDiff.compare(EdidReader.read(original), EdidReader.read(changed));
        assertFalse(diff.identical()); assertEquals(2, diff.changes().size());
        assertEquals(new EdidDiff.Change(10, 0x34, 0xfe), diff.changes().getFirst());
        assertEquals(127, diff.changes().getLast().offset());
        assertThrows(UnsupportedOperationException.class, () -> diff.changes().clear());
    }
    @Test void addedRemovedAndZeroBytesAreDistinct() throws Exception {
        var base = EdidReader.read(EdidReaderTest.fixture()); var ext = EdidReader.read(extended());
        var added = EdidDiff.compare(base, ext);
        assertEquals(128, added.beforeBytes()); assertEquals(256, added.afterBytes());
        var zero = added.changes().stream().filter(c -> c.offset() == 129).findFirst().orElseThrow();
        assertNull(zero.before()); assertEquals(0, zero.after());
        assertEquals(1, zero.block()); assertEquals(1, zero.offsetInBlock());
        var removed = EdidDiff.compare(ext, base).changes().stream().filter(c -> c.offset() == 129).findFirst().orElseThrow();
        assertEquals(0, removed.before()); assertNull(removed.after());
    }
}
