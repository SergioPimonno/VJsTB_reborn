package com.vjstb.ledscheme.deviceatpg;

import java.io.*;
import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fractional rates must not drift, and frame IDs/packed bytes must survive sequence boundaries exactly. */
class PatternSequenceTest {
    static PatternFrame.Spec spec(PatternFrame.Pattern p,long frame){return new PatternFrame.Spec(p,128,64,1,3,2,frame);}
    static PatternSequence sequence(PatternFrame.Pattern p,long first,long count){return new PatternSequence(spec(p,first),PatternFrame.Budget.DEFAULT,new FrameRate(60000,1001),count);}
    @Test void ratesNormalizeAndDecimalsDoNotAliasBroadcastFractions(){
        assertEquals(new FrameRate(60,1),FrameRate.parse("120/2"));assertEquals(new FrameRate(2997,50),FrameRate.parse("59,940"));
        assertNotEquals(FrameRate.parse("59.94"),FrameRate.parse("60000/1001"));assertEquals("60000/1001",FrameRate.parse("60000/1001").expression());
    }
    @Test void invalidOrUnrepresentableRatesFailBeforeWork(){
        for(String invalid:List.of("0","0/1","1/0","-25","1e3","NaN","1/2/3",".5","1/2147483648","2147483648","9".repeat(65)))assertThrows(IllegalArgumentException.class,()->FrameRate.parse(invalid),invalid);
        assertThrows(IllegalArgumentException.class,()->new FrameRate(0,1));assertThrows(IllegalArgumentException.class,()->new FrameRate(1,-1));
    }
    @Test void deadlinesUseAbsoluteIndexWithoutRoundingDrift(){
        var rate=new FrameRate(60000,1001);assertEquals(BigInteger.valueOf(16_683_334),rate.deadlineNanos(1));assertEquals(BigInteger.valueOf(1_001_000_000_000L),rate.deadlineNanos(60000));
        for(long frame:new long[]{1,2,1000,60000,1_000_000}){long due=rate.deadlineNanos(frame).longValueExact();assertEquals(BigInteger.valueOf(frame-1),rate.frameIndexAtNanos(due-1));assertEquals(BigInteger.valueOf(frame),rate.frameIndexAtNanos(due));}
        assertEquals(BigInteger.ZERO,rate.deadlineNanos(0));assertThrows(IllegalArgumentException.class,()->rate.deadlineNanos(-1));assertThrows(IllegalArgumentException.class,()->rate.frameIndexAtNanos(-1));
    }
    @Test void durationAndByteCountsDoNotOverflowLongIntermediates(){
        var sequence=sequence(PatternFrame.Pattern.RED,0,Long.MAX_VALUE);assertTrue(sequence.rawBytes().compareTo(BigInteger.valueOf(Long.MAX_VALUE))>0);
        assertTrue(new FrameRate(1,Integer.MAX_VALUE).deadlineNanos(Long.MAX_VALUE).bitLength()>63);assertEquals(new FrameRate(60000,1001).deadlineNanos(Long.MAX_VALUE),sequence.durationNanosCeiling());
    }
    @Test void unsignedFrameIdsWrapWithoutFloatingPoint(){
        var sequence=sequence(PatternFrame.Pattern.FRAME_LABEL,-2L,4);assertEquals("18446744073709551614",Long.toUnsignedString(sequence.frame(0).spec().frameId()));
        assertEquals(-1L,sequence.frame(1).spec().frameId());assertEquals(0,sequence.frame(2).spec().frameId());assertEquals(1,sequence.frame(3).spec().frameId());
        assertThrows(IndexOutOfBoundsException.class,()->sequence.frame(4));assertThrows(IndexOutOfBoundsException.class,()->sequence.frame(-1));
    }
    @Test void allFutureDecimalLabelsMustFitBeforeOutput(){
        var narrow=new PatternFrame.Spec(PatternFrame.Pattern.FRAME_LABEL,5,7,1,1,1,9);
        new PatternSequence(narrow,PatternFrame.Budget.DEFAULT,new FrameRate(25,1),1);
        assertThrows(IllegalArgumentException.class,()->new PatternSequence(narrow,PatternFrame.Budget.DEFAULT,new FrameRate(25,1),2));
        assertThrows(IllegalArgumentException.class,()->sequence(PatternFrame.Pattern.RED,0,0));
    }
    @Test void rgbPackingUsesRgbOrderAndRepeatsEveryRowWithoutPadding()throws Exception{
        for(var entry:Map.of(PatternFrame.Pattern.RED,new byte[]{-1,0,0},PatternFrame.Pattern.GREEN,new byte[]{0,-1,0},PatternFrame.Pattern.BLUE,new byte[]{0,0,-1}).entrySet()){
            var frame=new PatternFrame(new PatternFrame.Spec(entry.getKey(),3,2,1,1,1,0),PatternFrame.Budget.DEFAULT);var output=new ByteArrayOutputStream();frame.writeRgb24(output,()->false);
            byte[] expected=new byte[18];for(int i=0;i<6;i++)System.arraycopy(entry.getValue(),0,expected,i*3,3);assertArrayEquals(expected,output.toByteArray());
        }
    }
    @Test void packedFramesMatchEveryExistingPatternPixel()throws Exception{
        for(var pattern:PatternFrame.Pattern.values()){var frame=new PatternFrame(spec(pattern,123),PatternFrame.Budget.DEFAULT);var output=new ByteArrayOutputStream();frame.writeRgb24(output,()->false);byte[] bytes=output.toByteArray();
            assertEquals(128*64*3,bytes.length);for(int y=0;y<64;y++)for(int x=0;x<128;x++){int pos=(y*128+x)*3,rgb=((bytes[pos]&255)<<16)|((bytes[pos+1]&255)<<8)|(bytes[pos+2]&255);assertEquals(frame.rgbAt(x,y),rgb);}}
    }
    @Test void sequenceWritesOrderedMovementAndReportsCompletedFrames()throws Exception{
        var sequence=sequence(PatternFrame.Pattern.MOVING_BAR,1,3);var progress=new ArrayList<Long>();var out=new ByteArrayOutputStream();sequence.writeRgb24(out,sequence.rawBytes().longValueExact(),()->false,progress::add);
        byte[] bytes=out.toByteArray();assertEquals(List.of(1L,2L,3L),progress);
        for(int frame=0;frame<3;frame++){int base=frame*128*64*3;for(int x=0;x<128;x++)assertEquals(x>=2*(frame+1)&&x<2*(frame+1)+3?255:0,bytes[base+x*3]&255);}
    }
    @Test void outputBudgetAndCancellationRejectBeforeAnyBytes()throws Exception{
        var sequence=sequence(PatternFrame.Pattern.RED,0,3);var out=new ByteArrayOutputStream();assertThrows(IllegalArgumentException.class,()->sequence.writeRgb24(out,1,()->false,n->{}));assertEquals(0,out.size());
        assertThrows(CancellationException.class,()->sequence.writeRgb24(out,Long.MAX_VALUE,()->true,n->{}));assertEquals(0,out.size());
    }
    @Test void cancellationBetweenRowsStopsWithoutClosingCallersStream()throws Exception{
        var closed=new java.util.concurrent.atomic.AtomicBoolean();var out=new ByteArrayOutputStream(){public void close(){closed.set(true);}};
        var sequence=sequence(PatternFrame.Pattern.RED,0,3);assertThrows(CancellationException.class,()->sequence.writeRgb24(out,Long.MAX_VALUE,()->out.size()>=128*3,n->fail("Incomplete frame reported")));
        assertEquals(128*3,out.size());assertFalse(closed.get());out.write(7);
    }
    @Test void interruptedThreadFailsWithoutClearingItsInterrupt()throws Exception{
        try{Thread.currentThread().interrupt();assertThrows(InterruptedIOException.class,()->sequence(PatternFrame.Pattern.RED,0,1).writeRgb24(new ByteArrayOutputStream(),Long.MAX_VALUE,()->false,n->{}));assertTrue(Thread.currentThread().isInterrupted());}
        finally{Thread.interrupted();}
    }
}
