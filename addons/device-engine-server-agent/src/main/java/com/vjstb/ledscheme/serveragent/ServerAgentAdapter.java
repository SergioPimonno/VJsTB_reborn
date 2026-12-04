package com.vjstb.ledscheme.serveragent;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import java.io.IOException;
import java.util.*;

/** Engine SPI adapter. One registry owner collects; consumers only read Engine's common cache. */
public final class ServerAgentAdapter implements DeviceAdapterFactory {
    public interface Client extends AutoCloseable {AgentTlsClient.Received read(String agentId)throws IOException;void close();}
    @FunctionalInterface public interface Connector {Client open()throws IOException;}
    private final String agentId;
    private final boolean fixture;
    private final Connector connector;
    public ServerAgentAdapter(String agentId,boolean fixture,Connector connector){
        if(agentId==null||!agentId.matches("[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("explicit_agent_id_required");
        this.agentId=agentId;this.fixture=fixture;this.connector=Objects.requireNonNull(connector);
    }
    public static Connector tls(AgentTlsClient.Options options,AgentTlsClient.TokenSource token){return ()->{var client=AgentTlsClient.connect(options,token);
        return new Client(){public AgentTlsClient.Received read(String id)throws IOException{return client.read(id);}public void close(){client.close();}};};}
    public String id(){return "ave-server-agent";}
    public String sourceKind(){return fixture?"simulation":"device";}
    public Profile profile(){return new Profile("ave-agent-tls","1",fixture?"fixture":"documented",Set.of("AVE Server Agent"),Set.of("0.0.0"));}
    public Set<String> capabilities(){return Set.of("telemetry.os","telemetry.process","telemetry.configured-displays","telemetry.system-events");}
    public Adapter connect(Cancellation cancellation)throws Exception{cancellation.check();return new Session();}
    private final class Session implements Adapter {
        private Client client;private boolean closed;private List<Port> ports=List.of();
        public synchronized Sample poll(Cancellation cancellation)throws Exception{
            cancellation.check();if(closed)throw new IOException("agent_adapter_closed");
            try{
                if(client==null)client=connector.open();cancellation.check();var received=client.read(agentId);cancellation.check();
                var frame=received.frame();if(!frame.agentId().equals(agentId))throw new IOException("agent_identity_mismatch");
                ports=frame.ports();return new Sample("agent:"+agentId,fixture?"fixture":"provisional",frame.engineFields(received.transitMs()),new Identity("AVE Server Agent","0.0.0"));
            }catch(Exception failure){if(client!=null){client.close();client=null;}throw failure;}
        }
        public synchronized List<Port> ports(){return ports;}
        public synchronized void close(){if(closed)return;closed=true;ports=List.of();if(client!=null){client.close();client=null;}}
    }
}
