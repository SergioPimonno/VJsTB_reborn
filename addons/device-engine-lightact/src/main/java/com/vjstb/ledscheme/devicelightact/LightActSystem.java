package com.vjstb.ledscheme.devicelightact;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Fixed Public API v1 negotiation/reads. Builds and decodes bytes only.
 * Vendor describe mutation flags are not an authorization source. A hello is
 * client registration, not a pure stateless read, and is never sent here. */
public final class LightActSystem {
    public static final int API_VERSION=1,MAX_BYTES=16_384;
    public enum Operation { HELLO,PING,PERFORMANCE }
    public enum Field {
        FPS("fps","FPS"),FRAME_TIME("frameTimeMs","ms"),
        PROCESS_RAM("ramUsedMb",null),PEAK_PROCESS_RAM("ramPeakMb",null),
        SYSTEM_RAM_TOTAL("systemRamTotalMb",null),SYSTEM_RAM_AVAILABLE("systemRamAvailableMb",null);
        private final String key,unit;
        Field(String key,String unit){this.key=key;this.unit=unit;}
        public String key(){return key;}public String unit(){return unit;}
    }
    public enum Quality { OBSERVED,UNKNOWN }
    public record Reading(BigDecimal value,String unit,Quality quality,String reason){}
    /** sessionId identifies an API session, not a machine. reportedVersion is
     * opaque; parsing this record does not qualify version compatibility. */
    public record Hello(int apiVersion,List<Integer> supportedVersions,String reportedVersion,String sessionId){
        public Hello{supportedVersions=List.copyOf(supportedVersions);}
    }
    public static final class RpcFailure extends IOException {
        private final int code;private final String serverMessage;
        private RpcFailure(int code,String message){super("lightact_rpc_error_"+code);this.code=code;serverMessage=message;}
        public int code(){return code;}public String serverMessage(){return serverMessage;}
    }
    private static final BigDecimal MAX_DOUBLE=new BigDecimal("1.7976931348623157e308");
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).maxStringLength(1024).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private LightActSystem(){}
    public static byte[] request(Operation operation,int id) {
        Objects.requireNonNull(operation);id(id);
        String method=switch(operation){case HELLO->"system.hello";case PING->"system.ping";case PERFORMANCE->"system.performance";};
        String params=operation==Operation.HELLO?",\"params\":{\"apiVersion\":1,\"client\":\"AVE_TB_Device_Engine/0.0.0\"}":"";
        return ("{\"jsonrpc\":\"2.0\",\"id\":"+id+",\"method\":\""+method+"\""+params+"}").getBytes(StandardCharsets.UTF_8);
    }
    public static Hello hello(int expectedId,byte[] bytes)throws IOException {
        var result=result(expectedId,bytes);var version=result.get("apiVersion");
        if(version==null||!version.isIntegralNumber()||!version.canConvertToInt()||version.intValue()!=API_VERSION)throw invalid("api_version");
        var supported=result.get("supportedApiVersions");
        if(supported==null||!supported.isArray()||supported.isEmpty()||supported.size()>16)throw invalid("supported_versions");
        var versions=new ArrayList<Integer>();var seen=new HashSet<Integer>();
        for(var item:supported){if(!item.isIntegralNumber()||!item.canConvertToInt()||item.intValue()<1||!seen.add(item.intValue()))throw invalid("supported_versions");versions.add(item.intValue());}
        if(!seen.contains(API_VERSION))throw invalid("api_version_not_supported");
        return new Hello(API_VERSION,versions,string(result.get("lightactVersion"),64),string(result.get("sessionId"),128));
    }
    /** API liveness only; it proves no playback, frame, output, or sync state. */
    public static void ping(int expectedId,byte[] bytes)throws IOException {result(expectedId,bytes);}
    public static Map<Field,Reading> performance(int expectedId,byte[] bytes)throws IOException {
        var result=result(expectedId,bytes);var fields=new EnumMap<Field,Reading>(Field.class);
        for(var field:Field.values())fields.put(field,read(result.get(field.key),field.unit));
        return Collections.unmodifiableMap(fields);
    }
    private static Reading read(JsonNode node,String unit) {
        if(node==null||node.isNull())return unknown(unit,"value_unavailable");
        if(!node.isNumber())return unknown(unit,"number_required");
        try {
            var value=node.decimalValue();
            if(value.signum()<0||value.precision()>64||Math.abs((long)value.scale())>1024||value.compareTo(MAX_DOUBLE)>0)return unknown(unit,"number_bounds");
            return new Reading(value,unit,Quality.OBSERVED,"observed");
        }catch(RuntimeException invalid){return unknown(unit,"number_bounds");}
    }
    private static Reading unknown(String unit,String reason){return new Reading(null,unit,Quality.UNKNOWN,reason);}
    private static JsonNode result(int expectedId,byte[] bytes)throws IOException {
        id(expectedId);
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        JsonNode root;try{root=JSON.readTree(text);}catch(JsonProcessingException|RuntimeException failure){throw invalid("json");}
        if(root==null||!root.isObject()||!root.path("jsonrpc").isTextual()||!"2.0".equals(root.path("jsonrpc").textValue()))throw invalid("rpc_envelope");
        var replyId=root.get("id");
        if(replyId==null||!replyId.isIntegralNumber()||!replyId.canConvertToInt()||replyId.intValue()!=expectedId)throw invalid("reply_id");
        if(root.has("result")==root.has("error"))throw invalid("result_error_exclusive");
        if(root.has("error")) {
            var error=root.get("error");
            if(!error.isObject()||!error.path("code").isIntegralNumber()||!error.path("code").canConvertToInt())throw invalid("rpc_error_shape");
            throw new RpcFailure(error.get("code").intValue(),string(error.get("message"),512));
        }
        var result=root.get("result");if(!result.isObject())throw invalid("result_object_required");return result;
    }
    private static String string(JsonNode node,int max)throws IOException {
        if(node==null||!node.isTextual())throw invalid("string_required");var text=node.textValue();
        if(text.isBlank()||text.length()>max)throw invalid("string_size");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);if(Character.isISOControl(c))throw invalid("string_control");
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("string_surrogate");}
            else if(Character.isLowSurrogate(c))throw invalid("string_surrogate");
        }
        return text;
    }
    private static void id(int id){if(id<1)throw new IllegalArgumentException("lightact_request_id");}
    private static IOException invalid(String reason){return new IOException("lightact_"+reason);}
}
