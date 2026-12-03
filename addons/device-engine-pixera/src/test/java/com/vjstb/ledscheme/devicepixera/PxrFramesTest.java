package com.vjstb.ledscheme.devicepixera;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PxrFramesTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static byte[] concat(byte[]... parts)throws IOException {var out=new ByteArrayOutputStream();for(var part:parts)out.write(part);return out.toByteArray();}
    @Test void headerUsesUtf8ByteLengthAndUnsignedLittleEndian() {
        byte[] body=bytes("{\"result\":\"Экран 🟢\"}"),packet=PxrFrames.encode(body);
        assertArrayEquals(bytes("pxr1"),Arrays.copyOf(packet,4));assertEquals(body.length,ByteBuffer.wrap(packet,4,4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        assertArrayEquals(body,Arrays.copyOfRange(packet,8,packet.length));
    }
    @Test void everyPossibleSplitRestoresExactlyOnePayload()throws Exception {
        byte[] body=bytes("{\"id\":1,\"result\":false}"),packet=PxrFrames.encode(body);
        for(int split=0;split<=packet.length;split++)try(var decoder=new PxrFrames()) {
            var received=new ArrayList<byte[]>();received.addAll(decoder.feed(Arrays.copyOfRange(packet,0,split)));received.addAll(decoder.feed(Arrays.copyOfRange(packet,split,packet.length)));
            assertEquals(1,received.size());assertArrayEquals(body,received.getFirst());decoder.end();
        }
    }
    @Test void bytewiseHeaderAndMultibyteCharactersWorkWithoutTreatingDelimiterAsBoundary()throws Exception {
        byte[] body=bytes("{\"result\":\"0xPX\uD83D\uDFE2\"}"),packet=PxrFrames.encode(body);var output=new ArrayList<byte[]>();
        try(var decoder=new PxrFrames()){for(byte b:packet)output.addAll(decoder.feed(new byte[]{b}));decoder.end();}
        assertEquals(1,output.size());assertArrayEquals(body,output.getFirst());
    }
    @Test void concatenatedPacketsAndPartialNextPacketAreIndependent()throws Exception {
        var one=PxrFrames.encode(bytes("one"));var two=PxrFrames.encode(bytes("two"));
        try(var decoder=new PxrFrames()) {
            var first=decoder.feed(concat(one,Arrays.copyOf(two,9)));assertEquals(1,first.size());assertArrayEquals(bytes("one"),first.getFirst());
            assertArrayEquals(bytes("two"),decoder.feed(Arrays.copyOfRange(two,9,two.length)).getFirst());decoder.end();
        }
    }
    @Test void maximumPayloadIsBoundedAndInputMutationDoesNotAlterOutput()throws Exception {
        byte[] body=new byte[PxrFrames.MAX_PAYLOAD];Arrays.fill(body,(byte)1);byte[] encoded=PxrFrames.encode(body);Arrays.fill(body,(byte)2);var results=new ArrayList<byte[]>();
        try(var decoder=new PxrFrames()) {for(int at=0;at<encoded.length;at+=PxrFrames.MAX_CHUNK)results.addAll(decoder.feed(Arrays.copyOfRange(encoded,at,Math.min(encoded.length,at+PxrFrames.MAX_CHUNK))));decoder.end();}
        assertEquals(1,results.size());assertEquals(1,results.getFirst()[0]);assertEquals(PxrFrames.MAX_PAYLOAD,results.getFirst().length);
    }
    @Test void invalidTagAndDelimiterModePoisonStream()throws Exception {
        for(var body:List.of(bytes("{".repeat(8)),bytes("0xPX0000"),bytes("pxr20000"))) {
            var decoder=new PxrFrames();assertThrows(IOException.class,()->decoder.feed(body));assertThrows(IOException.class,()->decoder.feed(PxrFrames.encode(bytes("{}"))));
        }
    }
    @Test void zeroOversizedAndUnsignedMaxLengthAreRejectedBeforePayload() {
        for(int length:new int[]{0,PxrFrames.MAX_PAYLOAD+1,-1,Integer.MIN_VALUE}) {
            byte[] header=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(bytes("pxr1")).putInt(length).array();
            try(var decoder=new PxrFrames()){assertEquals("pixera_frame_size",assertThrows(IOException.class,()->decoder.feed(header)).getMessage());}
        }
    }
    @Test void eofWithAnyTruncatedPrefixFails()throws Exception {
        byte[] packet=PxrFrames.encode(bytes("payload"));
        for(int end=1;end<packet.length;end++)try(var decoder=new PxrFrames()){decoder.feed(Arrays.copyOf(packet,end));assertEquals("pixera_frame_truncated",assertThrows(IOException.class,decoder::end).getMessage());}
    }
    @Test void coalescedFramesUseByteBoundWithoutArbitraryPacketCountLimit()throws Exception {
        var pieces=new byte[PxrFrames.MAX_CHUNK/9][];Arrays.fill(pieces,PxrFrames.encode(bytes("0")));
        try(var decoder=new PxrFrames()){
            assertThrows(IllegalArgumentException.class,()->decoder.feed(new byte[PxrFrames.MAX_CHUNK+1]));
            assertEquals(pieces.length,decoder.feed(concat(pieces)).size());decoder.end();
        }
    }
    @Test void closeAndEmptyStreamEndAreIdempotentWithoutHiddenReset()throws Exception {
        var decoder=new PxrFrames();assertTrue(decoder.feed(new byte[0]).isEmpty());decoder.end();decoder.close();assertThrows(IOException.class,()->decoder.feed(new byte[0]));
        assertThrows(IllegalArgumentException.class,()->PxrFrames.encode(new byte[0]));assertThrows(IllegalArgumentException.class,()->PxrFrames.encode(new byte[PxrFrames.MAX_PAYLOAD+1]));
    }
}
