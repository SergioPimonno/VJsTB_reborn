package com.vjstb.ledscheme.devicemanager;

import java.util.*;

/** Same Engine field quality and port descriptors as Monitor; no host or Monitor JAR dependency. */
final class NetworkState {
    record Summary(String coverage,boolean linkDown,boolean backupActive){
        String label(){return coverage+(linkDown?" · Нет связи на порту":"")+(backupActive?" · Работает резерв":"");}
    }
    static Summary summarize(ManagerData.Device device,long elapsed){
        if(device==null)return new Summary("Нет данных",false,false);
        int current=0;boolean stale=false;
        for(var value:device.fields().values())if(value instanceof Map<?,?> raw){
            if(current(raw,device,elapsed))current++;
            else if(Set.of("observed","stale").contains(Objects.toString(raw.get("quality"),"")))stale=true;
        }
        String coverage=current>0?(current==device.fields().size()?"Актуальны":"Частичные данные"):stale?"Устарели":"Нет данных";
        return new Summary(coverage,fact(device,"link",false,elapsed)||fact(device,"link","down",elapsed),fact(device,"backupActive",true,elapsed));
    }
    private static boolean current(Map<?,?> raw,ManagerData.Device device,long elapsed){
        return device.connection().equals("connected")&&Objects.equals(raw.get("quality"),"observed")&&raw.get("value")!=null&&
                raw.get("ageMs") instanceof Number age&&raw.get("ttlMs") instanceof Number ttl&&age.longValue()>=0&&ttl.longValue()>=0&&
                elapsed>=0&&age.longValue()<=ttl.longValue()&&elapsed<=ttl.longValue()-age.longValue();
    }
    private static boolean fact(ManagerData.Device device,String semantic,Object value,long elapsed){
        for(var port:device.ports()){
            var id=port.metrics().get(semantic);if(id==null)continue;var raw=device.fields().get(id);
            if(raw instanceof Map<?,?> field&&current(field,device,elapsed)&&Objects.equals(field.get("value"),value))return true;
        }
        return false;
    }
}
