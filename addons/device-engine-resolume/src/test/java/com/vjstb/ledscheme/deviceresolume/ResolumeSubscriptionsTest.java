package com.vjstb.ledscheme.deviceresolume;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;
import static org.junit.jupiter.api.Assertions.*;

class ResolumeSubscriptionsTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static byte[] composition(long id,String raw){return bytes("{\"layers\":[],\"columns\":[],\"framerate\":{\"id\":"+id+",\"valuetype\":\"ParamRange\",\"value\":"+raw+"}}");}
    private static byte[] event(String type,long id,String raw){return bytes("{\"type\":\"parameter_"+type+"\",\"id\":"+id+",\"path\":\"/parameter/by-id/"+id+"\",\"valuetype\":\"ParamRange\",\"value\":"+raw+"}");}
    private static ResolumeSubscriptions active()throws Exception {
        var state=new ResolumeSubscriptions();state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.accept(g,event("subscribed",1,"60"));return state;
    }
    private static ResolumeSubscriptions.Cached cached(ResolumeSubscriptions state){return state.snapshot().get(Field.TARGET_FPS);}
    @Test void noCommandsBeforeOpenAndComposition()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            state.retain(Field.TARGET_FPS);assertTrue(state.drainCommands().isEmpty());state.opened();assertTrue(state.drainCommands().isEmpty());
            assertNull(cached(state).reading());assertEquals("awaiting_composition",cached(state).reason());
        }
    }
    @Test void twoConsumersShareSubscriptionAndLastReleaseUnsubscribes()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            var one=state.retain(Field.TARGET_FPS);var two=state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"0"));
            assertEquals(List.of(command(ReadAction.SUBSCRIBE,1)),state.drainCommands());state.accept(g,event("subscribed",1,"0"));
            one.close();one.close();assertTrue(state.drainCommands().isEmpty());assertEquals(BigDecimal.ZERO,cached(state).reading().value());
            two.close();assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());assertTrue(state.snapshot().isEmpty());
            state.accept(g,event("unsubscribed",1,"0"));assertTrue(state.pendingAcknowledgements().isEmpty());
        }
    }
    @Test void releaseBeforeSubscribeAckWaitsThenUnsubscribes()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            var lease=state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();lease.close();assertTrue(state.drainCommands().isEmpty());
            state.accept(g,event("subscribed",1,"60"));assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());
        }
    }
    @Test void reacquireDuringUnsubscribeWaitsForAckAndUsesNewNonce()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            var lease=state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.accept(g,event("subscribed",1,"60"));
            lease.close();long old=state.pendingAcknowledgements().get(1L);state.drainCommands();state.retain(Field.TARGET_FPS);assertTrue(state.drainCommands().isEmpty());assertTrue(cached(state).stale());
            state.accept(g,event("unsubscribed",1,"60"));assertEquals(List.of(command(ReadAction.SUBSCRIBE,1)),state.drainCommands());assertTrue(state.pendingAcknowledgements().get(1L)>old);
            state.accept(g,event("subscribed",1,"0"));assertFalse(cached(state).stale());assertEquals(BigDecimal.ZERO,cached(state).reading().value());
        }
    }
    @Test void structuralReorderWithSameIdsDoesNotResubscribe()throws Exception {
        try(var state=active()) {
            long g=state.generation();state.accept(g,composition(1,"59.94"));assertTrue(state.drainCommands().isEmpty());
            assertEquals(new BigDecimal("59.94"),cached(state).reading().value());assertEquals(2,cached(state).compositionRevision());
        }
    }
    @Test void changedBindingUnsubscribesOldAndSubscribesNewWithoutCrossPublishing()throws Exception {
        try(var state=active()) {
            long g=state.generation();state.accept(g,composition(2,"30"));var commands=state.drainCommands();
            assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1),command(ReadAction.SUBSCRIBE,2)),commands);
            state.accept(g,event("update",1,"99"));assertEquals(new BigDecimal("30"),cached(state).reading().value());
            state.accept(g,event("unsubscribed",1,"0"));state.accept(g,event("subscribed",2,"24"));assertEquals(new BigDecimal("24"),cached(state).reading().value());
            state.accept(g,event("update",1,"999"));assertEquals(new BigDecimal("24"),cached(state).reading().value());
        }
    }
    @Test void changedBindingDuringSubscribeAckDrainsBothOwners()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.accept(g,composition(2,"30"));state.drainCommands();
            state.accept(g,event("subscribed",1,"60"));assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());assertEquals(new BigDecimal("30"),cached(state).reading().value());
            state.accept(g,event("subscribed",2,"30"));state.accept(g,event("unsubscribed",1,"60"));assertTrue(state.pendingAcknowledgements().isEmpty());
        }
    }
    @Test void sameIdCannotBeReassignedToDifferentFieldWithinConnection()throws Exception {
        try(var state=active()) {
            assertEquals("resolume_id_reassigned",assertThrows(IOException.class,()->state.accept(state.generation(),bytes("{\"layers\":[],\"columns\":[],\"speed\":{\"id\":1,\"valuetype\":\"ParamRange\",\"value\":1}}"))).getMessage());
            assertFalse(state.connected());assertTrue(cached(state).stale());assertTrue(state.drainCommands().isEmpty());
        }
    }
    @Test void missingParameterInvalidatesItAndReleasesOldSubscription()throws Exception {
        try(var state=active()) {
            state.accept(state.generation(),bytes("{\"layers\":[],\"columns\":[]}"));assertNull(cached(state).reading().value());assertNull(cached(state).reading().parameterId());
            assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());
        }
    }
    @Test void reconnectStalesOldGenerationAndOldFramesAreIgnoredBeforeParsing()throws Exception {
        try(var state=active()) {
            long old=state.generation();state.disconnected(old);assertTrue(cached(state).stale());long fresh=state.opened();
            assertEquals(old,cached(state).generation());assertFalse(state.accept(old,bytes("not-json")));assertTrue(state.connected());assertTrue(state.drainCommands().isEmpty());
            state.accept(fresh,composition(9,"0"));assertEquals(fresh,cached(state).generation());assertEquals(List.of(command(ReadAction.SUBSCRIBE,9)),state.drainCommands());
            state.disconnected(old);assertTrue(state.connected());
        }
    }
    @Test void earlyUpdatesWaitForSubscribeAckAndUnknownUpdateNeverBecomesZero()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.accept(g,event("update",1,"50"));assertEquals(new BigDecimal("60"),cached(state).reading().value());
            state.accept(g,event("subscribed",1,"40"));state.accept(g,event("update",1,"null"));assertNull(cached(state).reading().value());assertEquals(ResolumeDecoder.Quality.UNKNOWN,cached(state).reading().quality());
        }
    }
    @Test void catalogsDoNotAlterParameterCacheOrAckNonce()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));var before=state.snapshot();var acks=state.pendingAcknowledgements();
            for(var type:List.of("sources_update","effects_update","thumbnail_update"))state.accept(g,bytes("{\"type\":\""+type+"\",\"value\":{}}"));
            assertEquals(before,state.snapshot());assertEquals(acks,state.pendingAcknowledgements());
        }
    }
    @Test void malformedUnboundAndUnexpectedAcksFailClosed()throws Exception {
        for(var message:List.of(bytes("{"),event("update",999,"1"),event("subscribed",1,"1"),event("set",1,"1")))try(var state=active()) {
            assertThrows(IOException.class,()->state.accept(state.generation(),message));assertFalse(state.connected());assertTrue(cached(state).stale());assertNotNull(state.error());
            assertTrue(state.pendingAcknowledgements().isEmpty());assertTrue(state.drainCommands().isEmpty());
        }
    }
    @Test void closeUnsubscribesActiveAndDrainedPendingSubscribeExactlyOnce()throws Exception {
        try(var state=active()) {
            state.close();assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());state.close();assertTrue(state.drainCommands().isEmpty());assertThrows(IllegalStateException.class,()->state.retain(Field.TARGET_FPS));
        }
        var state=new ResolumeSubscriptions();state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.close();
        assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());assertFalse(state.accept(g,event("subscribed",1,"60")));
    }
    @Test void closeDropsUnsentSubscribeAndKeepsAlreadyQueuedUnsubscribe()throws Exception {
        var state=new ResolumeSubscriptions();state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));state.close();assertTrue(state.drainCommands().isEmpty());
        state=new ResolumeSubscriptions();var lease=state.retain(Field.TARGET_FPS);g=state.opened();state.accept(g,composition(1,"60"));state.drainCommands();state.accept(g,event("subscribed",1,"60"));lease.close();state.close();
        assertEquals(List.of(command(ReadAction.UNSUBSCRIBE,1)),state.drainCommands());
    }
    @Test void pendingSubscriptionAndConsumerCountsAreBounded()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            for(int i=0;i<64;i++)state.retain(Field.TARGET_FPS);assertThrows(IllegalStateException.class,()->state.retain(Field.TARGET_FPS));long g=state.opened();
            for(int id=0;id<32;id++){state.accept(g,composition(id,"60"));state.drainCommands();}
            assertEquals("resolume_pending_subscription_limit",assertThrows(IOException.class,()->state.accept(g,composition(32,"60"))).getMessage());assertFalse(state.connected());assertTrue(cached(state).stale());
        }
    }
    @Test void healthySubscriptionSilenceDoesNotInventStalenessOrRequests()throws Exception {
        try(var state=active()) {var before=state.snapshot();for(int i=0;i<100;i++)assertEquals(before,state.snapshot());assertFalse(cached(state).stale());assertTrue(state.drainCommands().isEmpty());}
    }
    @Test void identityHistoryRequiresReconnectAfterBoundEvenWhenAcksKeepUp()throws Exception {
        try(var state=new ResolumeSubscriptions()) {
            state.retain(Field.TARGET_FPS);long g=state.opened();
            for(int id=0;id<256;id++) {
                state.accept(g,composition(id,"60"));state.drainCommands();
                if(id>0)state.accept(g,event("unsubscribed",id-1,"60"));
                state.accept(g,event("subscribed",id,"60"));
            }
            assertEquals("resolume_identity_history_limit",assertThrows(IOException.class,()->state.accept(g,composition(256,"60"))).getMessage());assertFalse(state.connected());
        }
    }
    @Test void snapshotsAndAckMapsAreImmutable()throws Exception {
        try(var state=active()) {assertThrows(UnsupportedOperationException.class,()->state.snapshot().clear());assertThrows(UnsupportedOperationException.class,()->state.pendingAcknowledgements().put(1L,1L));}
    }
}
