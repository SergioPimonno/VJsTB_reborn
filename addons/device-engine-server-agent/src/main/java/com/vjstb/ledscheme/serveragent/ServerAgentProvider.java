package com.vjstb.ledscheme.serveragent;

import com.vjstb.ledscheme.deviceengine.spi.ConfiguredAdapterProvider;
import java.nio.file.Path;
import java.util.*;

/** ServiceLoader metadata/configuration only. TLS and credentials stay lazy. */
public final class ServerAgentProvider implements ConfiguredAdapterProvider {
    public String id(){return "ave-server-agent";}
    public String sourceKind(){return "device";}
    public Set<String> capabilities(){return Set.of("telemetry.os","telemetry.process","telemetry.configured-displays","telemetry.system-events");}
    public Adapter connect(Cancellation cancellation){throw new IllegalStateException("explicit_agent_configuration_required");}
    public Binding configure(Map<String,String> settings){
        if(!settings.keySet().equals(Set.of("agentId","address","port","certificateSha256","tokenFile")))throw new IllegalArgumentException("invalid_agent_settings");
        String id=settings.get("agentId");if(!id.matches("[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("invalid_agent_id");
        String port=settings.get("port");if(!port.matches("[1-9][0-9]{0,4}"))throw new IllegalArgumentException("invalid_agent_port");
        // Connect/auth and first read each have 800ms, within Engine's 2000ms cycle deadline.
        var options=new AgentTlsClient.Options(settings.get("address"),Integer.parseInt(port),settings.get("certificateSha256"),800);
        var token=Path.of(settings.get("tokenFile"));if(!token.isAbsolute()||!token.normalize().equals(token))throw new IllegalArgumentException("absolute_token_file_required");
        var factory=new ServerAgentAdapter(id,false,ServerAgentAdapter.tls(options,AgentTlsClient.tokenFile(token)));
        return new Binding("agent:"+id,"ave-agent-tls:"+options.address()+":"+options.port(),"agent-"+id,factory);
    }
}
