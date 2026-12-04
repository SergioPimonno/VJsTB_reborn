package com.vjstb.ledscheme.deviceengine;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ConfiguredTargetsTest {
    @TempDir Path root;
    private ConfiguredTargets load(String json)throws Exception{var file=root.resolve("monitoring-targets.json");Files.writeString(file,json);return new ConfiguredTargets(file,List.of());}
    @Test void missingConfigurationIsPassiveAndCreatesNoFiles(){try(var targets=new ConfiguredTargets(root.resolve("absent.json"),List.of())){assertTrue(targets.publicViews().isEmpty());assertNull(targets.error());assertFalse(Files.exists(root.resolve("absent.json")));}}
    @Test void absentOptionalProviderContributesNoTargetOrCredentialRead()throws Exception{
        try(var targets=load("""
                {"schemaVersion":1,"targets":[{"id":"server:one","label":"Server","adapterId":"ave-server-agent","settings":{"tokenFile":"DOES_NOT_EXIST"}}]}
                """)){assertNull(targets.error());assertTrue(targets.publicViews().isEmpty());}
    }
    @Test void malformedConfigurationFailsClosedWithoutEchoingContents()throws Exception{
        for(var json:List.of("SECRET", "{\"schemaVersion\":1,\"schemaVersion\":1,\"targets\":[]}","{\"schemaVersion\":2,\"targets\":[]}","{\"schemaVersion\":1,\"targets\":[]} {}","{\"schemaVersion\":1,\"targets\":[],\"token\":\"SECRET\"}","x".repeat(65537))){
            try(var targets=load(json)){assertEquals("invalid_monitoring_configuration",targets.error());assertTrue(targets.publicViews().isEmpty());}
        }
    }
    @Test void reservedAndDuplicateTargetIdsAreRejected()throws Exception{
        String item="{\"id\":\"server:one\",\"label\":\"Server\",\"adapterId\":\"ave-server-agent\",\"settings\":{}}";
        for(var items:List.of(item+","+item,item.replace("server:one","fixture:controller-1"))){try(var targets=load("{\"schemaVersion\":1,\"targets\":["+items+"]}")){assertNotNull(targets.error());}}
    }
    @Test void missingTargetCannotInitiateMonitoring()throws Exception{try(var targets=load("{\"schemaVersion\":1,\"targets\":[]}");var registry=new DeviceRegistry()){
        assertThrows(IllegalArgumentException.class,()->targets.acquire("server:one",registry));assertTrue(((List<?>)registry.snapshot().get("devices")).isEmpty());
    }}
}
