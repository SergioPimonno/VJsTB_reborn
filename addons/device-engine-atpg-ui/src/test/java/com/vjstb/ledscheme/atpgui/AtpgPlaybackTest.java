package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Delayed painting and cancellation must not accumulate frames or retain background playback. */
class AtpgPlaybackTest {
    static PatternSequence sequence(PatternFrame.Pattern pattern,long count) {
        return new PatternSequence(new PatternFrame.Spec(pattern,127,63,1,7,3,17),PatternFrame.Budget.DEFAULT,new FrameRate(25,1),count);
    }
    static final class Listener implements AtpgPlayback.Listener {
        final List<AtpgPlayback.Frame> frames=new ArrayList<>();boolean ended;Exception failure;
        public void frame(AtpgPlayback.Frame frame){frames.add(frame);}
        public void ended(Exception failure){ended=true;this.failure=failure;}
    }
    static void settle(AtpgPlayback player)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(player.running()&&System.nanoTime()<end)Thread.sleep(2);
        assertFalse(player.running());
    }
    @Test void blockedUiReceivesOnlyLatestFrameAndCompletionThroughOneQueuedCallback()throws Exception {
        var clock=new AtomicLong();var queue=new LinkedBlockingQueue<Runnable>();var listener=new Listener();var renders=new AtomicInteger();
        var player=new AtpgPlayback(sequence(PatternFrame.Pattern.MOVING_BAR,10),false,listener,
                (f,c)->{renders.incrementAndGet();return f.render(8001,c);},clock::get,clock::addAndGet,queue::add);
        player.start();settle(player);
        assertEquals(1,queue.size());queue.remove().run();
        assertEquals(10,renders.get());assertEquals(1,listener.frames.size());assertEquals(9,listener.frames.getFirst().index());
        assertTrue(listener.ended);assertNull(listener.failure);assertEquals(0,queue.size());player.close();
    }
    @Test void delayedRendererSkipsObsoleteFramesInsteadOfCatchingUp()throws Exception {
        var clock=new AtomicLong();var indices=new CopyOnWriteArrayList<Long>();var queue=new LinkedBlockingQueue<Runnable>();var listener=new Listener();
        var player=new AtpgPlayback(sequence(PatternFrame.Pattern.MOVING_BAR,10),false,listener,
                (f,c)->{indices.add(f.spec().frameId()-17);clock.addAndGet(125_000_000);return f.render(8001,c);},clock::get,clock::addAndGet,queue::add);
        player.start();settle(player);queue.remove().run();
        assertEquals(List.of(0L,3L,6L,9L),indices);assertTrue(listener.ended);
    }
    @Test void staticPatternReusesItsImageWithoutRepeatedAllocation()throws Exception {
        var clock=new AtomicLong();var queue=new LinkedBlockingQueue<Runnable>();var renders=new AtomicInteger();var listener=new Listener();
        var player=new AtpgPlayback(sequence(PatternFrame.Pattern.COLOR_BARS,20),false,listener,
                (f,c)->{renders.incrementAndGet();return f.render(8001,c);},clock::get,clock::addAndGet,queue::add);
        player.start();settle(player);queue.remove().run();
        assertEquals(1,renders.get());assertEquals(19,listener.frames.getFirst().index());assertTrue(listener.ended);
    }
    @Test void closeDuringRenderInterruptsAndDiscardsQueuedAndLateFrames()throws Exception {
        var entered=new CountDownLatch(1);var released=new CountDownLatch(1);var queue=new LinkedBlockingQueue<Runnable>();var listener=new Listener();
        var player=new AtpgPlayback(sequence(PatternFrame.Pattern.MOVING_BAR,10),true,listener,
                (f,c)->{entered.countDown();try{released.await();}catch(InterruptedException ignored){}assertTrue(c.getAsBoolean());return new BufferedImage(1,1,1);},
                System::nanoTime,n->{},queue::add);
        try {player.start();assertTrue(entered.await(2,TimeUnit.SECONDS));player.close();released.countDown();settle(player);
            while(!queue.isEmpty())queue.remove().run();assertTrue(listener.frames.isEmpty());assertFalse(listener.ended);}
        finally{player.close();released.countDown();}
    }
    @Test void closeInterruptsTheWaitForVerySlowFps()throws Exception {
        var first=new CountDownLatch(1);var listener=new Listener();var queue=new LinkedBlockingQueue<Runnable>();
        var s=new PatternSequence(sequence(PatternFrame.Pattern.RED,1).first(),PatternFrame.Budget.DEFAULT,new FrameRate(1,1000),1);
        var player=new AtpgPlayback(s,true,listener,(f,c)->{first.countDown();return f.render(8001,c);},
                System::nanoTime,java.util.concurrent.locks.LockSupport::parkNanos,queue::add);
        try{player.start();assertTrue(first.await(2,TimeUnit.SECONDS));player.close();settle(player);while(!queue.isEmpty())queue.remove().run();assertTrue(listener.frames.isEmpty());}
        finally{player.close();}
    }
    @Test void rendererFailureFinishesAndDoesNotStartAnotherFrame()throws Exception {
        var queue=new LinkedBlockingQueue<Runnable>();var listener=new Listener();
        var player=new AtpgPlayback(sequence(PatternFrame.Pattern.MOVING_BAR,10),true,listener,
                (f,c)->{throw new IllegalStateException("render failed");},System::nanoTime,n->{},queue::add);
        player.start();settle(player);queue.remove().run();assertTrue(listener.ended);assertInstanceOf(IllegalStateException.class,listener.failure);
        assertTrue(listener.frames.isEmpty());assertThrows(IllegalStateException.class,player::start);player.close();
    }
    @Test void oversizedPlaybackFailsBeforeWorkerOrRenderer() {
        var spec=new PatternFrame.Spec(PatternFrame.Pattern.WHITE,8192,4096,1,1,1,0);
        var sequence=new PatternSequence(spec,PatternFrame.Budget.DEFAULT,new FrameRate(25,1),1);
        assertThrows(IllegalArgumentException.class,()->new AtpgPlayback(sequence,false,new Listener()));
    }
}
