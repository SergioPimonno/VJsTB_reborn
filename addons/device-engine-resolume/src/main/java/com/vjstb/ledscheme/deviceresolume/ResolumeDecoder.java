package com.vjstb.ledscheme.deviceresolume;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;

/** Pure, bounded projection of product/composition/flat parameter replies.
 * Target frame rate and composition size are configuration, not measured output
 * performance. No uptime, GPU, genlock, backup or machine identity is inferred. */
public final class ResolumeDecoder {
    public static final int MAX_BYTES=1_048_576,MAX_GRID_ITEMS=1024;
    public enum Quality { OBSERVED, UNKNOWN }
    public record Product(String name,long major,long minor,long micro,long revision) {
        public String version(){return major+"."+minor+"."+micro+"+"+revision;}
    }
    /** Display hints are preserved; the raw value is never multiplied in storage. */
    public record Display(String suffix,String units,BigDecimal multiplier){}
    public record Reading(Long parameterId,Object value,Quality quality,String reason,Display display){}
    public record Composition(Map<Field,Reading> fields){public Composition{fields=Map.copyOf(fields);}}
    public record ParameterEvent(String type,long id,String path,Reading reading){}
    private static final Set<String> EVENTS=Set.of("parameter_get","parameter_subscribed","parameter_update","parameter_unsubscribed");
    private static final BigDecimal MAX_DOUBLE=new BigDecimal("1.7976931348623157e308");
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32).maxStringLength(4096).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private ResolumeDecoder(){}

    public static Product product(int httpStatus,byte[] bytes)throws IOException {
        status(httpStatus);var root=parse(bytes);String name=text(root.get("name"),128);
        if(!Set.of("Arena","Avenue").contains(name))throw invalid("product_not_supported");
        return new Product(name,integer(root.get("major")),integer(root.get("minor")),integer(root.get("micro")),integer(root.get("revision")));
    }
    public static Composition composition(int httpStatus,byte[] bytes)throws IOException {status(httpStatus);return composition(parse(bytes));}
    public static Reading parameter(int httpStatus,Field field,long expectedId,byte[] bytes)throws IOException {
        status(httpStatus);Objects.requireNonNull(field);parameterPath(expectedId);
        var result=reading(field,parse(bytes));if(!Objects.equals(expectedId,result.parameterId()))throw invalid("parameter_binding_changed");return result;
    }
    /** Resolume sends the complete composition directly, not a composition_update envelope. */
    public static Composition compositionMessage(byte[] bytes)throws IOException{return composition(parse(bytes));}
    static Composition composition(JsonNode root)throws IOException {
        if(root.has("type"))throw invalid("composition_envelope");
        grid(root.get("layers"));grid(root.get("columns"));
        var result=new EnumMap<Field,Reading>(Field.class);var ids=new HashSet<Long>();
        for(var field:Field.values()) {
            var reading=reading(field,root.at(field.pointer()));
            if(reading.parameterId()!=null&&!ids.add(reading.parameterId()))throw invalid("duplicate_parameter_id");
            result.put(field,reading);
        }
        return new Composition(result);
    }
    /** The caller supplies the field and the current bound ID. IDs/path must both
     * agree; an update cannot silently retarget a different metric after reorder. */
    public static ParameterEvent parameterMessage(Field field,long expectedId,byte[] bytes)throws IOException {
        return parameterMessage(field,expectedId,parse(bytes));
    }
    static ParameterEvent parameterMessage(Field field,long expectedId,JsonNode root)throws IOException {
        Objects.requireNonNull(field);String expectedPath=parameterPath(expectedId);
        String type=text(root.get("type"),64);if(!EVENTS.contains(type))throw invalid("parameter_event_not_supported");
        long id=integer(root.get("id"));String path=text(root.get("path"),128);
        if(id!=expectedId||!expectedPath.equals(path))throw invalid("parameter_binding_changed");
        // Unsubscribe acknowledgement does not assert a fresh sensor reading.
        Reading reading=type.equals("parameter_unsubscribed")?unknown(id,"unsubscribed",null):reading(field,root);
        return new ParameterEvent(type,id,path,reading);
    }
    private static Reading reading(Field field,JsonNode node)throws IOException {
        if(node==null||node.isNull()||node.isMissingNode())return unknown(null,"parameter_unavailable",null);
        if(!node.isObject())throw invalid("parameter_shape");
        long id=integer(node.get("id"));Display display=display(node.get("view"));
        if(!field.valueType().equals(optionalText(node.get("valuetype"),64)))return unknown(id,"valuetype_mismatch",display);
        var value=node.get("value");if(value==null||value.isNull())return unknown(id,"value_unavailable",display);
        Object raw;
        if(field.valueType().equals("ParamBoolean")) {
            if(!value.isBoolean())return unknown(id,"value_type",display);raw=value.booleanValue();
        } else if(field.valueType().equals("ParamString")) {
            if(!value.isTextual())return unknown(id,"value_type",display);raw=text(value,1024);
        } else {
            BigDecimal number=number(value);if(number==null)return unknown(id,"value_number",display);
            if(node.has("min")||node.has("max")) {
                BigDecimal min=number(node.get("min")),max=number(node.get("max"));
                if(min==null||max==null||min.compareTo(max)>0)return unknown(id,"range_bounds",display);
                if(number.compareTo(min)<0||number.compareTo(max)>0)return unknown(id,"out_of_range",display);
            }
            raw=number;
        }
        return new Reading(id,raw,Quality.OBSERVED,"observed",display);
    }
    private static Reading unknown(Long id,String reason,Display display){return new Reading(id,null,Quality.UNKNOWN,reason,display);}
    private static Display display(JsonNode node)throws IOException {
        if(node==null||node.isNull())return null;if(!node.isObject())throw invalid("display_shape");
        String suffix=optionalText(node.get("suffix"),64),units=optionalText(node.get("display_units"),64);
        BigDecimal multiplier=number(node.get("multiplier"));
        if(node.hasNonNull("multiplier")&&multiplier==null)throw invalid("display_multiplier");
        return new Display(suffix,units,multiplier);
    }
    private static void grid(JsonNode node)throws IOException {
        if(node==null||!node.isArray()||node.size()>MAX_GRID_ITEMS)throw invalid("composition_grid");
        for(var item:node)if(!item.isObject())throw invalid("composition_grid_item");
    }
    private static long integer(JsonNode node)throws IOException {
        if(node==null||!node.isIntegralNumber()||!node.canConvertToLong()||node.longValue()<0)throw invalid("nonnegative_int64_required");
        return node.longValue();
    }
    private static BigDecimal number(JsonNode node) {
        if(node==null||!node.isNumber())return null;
        try {var value=node.decimalValue();return value.precision()<=64&&Math.abs((long)value.scale())<=1024&&value.abs().compareTo(MAX_DOUBLE)<=0?value:null;}
        catch(RuntimeException invalid){return null;}
    }
    private static String optionalText(JsonNode node,int max)throws IOException{return node==null||node.isNull()?null:text(node,max);}
    private static String text(JsonNode node,int max)throws IOException {
        if(node==null||!node.isTextual())throw invalid("string_required");String text=node.textValue();
        if(text.codePointCount(0,text.length())>max)throw invalid("string_size");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);if(Character.isISOControl(c))throw invalid("string_control");
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("string_surrogate");}
            else if(Character.isLowSurrogate(c))throw invalid("string_surrogate");
        }
        return text;
    }
    static JsonNode parse(byte[] bytes)throws IOException {
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("invalid_utf8");}
        JsonNode node;
        try{node=JSON.readTree(text);}catch(JsonProcessingException|RuntimeException failure){throw invalid("invalid_json");}
        if(node==null||!node.isObject())throw invalid("root_object_required");return node;
    }
    private static void status(int status)throws IOException {
        if(status<100||status>599)throw new IllegalArgumentException("http_status");if(status!=200)throw invalid("http_status_"+status);
    }
    private static IOException invalid(String reason){return new IOException("resolume_"+reason);}
}
