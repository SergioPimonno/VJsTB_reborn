package com.vjstb.ledscheme.devicepixelhue;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Projects the data object described by the pinned vendor-maintained client.
 * NOT an HTTP/envelope decoder: success code, identity, authorization and complete
 * snapshot provenance must be qualified upstream. No network, tokens, or writes. */
public final class PixelhueData {
    public static final String REFERENCE_COMMIT="355dc774e686c6de7f3e5e4437230cbc8291c2c1";
    public static final String INTERFACES_PATH="/unico/v1/interface/list-detail",BACKUPS_PATH="/unico/v1/system/ctrl/source-backup";
    public static final int MAX_BYTES=262_144,MAX_ROWS=512;
    public static final long MAX_INTEGER=(1L<<53)-1;
    public enum Signal { SIGNAL,NO_SIGNAL,DISABLED,OVERLOAD,UNSTABLE,UNKNOWN }
    public enum Selection { PRIMARY,BACKUP,OTHER,AMBIGUOUS,UNKNOWN }
    public record NumberValue(Long value,String reason){}
    public record InterfaceEntry(long interfaceId,String name,NumberValue stateCode,Signal signal,
                                 NumberValue interfaceType,NumberValue connectorType,NumberValue workMode,NumberValue linkCode){}
    public record Interfaces(NumberValue declaredTotal,List<InterfaceEntry> entries) {
        public Interfaces{entries=List.copyOf(entries);}
        public boolean countMatches(){return declaredTotal.value()!=null&&declaredTotal.value()==entries.size();}
    }
    public record SourceRef(NumberValue id,NumberValue type){public boolean complete(){return id.value()!=null&&type.value()!=null;}}
    public record BackupPair(long id,SourceRef primary,SourceRef backup,SourceRef using,Selection selection,String selectionReason){}
    /** A reported selected source does not prove a switch event or enabled
     * automatic backup. Preserve enable/primaryFirst codes independently. */
    public record Backups(NumberValue enableCode,NumberValue primaryFirstCode,List<BackupPair> entries){public Backups{entries=List.copyOf(entries);}}
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(4096).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private PixelhueData(){}
    public static void requireRead(String method,String path,boolean hasBody) {
        if(!"GET".equals(method)||hasBody||(!INTERFACES_PATH.equals(path)&&!BACKUPS_PATH.equals(path)))throw new IllegalArgumentException("pixelhue_read_not_allowed");
    }
    public static Interfaces interfacesData(byte[] dataBytes)throws IOException {
        var root=parse(dataBytes);var list=array(root.get("list"));var ids=new HashSet<Long>();var entries=new ArrayList<InterfaceEntry>();
        for(var item:list) {
            if(!item.isObject())throw invalid("interface_object");long id=requiredId(item.get("interfaceId"));if(!ids.add(id))throw invalid("duplicate_interface_id");
            var state=number(item.get("state"));var connector=item.path("auxiliaryInfo").path("connectorInfo");
            entries.add(new InterfaceEntry(id,text(item.path("general").get("name")),state,signal(state.value()),
                    number(connector.get("interfaceType")),number(connector.get("type")),number(connector.get("workMode")),number(item.path("linkInfo").get("isLink"))));
        }
        var total=number(root.get("totalCount"));if(total.value()!=null&&total.value()<entries.size())throw invalid("total_count_inconsistent");
        return new Interfaces(total,entries);
    }
    public static Backups backupsData(byte[] dataBytes)throws IOException {
        var root=parse(dataBytes);var snapshot=root.get("sourceBackup");if(snapshot==null||!snapshot.isObject())throw invalid("backup_object");
        var list=array(snapshot.get("backup"));var ids=new HashSet<Long>();var entries=new ArrayList<BackupPair>();
        for(var item:list) {
            if(!item.isObject())throw invalid("backup_entry_object");long id=requiredId(item.get("id"));if(!ids.add(id))throw invalid("duplicate_backup_id");
            SourceRef primary=source(item,"primary"),backup=source(item,"backup"),using=source(item,"using");
            Selection selected;String reason;
            if(!primary.complete()||!backup.complete()||!using.complete()){selected=Selection.UNKNOWN;reason="source_pair_incomplete";}
            else {
                boolean p=matches(primary,using),b=matches(backup,using);
                if(p&&b){selected=Selection.AMBIGUOUS;reason="same_primary_and_backup";}
                else if(p){selected=Selection.PRIMARY;reason="reported_primary_match";}
                else if(b){selected=Selection.BACKUP;reason="reported_backup_match";}
                else{selected=Selection.OTHER;reason="selected_source_unmatched";}
            }
            entries.add(new BackupPair(id,primary,backup,using,selected,reason));
        }
        return new Backups(number(snapshot.get("enable")),number(snapshot.get("primaryFirst")),entries);
    }
    public static Signal signal(Long code) {
        if(code==null||code<0||code>12)return Signal.UNKNOWN;
        return switch(code.intValue()){case 0,3,8->Signal.NO_SIGNAL;case 1,2,7->Signal.SIGNAL;case 4->Signal.DISABLED;case 5,6,12->Signal.OVERLOAD;case 9,10,11->Signal.UNSTABLE;default->Signal.UNKNOWN;};
    }
    private static SourceRef source(JsonNode item,String prefix){return new SourceRef(number(item.get(prefix+"SourceId")),number(item.get(prefix+"SourceType")));}
    private static boolean matches(SourceRef first,SourceRef second){return first.id().value().equals(second.id().value())&&first.type().value().equals(second.type().value());}
    private static NumberValue number(JsonNode node) {
        if(node==null||node.isNull())return new NumberValue(null,"value_unavailable");
        if(!node.isIntegralNumber()||!node.canConvertToLong())return new NumberValue(null,"integer_required");
        long value=node.longValue();if(value<0||value>MAX_INTEGER)return new NumberValue(null,"integer_bounds");
        return new NumberValue(value,"observed");
    }
    private static long requiredId(JsonNode node)throws IOException {var id=number(node);if(id.value()==null)throw invalid("row_id");return id.value();}
    private static JsonNode array(JsonNode node)throws IOException {if(node==null||!node.isArray()||node.size()>MAX_ROWS)throw invalid("snapshot_array");return node;}
    private static String text(JsonNode node)throws IOException {
        if(node==null||node.isNull()||!node.isTextual())return null;String text=node.textValue();
        if(text.length()>1024)throw invalid("name_size");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);if(Character.isISOControl(c))throw invalid("name_control");
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw invalid("name_surrogate");}
            else if(Character.isLowSurrogate(c))throw invalid("name_surrogate");
        }
        return text;
    }
    private static JsonNode parse(byte[] bytes)throws IOException {
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw invalid("body_size");String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException failure){throw invalid("utf8");}
        JsonNode node;try{node=JSON.readTree(text);}catch(JsonProcessingException|RuntimeException failure){throw invalid("json");}
        if(node==null||!node.isObject())throw invalid("data_object");return node;
    }
    private static IOException invalid(String reason){return new IOException("pixelhue_"+reason);}
}
