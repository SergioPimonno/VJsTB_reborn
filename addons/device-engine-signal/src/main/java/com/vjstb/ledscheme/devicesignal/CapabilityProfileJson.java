package com.vjstb.ledscheme.devicesignal;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.service.VideoTimingCalc.ColorFormat;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;

/** Versioned data-only interchange. Imported provenance is a claim recorded in
 * the file, never verification or permission to fetch a reference/execute code.
 * One exact scope per file; missing constraints remain missing. */
public final class CapabilityProfileJson {
    public static final String SCHEMA="ave.device-capability-profile";
    public static final int VERSION=1,MAX_BYTES=524_288,MAX_FORMATS=128,MAX_MODES=512,MAX_TOTAL_MODES=2048;
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(2048).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private CapabilityProfileJson(){}
    public static Profile decode(byte[] bytes)throws IOException {
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        try {
            JsonNode root=JSON.readTree(text);object(root,"schema","version","scope","formatsExhaustive","formatEvidence","formats");
            if(!SCHEMA.equals(string(root.get("schema")))||integer(root.get("version"))!=VERSION)throw invalid("schema_version");
            var scope=root.get("scope");object(scope,"manufacturer","model","card","port","firmware");
            var exactScope=new Scope(string(scope.get("manufacturer")),string(scope.get("model")),string(scope.get("card")),string(scope.get("port")),string(scope.get("firmware")));
            var exhaustive=root.get("formatsExhaustive");if(!exhaustive.isBoolean())throw invalid("boolean_required");
            var formatsNode=root.get("formats");array(formatsNode,MAX_FORMATS);var formats=new LinkedHashMap<Format,ModeLimits>();int totalModes=0;
            for(var entry:formatsNode) {
                object(entry,"color","bitsPerComponent","scan","limits");
                var format=new Format(enumeration(ColorFormat.class,entry.get("color")),integer(entry.get("bitsPerComponent")),enumeration(Scan.class,entry.get("scan")));
                var limits=entry.get("limits");object(limits,"ranges","timingPolicy","payloadBudget");
                var rangesNode=limits.get("ranges");if(!rangesNode.isObject())throw invalid("ranges_object");var ranges=new EnumMap<Metric,Range>(Metric.class);
                var rangeFields=rangesNode.fields();while(rangeFields.hasNext()) {
                    var field=rangeFields.next();Metric metric=Metric.valueOf(field.getKey());var range=field.getValue();object(range,"minimum","maximum","evidence");
                    ranges.put(metric,new Range(number(range.get("minimum")),number(range.get("maximum")),evidence(range.get("evidence"))));
                }
                TimingPolicy timingPolicy=null;var policy=limits.get("timingPolicy");
                if(!policy.isNull()) {
                    object(policy,"policy","modes","evidence");var modesNode=policy.get("modes");array(modesNode,MAX_MODES);totalModes+=modesNode.size();if(totalModes>MAX_TOTAL_MODES)throw invalid("total_modes");
                    var modes=new LinkedHashSet<Mode>();for(var m:modesNode) {
                        object(m,"width","height","hTotal","vTotal","pixelClockHz");var mode=new Mode(integer(m.get("width")),integer(m.get("height")),integer(m.get("hTotal")),integer(m.get("vTotal")),number(m.get("pixelClockHz")));
                        if(!modes.add(mode))throw invalid("duplicate_mode");
                    }
                    timingPolicy=new TimingPolicy(enumeration(ModePolicy.class,policy.get("policy")),modes,evidence(policy.get("evidence")));
                }
                PayloadBudget budget=null;var payload=limits.get("payloadBudget");
                if(!payload.isNull()) {object(payload,"bitsPerSecond","model","evidence");budget=new PayloadBudget(number(payload.get("bitsPerSecond")),enumeration(PayloadModel.class,payload.get("model")),evidence(payload.get("evidence")));}
                if(formats.putIfAbsent(format,new ModeLimits(ranges,timingPolicy,budget))!=null)throw invalid("duplicate_format");
            }
            return new Profile(exactScope,formats,exhaustive.booleanValue(),evidence(root.get("formatEvidence")));
        }catch(JsonProcessingException|IllegalArgumentException|NullPointerException failure){throw invalid("invalid_profile");}
    }
    public static byte[] encode(Profile profile)throws IOException {
        Objects.requireNonNull(profile);if(profile.formats().size()>MAX_FORMATS)throw invalid("formats_limit");
        var root=JSON.createObjectNode();root.put("schema",SCHEMA).put("version",VERSION);
        var scope=root.putObject("scope");scope.put("manufacturer",profile.scope().manufacturer()).put("model",profile.scope().model()).put("card",profile.scope().card()).put("port",profile.scope().port()).put("firmware",profile.scope().firmware());
        root.put("formatsExhaustive",profile.formatsExhaustive());root.set("formatEvidence",evidenceNode(profile.formatEvidence()));var formats=root.putArray("formats");
        var entries=new ArrayList<>(profile.formats().entrySet());entries.sort(Comparator.comparing((Map.Entry<Format,ModeLimits> e)->e.getKey().color().name()).thenComparingInt(e->e.getKey().bitsPerComponent()).thenComparing(e->e.getKey().scan().name()));
        int totalModes=0;
        for(var entry:entries) {
            var format=entry.getKey();var value=entry.getValue();var node=formats.addObject();node.put("color",format.color().name()).put("bitsPerComponent",format.bitsPerComponent()).put("scan",format.scan().name());
            var limits=node.putObject("limits");var ranges=limits.putObject("ranges");
            for(var metric:Metric.values())if(value.ranges().containsKey(metric)){var r=value.ranges().get(metric);var range=ranges.putObject(metric.name());range.put("minimum",r.minimum()).put("maximum",r.maximum());range.set("evidence",evidenceNode(r.evidence()));}
            var p=value.timingPolicy();if(p==null)limits.putNull("timingPolicy");else {
                totalModes+=p.modes().size();if(p.modes().size()>MAX_MODES||totalModes>MAX_TOTAL_MODES)throw invalid("modes_limit");
                var policy=limits.putObject("timingPolicy");policy.put("policy",p.policy().name()).set("evidence",evidenceNode(p.evidence()));var modes=policy.putArray("modes");
                var sorted=new ArrayList<>(p.modes());sorted.sort(Comparator.comparingInt(Mode::width).thenComparingInt(Mode::height).thenComparingInt(Mode::hTotal).thenComparingInt(Mode::vTotal).thenComparingDouble(Mode::pixelClockHz));
                for(var mode:sorted)modes.addObject().put("width",mode.width()).put("height",mode.height()).put("hTotal",mode.hTotal()).put("vTotal",mode.vTotal()).put("pixelClockHz",mode.pixelClockHz());
            }
            var b=value.payloadBudget();if(b==null)limits.putNull("payloadBudget");else {var budget=limits.putObject("payloadBudget");budget.put("bitsPerSecond",b.bitsPerSecond()).put("model",b.model().name()).set("evidence",evidenceNode(b.evidence()));}
        }
        byte[] bytes=JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
        if(!profile.equals(decode(bytes)))throw invalid("lossy_export");return bytes;
    }
    private static ObjectNode evidenceNode(Evidence e){var node=JSON.createObjectNode();node.put("reference",e.reference()).put("revision",e.revision()).put("provenance",e.provenance().name());return node;}
    private static Evidence evidence(JsonNode node)throws IOException {object(node,"reference","revision","provenance");return new Evidence(string(node.get("reference")),string(node.get("revision")),enumeration(Provenance.class,node.get("provenance")));}
    private static void object(JsonNode node,String... keys)throws IOException {
        if(node==null||!node.isObject()||node.size()!=keys.length)throw invalid("object_keys");
        for(var key:keys)if(!node.has(key))throw invalid("object_keys");
    }
    private static void array(JsonNode node,int max)throws IOException {if(node==null||!node.isArray()||node.size()>max)throw invalid("array_limit");}
    private static int integer(JsonNode node)throws IOException {if(node==null||!node.isIntegralNumber()||!node.canConvertToInt())throw invalid("integer_required");return node.intValue();}
    private static double number(JsonNode node)throws IOException {
        if(node==null||!node.isNumber())throw invalid("number_required");BigDecimal decimal=node.decimalValue();
        if(decimal.precision()>64||Math.abs((long)decimal.scale())>1024)throw invalid("number_bounds");double value=decimal.doubleValue();
        // Do not quietly round an imported limit or underflow a nonzero value.
        if(!Double.isFinite(value)||BigDecimal.valueOf(value).compareTo(decimal)!=0)throw invalid("number_precision");return value;
    }
    private static <T extends Enum<T>> T enumeration(Class<T> type,JsonNode node)throws IOException{return Enum.valueOf(type,string(node));}
    private static String string(JsonNode node)throws IOException {
        if(node==null||!node.isTextual())throw invalid("string_required");String text=node.textValue();if(text.isBlank()||text.length()>2048)throw invalid("string_size");
        for(int i=0;i<text.length();i++){char c=text.charAt(i);if(Character.isISOControl(c))throw invalid("string_control");if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("string_surrogate");}else if(Character.isLowSurrogate(c))throw invalid("string_surrogate");}
        return text;
    }
    private static IOException invalid(String reason){return new IOException("signal_profile_"+reason);}
}
