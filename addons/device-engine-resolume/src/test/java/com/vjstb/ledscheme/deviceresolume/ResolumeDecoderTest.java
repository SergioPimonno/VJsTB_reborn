package com.vjstb.ledscheme.deviceresolume;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeDecoder.*;
import static org.junit.jupiter.api.Assertions.*;

class ResolumeDecoderTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static byte[] fixture(String name)throws IOException {try(var in=ResolumeDecoderTest.class.getResourceAsStream("/fixtures/"+name+".json")){return Objects.requireNonNull(in).readAllBytes();}}
    private static ObjectNode tree()throws IOException{return (ObjectNode)JSON.readTree(fixture("composition"));}
    private static Composition decode(ObjectNode root)throws IOException{return composition(200,JSON.writeValueAsBytes(root));}
    private static ObjectNode param(ObjectNode root,String name){return (ObjectNode)root.get(name);}
    private static byte[] event(String type,String extra){return bytes("{\"type\":\""+type+"\",\"id\":105,\"path\":\"/parameter/by-id/105\",\"valuetype\":\"ParamRange\""+extra+"}");}

    @Test void productRetainsAllVersionPartsBeyondJavascriptPrecision()throws Exception {
        var product=product(200,fixture("product"));assertEquals("Arena",product.name());assertEquals(9007199254740993L,product.revision());assertEquals("7.99.0+9007199254740993",product.version());
        assertNotEquals(SCHEMA_VERSION,product.version());
        assertEquals("Avenue",product(200,bytes(new String(fixture("product"),StandardCharsets.UTF_8).replace("Arena","Avenue"))).name());
    }
    @Test void productRejectsMissingWrongTypeNegativeAndOverflowVersionParts()throws Exception {
        for(var field:List.of("major","minor","micro","revision"))for(var value:List.of("null","-1","1.5","\"7\"","9223372036854775808")) {
            var root=(ObjectNode)JSON.readTree(fixture("product"));root.set(field,JSON.readTree(value));
            assertThrows(IOException.class,()->product(200,JSON.writeValueAsBytes(root)),field+value);
        }
        var root=(ObjectNode)JSON.readTree(fixture("product"));root.remove("revision");assertThrows(IOException.class,()->product(200,JSON.writeValueAsBytes(root)));
    }
    @Test void wireOrUnknownProductDoesNotMasqueradeAsArena()throws Exception {
        String text=new String(fixture("product"),StandardCharsets.UTF_8);
        for(var name:List.of("Wire","arena","Future"))assertEquals("resolume_product_not_supported",assertThrows(IOException.class,()->product(200,bytes(text.replace("Arena",name)))).getMessage());
    }
    @Test void httpFailureCannotPublishAValidBody()throws Exception {
        for(int code:List.of(204,301,401,403,404,429,500)) {
            assertEquals("resolume_http_status_"+code,assertThrows(IOException.class,()->product(code,fixture("product"))).getMessage());
            assertThrows(IOException.class,()->composition(code,fixture("composition")));
        }
    }
    @Test void preservesFalseZeroNegativeSpeedAndFractionalTargetFps()throws Exception {
        var fields=composition(200,fixture("composition")).fields();assertEquals(10,fields.size());
        assertEquals(false,fields.get(Field.BYPASSED).value());assertEquals(BigDecimal.ZERO,fields.get(Field.OPACITY).value());
        assertEquals(new BigDecimal("-1"),fields.get(Field.SPEED).value());assertEquals(new BigDecimal("59.94"),fields.get(Field.TARGET_FPS).value());
        assertEquals(105L,fields.get(Field.TARGET_FPS).parameterId());
    }
    @Test void preservesRawValueAndSeparateDisplayMultiplier()throws Exception {
        var value=composition(200,fixture("composition")).fields().get(Field.MASTER);
        assertEquals(new BigDecimal("0.5"),value.value());assertEquals(new BigDecimal("100"),value.display().multiplier());assertEquals("%",value.display().suffix());
    }
    @Test void absentParametersAreUnknownWithoutIdsAndEmptyStringIsAValue()throws Exception {
        var root=tree();root.remove("framerate");param(root,"name").put("value","");root.putNull("video");
        var fields=decode(root).fields();assertNull(fields.get(Field.TARGET_FPS).parameterId());assertNull(fields.get(Field.WIDTH).value());
        assertEquals(Quality.UNKNOWN,fields.get(Field.TARGET_FPS).quality());assertEquals("",fields.get(Field.NAME).value());
    }
    @Test void nullAndWrongTypedValuesStayUnknown()throws Exception {
        for(var value:List.of("null","\"59.94\"","true","{}","[]")) {
            var root=tree();param(root,"framerate").set("value",JSON.readTree(value));var reading=decode(root).fields().get(Field.TARGET_FPS);
            assertEquals(Quality.UNKNOWN,reading.quality());assertNull(reading.value());assertEquals(105L,reading.parameterId());
        }
        var root=tree();param(root,"bypassed").put("value",0);assertNull(decode(root).fields().get(Field.BYPASSED).value());
    }
    @Test void valueTypeMismatchDoesNotCoerceAParameter()throws Exception {
        var root=tree();param(root,"framerate").put("valuetype","ParamNumber");assertEquals("valuetype_mismatch",decode(root).fields().get(Field.TARGET_FPS).reason());
    }
    @Test void malformedOrMissingIdRejectsABindingAndDuplicatesRejectComposition()throws Exception {
        for(var id:List.of("null","-1","1.5","\"105\"","9223372036854775808")) {
            var root=tree();param(root,"framerate").set("id",JSON.readTree(id));assertThrows(IOException.class,()->decode(root));
        }
        var root=tree();param(root,"master").put("id",105);assertEquals("resolume_duplicate_parameter_id",assertThrows(IOException.class,()->decode(root)).getMessage());
    }
    @Test void int64IdsAreNotRoundedToDouble()throws Exception {
        var root=tree();param(root,"framerate").put("id",9007199254740993L);assertEquals(9007199254740993L,decode(root).fields().get(Field.TARGET_FPS).parameterId());
    }
    @Test void rangesUseInclusiveBoundsWithoutClampingOrReplacing()throws Exception {
        var root=tree();param(root,"framerate").put("value",120);assertEquals(Quality.OBSERVED,decode(root).fields().get(Field.TARGET_FPS).quality());
        param(root,"framerate").put("value",121);assertEquals("out_of_range",decode(root).fields().get(Field.TARGET_FPS).reason());
        param(root,"framerate").put("min",121);assertEquals("range_bounds",decode(root).fields().get(Field.TARGET_FPS).reason());
    }
    @Test void hugeExponentDoesNotBecomeInfinityOrAllocateUnboundedDecimal()throws Exception {
        for(var value:List.of("1e309","1e-1025","1e1000000000")) {
            String text=new String(fixture("composition"),StandardCharsets.UTF_8).replace("59.94",value);
            try{assertEquals(Quality.UNKNOWN,composition(200,bytes(text)).fields().get(Field.TARGET_FPS).quality());}catch(IOException boundedParserRejection){assertEquals("resolume_invalid_json",boundedParserRejection.getMessage());}
        }
    }
    @Test void flatParameterReplyUsesBothIdAndByIdPath()throws Exception {
        for(var type:List.of("parameter_get","parameter_subscribed","parameter_update")) {
            var reply=parameterMessage(Field.TARGET_FPS,105,event(type,",\"value\":0"));assertEquals(BigDecimal.ZERO,reply.reading().value());assertEquals(type,reply.type());
        }
    }
    @Test void standaloneRestParameterMustMatchTheRequestedId()throws Exception {
        byte[] body=JSON.writeValueAsBytes(tree().get("framerate"));
        assertEquals(new BigDecimal("59.94"),parameter(200,Field.TARGET_FPS,105,body).value());
        assertThrows(IOException.class,()->parameter(200,Field.TARGET_FPS,106,body));
        assertThrows(IOException.class,()->parameter(404,Field.TARGET_FPS,105,body));
    }
    @Test void unsubscribeAckIsNeverAFreshReading()throws Exception {
        var reply=parameterMessage(Field.TARGET_FPS,105,event("parameter_unsubscribed",",\"value\":60"));assertNull(reply.reading().value());assertEquals("unsubscribed",reply.reading().reason());
    }
    @Test void mismatchedLogicalOrForeignPathCannotRetargetMetric()throws Exception {
        String original=new String(event("parameter_update",",\"value\":60"),StandardCharsets.UTF_8);
        for(var altered:List.of(original.replace("by-id/105","by-id/106"),original.replace("\"id\":105","\"id\":106"),
                original.replace("/parameter/by-id/105","/composition/framerate"),original.replace("by-id/105","by-id/0105")))
            assertEquals("resolume_parameter_binding_changed",assertThrows(IOException.class,()->parameterMessage(Field.TARGET_FPS,105,bytes(altered))).getMessage());
    }
    @Test void unrequestedEventsCannotPublishAParameter() {
        for(var type:List.of("parameter_set","sources_update","effects_update","thumbnail_update","future_event"))
            assertThrows(IOException.class,()->parameterMessage(Field.TARGET_FPS,105,event(type,",\"value\":60")));
    }
    @Test void compositionWebsocketIsUnwrappedAndImmutable()throws Exception {
        var value=compositionMessage(fixture("composition"));assertEquals(composition(200,fixture("composition")),value);
        assertThrows(UnsupportedOperationException.class,()->value.fields().clear());
        var wrapped=tree();wrapped.put("type","composition_update");assertThrows(IOException.class,()->decode(wrapped));
    }
    @Test void missingGridOversizedGridAndNonObjectsRejectComposition()throws Exception {
        var root=tree();root.remove("layers");assertThrows(IOException.class,()->decode(root));
        root.putArray("layers").add(1);assertThrows(IOException.class,()->decode(root));
        var array=root.putArray("layers");for(int i=0;i<MAX_GRID_ITEMS+1;i++)array.addObject();assertThrows(IOException.class,()->decode(root));
    }
    @Test void invalidUtf8DuplicateKeysTrailingTokensAndDeepJsonAreRejected()throws Exception {
        assertThrows(IOException.class,()->compositionMessage(new byte[]{(byte)0xc3,0x28}));
        for(var text:List.of("{\"layers\":[],\"columns\":[],\"layers\":[]}","{\"layers\":[],\"columns\":[]} {}","{\"x\":"+"[".repeat(34)+"0"+"]".repeat(34)+"}","[]"))
            assertThrows(IOException.class,()->compositionMessage(bytes(text)));
    }
    @Test void controlsUnpairedSurrogatesAndHugeBodiesAreRejected()throws Exception {
        for(var text:List.of("a\nb","a\u0000b","\ud800","\udc00","x".repeat(1025))) {
            var root=tree();param(root,"name").put("value",text);assertThrows(IOException.class,()->decode(root));
        }
        assertThrows(IOException.class,()->compositionMessage(new byte[MAX_BYTES+1]));
    }
    @Test void validUnicodeSurrogatesAndUnknownExtensionsDoNotCorruptProjection()throws Exception {
        var root=tree();param(root,"name").put("value","Экран 🟢");assertEquals("Экран 🟢",decode(root).fields().get(Field.NAME).value());assertEquals(10,decode(root).fields().size());
    }
    @Test void malformedDisplayHintsDoNotBecomeInventedUnits()throws Exception {
        var root=tree();((ObjectNode)param(root,"master").get("view")).put("multiplier","100");assertThrows(IOException.class,()->decode(root));
        ((ObjectNode)param(root,"master").get("view")).put("multiplier",100).put("display_units","future-units");
        assertEquals("future-units",decode(root).fields().get(Field.MASTER).display().units());
    }
}
