package com.vjstb.ledscheme.devicendi;

import java.util.Objects;

/** Metadata and receiver-side counters remain separate from arrival age and application skips. */
public final class NdiReceiveMetrics {
    public record Source(String name,String address) {
        public Source {
            if(name==null||name.isBlank()||name.length()>4096||address==null||address.isBlank()||address.length()>4096
                    ||name.indexOf('\0')>=0||address.indexOf('\0')>=0)throw new IllegalArgumentException("Exact source identity required");
        }
    }
    public record Counts(long video,long audio,long metadata) {
        public Counts {if(video<0||audio<0||metadata<0)throw new IllegalArgumentException("Negative frame counters");}
        boolean lessThan(Counts other){return video<other.video||audio<other.audio||metadata<other.metadata;}
    }
    public record Performance(Counts received,Counts receiverDropped,Counts queued) {
        public Performance {Objects.requireNonNull(received);Objects.requireNonNull(receiverDropped);Objects.requireNonNull(queued);}
    }
    public record Delta(Counts received,Counts receiverDropped) {}
    public enum VideoState { OFF, WAITING, FRESH, STALE }
    public record Snapshot(Source source,String generation,VideoState videoState,NdiFormat format,
                           Long videoAgeNanos,Performance performance,Long performanceAgeNanos,
                           Delta delta,Long deltaIntervalNanos,boolean countersReset,long applicationSkipped) {}
    private final long videoTtlNanos;
    private Source source;
    private String generation;
    private NdiFormat format;
    private Long videoAt,performanceAt;
    private long latestAt,applicationSkipped;
    private Performance performance;
    private Delta delta;
    private Long deltaIntervalNanos;
    private boolean countersReset;

    public NdiReceiveMetrics(long videoTtlNanos) {
        if(videoTtlNanos<1)throw new IllegalArgumentException("Positive video TTL required");
        this.videoTtlNanos=videoTtlNanos;
    }
    /** Explicit selection/generation change starts an empty observation set, never a fake healthy state. */
    public synchronized void select(Source source,String generation,long nowNanos) {
        Objects.requireNonNull(source);
        if(generation==null||generation.isBlank()||generation.length()>256)throw new IllegalArgumentException("Receiver generation required");
        this.source=source;this.generation=generation;format=null;videoAt=null;performanceAt=null;
        latestAt=nowNanos;performance=null;delta=null;deltaIntervalNanos=null;countersReset=false;applicationSkipped=0;
    }
    private void time(long nowNanos) {
        if(source==null)throw new IllegalStateException("Receiver is not selected");
        if(nowNanos-latestAt<0)throw new IllegalArgumentException("Monotonic time moved backwards");
        latestAt=nowNanos;
    }
    public synchronized void video(NdiFormat format,long nowNanos) {
        Objects.requireNonNull(format);time(nowNanos);this.format=format;videoAt=nowNanos;
    }
    public synchronized void performance(Performance value,long nowNanos) {
        Objects.requireNonNull(value);time(nowNanos);
        countersReset=performance!=null&&(value.received().lessThan(performance.received())
                ||value.receiverDropped().lessThan(performance.receiverDropped()));
        delta=performance==null||countersReset?null:new Delta(subtract(value.received(),performance.received()),
                subtract(value.receiverDropped(),performance.receiverDropped()));
        deltaIntervalNanos=delta==null?null:nowNanos-performanceAt;
        performance=value;performanceAt=nowNanos;
    }
    private static Counts subtract(Counts a,Counts b){return new Counts(a.video()-b.video(),a.audio()-b.audio(),a.metadata()-b.metadata());}
    public synchronized void applicationSkipped(long value) {
        if(source==null||value<applicationSkipped)throw new IllegalArgumentException("Application counter decreased or no receiver selected");
        applicationSkipped=value;
    }
    public synchronized Snapshot snapshot(long nowNanos) {
        if(source==null)return new Snapshot(null,null,VideoState.OFF,null,null,null,null,null,null,false,0);
        if(nowNanos-latestAt<0)throw new IllegalArgumentException("Monotonic time moved backwards");
        Long age=videoAt==null?null:nowNanos-videoAt;
        return new Snapshot(source,generation,age==null?VideoState.WAITING:age<videoTtlNanos?VideoState.FRESH:VideoState.STALE,
                format,age,performance,performanceAt==null?null:nowNanos-performanceAt,delta,deltaIntervalNanos,countersReset,applicationSkipped);
    }
    public synchronized void stop(){source=null;generation=null;format=null;performance=null;delta=null;deltaIntervalNanos=null;videoAt=null;performanceAt=null;applicationSkipped=0;countersReset=false;}
}
