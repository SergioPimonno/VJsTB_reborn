package com.vjstb.ledscheme.serveragent;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ServerAgentProviderTest {
    @TempDir Path root;
    Map<String,String> settings(){return Map.of("agentId","one","address","127.0.0.1","port","50555","certificateSha256","a".repeat(64),"tokenFile",root.resolve("missing.token").toString());}
    @Test void configurationAndAdapterConnectDoNotReadTokenOrOpenNetwork()throws Exception{
        var binding=new ServerAgentProvider().configure(settings());assertEquals("agent:one",binding.deviceId());assertEquals("ave-agent-tls:127.0.0.1:50555",binding.endpointKey());
        try(var adapter=binding.factory().connect(new com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation())){assertTrue(adapter.ports().isEmpty());}
        assertFalse(Files.exists(root.resolve("missing.token")));
    }
    @Test void explicitCanonicalAddressIdentityAndCredentialLocationAreRequired(){
        for(var change:Map.of("agentId","bad id","address","resolume.local","port","05055","certificateSha256","bad","tokenFile","relative.token").entrySet()){
            var input=new HashMap<>(settings());input.put(change.getKey(),change.getValue());assertThrows(IllegalArgumentException.class,()->new ServerAgentProvider().configure(input));
        }
        var input=new HashMap<>(settings());input.put("token","SECRET");assertThrows(IllegalArgumentException.class,()->new ServerAgentProvider().configure(input));
    }
}
