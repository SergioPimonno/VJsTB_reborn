package com.vjstb.ledscheme.devicendi;

import java.util.Objects;

/** Stable source ownership. This Java boundary has no native implementation or automatic initialization. */
public final class NdiSenderSession implements AutoCloseable {
    public record Options(String name,NdiFormat format) {
        public Options {
            Objects.requireNonNull(name);Objects.requireNonNull(format);
            if(name.isBlank()||name.length()>253||name.codePoints().anyMatch(c->Character.isISOControl(c)||"\\/:*?\"<>|".indexOf(c)>=0))
                throw new IllegalArgumentException("Invalid source name");
        }
    }
    /** Factory and transport are project contracts, not NDI SDK function signatures. */
    public interface Factory {
        /** A failed acquisition must clean up its own partially created resources. */
        Transport open(Options options)throws Exception;
    }
    public interface Transport extends AutoCloseable {
        /** Must stop using the frame before return or throw; async native code must synchronize internally. */
        void send(NdiVideoFrame frame)throws Exception;
        /** Must stop using ALL frames before returning, including after a failed send. */
        void close()throws Exception;
    }
    public enum State { IDLE, ACTIVE, FAILED, CLOSED }
    private final Factory factory;
    private State state=State.IDLE;
    private Options options;
    private Transport transport;

    public NdiSenderSession(Factory factory){this.factory=Objects.requireNonNull(factory);}
    public synchronized State state(){return state;}
    public synchronized void start(Options selected)throws Exception {
        if(state==State.CLOSED)throw new IllegalStateException("Sender is closed");
        Objects.requireNonNull(selected);
        if(state==State.ACTIVE) {
            if(selected.equals(options))return;
            throw new IllegalStateException("Stop sender before changing name or format");
        }
        if(state==State.FAILED)throw new IllegalStateException("Stop failed sender before restarting");
        try{transport=Objects.requireNonNull(factory.open(selected));options=selected;state=State.ACTIVE;}
        catch(Exception failure){state=State.FAILED;throw failure;}
    }
    /** Takes frame ownership on every path. Call from an output worker, never the Swing EDT. */
    public synchronized void send(NdiVideoFrame frame)throws Exception {
        Objects.requireNonNull(frame);
        try(frame) {
            if(state!=State.ACTIVE)throw new IllegalStateException("Sender is not active");
            if(!frame.format().equals(options.format()))throw new IllegalArgumentException("Frame format changed; explicit restart required");
            if(frame.closed())throw new IllegalArgumentException("Frame lease is closed");
            try{transport.send(frame);}
            catch(Exception failure) {
                state=State.FAILED;
                try{releaseTransport();}catch(Exception cleanup){failure.addSuppressed(cleanup);}
                throw failure;
            }
        }
    }
    private void releaseTransport()throws Exception {
        if(transport!=null)transport.close();
        transport=null;options=null; // Keep failed cleanup owned so stop/close can retry.
    }
    public synchronized void stop()throws Exception {
        if(state==State.CLOSED)return;
        try{releaseTransport();state=State.IDLE;}
        catch(Exception failure){state=State.FAILED;throw failure;}
    }
    public synchronized void close()throws Exception {
        if(state==State.CLOSED)return;
        try{releaseTransport();state=State.CLOSED;}
        catch(Exception failure){state=State.FAILED;throw failure;}
    }
}
