package com.vjstb.ledscheme.devicepixera;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.stream.Collectors;

/** Fixed reads from PIXERA 26.2 R1 documentation. pollMonitoring consumes this
 * connection's pending events: it needs one owner and a fresh baseline on reconnect.
 * No generic method name, resets, setters, playback, or schema-driven invocation. */
public final class PixeraRpc {
    public static final long MAX_HANDLE=(1L<<53)-1;
    public static final String DOCUMENTED_VERSION="26.2 R1"; // A source version, not an observed device identity.
    public enum Read {
        API_REVISION("Pixera.Utility.getApiRevision"),LIVE_SYSTEMS("Pixera.LiveSystems.getLiveSystems"),
        STRUCTURE("Pixera.LiveSystems.LiveSystem.getStructureJson"),
        PERFORMANCE("Pixera.LiveSystems.LiveSystem.getPerformanceMonitoringValuesJsonEx"),
        MONITORING("Pixera.Utility.pollMonitoring");
        private final String method;Read(String method){this.method=method;}public String method(){return method;}
    }
    public enum Filter {
        SYSTEM("system"),OUTPUTS("outputs"),OUTPUTS_INDIVIDUAL("outputsIndividual"),OUTPUTS_TOTAL("outputsTotal"),UNREAL("unreal");
        private final String wire;Filter(String wire){this.wire=wire;}
    }
    public record RpcError(int code,String message,Object data){}
    public record Reply(long id,Object result,RpcError error){public boolean success(){return error==null;}}
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(24).maxStringLength(131072).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private PixeraRpc(){}
    public static byte[] request(Read read,long id,Long handle,Set<Filter> filters) {
        Objects.requireNonNull(read);Objects.requireNonNull(filters);id(id);
        boolean needsHandle=read==Read.STRUCTURE||read==Read.PERFORMANCE;
        if(needsHandle!=(handle!=null))throw new IllegalArgumentException("pixera_handle_argument");
        if(handle!=null)handle(handle);
        if(read==Read.PERFORMANCE?filters.isEmpty():!filters.isEmpty())throw new IllegalArgumentException("pixera_filter_argument");
        String params="";
        if(needsHandle) {
            String filter=read==Read.PERFORMANCE?",\"filter\":\""+filters.stream().sorted().map(f->f.wire).collect(Collectors.joining(","))+"\"":"";
            params=",\"params\":{\"handle\":"+handle+filter+"}";
        }
        return ("{\"jsonrpc\":\"2.0\",\"id\":"+id+",\"method\":\""+read.method()+"\""+params+"}").getBytes(StandardCharsets.UTF_8);
    }
    public static Reply decode(long expectedId,byte[] bytes)throws IOException {
        id(expectedId);JsonNode root=parse(bytes);
        if(!root.isObject()||!root.path("jsonrpc").isTextual()||!"2.0".equals(root.path("jsonrpc").textValue()))throw invalid("rpc_envelope");
        JsonNode responseId=root.get("id");
        if(responseId==null||!responseId.isIntegralNumber()||!responseId.canConvertToLong()||responseId.longValue()!=expectedId)throw invalid("reply_id");
        if(root.has("result")==root.has("error"))throw invalid("result_error_exclusive");
        if(root.has("error")) {
            var error=root.get("error");if(!error.isObject()||!error.path("code").isIntegralNumber()||!error.path("code").canConvertToInt()||!error.path("message").isTextual())throw invalid("rpc_error_shape");
            String message=string(error.get("message"),1024);
            return new Reply(expectedId,null,new RpcError(error.get("code").intValue(),message,freeze(error.get("data"),new int[]{0})));
        }
        return new Reply(expectedId,freeze(root.get("result"),new int[]{0}),null);
    }
    /** Performance/structure results are JSON strings; monitoring is already JSON.
     * Only the caller's known command may select this second decode. Never evaluate. */
    public static Map<String,Object> jsonObjectResult(Reply reply)throws IOException {
        if(!reply.success()||!(reply.result() instanceof String text))throw invalid("string_result_required");
        JsonNode node=parse(text.getBytes(StandardCharsets.UTF_8));if(!node.isObject())throw invalid("nested_object_required");
        @SuppressWarnings("unchecked") var result=(Map<String,Object>)freeze(node,new int[]{0});return result;
    }
    public static List<Long> liveSystemHandles(Reply reply)throws IOException {
        if(!reply.success()||!(reply.result() instanceof List<?> values)||values.size()>256)throw invalid("handle_array");
        var result=new ArrayList<Long>();var seen=new HashSet<Long>();
        for(var value:values) {
            if(!(value instanceof Long number)||number<0||number>MAX_HANDLE||!seen.add(number))throw invalid("handle_value");result.add(number);
        }
        return List.copyOf(result); // Membership does not prove isConnected.
    }
    private static Object freeze(JsonNode node,int[] count)throws IOException {
        if(++count[0]>8192)throw invalid("result_node_limit");if(node==null||node.isNull())return null;
        if(node.isBoolean())return node.booleanValue();if(node.isTextual())return string(node,131072);
        if(node.isIntegralNumber()) {if(!node.canConvertToLong())throw invalid("integer_bounds");return node.longValue();}
        if(node.isNumber()) {
            BigDecimal number;try{number=node.decimalValue();}catch(RuntimeException failure){throw invalid("number_bounds");}
            if(number.precision()>64||Math.abs((long)number.scale())>1024)throw invalid("number_bounds");return number;
        }
        if(node.size()>1024)throw invalid("container_limit");
        if(node.isArray()) {var values=new ArrayList<Object>();for(var item:node)values.add(freeze(item,count));return Collections.unmodifiableList(values);}
        if(node.isObject()) {
            var values=new LinkedHashMap<String,Object>();var iterator=node.fields();
            while(iterator.hasNext()){var field=iterator.next();values.put(validString(field.getKey(),256),freeze(field.getValue(),count));}
            return Collections.unmodifiableMap(values);
        }
        throw invalid("result_type");
    }
    private static String string(JsonNode node,int max)throws IOException {
        return validString(node.textValue(),max);
    }
    private static String validString(String text,int max)throws IOException {
        if(text.length()>max)throw invalid("string_size");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("string_surrogate");}
            else if(Character.isLowSurrogate(c))throw invalid("string_surrogate");
        }
        return text;
    }
    private static JsonNode parse(byte[] bytes)throws IOException {
        if(bytes==null||bytes.length==0||bytes.length>PxrFrames.MAX_PAYLOAD)throw invalid("body_size");String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        try {var root=JSON.readTree(text);if(root==null)throw invalid("empty_json");return root;}
        catch(JsonProcessingException|RuntimeException failure){throw invalid("json");}
    }
    private static void id(long id){if(id<1||id>MAX_HANDLE)throw new IllegalArgumentException("pixera_request_id");}
    private static void handle(long handle){if(handle<0||handle>MAX_HANDLE)throw new IllegalArgumentException("pixera_handle_bounds");}
    private static IOException invalid(String reason){return new IOException("pixera_"+reason);}
}
