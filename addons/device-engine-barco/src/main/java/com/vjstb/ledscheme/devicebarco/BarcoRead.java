package com.vjstb.ledscheme.devicebarco;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Fixed reads from R5919184 /02. The selected chapter is documentation context,
 * not a claim that a connected model supports that Toolset. No network or SDK. */
public final class BarcoRead {
    public static final int MAX_BYTES=262_144;
    public enum Toolset { NINE,TEN }
    public enum Read {
        FRAME_SETTINGS("getFrameSettings"),POWER_STATUS("powerStatus"),INPUTS("listInputs"),
        OUTPUTS("listOutputs"),SOURCE_BACKUPS("listSourceMainBackup");
        private final String method;Read(String method){this.method=method;}public String method(){return method;}
    }
    public enum FailureLayer { JSON_RPC,VENDOR }
    public static final class RemoteFailure extends IOException {
        private final FailureLayer layer;private final int code;private final String serverMessage;
        private RemoteFailure(FailureLayer layer,int code,String message){super("barco_"+layer.name().toLowerCase(Locale.ROOT)+"_error_"+code);this.layer=layer;this.code=code;serverMessage=message;}
        public FailureLayer layer(){return layer;}public int code(){return code;}public String serverMessage(){return serverMessage;}
    }
    public record Reply(Toolset documentedToolset,Read read,long requestId,Object response){}
    /** Only maps an already extracted code. The manual's pseudo-JSON power
     * example is not enough to invent a per-frame/slot wire schema. */
    public enum PowerState { NOT_PRESENT,NO_AC,NO_DC,OK,UNKNOWN }
    public static PowerState powerState(Long code){
        if(code==null||code<0||code>3)return PowerState.UNKNOWN;
        return switch(code.intValue()){case 0->PowerState.NOT_PRESENT;case 1->PowerState.NO_AC;case 2->PowerState.NO_DC;default->PowerState.OK;};
    }
    public record Text(String value,String reason) {public boolean observed(){return value!=null;}}
    /** A configuration ID, not a physical connector number or stable machine UID. */
    public record IoConfiguration(int configurationId,Map<String,Text> fields){
        public IoConfiguration{fields=Collections.unmodifiableMap(new LinkedHashMap<>(fields));}
    }
    private static final List<String> INPUT_KEYS=List.of("Name","SyncStatus","VideoStatus","Format","Color_Space","Colorimetry","GammaFx","ColorDepth","Capacity");
    private static final List<String> OUTPUT_KEYS=List.of("Name","Format","ColorSampleBit","Color_Space","Colorimetry","GammaFx");
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(24).maxStringLength(4096).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private BarcoRead(){}
    public static byte[] request(Toolset toolset,Read read,long requestId,Integer configurationId) {
        Objects.requireNonNull(toolset);Objects.requireNonNull(read);id(requestId);
        boolean configurable=read==Read.INPUTS||read==Read.OUTPUTS||read==Read.SOURCE_BACKUPS;
        if(!configurable&&configurationId!=null)throw new IllegalArgumentException("barco_unexpected_configuration_id");
        if(configurationId!=null&&(configurationId<0||(read==Read.SOURCE_BACKUPS&&configurationId>99)))throw new IllegalArgumentException("barco_configuration_id");
        String params="{}";
        if(configurable){String key=switch(read){case INPUTS->"inputId";case OUTPUTS->"outputCfgId";default->"inputType";};params="{\""+key+"\":"+(configurationId==null?-1:configurationId)+"}";}
        return ("{\"jsonrpc\":\"2.0\",\"id\":\""+requestId+"\",\"method\":\""+read.method+"\",\"params\":"+params+"}").getBytes(StandardCharsets.UTF_8);
    }
    public static Reply decode(Toolset toolset,Read read,long requestId,byte[] bytes)throws IOException {
        Objects.requireNonNull(toolset);Objects.requireNonNull(read);id(requestId);JsonNode root=parse(bytes);
        if(!root.isObject()||!root.path("jsonrpc").isTextual()||!"2.0".equals(root.path("jsonrpc").textValue()))throw invalid("rpc_envelope");
        var replyId=root.get("id");
        if(replyId==null||!replyId.isTextual()||!Long.toString(requestId).equals(replyId.textValue()))throw invalid("reply_id");
        if(root.has("result")==root.has("error"))throw invalid("result_error_exclusive");
        if(root.has("error")) {
            var error=root.get("error");
            if(!error.isObject()||!error.path("code").isIntegralNumber()||!error.path("code").canConvertToInt()||!error.path("message").isTextual())throw invalid("rpc_error_shape");
            throw new RemoteFailure(FailureLayer.JSON_RPC,error.get("code").intValue(),string(error.get("message").textValue(),1024));
        }
        var result=root.get("result");var success=result.get("success");
        if(!result.isObject()||success==null||!success.isIntegralNumber()||!success.canConvertToInt())throw invalid("vendor_envelope");
        if(success.intValue()!=0)throw new RemoteFailure(FailureLayer.VENDOR,success.intValue(),null);
        if(!result.has("response"))throw invalid("response_missing");
        return new Reply(toolset,read,requestId,freeze(result.get("response"),new int[]{0}));
    }
    /** The caller selected the read; response names cannot authorize operations. */
    public static List<IoConfiguration> ioConfigurations(Reply reply)throws IOException {
        if(reply.read()!=Read.INPUTS&&reply.read()!=Read.OUTPUTS)throw invalid("io_read_required");
        if(!(reply.response() instanceof List<?> rows)||rows.size()>512)throw invalid("io_array");
        var keys=reply.read()==Read.INPUTS?INPUT_KEYS:OUTPUT_KEYS;var result=new ArrayList<IoConfiguration>();var ids=new HashSet<Integer>();
        for(var row:rows) {
            if(!(row instanceof Map<?,?> object)||!(object.get("id") instanceof Long index)||index<0||index>Integer.MAX_VALUE||!ids.add(index.intValue()))throw invalid("io_configuration_id");
            var fields=new LinkedHashMap<String,Text>();
            for(var key:keys){Object raw=object.get(key);fields.put(key,raw instanceof String text?new Text(text,"observed"):new Text(null,raw==null?"value_unavailable":"string_required"));}
            result.add(new IoConfiguration(index.intValue(),fields));
        }
        return List.copyOf(result);
    }
    private static JsonNode parse(byte[] bytes)throws IOException {
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        try{var root=JSON.readTree(text);if(root==null)throw invalid("empty_json");return root;}
        catch(JsonProcessingException|RuntimeException failure){throw invalid("json");}
    }
    private static Object freeze(JsonNode node,int[] count)throws IOException {
        if(++count[0]>8192)throw invalid("node_limit");if(node==null||node.isNull())return null;
        if(node.isBoolean())return node.booleanValue();if(node.isTextual())return string(node.textValue(),4096);
        if(node.isIntegralNumber()){if(!node.canConvertToLong())throw invalid("integer_bounds");return node.longValue();}
        if(node.isNumber()) {
            BigDecimal number;try{number=node.decimalValue();}catch(RuntimeException failure){throw invalid("number_bounds");}
            if(number.precision()>64||Math.abs((long)number.scale())>1024)throw invalid("number_bounds");return number;
        }
        if(node.size()>1024)throw invalid("container_limit");
        if(node.isArray()){var values=new ArrayList<Object>();for(var item:node)values.add(freeze(item,count));return Collections.unmodifiableList(values);}
        if(node.isObject()){var values=new LinkedHashMap<String,Object>();var iterator=node.fields();while(iterator.hasNext()){var field=iterator.next();values.put(string(field.getKey(),256),freeze(field.getValue(),count));}return Collections.unmodifiableMap(values);}
        throw invalid("result_type");
    }
    private static String string(String text,int max)throws IOException {
        if(text.length()>max)throw invalid("string_size");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);if(Character.isISOControl(c))throw invalid("string_control");
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("string_surrogate");}
            else if(Character.isLowSurrogate(c))throw invalid("string_surrogate");
        }
        return text;
    }
    private static void id(long id){if(id<1)throw new IllegalArgumentException("barco_request_id");}
    private static IOException invalid(String reason){return new IOException("barco_"+reason);}
}
