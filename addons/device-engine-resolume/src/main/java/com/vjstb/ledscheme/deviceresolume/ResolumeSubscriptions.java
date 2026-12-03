package com.vjstb.ledscheme.deviceresolume;

import java.io.IOException;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeDecoder.*;

/** Pure owner state, no socket or timer. The transport must dispatch drained
 * commands in order, enforce ACK/liveness deadlines, and close on failure.
 * One server subscription per selected parameter regardless of local leases. */
public final class ResolumeSubscriptions implements AutoCloseable {
    public record Cached(Reading reading,boolean stale,String reason,long generation,long compositionRevision){}
    private enum Phase { SUBSCRIBING, ACTIVE, UNSUBSCRIBING }
    private record Command(ReadAction action,long id){}
    private static final class Slot {
        int references;Long id;
        Cached cached=new Cached(null,false,"awaiting_composition",0,0);
    }
    private static final class Remote {
        final Field field;final long id;Phase phase;long request;
        Remote(Field field,long id){this.field=field;this.id=id;}
    }
    private final EnumMap<Field,Slot> slots=new EnumMap<>(Field.class);
    private final Map<Long,Remote> remotes=new LinkedHashMap<>();
    private final Map<Long,Field> history=new HashMap<>();
    private final List<Command> outbound=new ArrayList<>();
    private long generation,compositionRevision,requests;
    private int leases;
    private boolean connected,closed;
    private String error;
    public ResolumeSubscriptions(){for(var field:Field.values())slots.put(field,new Slot());}
    public synchronized AutoCloseable retain(Field field) {
        Objects.requireNonNull(field);if(closed)throw new IllegalStateException("resolume_state_closed");
        if(leases>=64)throw new IllegalStateException("resolume_consumer_limit");
        leases++;var slot=slots.get(field);slot.references++;
        if(connected&&slot.id!=null)reconcile(field);
        return new AutoCloseable(){private boolean released;public void close(){synchronized(ResolumeSubscriptions.this){
            if(released)return;released=true;if(closed)return;leases--;slot.references--;
            if(slot.references==0){stale(slot,"not_retained");if(connected)reconcile(field);}
        }}};
    }
    public synchronized long opened() {
        if(closed||connected)throw new IllegalStateException("resolume_connection_state");
        generation++;connected=true;error=null;compositionRevision=0;outbound.clear();remotes.clear();history.clear();
        for(var slot:slots.values()){slot.id=null;stale(slot,"awaiting_composition");}
        return generation;
    }
    public synchronized void disconnected(long token){if(!closed&&connected&&token==generation)disconnect("disconnected");}
    private void disconnect(String reason){connected=false;outbound.clear();remotes.clear();for(var slot:slots.values())stale(slot,reason);}
    /** Old-connection messages are discarded before parsing. On protocol failure
     * no queued command survives, and all prior readings are stale. */
    public synchronized boolean accept(long token,byte[] bytes)throws IOException {
        if(closed||!connected||token!=generation)return false;
        try {
            var root=ResolumeDecoder.parse(bytes);var type=root.get("type");
            if(type==null) {
                var composition=ResolumeDecoder.composition(root);
                for(var entry:composition.fields().entrySet()) {
                    Long id=entry.getValue().parameterId();if(id==null)continue;
                    Field prior=history.get(id);if(prior!=null&&prior!=entry.getKey())throw new IOException("resolume_id_reassigned");
                    if(prior==null&&history.size()>=256)throw new IOException("resolume_identity_history_limit");
                    history.put(id,entry.getKey());
                }
                compositionRevision++;
                for(var entry:composition.fields().entrySet()) {
                    var slot=slots.get(entry.getKey());slot.id=entry.getValue().parameterId();
                    slot.cached=new Cached(entry.getValue(),false,"observed_snapshot",generation,compositionRevision);
                    if(slot.references==0)stale(slot,"not_retained");
                }
                for(var field:Field.values())reconcile(field);
            } else {
                if(!type.isTextual())throw new IOException("resolume_message_type");
                String event=type.textValue();
                if(Set.of("sources_update","effects_update","thumbnail_update").contains(event))return true;
                var idNode=root.get("id");
                if(idNode==null||!idNode.isIntegralNumber()||!idNode.canConvertToLong()||idNode.longValue()<0)throw new IOException("resolume_parameter_id");
                long id=idNode.longValue();var remote=remotes.get(id);Field field=history.get(id);
                if(field==null)throw new IOException("resolume_unbound_parameter");
                var reply=ResolumeDecoder.parameterMessage(field,id,root);
                if(remote==null)return true; // Known retired ID; never resurrect a subscription.
                switch(event) {
                    case "parameter_subscribed" -> {
                        if(remote.phase!=Phase.SUBSCRIBING)throw new IOException("resolume_subscribe_ack_state");
                        remote.phase=Phase.ACTIVE;
                        if(wanted(remote))publish(remote,reply.reading());
                        reconcile(field);
                    }
                    case "parameter_unsubscribed" -> {
                        if(remote.phase!=Phase.UNSUBSCRIBING)throw new IOException("resolume_unsubscribe_ack_state");
                        remotes.remove(id);reconcile(field);
                    }
                    case "parameter_update" -> {if(remote.phase==Phase.ACTIVE&&wanted(remote))publish(remote,reply.reading());}
                    default -> throw new IOException("resolume_unsolicited_reply");
                }
            }
            return true;
        } catch(IOException failure){error=failure.getMessage();disconnect(error);throw failure;}
        catch(IllegalStateException limit){error=limit.getMessage();disconnect(error);throw new IOException(error,limit);}
    }
    private void publish(Remote remote,Reading reading){slots.get(remote.field).cached=new Cached(reading,false,"parameter_message",generation,compositionRevision);}
    private boolean wanted(Remote remote){var slot=slots.get(remote.field);return slot.references>0&&Objects.equals(slot.id,remote.id);}
    private void reconcile(Field field) {
        var slot=slots.get(field);
        for(var remote:List.copyOf(remotes.values()))if(remote.field==field&&!wanted(remote)&&remote.phase==Phase.ACTIVE)queue(remote,ReadAction.UNSUBSCRIBE);
        if(slot.references>0&&slot.id!=null&&!remotes.containsKey(slot.id)) {
            if(remotes.size()>=32)limit("resolume_pending_subscription_limit");
            var remote=new Remote(field,slot.id);remotes.put(remote.id,remote);queue(remote,ReadAction.SUBSCRIBE);
        }
    }
    private void queue(Remote remote,ReadAction action) {
        if(outbound.size()>=64)limit("resolume_command_limit");
        remote.phase=action==ReadAction.SUBSCRIBE?Phase.SUBSCRIBING:Phase.UNSUBSCRIBING;
        remote.request=++requests;outbound.add(new Command(action,remote.id));
    }
    private void limit(String reason){error=reason;disconnect(reason);throw new IllegalStateException(reason);}
    private void stale(Slot slot,String reason){slot.cached=new Cached(slot.cached.reading(),slot.cached.reading()!=null,reason,slot.cached.generation(),slot.cached.compositionRevision());}
    public synchronized Map<Field,Cached> snapshot(){var result=new EnumMap<Field,Cached>(Field.class);for(var e:slots.entrySet())if(e.getValue().references>0)result.put(e.getKey(),e.getValue().cached);return Map.copyOf(result);}
    public synchronized Map<Long,Long> pendingAcknowledgements(){var result=new HashMap<Long,Long>();for(var r:remotes.values())if(r.phase!=Phase.ACTIVE)result.put(r.id,r.request);return Map.copyOf(result);}
    public synchronized List<String> drainCommands(){var result=outbound.stream().map(c->command(c.action(),c.id())).toList();outbound.clear();return result;}
    public synchronized boolean connected(){return connected;}
    public synchronized String error(){return error;}
    public synchronized long generation(){return generation;}
    @Override public synchronized void close() {
        if(closed)return;
        var unsent=new HashSet<Long>();for(var command:outbound)if(command.action()==ReadAction.SUBSCRIBE)unsent.add(command.id());
        outbound.removeIf(command->command.action()==ReadAction.SUBSCRIBE);
        if(connected)for(var remote:remotes.values())if(remote.phase!=Phase.UNSUBSCRIBING&&!unsent.contains(remote.id))queue(remote,ReadAction.UNSUBSCRIBE);
        closed=true;connected=false;generation++;leases=0;remotes.clear();history.clear();
        for(var slot:slots.values()){slot.references=0;stale(slot,"closed");}
    }
}
