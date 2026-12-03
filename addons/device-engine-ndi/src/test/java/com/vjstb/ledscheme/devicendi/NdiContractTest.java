package com.vjstb.ledscheme.devicendi;

import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Buffer ownership and exact formats must be safe before any SDK receives a pointer. */
class NdiContractTest {
    static NdiFormat format(){return new NdiFormat(4,2,60000,1001,NdiFormat.PixelFormat.RGBX);}
    static NdiVideoFrame frame(long id,AtomicInteger released){return new NdiVideoFrame(format(),16,id,ByteBuffer.allocate(32),32,released::incrementAndGet);}
    @Test void exactRatesNormalizeButDoNotConfuseDecimalAndFractionalFps() {
        assertEquals(format(),new NdiFormat(4,2,120000,2002,NdiFormat.PixelFormat.RGBX));
        assertNotEquals(format(),new NdiFormat(4,2,5994,100,NdiFormat.PixelFormat.RGBX));
        assertEquals(32,format().bytes(16,32));assertEquals(40,format().bytes(20,40));
    }
    @Test void oddDimensionsUnsupportedFormatsAndOverflowFailBeforeAllocation() {
        assertThrows(IllegalArgumentException.class,()->new NdiFormat(3,2,25,1,NdiFormat.PixelFormat.RGBX));
        assertThrows(IllegalArgumentException.class,()->new NdiFormat(4,0,25,1,NdiFormat.PixelFormat.RGBX));
        assertThrows(IllegalArgumentException.class,()->new NdiFormat(4,2,0,1,NdiFormat.PixelFormat.RGBX));
        assertThrows(ArithmeticException.class,()->new NdiFormat(1_000_000_000,1,25,1,NdiFormat.PixelFormat.RGBX));
        assertThrows(IllegalArgumentException.class,()->format().bytes(15,100));assertThrows(IllegalArgumentException.class,()->format().bytes(18,100));
        assertThrows(IllegalArgumentException.class,()->format().bytes(16,31));
        assertThrows(IllegalArgumentException.class,()->new NdiFormat(4,Integer.MAX_VALUE,25,1,NdiFormat.PixelFormat.RGBX).bytes(16,Long.MAX_VALUE));
    }
    @Test void frameCapturesBufferRangeAndPositionButCannotMutateOrReadAfterRelease() {
        var backing=ByteBuffer.allocate(40);backing.position(4);backing.limit(36);backing.put(4,(byte)91);var released=new AtomicInteger();
        var frame=new NdiVideoFrame(format(),16,-1,backing,32,released::incrementAndGet);backing.clear();
        assertEquals(32,frame.data().remaining());assertEquals(91,frame.data().get(0));assertEquals(-1,frame.frameId());
        var view=frame.data();view.position(5);assertEquals(0,frame.data().position());
        assertThrows(ReadOnlyBufferException.class,()->frame.data().put(0,(byte)0));frame.close();frame.close();
        assertEquals(1,released.get());assertThrows(IllegalStateException.class,frame::data);
    }
    @Test void invalidBufferDoesNotTransferOwnership() {
        var released=new AtomicInteger();assertThrows(IllegalArgumentException.class,()->new NdiVideoFrame(format(),16,0,ByteBuffer.allocate(31),32,released::incrementAndGet));
        assertEquals(0,released.get()); // Driver remains responsible when lease creation fails.
    }
    @Test void latestMailboxClosesReplacedFramesAndTransfersOnlyTheLatest() {
        var a=new AtomicInteger();var b=new AtomicInteger();var box=new LatestVideoFrame();
        box.offer(frame(1,a));var second=frame(2,b);box.offer(second);
        assertEquals(1,a.get());assertEquals(0,b.get());assertEquals(1,box.applicationSkipped());assertSame(second,box.take());assertNull(box.take());
        box.close();assertEquals(0,b.get());second.close();assertEquals(1,b.get());
    }
    @Test void closedMailboxReleasesLateFramesAndDoesNotCountShutdownAsADrop() {
        var released=new AtomicInteger();var box=new LatestVideoFrame();box.offer(frame(1,released));box.close();box.close();box.offer(frame(2,released));
        assertEquals(2,released.get());assertEquals(0,box.applicationSkipped());assertNull(box.take());
    }
    @Test void duplicateLeaseCannotBeInstalledTwiceOrReleasedWhileStillPending() {
        var count=new AtomicInteger();var box=new LatestVideoFrame();var f=frame(1,count);box.offer(f);
        assertThrows(IllegalArgumentException.class,()->box.offer(f));assertEquals(0,count.get());assertSame(f,box.take());f.close();
        assertThrows(IllegalArgumentException.class,()->box.offer(f));box.close();
    }
    @Test void throwingReleaseDoesNotDiscardTheNewFrameOrHoldMailboxLock() {
        var box=new LatestVideoFrame();var released=new AtomicInteger();
        box.offer(new NdiVideoFrame(format(),16,0,ByteBuffer.allocate(32),32,()->{throw new IllegalStateException("free failed");}));
        var next=frame(2,released);assertThrows(IllegalStateException.class,()->box.offer(next));assertSame(next,box.take());next.close();assertEquals(1,released.get());box.close();
    }
    @Test void sameFormatPatternChangesKeepOneSourceAndReleaseEachSubmittedFrame()throws Exception {
        var opens=new AtomicInteger();var closes=new AtomicInteger();var freed=new AtomicInteger();var ids=new ArrayList<Long>();
        var session=new NdiSenderSession(o->{opens.incrementAndGet();return new NdiSenderSession.Transport(){
            public void send(NdiVideoFrame f){assertFalse(f.closed());ids.add(f.frameId());}
            public void close(){closes.incrementAndGet();}
        };});
        assertEquals(0,opens.get());var options=new NdiSenderSession.Options("AVE ATPG",format());session.start(options);session.start(options);
        session.send(frame(1,freed));session.send(frame(2,freed));assertEquals(List.of(1L,2L),ids);assertEquals(2,freed.get());assertEquals(1,opens.get());
        session.close();session.close();assertEquals(1,closes.get());assertEquals(NdiSenderSession.State.CLOSED,session.state());
    }
    @Test void changedFormatOrNameRequiresExplicitStopAndNeverSilentlyCreatesAnotherSource()throws Exception {
        var opens=new AtomicInteger();var closed=new AtomicInteger();var freed=new AtomicInteger();
        var session=new NdiSenderSession(o->{opens.incrementAndGet();return new NdiSenderSession.Transport(){public void send(NdiVideoFrame f){}public void close(){closed.incrementAndGet();}};});
        var initial=new NdiSenderSession.Options("AVE ATPG",format());session.start(initial);
        var changed=new NdiFormat(8,2,25,1,NdiFormat.PixelFormat.BGRX);var next=new NdiSenderSession.Options("AVE ATPG",changed);
        assertThrows(IllegalStateException.class,()->session.start(next));assertThrows(IllegalStateException.class,()->session.start(new NdiSenderSession.Options("Other",format())));
        assertThrows(IllegalArgumentException.class,()->session.send(new NdiVideoFrame(changed,32,1,ByteBuffer.allocate(64),64,freed::incrementAndGet)));
        assertEquals(1,freed.get());assertEquals(1,opens.get());assertEquals(0,closed.get());session.stop();session.start(next);assertEquals(2,opens.get());session.close();
    }
    @Test void transportErrorReleasesFrameAndOwnsCleanupFailureUntilRetry()throws Exception {
        var free=new AtomicInteger();var closes=new AtomicInteger();var session=new NdiSenderSession(o->new NdiSenderSession.Transport(){
            public void send(NdiVideoFrame f)throws Exception{throw new Exception("send failed");}
            public void close()throws Exception{if(closes.incrementAndGet()==1)throw new Exception("close failed");}
        });
        session.start(new NdiSenderSession.Options("AVE ATPG",format()));
        var failure=assertThrows(Exception.class,()->session.send(frame(1,free)));
        assertEquals("send failed",failure.getMessage());assertEquals(1,failure.getSuppressed().length);assertEquals(1,free.get());assertEquals(NdiSenderSession.State.FAILED,session.state());
        session.close();assertEquals(2,closes.get());assertEquals(NdiSenderSession.State.CLOSED,session.state());
    }
    @Test void failedFactoryDoesNotPretendToStartAndRequiresExplicitReset()throws Exception {
        var calls=new AtomicInteger();var session=new NdiSenderSession(o->{calls.incrementAndGet();throw new IllegalStateException("missing runtime");});
        var options=new NdiSenderSession.Options("AVE ATPG",format());assertThrows(IllegalStateException.class,()->session.start(options));assertEquals(NdiSenderSession.State.FAILED,session.state());
        assertThrows(IllegalStateException.class,()->session.start(options));assertEquals(1,calls.get());session.stop();assertEquals(NdiSenderSession.State.IDLE,session.state());session.close();
        assertThrows(IllegalStateException.class,()->session.start(options));
    }
    @Test void inactiveSenderReleasesSubmittedLeaseAndInvalidNamesNeverReachFactory()throws Exception {
        var free=new AtomicInteger();var session=new NdiSenderSession(o->{throw new AssertionError();});
        assertThrows(IllegalStateException.class,()->session.send(frame(1,free)));assertEquals(1,free.get());session.close();
        for(var name:List.of(" ","bad/name","bad\nname","bad:name","a".repeat(254)))
            assertThrows(IllegalArgumentException.class,()->new NdiSenderSession.Options(name,format()));
    }
    @Test void concurrentOfferAndShutdownReleaseEveryFrameExactlyOnce()throws Exception {
        var box=new LatestVideoFrame();var releases=new AtomicIntegerArray(200);
        var start=new java.util.concurrent.CountDownLatch(1);
        Thread producer=new Thread(()->{
            try{start.await();}catch(InterruptedException e){throw new AssertionError(e);}
            for(int i=0;i<200;i++){int index=i;box.offer(new NdiVideoFrame(format(),16,i,ByteBuffer.allocate(32),32,()->releases.incrementAndGet(index)));}
        });
        producer.start();start.countDown();box.close();producer.join(3000);assertFalse(producer.isAlive());box.close();
        for(int i=0;i<200;i++)assertEquals(1,releases.get(i),"Frame "+i);
        assertNull(box.take());
    }
}
