package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.model.*;

/** Explicit engineer-editable fields. No ids, ownership, sync state or arbitrary model JSON. */
final class LibrarySchemas {
    private LibrarySchemas() { }
    static ObjectNode obj() { return ApiJson.object().build(); }
    static ObjectNode field(ObjectNode o, String name, ObjectNode s) { ((ObjectNode)o.get("properties")).set(name,s); return o; }
    static ObjectNode text() { return ApiJson.MAPPER.createObjectNode().put("type","string").put("maxLength",4000); }
    static ObjectNode number(double min, double max) { return ApiJson.MAPPER.createObjectNode().put("type","number").put("minimum",min).put("maximum",max); }
    static ObjectNode integer(int min, int max) { return number(min,max).put("type","integer"); }
    static ObjectNode bool() { return ApiJson.MAPPER.createObjectNode().put("type","boolean"); }
    static ObjectNode nullable(ObjectNode s) { String t=s.path("type").asText(); s.putArray("type").add(t).add("null"); return s; }
    static ObjectNode enumeration(Enum<?>[] values) { ObjectNode s=text(); var a=s.putArray("enum"); for(var v:values)a.add(v.name()); return s; }
    static ObjectNode array(ObjectNode items,int max) { ObjectNode s=ApiJson.MAPPER.createObjectNode().put("type","array").put("maxItems",max); s.set("items",items); return s; }
    static void strings(ObjectNode s,String... names) { for(String n:names)field(s,n,text()); }
    static void nums(ObjectNode s,double min,String... names) { for(String n:names)field(s,n,number(min,1e9)); }
    static void optionalNums(ObjectNode s,double min,String... names) { for(String n:names)field(s,n,nullable(number(min,1e9))); }
    static void ints(ObjectNode s,int min,String... names) { for(String n:names)field(s,n,integer(min,1000000)); }
    static void optionalInts(ObjectNode s,int min,String... names) { for(String n:names)field(s,n,nullable(integer(min,1000000))); }
    static void bools(ObjectNode s,String... names) { for(String n:names)field(s,n,bool()); }
    static ObjectNode part() {
        ObjectNode s=obj(); strings(s,"name"); nums(s,0.001,"widthMm","heightMm","depthMm"); nums(s,-1e9,"xMm","yMm","zMm"); optionalNums(s,0,"weightKg"); return s;
    }
    static ObjectNode physical() {
        ObjectNode s=obj(); field(s,"formFactor",nullable(enumeration(PhysicalSpec.FormFactor.values())));
        field(s,"rackUnits",nullable(integer(1,1000))); field(s,"widthTwelfths",nullable(integer(1,12)));
        optionalNums(s,0.001,"widthMm","heightMm","depthMm");optionalNums(s,0,"weightKg","powerW");field(s,"parts",nullable(array(part(),100)));return s;
    }
    static ObjectNode port() {
        ObjectNode s=obj(); strings(s,"id","connectorType"); field(s,"direction",enumeration(PortDirection.values()));
        ints(s,1,"count");field(s,"phaseCount",integer(1,3));field(s,"breakerAmps",nullable(number(0.001,1e6)));
        field(s,"role",nullable(enumeration(InterfaceRole.values())));field(s,"thru",nullable(bool()));return s;
    }
    static ObjectNode card() {
        ObjectNode s=obj();strings(s,"id","name");field(s,"kind",nullable(enumeration(CardKind.values())));bools(s,"appendToNodeName");field(s,"ports",array(port(),256));return s;
    }
    static ObjectNode fields(String category) {
        ObjectNode s=obj();strings(s,category.equals("cables")?"label":"name");
        switch(category) {
            case "cabinets" -> {
                field(s,"maxConcaveAngleDeg",nullable(number(0,180)));field(s,"maxConvexAngleDeg",nullable(number(0,180)));
                strings(s,"company"); nums(s,0.001,"widthMm","heightMm"); optionalNums(s,0.001,"depthMm");
                ints(s,1,"resolutionWidth","resolutionHeight");nums(s,0,"powerConsumptionW","weightKg");
                field(s,"shape",enumeration(CabinetShape.values()));field(s,"allowedShapes",array(enumeration(CabinetShape.values()),CabinetShape.values().length));
                field(s,"rotationDeg",number(-360,360));field(s,"powerConnectorType",enumeration(PowerConnectorType.values()));
                optionalNums(s,0.001,"customConnectorAmpRating");ints(s,0,"powerConnectorsNeeded","signalConnectorsNeeded");
                bools(s,"visibleInPalette","exportAsStandardCabinet","receiverCardSeparate");
            }
            case "equipment" -> {
                strings(s,"description","company","vendor","customCategoryLabel");field(s,"mode",enumeration(SchemaMode.values()));
                field(s,"category",enumeration(SchemaNodeType.values()));field(s,"seriesId",nullable(text()));
                optionalInts(s,0,"maxInputCards","maxOutputCards");ints(s,0,"portCount","inputPortCount");nums(s,0.001,"portBandwidthMbps");bools(s,"loopPort");
                field(s,"cards",array(card(),256));field(s,"powerConnectors",array(port(),256));field(s,"defaultCardTemplateIds",array(text(),1024));
                field(s,"physical",nullable(physical()));
            }
            case "cables" -> {field(s,"mode",enumeration(SchemaMode.values()));optionalNums(s,0,"fixedLengthM");}
            case "powerConnectors" -> { }
            case "cableLengths" -> { field(s,"mode",nullable(enumeration(SchemaMode.values())));field(s,"availableLengthsM",array(number(0.001,1e6),1000));field(s,"marginPercent",number(0,1000)); }
            case "hoists" -> nums(s,0.001,"wllKg");
            case "trusses" -> {field(s,"availableLengthsM",array(number(0.001,1e6),1000));nums(s,0,"weightKgPerM");}
            case "structureFrames" -> {field(s,"kind",enumeration(StructureFrameType.Kind.values()));optionalNums(s,0.001,"heightMm","widthMm","depthMm");nums(s,0,"weightKg");}
            case "cases" -> {nums(s,0.001,"lengthMm","widthMm","heightMm");nums(s,0,"weightKg","clearanceMm");ints(s,1,"maxStackCount");bools(s,"carriesCabinets");optionalInts(s,1,"cabinetsPerCase");field(s,"physical",nullable(physical()));}
            case "vehicles" -> nums(s,0.001,"cargoLengthMm","cargoWidthMm","cargoHeightMm","payloadKg");
            case "roomEquipment" -> {strings(s,"company","category");field(s,"physical",nullable(physical()));}
            case "roomFurniture" -> {field(s,"kind",enumeration(RoomFurnitureType.Kind.values()));field(s,"role",enumeration(RoomFurnitureType.Role.values()));optionalNums(s,0.001,"widthMm","heightMm","depthMm","diagonalIn");optionalNums(s,0,"weightKg","powerW");field(s,"parts",nullable(array(part(),100)));}
            case "receiverCards" -> {strings(s,"vendor","company","notes");optionalInts(s,1,"moduleOutputs","maxWidthPx","maxHeightPx","maxPixels");optionalNums(s,0,"ribbonLengthMm","powerW","weightKg");field(s,"physical",nullable(physical()));}
            case "powerSupplies" -> {strings(s,"vendor","company","notes","inputVoltage");optionalInts(s,1,"outputs");optionalNums(s,0,"ratedPowerW","cableLengthMm","weightKg");bools(s,"cardOutput");field(s,"physical",nullable(physical()));}
            case "networkDevices" -> {strings(s,"description","company");field(s,"category",enumeration(NetworkDeviceCategory.values()));ints(s,0,"ethernetPortCount","opticalPortCount");field(s,"physical",nullable(physical()));}
            default -> throw new IllegalArgumentException(category);
        }
        return s;
    }
}
