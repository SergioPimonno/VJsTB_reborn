package com.vjstb.ledscheme.devicedisguise;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;
import static org.junit.jupiter.api.Assertions.*;

/** Async races are exercised as wire event sequences without a WebSocket. A
 * duplicated subscribe leaks a server reference; an old ID can mislabel data. */
class DisguiseLiveStateTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static byte[] ack(Map<Preset,Long> mappings) throws Exception {
        var items=new ArrayList<Map<String,Object>>();
        mappings.forEach((preset,id)->items.add(Map.of("id",id,"objectPath",preset.objectPath(),"propertyPath",preset.propertyPath())));
        return JSON.writeValueAsBytes(Map.of("subscriptions",items));
    }
    private static byte[] update(long id,String value,int time) {
        return ("{\"valuesChanged\":[{\"id\":"+id+",\"value\":"+value+",\"changeTimestamp\":"+time+",\"messageTimestamp\":"+time+"}]}").getBytes(StandardCharsets.UTF_8);
    }
    private static void accepted(DisguiseLiveState state,long generation,Preset preset,long id) throws Exception {
        assertTrue(state.accept(generation,ack(Map.of(preset,id))));
    }
    @Test void noConnectionMeansNoCommandsAndMetadataIsFixed() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            assertTrue(state.drainCommands().isEmpty()); assertEquals(Quality.UNKNOWN,state.snapshot().get(Preset.FPS).quality());
            state.opened(); var commands=state.drainCommands(); assertEquals(1,commands.size());
            var message=JSON.readTree(commands.getFirst()); assertEquals(1,message.size());
            assertEquals(Preset.FPS.objectPath(),message.path("subscribe").path("object").textValue());
            assertEquals(Preset.FPS.propertyPath(),message.path("subscribe").path("properties").get(0).textValue());
            assertEquals(1000,message.path("subscribe").path("configuration").path("updateFrequencyMs").intValue());
        }
    }
    @Test void multipleConsumersShareOneServerSubscriptionAndOneFinalUnsubscribe() throws Exception {
        try(var state=new DisguiseLiveState()) {
            var one=state.retain(Preset.FPS); var two=state.retain(Preset.FPS); long gen=state.opened();
            assertEquals(1,state.drainCommands().size()); accepted(state,gen,Preset.FPS,123);
            one.close(); one.close(); assertTrue(state.drainCommands().isEmpty());
            two.close(); assertEquals(List.of("{\"unsubscribe\":{\"id\":123}}"),state.drainCommands());
            state.close(); assertTrue(state.drainCommands().isEmpty());
        }
    }
    @Test void releaseBeforeAcknowledgementSendsExactlyOneUnsubscribeWhenIdArrives() throws Exception {
        try(var state=new DisguiseLiveState()) {
            var lease=state.retain(Preset.FPS); long gen=state.opened(); state.drainCommands(); lease.close();
            assertTrue(state.drainCommands().isEmpty()); accepted(state,gen,Preset.FPS,7);
            assertEquals(List.of("{\"unsubscribe\":{\"id\":7}}"),state.drainCommands());
            state.accept(gen,ack(Map.of())); assertTrue(state.snapshot().isEmpty());
        }
    }
    @Test void reacquireWhileUnsubscribeIsPendingWaitsForItsAck() throws Exception {
        try(var state=new DisguiseLiveState()) {
            var lease=state.retain(Preset.FPS); long gen=state.opened(); state.drainCommands(); accepted(state,gen,Preset.FPS,7);
            lease.close(); state.drainCommands(); var next=state.retain(Preset.FPS); assertTrue(state.drainCommands().isEmpty());
            state.accept(gen,ack(Map.of())); assertEquals(1,state.drainCommands().size());
            accepted(state,gen,Preset.FPS,8); state.accept(gen,update(8,"0",1));
            assertEquals(BigDecimal.ZERO,state.snapshot().get(Preset.FPS).value()); next.close();
        }
    }
    @Test void earlyInitialValueIsBoundedAndAppliedOnlyAfterExactMappingArrives() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();state.accept(gen,update(9,"0",1));
            assertEquals(Quality.UNKNOWN,state.snapshot().get(Preset.FPS).quality());accepted(state,gen,Preset.FPS,9);
            assertEquals(Quality.OBSERVED,state.snapshot().get(Preset.FPS).quality());assertEquals(BigDecimal.ZERO,state.snapshot().get(Preset.FPS).value());
        }
    }
    @Test void reconnectDoesNotReuseIdsOrAcceptOldFramesOrOldValuesAsFresh() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long old=state.opened();state.drainCommands();accepted(state,old,Preset.FPS,7);state.accept(old,update(7,"60",10));
            state.disconnected(old);assertEquals(Quality.STALE,state.snapshot().get(Preset.FPS).quality());
            long gen=state.opened();assertEquals(1,state.drainCommands().size());
            assertFalse(state.accept(old,new byte[]{1,2,3}));assertEquals(Quality.STALE,state.snapshot().get(Preset.FPS).quality());
            accepted(state,gen,Preset.FPS,1);state.accept(gen,update(1,"0",1));
            assertEquals(Quality.OBSERVED,state.snapshot().get(Preset.FPS).quality());assertEquals(BigDecimal.ZERO,state.snapshot().get(Preset.FPS).value());
        }
    }
    @Test void outOfOrderMessagesCannotOverwriteNewerValues() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();accepted(state,gen,Preset.FPS,7);
            state.accept(gen,update(7,"60",20));state.accept(gen,update(7,"0",19));
            assertEquals(new BigDecimal("60"),state.snapshot().get(Preset.FPS).value());
        }
    }
    @Test void nullAndWrongTypesAreUnknownNotThePreviousHealthyValue() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();accepted(state,gen,Preset.FPS,7);
            for(String value:List.of("null","\"60\"","false","-1","1e-1000000")) {
                state.accept(gen,update(7,value,20));assertEquals(Quality.UNKNOWN,state.snapshot().get(Preset.FPS).quality());assertNull(state.snapshot().get(Preset.FPS).value());
            }
        }
    }
    @Test void malformedFrameInvalidatesOldReadingsAndRequiresConnectionClose() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();accepted(state,gen,Preset.FPS,7);state.accept(gen,update(7,"60",20));
            assertThrows(IOException.class,()->state.accept(gen,"{\"set\":[]}".getBytes(StandardCharsets.UTF_8)));
            assertFalse(state.connected());assertEquals("live_message_not_supported",state.error());assertEquals(Quality.STALE,state.snapshot().get(Preset.FPS).quality());
        }
    }
    @Test void unsolicitedExpressionCannotAssignAnIdToAPreset() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();
            var body=JSON.writeValueAsBytes(Map.of("subscriptions",List.of(Map.of("id",7,"objectPath",Preset.FPS.objectPath(),"propertyPath","object.reboot()"))));
            assertThrows(IOException.class,()->state.accept(gen,body));assertFalse(state.connected());
        }
    }
    @Test void differentPresetsMustNeverShareAnId() throws Exception {
        try(var state=new DisguiseLiveState();var fps=state.retain(Preset.FPS);var cpu=state.retain(Preset.CPU)) {
            long gen=state.opened();state.drainCommands();
            assertThrows(IOException.class,()->state.accept(gen,ack(Map.of(Preset.FPS,7L,Preset.CPU,7L))));
        }
    }
    @Test void subscriptionsSnapshotForOnePendingRequestKeepsOthersPending() throws Exception {
        try(var state=new DisguiseLiveState();var fps=state.retain(Preset.FPS);var cpu=state.retain(Preset.CPU)) {
            long gen=state.opened();assertEquals(2,state.drainCommands().size());accepted(state,gen,Preset.FPS,7);
            state.accept(gen,ack(Map.of(Preset.FPS,7L,Preset.CPU,8L)));state.accept(gen,update(8,"10",1));
            assertEquals(new BigDecimal("10"),state.snapshot().get(Preset.CPU).value());assertNull(state.snapshot().get(Preset.FPS).value());
        }
    }
    @Test void idReuseWithinAConnectionFailsRatherThanRelabellingOldData() throws Exception {
        try(var state=new DisguiseLiveState()) {
            var lease=state.retain(Preset.FPS);long gen=state.opened();state.drainCommands();accepted(state,gen,Preset.FPS,7);
            lease.close();state.drainCommands();state.accept(gen,ack(Map.of()));var next=state.retain(Preset.FPS);state.drainCommands();
            assertThrows(IOException.class,()->accepted(state,gen,Preset.FPS,7));next.close();
        }
    }
    @Test void closePreservesUnsentUnsubscribeButDropsUnsentSubscribe() throws Exception {
        var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS);long gen=state.opened();state.drainCommands();accepted(state,gen,Preset.FPS,7);
        lease.close();var pending=state.retain(Preset.CPU);state.close();
        assertEquals(List.of("{\"unsubscribe\":{\"id\":7}}"),state.drainCommands());pending.close();state.close();
        assertFalse(state.accept(gen,new byte[]{1}));assertTrue(state.drainCommands().isEmpty());
        assertThrows(IllegalStateException.class,()->state.retain(Preset.FPS));
    }
    @Test void limitsConsumersAndEarlyUnmappedUpdates() throws Exception {
        try(var state=new DisguiseLiveState()) {
            var leases=new ArrayList<AutoCloseable>();for(int i=0;i<32;i++)leases.add(state.retain(Preset.FPS));
            assertThrows(IllegalStateException.class,()->state.retain(Preset.FPS));long gen=state.opened();state.drainCommands();
            for(int i=0;i<5;i++)state.accept(gen,update(i,"0",1));
            assertThrows(IOException.class,()->state.accept(gen,update(5,"0",1)));for(var lease:leases)lease.close();
        }
    }
    @Test void duplicateMalformedOversizedAndMissingTimestampFramesFailClosed() throws Exception {
        for(byte[] body:List.of("{\"valuesChanged\":[],\"valuesChanged\":[]}".getBytes(StandardCharsets.UTF_8),
                "{\"valuesChanged\":[{\"id\":7,\"value\":0}]}".getBytes(StandardCharsets.UTF_8),new byte[MAX_BYTES+1],new byte[]{(byte)0xc3,(byte)0x28})) {
            try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
                long gen=state.opened();state.drainCommands();assertThrows(IOException.class,()->state.accept(gen,body));assertFalse(state.connected());
            }
        }
    }
    @Test void errorMessageIsPreservedAndDoesNotTriggerACommand() throws Exception {
        try(var state=new DisguiseLiveState();var lease=state.retain(Preset.FPS)) {
            long gen=state.opened();state.drainCommands();
            assertThrows(IOException.class,()->state.accept(gen,"{\"error\":\"Monitor unavailable\"}".getBytes(StandardCharsets.UTF_8)));
            assertEquals("live_server_error: Monitor unavailable",state.error());assertTrue(state.drainCommands().isEmpty());
        }
    }
    @Test void subscriptionHistoryHasABoundedLifetimeWithinOneConnection() throws Exception {
        try(var state=new DisguiseLiveState()) {
            long gen=state.opened();
            for(long id=0;id<256;id++) {
                var lease=state.retain(Preset.FPS);state.drainCommands();accepted(state,gen,Preset.FPS,id);
                lease.close();state.drainCommands();state.accept(gen,ack(Map.of()));
            }
            var lease=state.retain(Preset.FPS);state.drainCommands();
            assertEquals("live_id_history_limit_reconnect_required",assertThrows(IOException.class,()->accepted(state,gen,Preset.FPS,256)).getMessage());
            assertFalse(state.connected());lease.close();
        }
    }
}
