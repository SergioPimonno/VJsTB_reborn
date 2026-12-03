package com.vjstb.ledscheme.devicesmode;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;

/** Facts consumed by the vendor-maintained Companion module at the pinned commit.
 * This is not a full vendor schema or a firmware compatibility declaration.
 * No endpoint is contacted. VRAM units are unknown and must never become bytes. */
public final class SmodeStats {
    public static final String PATH="/api/engine/stats";
    public static final String REFERENCE_COMMIT="9b376eb948148001e63942eba631a60ef254e881";
    public static final String REFERENCE_VERSION="1.1.3"; // Companion module, NOT Smode version.
    public static final int MAX_BYTES=16_384;
    public enum Quality { OBSERVED, UNKNOWN }
    public record Reading(BigDecimal value,String unit,Quality quality,String reason){}
    /** A local calculation, not a received statistic; invalid denominator or
     * inconsistent usage/capacity does not yield NaN, infinity, or false normality. */
    public record DerivedPercent(BigDecimal value,String reason){}
    public record Snapshot(Reading fps,Reading vramRaw,Reading vramCapacityRaw,DerivedPercent vramPercent){}
    private static final BigDecimal MAX_DOUBLE=new BigDecimal("1.7976931348623157e308");
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).maxStringLength(1024).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private SmodeStats(){}
    public static void requireRead(String method,String path,boolean hasBody) {
        if(!"GET".equals(method)||!PATH.equals(path)||hasBody)throw new IllegalArgumentException("smode_read_not_allowed");
    }
    public static Snapshot decode(int httpStatus,byte[] bytes)throws IOException {
        if(httpStatus<100||httpStatus>599)throw new IllegalArgumentException("http_status");
        if(httpStatus!=200)throw invalid("http_status_"+httpStatus);
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        JsonNode root;
        try{root=JSON.readTree(text);}catch(JsonProcessingException|RuntimeException failure){throw invalid("json");}
        if(root==null||!root.isObject())throw invalid("stats_object_required");
        var fps=read(root.get("fps"),"FPS");var used=read(root.get("vram"),null);var capacity=read(root.get("vramMax"),null);
        return new Snapshot(fps,used,capacity,percent(used,capacity));
    }
    private static Reading read(JsonNode node,String unit) {
        if(node==null||node.isNull())return unknown(unit,"value_unavailable");
        if(!node.isNumber())return unknown(unit,"number_required");
        try {
            BigDecimal value=node.decimalValue();
            if(value.signum()<0||value.precision()>64||Math.abs((long)value.scale())>1024||value.compareTo(MAX_DOUBLE)>0)return unknown(unit,"number_bounds");
            return new Reading(value,unit,Quality.OBSERVED,"observed");
        }catch(RuntimeException invalid){return unknown(unit,"number_bounds");}
    }
    private static DerivedPercent percent(Reading used,Reading capacity) {
        if(used.value()==null||capacity.value()==null)return new DerivedPercent(null,"inputs_unavailable");
        if(capacity.value().signum()==0)return new DerivedPercent(null,"zero_capacity");
        if(used.value().compareTo(capacity.value())>0)return new DerivedPercent(null,"usage_exceeds_capacity");
        BigDecimal percent=used.value().divide(capacity.value(),MathContext.DECIMAL64).multiply(BigDecimal.valueOf(100));
        if(Math.abs((long)percent.scale())>1024)return new DerivedPercent(null,"derived_number_bounds");
        return new DerivedPercent(percent,"derived_from_raw_values");
    }
    private static Reading unknown(String unit,String reason){return new Reading(null,unit,Quality.UNKNOWN,reason);}
    private static IOException invalid(String reason){return new IOException("smode_"+reason);}
}
