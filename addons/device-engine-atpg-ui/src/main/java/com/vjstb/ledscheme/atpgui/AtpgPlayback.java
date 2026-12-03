package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.*;
import javax.swing.SwingUtilities;

/** One explicit playback worker and a latest-only EDT mailbox. No worker exists before start. */
final class AtpgPlayback implements AutoCloseable {
    static final long MAX_PIXELS = 16_777_216;
    record Frame(long index, long id, BufferedImage image) {}
    interface Listener {
        void frame(Frame frame);
        void ended(Exception failure);
    }
    interface Renderer { BufferedImage render(PatternFrame frame, BooleanSupplier cancelled); }
    private record Delivery(Frame frame, boolean ended, Exception failure) {}
    private final PatternSequence sequence;
    private final PlaybackTiming timing;
    private final Listener listener;
    private final Renderer renderer;
    private final LongSupplier clock;
    private final LongConsumer sleeper;
    private final Consumer<Runnable> dispatch;
    private final AtomicBoolean cancelled = new AtomicBoolean(), queued = new AtomicBoolean();
    private final AtomicReference<Delivery> mailbox = new AtomicReference<>();
    private boolean started;
    private volatile Thread worker;

    AtpgPlayback(PatternSequence sequence, boolean loop, Listener listener) {
        this(sequence,loop,listener,(frame,cancel)->frame.render(MAX_PIXELS,cancel),
                System::nanoTime,LockSupport::parkNanos,SwingUtilities::invokeLater);
    }
    AtpgPlayback(PatternSequence sequence, boolean loop, Listener listener, Renderer renderer,
                 LongSupplier clock, LongConsumer sleeper, Consumer<Runnable> dispatch) {
        this.sequence=Objects.requireNonNull(sequence);this.listener=Objects.requireNonNull(listener);
        this.renderer=Objects.requireNonNull(renderer);this.clock=Objects.requireNonNull(clock);
        this.sleeper=Objects.requireNonNull(sleeper);this.dispatch=Objects.requireNonNull(dispatch);
        if ((long)sequence.first().width()*sequence.first().height()>MAX_PIXELS)
            throw new IllegalArgumentException("Frame exceeds the playback pixel budget");
        timing=new PlaybackTiming(sequence.rate(),sequence.count(),loop);
    }
    synchronized void start() {
        if(started||cancelled.get())throw new IllegalStateException("Playback already started or closed");
        started=true;worker=new Thread(this::run,"AVE-ATPG-playback");worker.setDaemon(true);worker.start();
    }
    private void run() {
        Frame latest=null;Exception failure=null;boolean completed=false;
        try {
            long start=clock.getAsLong(), previous=-1;
            boolean dynamic=switch(sequence.first().pattern()) {
                case MOVING_BAR,FRAME_ID,FRAME_LABEL -> true;
                default -> false;
            };
            BufferedImage staticImage=null;
            while(!cancelled.get()&&!Thread.currentThread().isInterrupted()) {
                long elapsed=clock.getAsLong()-start; // nanoTime wrap is safe for intervals < 292 years.
                var position=timing.at(elapsed);
                if(position.index()!=previous) {
                    BufferedImage image=staticImage!=null?staticImage:renderer.render(sequence.frame(position.index()),cancelled::get);
                    if(cancelled.get())break;
                    if(!dynamic)staticImage=image;
                    latest=new Frame(position.index(),sequence.first().frameId()+position.index(),image);
                    offer(new Delivery(latest,false,null));previous=position.index();
                }
                if(position.complete())break;
                // Rendering took time; calculate the next deadline again, never queue catch-up frames.
                var after=timing.at(clock.getAsLong()-start);
                if(after.complete()||after.index()!=previous)continue;
                sleeper.accept(after.waitNanos());
            }
            completed=true;
        } catch(CancellationException ignored) {
            if(!cancelled.get())failure=ignored;
        } catch(Exception error) { failure=error; }
        finally {
            worker=null;
            if(!cancelled.get())offer(new Delivery(latest,true,failure!=null?failure:
                    completed?null:new IllegalStateException("Playback failed")));
        }
    }
    private void offer(Delivery value) {
        if(cancelled.get())return;
        mailbox.set(value);
        if(cancelled.get()){mailbox.set(null);return;}
        schedule();
    }
    private void schedule() {
        if(!cancelled.get()&&queued.compareAndSet(false,true))dispatch.accept(this::drain);
    }
    private void drain() {
        queued.set(false);
        Delivery value=mailbox.getAndSet(null);
        if(cancelled.get()||value==null)return;
        if(value.frame()!=null)listener.frame(value.frame());
        if(value.ended())listener.ended(value.failure());
        if(mailbox.get()!=null)schedule();
    }
    boolean running() { Thread current=worker;return current!=null&&current.isAlive(); }
    public void close() {
        cancelled.set(true);mailbox.set(null);
        Thread current=worker;if(current!=null)current.interrupt();
    }
}
