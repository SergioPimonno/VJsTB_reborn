package com.vjstb.ledscheme.devicendi;

import java.util.Objects;

/** One owned pending frame; replacement counts application skips, never network loss. */
public final class LatestVideoFrame implements AutoCloseable {
    private NdiVideoFrame pending;
    private boolean closed;
    private long skipped;
    /** Ownership transfers even if this mailbox is already closed; release occurs outside its lock. */
    public void offer(NdiVideoFrame frame) {
        Objects.requireNonNull(frame);
        if(frame.closed())throw new IllegalArgumentException("Cannot offer a closed frame");
        NdiVideoFrame release;
        synchronized(this) {
            if(pending==frame)throw new IllegalArgumentException("Frame lease already owned by this mailbox");
            if(closed)release=frame;
            else {
                release=pending;pending=frame;
                if(release!=null&&skipped<Long.MAX_VALUE)skipped++;
            }
        }
        if(release!=null)release.close();
    }
    /** The caller becomes the sole owner and must close the returned frame. */
    public synchronized NdiVideoFrame take(){var value=pending;pending=null;return value;}
    public synchronized long applicationSkipped(){return skipped;}
    public void close(){
        NdiVideoFrame release;
        synchronized(this){if(closed)return;closed=true;release=pending;pending=null;}
        if(release!=null)release.close();
    }
}
