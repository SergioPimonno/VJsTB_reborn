package com.vjstb.ledscheme.serveragent;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentFrameTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static ObjectNode fixture()throws Exception{return (ObjectNode)JSON.readTree("""
        {"schemaVersion":1,"agentVersion":"0.0.0","agentId":"fixture","runId":"{00000000-0000-0000-0000-000000000001}",
         "sequence":1,"sampleIntervalMs":1000,"elapsedMs":100,"wallTime":"2026-12-04T00:00:00Z","collectionMs":5,
         "fields":{"system.cpu.percent":{"value":0,"unit":"%","quality":"observed","reasonCode":null,"sampledElapsedMs":0,"ttlMs":3000},
                   "process.1.running":{"value":false,"unit":null,"quality":"observed","reasonCode":null,"sampledElapsedMs":0,"ttlMs":3000},
                   "process.1.renderFps":{"value":null,"unit":null,"quality":"unsupported","reasonCode":"no_render_source","sampledElapsedMs":0,"ttlMs":3000}},
         "ports":[],"events":[]}
        """);}
    static AgentFrame decode(JsonNode n)throws Exception{return AgentFrame.decode(JSON.writeValueAsBytes(n),"fixture");}
    @Test void zeroFalseAndUnsupportedAreDistinct()throws Exception{
        var frame=decode(fixture());var fields=frame.engineFields(50);assertEquals(0,((Number)fields.get("system.cpu.percent").value()).intValue());
        assertEquals(false,fields.get("process.1.running").value());assertEquals("unsupported",fields.get("process.1.renderFps").quality());assertNull(fields.get("process.1.renderFps").value());
        assertEquals(2850,fields.get("system.cpu.percent").ttlMs());assertNull(fields.get("system.cpu.percent").deviceTime());
    }
    @Test void sourceAndTransitAgeAreConservativeAndCannotRejuvenateData()throws Exception{
        var node=fixture();node.put("elapsedMs",3100);var field=decode(node).engineFields(0).get("system.cpu.percent");assertEquals("unknown",field.quality());assertNull(field.value());assertEquals("agent_sample_stale",field.reasonCode());
        assertNull(decode(fixture()).engineFields(Long.MAX_VALUE).get("system.cpu.percent").value());
        assertThrows(IllegalArgumentException.class,()->decode(fixture()).engineFields(-1));
    }
    @Test void versionsIdentityAndScopeCannotBeGuessed()throws Exception{
        var node=fixture();node.put("agentVersion","1.0.0");assertThrows(IOException.class,()->decode(node));
        node.put("agentVersion","0.0.0");node.put("agentId","other");assertThrows(IOException.class,()->decode(node));
        node.put("agentId","fixture");node.put("runId","not-uuid");assertThrows(IOException.class,()->decode(node));
    }
    @Test void duplicateTrailingAndOversizeInputAreRejectedWithoutRawContents()throws Exception{
        String text=JSON.writeValueAsString(fixture());assertThrows(IOException.class,()->AgentFrame.decode((text+" {}").getBytes(StandardCharsets.UTF_8),"fixture"));
        var error=assertThrows(IOException.class,()->AgentFrame.decode(text.replace("\"agentId\":\"fixture\"","\"agentId\":\"SECRET\",\"agentId\":\"fixture\"").getBytes(StandardCharsets.UTF_8),"fixture"));assertFalse(error.getMessage().contains("SECRET"));
        assertThrows(IOException.class,()->AgentFrame.decode(new byte[512*1024+1],"fixture"));
    }
    @Test void impossibleQualityIntervalsAndValuesAreRejected()throws Exception{
        var node=fixture();var field=(ObjectNode)node.path("fields").path("system.cpu.percent");field.put("quality","unknown");assertThrows(IOException.class,()->decode(node));
        field.put("quality","observed");field.put("sampledElapsedMs",101);assertThrows(IOException.class,()->decode(node));
        field.put("sampledElapsedMs",0);field.put("ttlMs",180001);assertThrows(IOException.class,()->decode(node));
        field.put("ttlMs",3000);field.set("value",JSON.createArrayNode().add(1));assertThrows(IOException.class,()->decode(node));
    }
    @Test void explicitPortsRequireUniqueIdsAndPresentFields()throws Exception{
        var node=fixture();var ports=node.withArray("ports");var port=ports.addObject().put("id","if:1").put("label","if:1").put("role","NETWORK");port.putObject("metrics").put("link","missing");
        assertThrows(IOException.class,()->decode(node));((ObjectNode)port.path("metrics")).removeAll();assertEquals(1,decode(node).ports().size());ports.add(port.deepCopy());assertThrows(IOException.class,()->decode(node));
    }
    @Test void eventMetadataIsBoundedAndNeverIncludesFreeText()throws Exception{
        var node=fixture();var event=node.withArray("events").addObject().put("recordId","12").put("eventId",41).put("level",1).put("fileTime","134000000000000000");
        ((ObjectNode)node.path("fields")).set("events.sampledCount",node.path("fields").path("system.cpu.percent").deepCopy());
        assertEquals(41,decode(node).events().getFirst().eventId());assertEquals(41,decode(node).engineFields(0).get("events.record.12.eventId").value());event.put("message","private");assertThrows(IOException.class,()->decode(node));
    }
    @Test void unsignedNetworkCountersPreservePrecision()throws Exception{
        var node=fixture();((ObjectNode)node.path("fields").path("system.cpu.percent")).put("value",new java.math.BigInteger("18446744073709551615"));
        assertEquals(new java.math.BigInteger("18446744073709551615"),decode(node).fields().get("system.cpu.percent").value());
    }
    @Test void eventClockAndReservedKeysCannotUpgradeMissingOrExpiredData()throws Exception{
        var node=fixture();node.withArray("events").addObject().put("recordId","12").put("eventId",41).put("level",1).put("fileTime","134000000000000000");
        assertNull(decode(node).engineFields(0).get("events.record.12.eventId").value());
        var fields=(ObjectNode)node.path("fields");fields.set("events.sampledCount",fields.path("system.cpu.percent").deepCopy());
        assertEquals(2900,decode(node).engineFields(0).get("events.record.12.eventId").ttlMs());
        assertNull(decode(node).engineFields(3000).get("events.record.12.eventId").value());
        for(String suffix:java.util.List.of("eventId","level","fileTime")){
            fields.set("events.record.12."+suffix,fields.path("system.cpu.percent").deepCopy());assertThrows(IOException.class,()->decode(node));fields.remove("events.record.12."+suffix);
        }
    }
}
