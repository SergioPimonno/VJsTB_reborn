package com.vjstb.ledscheme.deviceedid;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Exact byte comparison; semantic equivalence or device compatibility is deliberately not inferred. */
public final class EdidDiff {
    /** Null before/after means the byte is absent, not a byte containing zero. */
    public record Change(int offset, Integer before, Integer after) {
        public int block() { return offset / EdidReader.BLOCK_BYTES; }
        public int offsetInBlock() { return offset % EdidReader.BLOCK_BYTES; }
    }
    public record Result(int beforeBytes, int afterBytes, List<Change> changes) {
        public Result { changes = List.copyOf(changes); }
        public boolean identical() { return changes.isEmpty(); }
    }
    public static Result compare(EdidReader.Document before, EdidReader.Document after) {
        Objects.requireNonNull(before); Objects.requireNonNull(after);
        byte[] a = before.bytes(), b = after.bytes();
        var changes = new ArrayList<Change>();
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            Integer av = i < a.length ? a[i] & 255 : null;
            Integer bv = i < b.length ? b[i] & 255 : null;
            if (!Objects.equals(av, bv)) changes.add(new Change(i, av, bv));
        }
        return new Result(a.length, b.length, changes);
    }
    private EdidDiff() {}
}
