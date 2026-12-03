package com.vjstb.ledscheme.devicendi;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Discovery, frame arrival, receiver queue drops and UI skips cannot be conflated into healthy/network-loss. */
class NdiReceiveMetricsTest {
    static NdiReceiveMetrics.Source source(){return new NdiReceiveMetrics.Source("Server (Program)","192.0.2.1:5961");}
    static NdiReceiveMetrics.Performance stats(long video,long dropped,long queue) {
        return new NdiReceiveMetrics.Performance(new NdiReceiveMetrics.Counts(video,0,0),new NdiReceiveMetrics.Counts(dropped,0,0),new NdiReceiveMetrics.Counts(queue,0,0));
    }
    @Test void selectionWaitsForVideoAndStopClearsAllTelemetry() {
        var metrics=new NdiReceiveMetrics(100);
        assertEquals(NdiReceiveMetrics.VideoState.OFF,metrics.snapshot(0).videoState());
        metrics.select(source(),"one",0);var snapshot=metrics.snapshot(0);
        assertEquals(NdiReceiveMetrics.VideoState.WAITING,snapshot.videoState());assertNull(snapshot.format());assertNull(snapshot.performance());
        metrics.video(NdiContractTest.format(),10);metrics.performance(stats(10,2,3),20);metrics.applicationSkipped(7);metrics.stop();
        snapshot=metrics.snapshot(1000);assertNull(snapshot.source());assertNull(snapshot.format());assertNull(snapshot.performance());assertEquals(0,snapshot.applicationSkipped());
    }
    @Test void freshVideoExpiresDespiteDiscoveryAndPerformanceUpdates() {
        var metrics=new NdiReceiveMetrics(100);metrics.select(source(),"one",0);metrics.video(NdiContractTest.format(),10);
        assertEquals(NdiReceiveMetrics.VideoState.FRESH,metrics.snapshot(109).videoState());
        metrics.performance(stats(30,2,0),110);var snapshot=metrics.snapshot(110);
        assertEquals(NdiReceiveMetrics.VideoState.STALE,snapshot.videoState());assertEquals(100L,snapshot.videoAgeNanos());assertEquals(0L,snapshot.performanceAgeNanos());
        assertEquals(NdiContractTest.format(),snapshot.format()); // Last observed metadata, explicitly stale.
    }
    @Test void receiverDropsAndApplicationSkipsHaveSeparateCountersAndIntervals() {
        var metrics=new NdiReceiveMetrics(100);metrics.select(source(),"one",0);metrics.performance(stats(30,2,5),10);
        assertNull(metrics.snapshot(10).delta());metrics.applicationSkipped(7);metrics.performance(stats(55,4,0),1010);
        var snapshot=metrics.snapshot(1020);assertEquals(25,snapshot.delta().received().video());assertEquals(2,snapshot.delta().receiverDropped().video());
        assertEquals(1000L,snapshot.deltaIntervalNanos());assertEquals(10L,snapshot.performanceAgeNanos());assertEquals(7,snapshot.applicationSkipped());
        assertEquals(0,snapshot.performance().queued().video());assertFalse(snapshot.countersReset());
    }
    @Test void counterResetDiscardsDeltaRatherThanReportingOverflowOrNegativeLoss() {
        var metrics=new NdiReceiveMetrics(100);metrics.select(source(),"one",0);metrics.performance(stats(100,50,5),1);metrics.performance(stats(2,0,1),2);
        assertTrue(metrics.snapshot(2).countersReset());assertNull(metrics.snapshot(2).delta());assertNull(metrics.snapshot(2).deltaIntervalNanos());
        metrics.performance(stats(3,0,0),3);assertFalse(metrics.snapshot(3).countersReset());assertEquals(1,metrics.snapshot(3).delta().received().video());
    }
    @Test void receiverGenerationAndExactSourceAddressPreventStaleCrossSourceData() {
        var metrics=new NdiReceiveMetrics(100);metrics.select(source(),"one",0);metrics.video(NdiContractTest.format(),1);metrics.performance(stats(5,2,0),2);metrics.applicationSkipped(4);
        var other=new NdiReceiveMetrics.Source(source().name(),"192.0.2.2:5961");assertNotEquals(source(),other);metrics.select(other,"two",3);
        var snapshot=metrics.snapshot(3);assertEquals(other,snapshot.source());assertEquals("two",snapshot.generation());assertNull(snapshot.format());assertNull(snapshot.performance());assertEquals(0,snapshot.applicationSkipped());
    }
    @Test void monotonicWrapWorksButBackwardsTimeAndNegativeCountersFail() {
        var metrics=new NdiReceiveMetrics(100);metrics.select(source(),"one",Long.MAX_VALUE-5);metrics.video(NdiContractTest.format(),Long.MAX_VALUE-3);
        assertEquals(10L,metrics.snapshot(Long.MIN_VALUE+6).videoAgeNanos());
        assertThrows(IllegalArgumentException.class,()->metrics.video(NdiContractTest.format(),Long.MAX_VALUE-4));
        assertThrows(IllegalArgumentException.class,()->metrics.applicationSkipped(-1));
        assertThrows(IllegalArgumentException.class,()->new NdiReceiveMetrics.Counts(-1,0,0));
    }
}
