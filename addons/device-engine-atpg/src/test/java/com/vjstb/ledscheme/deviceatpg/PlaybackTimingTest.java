package com.vjstb.ledscheme.deviceatpg;

import java.math.BigInteger;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A delayed output must skip obsolete frames without drift, overflow or oversized allocation. */
class PlaybackTimingTest {
    @Test void exactFractionHasNoEarlyFramesOrRepeatedRoundingDrift() {
        var rate = new FrameRate(60000,1001);
        var timing = new PlaybackTiming(rate,1_000_000,false);
        for (long i : new long[]{1,2,3,1000,999_999}) {
            long deadline = rate.deadlineNanos(i).longValueExact();
            assertEquals(i-1,timing.at(deadline-1).index());
            assertEquals(i,timing.at(deadline).index());
            assertTrue(timing.at(deadline).waitNanos()>0);
        }
    }
    @Test void finiteLastFrameOccupiesItsWholeIntervalAndThenCompletes() {
        var timing = new PlaybackTiming(new FrameRate(25,1),3,false);
        assertEquals(new PlaybackTiming.Position(0,40_000_000,false),timing.at(0));
        assertEquals(new PlaybackTiming.Position(2,1,false),timing.at(119_999_999));
        assertEquals(new PlaybackTiming.Position(2,0,true),timing.at(120_000_000));
        assertEquals(new PlaybackTiming.Position(2,0,true),timing.at(Long.MAX_VALUE));
    }
    @Test void lateLoopAdvancesDirectlyToTheCurrentFrame() {
        var timing = new PlaybackTiming(new FrameRate(25,1),7,true);
        assertEquals(2,timing.at(9*40_000_000L).index());
        assertEquals(0,timing.at(7*40_000_000L).index());
        assertFalse(timing.at(Long.MAX_VALUE).complete());
    }
    @Test void extremeRatesAndTimesDoNotOverflowAbsoluteFrameIndex() {
        var rate = new FrameRate(Integer.MAX_VALUE,1);
        var timing = new PlaybackTiming(rate,13,true);
        assertEquals(rate.frameIndexAtNanos(Long.MAX_VALUE).mod(BigInteger.valueOf(13)).longValueExact(),
                timing.at(Long.MAX_VALUE).index());
        assertTrue(timing.at(Long.MAX_VALUE).waitNanos()>0);
        assertEquals(2_147_483_647_000_000_000L,
                new PlaybackTiming(new FrameRate(1,Integer.MAX_VALUE),1,false).at(0).waitNanos());
        assertThrows(IllegalArgumentException.class,()->timing.at(-1));
        assertThrows(IllegalArgumentException.class,()->new PlaybackTiming(rate,0,true));
    }
    @Test void fullResolutionRendererMatchesEveryPatternAndPreservesEndpointPixels() {
        for (var pattern : PatternFrame.Pattern.values()) {
            var frame = new PatternFrame(new PatternFrame.Spec(pattern,127,63,1,7,3,17),PatternFrame.Budget.DEFAULT);
            var image = frame.render(127*63,()->false);
            assertEquals(127,image.getWidth());assertEquals(63,image.getHeight());
            for(int y=0;y<63;y++)for(int x=0;x<127;x++)
                assertEquals(frame.rgbAt(x,y),image.getRGB(x,y)&0xffffff,pattern+" "+x+","+y);
        }
    }
    @Test void playbackBudgetAndCancellationAreCheckedBeforeAndDuringRendering() {
        var frame = new PatternFrame(new PatternFrame.Spec(PatternFrame.Pattern.WHITE,100,100,1,1,1,0),PatternFrame.Budget.DEFAULT);
        assertThrows(IllegalArgumentException.class,()->frame.render(9999,()->false));
        assertThrows(CancellationException.class,()->frame.render(10000,()->true));
        int[] calls={0};assertThrows(CancellationException.class,()->frame.render(10000,()->++calls[0]>2));
    }
}
