package com.vjstb.ledscheme.devicepixera;

import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** JSON/TCP pxr1 framing only. Not TCP(dl), HTTP, or binary API payloads.
 * One decoder per connection; poison/EOF cannot be reset within a stream. */
public final class PxrFrames implements AutoCloseable {
    public static final int MAX_PAYLOAD=262_144,MAX_CHUNK=65_536;
    private static final byte[] TAG="pxr1".getBytes(StandardCharsets.US_ASCII);
    private final byte[] header=new byte[8];
    private int headerUsed,payloadUsed;
    private byte[] payload;
    private boolean closed;
    public static byte[] encode(byte[] bytes) {
        Objects.requireNonNull(bytes);if(bytes.length==0||bytes.length>MAX_PAYLOAD)throw new IllegalArgumentException("pixera_payload_size");
        return ByteBuffer.allocate(bytes.length+8).order(ByteOrder.LITTLE_ENDIAN).put(TAG).putInt(bytes.length).put(bytes).array();
    }
    public synchronized List<byte[]> feed(byte[] bytes)throws IOException {
        Objects.requireNonNull(bytes);if(closed)throw new IOException("pixera_frame_closed");
        if(bytes.length>MAX_CHUNK)throw new IllegalArgumentException("pixera_chunk_size");
        var frames=new ArrayList<byte[]>();int offset=0;
        while(offset<bytes.length) {
            // TCP may coalesce any number of frames. The chunk byte bound also
            // bounds the result count; a fixed batch count would reject valid streams.
            if(headerUsed<8) {
                int count=Math.min(8-headerUsed,bytes.length-offset);System.arraycopy(bytes,offset,header,headerUsed,count);headerUsed+=count;offset+=count;
                if(headerUsed<8)continue;
                for(int i=0;i<4;i++)if(header[i]!=TAG[i])throw poison("tag");
                long size=Integer.toUnsignedLong(ByteBuffer.wrap(header,4,4).order(ByteOrder.LITTLE_ENDIAN).getInt());
                if(size==0||size>MAX_PAYLOAD)throw poison("size");
                payload=new byte[(int)size];payloadUsed=0;
            }
            int count=Math.min(payload.length-payloadUsed,bytes.length-offset);System.arraycopy(bytes,offset,payload,payloadUsed,count);payloadUsed+=count;offset+=count;
            if(payloadUsed==payload.length){frames.add(payload);payload=null;payloadUsed=0;headerUsed=0;}
        }
        return List.copyOf(frames);
    }
    /** EOF with even one incomplete header/payload byte is an error. */
    public synchronized void end()throws IOException {
        if(closed)throw new IOException("pixera_frame_closed");
        if(headerUsed!=0||payload!=null)throw poison("truncated");close();
    }
    private IOException poison(String reason){close();return new IOException("pixera_frame_"+reason);}
    @Override public synchronized void close(){closed=true;payload=null;payloadUsed=0;headerUsed=0;Arrays.fill(header,(byte)0);}
}
