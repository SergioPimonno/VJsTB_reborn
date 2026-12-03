package com.vjstb.ledscheme.devicesignal;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.ColorFormat;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import static org.junit.jupiter.api.Assertions.*;

class CapabilityProfileJsonTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Evidence E=new Evidence("fixture://profile/one","1",Provenance.SYNTHETIC);
    private static final Scope S=new Scope("Fixture","Processor","Card-A","input/HDMI-1","fixture-1");
    private static final Format F=new Format(ColorFormat.RGB_444,8,Scan.PROGRESSIVE);
    private static Profile partial(){return new Profile(S,Map.of(F,new ModeLimits(Map.of(Metric.WIDTH,new Range(1,1920,E)),null,null)),false,E);}
    private static ObjectNode tree()throws Exception{return (ObjectNode)JSON.readTree(CapabilityProfileJson.encode(partial()));}
    private static Profile decode(JsonNode tree)throws IOException{return CapabilityProfileJson.decode(JSON.writeValueAsBytes(tree));}
    private static ObjectNode limits(ObjectNode root){return (ObjectNode)root.path("formats").get(0).get("limits");}
    private static Signal signal(int width){return new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,new VideoTimingCalc.Input(width,1080,59.94,false,false,false,280,45)),F);}
    @Test void partialProfileRoundTripKeepsUnknownConstraintsAndExactEvidence()throws Exception {
        var restored=CapabilityProfileJson.decode(CapabilityProfileJson.encode(partial()));assertEquals(partial(),restored);
        assertNull(restored.formats().get(F).payloadBudget());assertNull(restored.formats().get(F).timingPolicy());assertEquals(1,restored.formats().get(F).ranges().size());
        assertEquals(Outcome.INSUFFICIENT_DATA,SignalInspector.check(signal(1920),S,restored).outcome());
        assertEquals(Outcome.NOT_SUPPORTED,SignalInspector.check(signal(1921),S,restored).outcome());
    }
    @Test void firmwareScopeDoesNotBecomeWildcardOnImport()throws Exception {
        var restored=decode(tree());var other=new Scope(S.manufacturer(),S.model(),S.card(),S.port(),"fixture-2");
        assertEquals(Outcome.INSUFFICIENT_DATA,SignalInspector.check(signal(1921),other,restored).outcome());
    }
    @Test void coupledFormatsRemainIndependentAndOutputIsDeterministic()throws Exception {
        var yuv=new Format(ColorFormat.YUV_444,10,Scan.PROGRESSIVE);var a=partial().formats().get(F);var b=new ModeLimits(Map.of(Metric.WIDTH,new Range(1,1280,E)),null,null);
        var first=new LinkedHashMap<Format,ModeLimits>();first.put(F,a);first.put(yuv,b);var second=new LinkedHashMap<Format,ModeLimits>();second.put(yuv,b);second.put(F,a);
        var p=new Profile(S,first,true,E);assertArrayEquals(CapabilityProfileJson.encode(p),CapabilityProfileJson.encode(new Profile(S,second,true,E)));assertEquals(p,CapabilityProfileJson.decode(CapabilityProfileJson.encode(p)));
        assertFalse(p.formats().containsKey(new Format(ColorFormat.RGB_444,10,Scan.PROGRESSIVE)));
    }
    @Test void explicitModesAndUnknownPayloadModelSurviveWithoutPrecisionLoss()throws Exception {
        var mode=Mode.of(signal(1920).timing());var limits=new ModeLimits(Map.of(),new TimingPolicy(ModePolicy.LISTED_ONLY,Set.of(mode),E),new PayloadBudget(12e9,PayloadModel.UNKNOWN,E));
        var p=new Profile(S,Map.of(F,limits),false,E);assertEquals(p,CapabilityProfileJson.decode(CapabilityProfileJson.encode(p)));
    }
    @Test void importingOfficialClaimDoesNotUpgradeItToBenchVerification()throws Exception {
        var root=tree();((ObjectNode)root.get("formatEvidence")).put("provenance","OFFICIAL");var p=decode(root);assertEquals(Provenance.OFFICIAL,p.formatEvidence().provenance());assertEquals(Provenance.SYNTHETIC,p.formats().get(F).ranges().get(Metric.WIDTH).evidence().provenance());
    }
    @Test void schemaVersionAndUnknownKeysAreRejectedInsteadOfSilentlyIgnored()throws Exception {
        var root=tree();root.put("version",2);assertThrows(IOException.class,()->decode(root));root.put("version",1);root.put("download","https://invalid.example/profile");assertThrows(IOException.class,()->decode(root));
        var typo=tree();((ObjectNode)limits(typo).get("ranges")).set("WIDHT",limits(typo).path("ranges").get("WIDTH"));assertThrows(IOException.class,()->decode(typo));
    }
    @Test void absentRequiredEvidenceAndScopeMembersNeverAcquireDefaults()throws Exception {
        var missing=tree();((ObjectNode)missing.get("scope")).remove("firmware");assertThrows(IOException.class,()->decode(missing));
        var evidence=tree();((ObjectNode)limits(evidence).path("ranges").get("WIDTH")).remove("evidence");assertThrows(IOException.class,()->decode(evidence));
        var nulls=tree();nulls.putNull("formatEvidence");assertThrows(IOException.class,()->decode(nulls));
    }
    @Test void duplicateFormatsAndModeRowsCannotOverrideEarlierConstraints()throws Exception {
        var root=tree();((ArrayNode)root.get("formats")).add(root.get("formats").get(0).deepCopy());assertThrows(IOException.class,()->decode(root));
        var p=new Profile(S,Map.of(F,new ModeLimits(Map.of(),new TimingPolicy(ModePolicy.LISTED_ONLY,Set.of(Mode.of(signal(1920).timing())),E),null)),false,E);
        var modesRoot=(ObjectNode)JSON.readTree(CapabilityProfileJson.encode(p));var modes=(ArrayNode)limits(modesRoot).path("timingPolicy").get("modes");modes.add(modes.get(0).deepCopy());assertThrows(IOException.class,()->decode(modesRoot));
    }
    @Test void exhaustiveBooleanNumericStringsAndUnknownEnumsAreNotCoerced()throws Exception {
        var bool=tree();bool.put("formatsExhaustive","false");assertThrows(IOException.class,()->decode(bool));
        var bpc=tree();((ObjectNode)bpc.get("formats").get(0)).put("bitsPerComponent","8");assertThrows(IOException.class,()->decode(bpc));
        var color=tree();((ObjectNode)color.get("formats").get(0)).put("color","HDMI");assertThrows(IOException.class,()->decode(color));
    }
    @Test void invalidRangesAreRejectedByExistingModelValidation()throws Exception {
        var root=tree();((ObjectNode)limits(root).path("ranges").get("WIDTH")).put("maximum",0);assertThrows(IOException.class,()->decode(root));
        var negative=tree();((ObjectNode)limits(negative).path("ranges").get("WIDTH")).put("minimum",-1);assertThrows(IOException.class,()->decode(negative));
    }
    @Test void numberOverflowUnderflowAndRoundingCannotChangeAnImportedLimit()throws Exception {
        String text=new String(CapabilityProfileJson.encode(partial()),StandardCharsets.UTF_8);
        for(var number:List.of("1e309","1e-400","1920.00000000000000000001"))assertThrows(IOException.class,()->CapabilityProfileJson.decode(text.replace("1920.0",number).getBytes(StandardCharsets.UTF_8)));
    }
    @Test void continuousPolicyCannotSmuggleAnExactModeTable()throws Exception {
        var p=new Profile(S,Map.of(F,new ModeLimits(Map.of(),new TimingPolicy(ModePolicy.LISTED_ONLY,Set.of(Mode.of(signal(1920).timing())),E),null)),false,E);
        var root=(ObjectNode)JSON.readTree(CapabilityProfileJson.encode(p));((ObjectNode)limits(root).get("timingPolicy")).put("policy","CONTINUOUS_WITHIN_LIMITS");assertThrows(IOException.class,()->decode(root));
    }
    @Test void controlsAndUnpairedSurrogatesCannotEnterScopeOrEvidence()throws Exception {
        for(var value:List.of("bad\nname","\uD800","\uDC00","x".repeat(2049))) {
            var root=tree();((ObjectNode)root.get("scope")).put("model",value);assertThrows(IOException.class,()->decode(root));
        }
    }
    @Test void maliciousClassMetadataAndExternalRefsNeverTriggerObjectCreationOrFetch()throws Exception {
        var root=tree();root.put("@class","java.lang.ProcessBuilder");assertThrows(IOException.class,()->decode(root));
        var reference=tree();((ObjectNode)reference.get("formatEvidence")).put("reference","https://127.0.0.1:1/unreachable");assertEquals("https://127.0.0.1:1/unreachable",decode(reference).formatEvidence().reference());
    }
    @Test void malformedUtf8DuplicateTrailingAndOversizeAreRejected()throws Exception {
        assertThrows(IOException.class,()->CapabilityProfileJson.decode(new byte[]{(byte)0xc3,0x28}));assertThrows(IOException.class,()->CapabilityProfileJson.decode(new byte[CapabilityProfileJson.MAX_BYTES+1]));
        String text=new String(CapabilityProfileJson.encode(partial()),StandardCharsets.UTF_8);assertThrows(IOException.class,()->CapabilityProfileJson.decode((text+" {}").getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class,()->CapabilityProfileJson.decode(text.replace("\"version\" : 1","\"version\" : 1, \"version\" : 1").getBytes(StandardCharsets.UTF_8)));
    }
    @Test void tooManyFormatsAndPerFormatModesAreRejectedBeforeConversion()throws Exception {
        var formats=tree();var entries=(ArrayNode)formats.get("formats");while(entries.size()<=CapabilityProfileJson.MAX_FORMATS)entries.addNull();assertThrows(IOException.class,()->decode(formats));
        var modesRoot=tree();var policy=limits(modesRoot).putObject("timingPolicy");policy.put("policy","LISTED_ONLY");policy.set("evidence",modesRoot.get("formatEvidence").deepCopy());var modes=policy.putArray("modes");for(int i=0;i<=CapabilityProfileJson.MAX_MODES;i++)modes.addNull();assertThrows(IOException.class,()->decode(modesRoot));
    }
}
