package com.vjstb.ledscheme.deviceengine;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.deviceengine.spi.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;

/** Explicit private file, immutable until Engine restart. Never accepts endpoints
 * through the public monitoring service, and never derives them from a diagram. */
final class ConfiguredTargets implements AutoCloseable {
    record Target(String id,String label,DeviceRegistry.Target target,DeviceAdapterFactory factory) {
        Map<String,Object> publicView(){return Map.of("id",id,"label",label,"deviceId",target.deviceId(),"adapterId",factory.id(),"sourceKind",factory.sourceKind());}
    }
    private final Map<String,Target> targets=new LinkedHashMap<>();
    private final List<URLClassLoader> loaders=new ArrayList<>();
    private String error;
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(5).maxStringLength(1024).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    ConfiguredTargets(Path file,List<AddonHost.PackageResource> resources){
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return;
        try{
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>65536)throw new IOException();
            byte[] bytes;try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=stream.readNBytes(65537);}if(bytes.length>65536)throw new IOException();
            var root=JSON.readTree(bytes);keys(root,Set.of("schemaVersion","targets"));
            if(!root.path("schemaVersion").isIntegralNumber()||!root.path("schemaVersion").canConvertToInt()||root.path("schemaVersion").intValue()!=1)throw new IOException();
            var entries=root.path("targets");if(!entries.isArray()||entries.size()>64)throw new IOException();
            var providers=new HashMap<String,ConfiguredAdapterProvider>();var ids=new HashSet<String>();
            var devices=new HashSet<String>();var endpoints=new HashSet<String>();
            for(var entry:entries){
                keys(entry,Set.of("id","label","adapterId","settings"));String id=text(entry,"id",128),label=text(entry,"label",128),adapter=text(entry,"adapterId",64);
                if(!id.matches("[a-zA-Z0-9_-]+:[a-zA-Z0-9_-]+")||id.startsWith("fixture:")||!ids.add(id)||!adapter.matches("[a-z][a-z0-9_-]*"))throw new IOException();
                var input=entry.get("settings");if(!input.isObject()||input.size()>16)throw new IOException();var settings=new LinkedHashMap<String,String>();
                for(var fields=input.fields();fields.hasNext();){var f=fields.next();if(!f.getKey().matches("[A-Za-z][A-Za-z0-9]{0,63}"))throw new IOException();settings.put(f.getKey(),text(input,f.getKey(),1024));}
                var resource=resources.stream().filter(r->r.id().equals(adapter)&&r.kind().equals("adapter")).findFirst();
                if(resource.isEmpty())continue; // An absent/disabled module contributes no targets or code.
                var provider=providers.get(adapter);
                if(provider==null){provider=load(resource.get());providers.put(adapter,provider);}
                var binding=provider.configure(Map.copyOf(settings));var factory=binding.factory();
                var target=new DeviceRegistry.Target(binding.deviceId(),binding.endpointKey(),binding.credentialProfileId());
                if(!factory.id().equals(adapter)||!Set.of("device","simulation").contains(factory.sourceKind())||!devices.add(target.deviceId())||!endpoints.add(target.endpointKey()))throw new IOException();
                targets.put(id,new Target(id,label,target,factory));
            }
        }catch(Exception|LinkageError|ServiceConfigurationError failure){error="invalid_monitoring_configuration";targets.clear();close();}
    }
    private ConfiguredAdapterProvider load(AddonHost.PackageResource resource)throws Exception{
        var urls=new ArrayList<URL>();for(var path:resource.classpath())urls.add(path.toUri().toURL());
        var loader=new URLClassLoader(urls.toArray(URL[]::new),DeviceAdapterFactory.class.getClassLoader());loaders.add(loader);
        var providers=ServiceLoader.load(DeviceAdapterFactory.class,loader).stream().toList();
        if(providers.size()!=1)throw new IOException();var provider=providers.getFirst();
        if(provider.type().getClassLoader()!=loader||!provider.type().getName().equals(resource.entryClass()))throw new IOException();
        if(!(provider.get() instanceof ConfiguredAdapterProvider configured)||!configured.id().equals(resource.id()))throw new IOException();return configured;
    }
    List<Map<String,Object>> publicViews(){return targets.values().stream().map(Target::publicView).toList();}
    String error(){return error;}
    DeviceRegistry.Lease acquire(String id,DeviceRegistry registry){var target=targets.get(id);if(target==null)throw new IllegalArgumentException("Unknown monitoring target");return registry.acquire(target.target(),target.factory());}
    @Override public void close(){for(var loader:loaders)try{loader.close();}catch(IOException ignored){}loaders.clear();}
    private static void keys(JsonNode node,Set<String> keys)throws IOException{if(node==null||!node.isObject()||node.size()!=keys.size())throw new IOException();for(var i=node.fieldNames();i.hasNext();)if(!keys.contains(i.next()))throw new IOException();}
    private static String text(JsonNode node,String key,int limit)throws IOException{var v=node.get(key);if(v==null||!v.isTextual()||v.textValue().isBlank()||v.textValue().length()>limit||v.textValue().chars().anyMatch(Character::isISOControl))throw new IOException();return v.textValue();}
}
