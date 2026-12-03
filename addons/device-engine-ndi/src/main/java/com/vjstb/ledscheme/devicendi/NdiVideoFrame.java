package com.vjstb.ledscheme.devicendi;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * An exclusive frame lease. After transfer, the previous owner must neither mutate
 * storage nor retain a buffer view. Consumers release once, including replaced/skipped frames.
 */
public final class NdiVideoFrame implements AutoCloseable {
    private final NdiFormat format;
    private final int stride;
    private final long frameId;
    private final ByteBuffer data;
    private final Runnable release;
    private final AtomicBoolean closed=new AtomicBoolean();
    public NdiVideoFrame(NdiFormat format,int stride,long frameId,ByteBuffer data,long maxBytes,Runnable release) {
        this.format=Objects.requireNonNull(format);this.stride=stride;this.frameId=frameId;
        this.release=Objects.requireNonNull(release);
        long bytes=format.bytes(stride,maxBytes);
        Objects.requireNonNull(data);
        if(data.remaining()!=bytes)throw new IllegalArgumentException("Video payload size does not match stride and height");
        this.data=data.slice().asReadOnlyBuffer();
    }
    public NdiFormat format(){return format;}
    public int stride(){return stride;}
    /** Opaque unsigned64 image identifier, not SDK timecode or a measured frame counter. */
    public long frameId(){return frameId;}
    public ByteBuffer data(){
        if(closed.get())throw new IllegalStateException("Frame lease is closed");
        return data.asReadOnlyBuffer();
    }
    public boolean closed(){return closed.get();}
    public void close(){if(closed.compareAndSet(false,true))release.run();}
}
