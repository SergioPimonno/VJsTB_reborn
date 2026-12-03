package com.vjstb.ledscheme.devicedisguiseadapter;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.devicedisguise.DisguiseLiveClient;
import com.vjstb.ledscheme.devicedisguise.DisguiseLiveState;
import com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.Preset;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Push-cache bridge with an explicit logical endpoint binding. Local graph
 * messages do not prove machine UID/model/Designer version; never fabricate them
 * from the endpoint or schema version. No provider/UI or automatic discovery. */
public final class DisguiseAdapterFactory implements DeviceAdapterFactory {
    public record Configuration(String deviceId,Set<Preset> presets,long cacheTtlMs,boolean simulation) {
        public Configuration {
            if(deviceId==null||deviceId.isBlank()||deviceId.length()>256||deviceId.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("explicit_device_binding_required");
            presets=Set.copyOf(presets);
            if(presets.isEmpty()||cacheTtlMs<1000||cacheTtlMs>60_000)throw new IllegalArgumentException("explicit_presets_and_cache_ttl_required");
        }
    }
    public interface Client extends AutoCloseable {
        /** Cached only; must not contact the endpoint. */
        DisguiseLiveClient.View view();
        @Override void close() throws Exception;
    }
    @FunctionalInterface public interface Connector {Client open(Set<Preset> presets) throws Exception;}
    private final Configuration configuration;
    private final Connector connector;
    public DisguiseAdapterFactory(Configuration configuration,Connector connector) {
        this.configuration=Objects.requireNonNull(configuration);this.connector=Objects.requireNonNull(connector);
    }
    /** Endpoint must be explicitly selected as the director/solo endpoint.
     * No DNS/discovery/hostname retargeting is performed by this connector. */
    public static Connector websocket(InetSocketAddress endpoint,DisguiseLiveClient.Policy policy) {
        Objects.requireNonNull(endpoint);Objects.requireNonNull(policy);
        return presets->{
            var live=DisguiseLiveClient.open(endpoint,presets,policy);
            return new Client(){public DisguiseLiveClient.View view(){return live.view();}public void close()throws IOException{live.close();}};
        };
    }
    public String id(){return "disguise-liveupdate";}
    public String sourceKind(){return configuration.simulation()?"simulation":"device";}
    public Profile profile(){return new Profile("disguise-liveupdate","documented-2026-12-03",configuration.simulation()?"fixture":"documented",Set.of(),Set.of());}
    public Set<String> capabilities(){
        var caps=new HashSet<String>();for(var preset:configuration.presets())caps.add("telemetry.local."+preset.name().toLowerCase(Locale.ROOT));return Set.copyOf(caps);
    }
    public Adapter connect(Cancellation cancellation)throws Exception {
        cancellation.check();var client=connector.open(configuration.presets());
        try{cancellation.check();return new Connected(Objects.requireNonNull(client));}
        catch(Exception failure){if(client!=null)try{client.close();}catch(Exception cleanup){failure.addSuppressed(cleanup);}throw failure;}
    }
    private final class Connected implements Adapter {
        private final Client client;private final AtomicBoolean closed=new AtomicBoolean();
        Connected(Client client){this.client=client;}
        public Sample poll(Cancellation cancellation)throws Exception {
            check(cancellation);var view=client.view();check(cancellation);
            if(view==null||!view.connected()||view.error()!=null)throw new IOException("disguise_live_unavailable");
            var fields=new LinkedHashMap<String,Field>();
            for(var preset:configuration.presets()) {
                String key=metricId(preset);var reading=view.readings().get(preset);
                if(reading!=null&&reading.quality()==DisguiseLiveState.Quality.STALE)throw new IOException("disguise_live_generation_pending");
                boolean known=reading!=null&&reading.quality()==DisguiseLiveState.Quality.OBSERVED;
                fields.put(key,known?observed(reading.value(),preset.unit()):unknown(reading==null?"awaiting_initial_value":reading.reason()));
                // Session-relative timestamps are source facts, not wall-clock
                // Instants. Engine receivedAt is collection from this local view.
                fields.put(key+".changeSeconds",reading!=null&&reading.changeTimestamp()!=null?observed(reading.changeTimestamp(),"s"):unknown("timestamp_unavailable"));
                fields.put(key+".messageSeconds",reading!=null&&reading.messageTimestamp()!=null?observed(reading.messageTimestamp(),"s"):unknown("timestamp_unavailable"));
            }
            check(cancellation);
            return new Sample(configuration.deviceId(),configuration.simulation()?"fixture":"provisional",fields,Identity.unknown());
        }
        private void check(Cancellation cancellation)throws Exception{cancellation.check();if(closed.get())throw new IOException("disguise_closed");}
        public void close()throws Exception{if(closed.compareAndSet(false,true))client.close();}
    }
    public static String metricId(Preset preset){return "local."+preset.name().toLowerCase(Locale.ROOT);}
    private Field observed(Object value,String unit){return new Field(value,unit,"observed",configuration.cacheTtlMs(),null,null);}
    private Field unknown(String reason){return new Field(null,null,"unknown",configuration.cacheTtlMs(),reason,null);}
}
