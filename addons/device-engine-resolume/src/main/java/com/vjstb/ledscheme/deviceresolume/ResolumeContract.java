package com.vjstb.ledscheme.deviceresolume;

import java.util.*;

/** Fixed read surface; parameter IDs must come from the current composition,
 * never from grid position. This class opens no connection and writes no setting. */
public final class ResolumeContract {
    public static final String SCHEMA_URL="https://resolume.com/docs/restapi/swagger.yaml";
    public static final String SCHEMA_VERSION="0.0.1"; // OpenAPI info.version, NOT the application version.
    public static final String SCHEMA_SHA256="101477c0b54f61451732e7a4f7174b2f1314a81fbbd3f847c66621bff211b64a";
    public static final String BASE="/api/v1",PRODUCT=BASE+"/product",COMPOSITION=BASE+"/composition";
    public enum Field {
        NAME("/name","ParamString",null), HIGH_DETAIL("/highdetail","ParamBoolean",null),
        BYPASSED("/bypassed","ParamBoolean",null), MASTER("/master","ParamRange",null),
        SPEED("/speed","ParamRange",null), TARGET_FPS("/framerate","ParamRange","FPS"),
        WIDTH("/video/width","ParamRange","px"), HEIGHT("/video/height","ParamRange","px"),
        OPACITY("/video/opacity","ParamRange",null), TEMPO("/tempocontroller/tempo","ParamRange","BPM");
        private final String pointer,valueType,unit;
        Field(String pointer,String valueType,String unit){this.pointer=pointer;this.valueType=valueType;this.unit=unit;}
        public String pointer(){return pointer;}
        public String valueType(){return valueType;}
        public String unit(){return unit;}
    }
    public enum ReadAction { GET, SUBSCRIBE, UNSUBSCRIBE }
    private ResolumeContract(){}
    public static String parameterPath(long id){if(id<0)throw new IllegalArgumentException("parameter_id");return "/parameter/by-id/"+id;}
    public static String command(ReadAction action,long id){return "{\"action\":\""+Objects.requireNonNull(action).name().toLowerCase(Locale.ROOT)+"\",\"parameter\":\""+parameterPath(id)+"\"}";}
    public static void requireRead(String method,String path,boolean hasBody) {
        if(!"GET".equals(method)||hasBody||path==null)throw new IllegalArgumentException("read_not_allowed");
        if(path.equals(PRODUCT)||path.equals(COMPOSITION))return;
        String prefix=BASE+"/parameter/by-id/";
        if(path.startsWith(prefix))try {
            long id=Long.parseLong(path.substring(prefix.length()));
            if(path.equals(BASE+parameterPath(id)))return;
        } catch(IllegalArgumentException invalid) { /* Exact canonical ID only. */ }
        throw new IllegalArgumentException("read_not_allowed");
    }
}
