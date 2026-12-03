package com.vjstb.ledscheme.deviceatpg;

import java.math.BigInteger;
import java.util.Objects;

/** Latest due frame on a finite or looping timeline; no clocks, threads or presentation claims. */
public final class PlaybackTiming {
    public record Position(long index, long waitNanos, boolean complete) {}
    private static final BigInteger BILLION = BigInteger.valueOf(1_000_000_000L);
    private final FrameRate rate;
    private final long count;
    private final boolean loop;

    public PlaybackTiming(FrameRate rate, long count, boolean loop) {
        this.rate = Objects.requireNonNull(rate);
        if (count < 1) throw new IllegalArgumentException("Frame count must be positive");
        this.count = count;
        this.loop = loop;
    }

    /** elapsedNanos is the subtraction of monotonic timestamps, never a wall-clock reading. */
    public Position at(long elapsedNanos) {
        BigInteger due = rate.frameIndexAtNanos(elapsedNanos);
        BigInteger size = BigInteger.valueOf(count);
        if (!loop && due.compareTo(size) >= 0) return new Position(count - 1, 0, true);
        long index = loop ? due.mod(size).longValueExact() : due.longValueExact();
        BigInteger numerator = BigInteger.valueOf(rate.numerator());
        BigInteger next = due.add(BigInteger.ONE).multiply(BILLION)
                .multiply(BigInteger.valueOf(rate.denominator()))
                .add(numerator.subtract(BigInteger.ONE)).divide(numerator);
        long wait = next.subtract(BigInteger.valueOf(elapsedNanos))
                .min(BigInteger.valueOf(Long.MAX_VALUE)).longValueExact();
        return new Position(index, wait, false);
    }
}
