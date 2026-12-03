package com.vjstb.ledscheme.deviceatpg;

import java.io.*;
import java.math.BigInteger;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Finite deterministic frame source for video/output backends; owns no clock, process, thread or display. */
public final class PatternSequence {
    private static final BigInteger UINT64_MAX=BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
    private final PatternFrame.Spec first;
    private final PatternFrame.Budget budget;
    private final FrameRate rate;
    private final long count;
    public PatternSequence(PatternFrame.Spec first,PatternFrame.Budget budget,FrameRate rate,long count){
        this.first=Objects.requireNonNull(first);this.budget=Objects.requireNonNull(budget);this.rate=Objects.requireNonNull(rate);
        if(count<1)throw new IllegalArgumentException("Frame count must be positive");this.count=count;
        new PatternFrame(first,budget); // Validate dimensions before any backend allocates or writes.
        if(first.pattern()==PatternFrame.Pattern.FRAME_LABEL){
            BigInteger largest=new BigInteger(Long.toUnsignedString(first.frameId())).add(BigInteger.valueOf(count-1)).min(UINT64_MAX);
            spec(largest.longValue()); // Every decimal frame label must fit, including a digit-count transition or uint64 wrap.
        }
    }
    public PatternFrame.Spec first(){return first;}
    public FrameRate rate(){return rate;}
    public long count(){return count;}
    public BigInteger rawBytes(){return BigInteger.valueOf(first.width()).multiply(BigInteger.valueOf(first.height())).multiply(BigInteger.valueOf(3)).multiply(BigInteger.valueOf(count));}
    public BigInteger durationNanosCeiling(){return rate.deadlineNanos(count);}
    private PatternFrame.Spec spec(long frameId){return new PatternFrame.Spec(first.pattern(),first.width(),first.height(),first.cell(),first.barWidth(),first.step(),frameId,first.gamma());}
    public PatternFrame frame(long index){
        if(index<0||index>=count)throw new IndexOutOfBoundsException("Frame index outside sequence");
        return new PatternFrame(spec(first.frameId()+index),budget); // Intentional unsigned64 wrap.
    }
    /** Packed R,G,B rows, no padding. Caller owns the stream and must choose an explicit total-byte budget. */
    public void writeRgb24(OutputStream destination,long maxBytes,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        Objects.requireNonNull(destination);Objects.requireNonNull(cancelled);Objects.requireNonNull(progress);
        if(maxBytes<1||rawBytes().compareTo(BigInteger.valueOf(maxBytes))>0)throw new IllegalArgumentException("Sequence exceeds the output byte budget");
        for(long index=0;index<count;index++){
            if(cancelled.getAsBoolean())throw new CancellationException("Sequence export cancelled");
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Sequence export interrupted");
            frame(index).writeRgb24(destination,cancelled);progress.accept(index+1);
        }
    }
}
