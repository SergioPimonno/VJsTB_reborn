package com.vjstb.ledscheme.deviceengine.spi;

import java.util.Map;
import java.util.Objects;

/** Optional extension of device-adapter-v1. Configure validates explicit local
 * settings only: no token reads, connection, discovery, native code or workers. */
public interface ConfiguredAdapterProvider extends DeviceAdapterFactory {
    Binding configure(Map<String,String> settings);
    record Binding(String deviceId,String endpointKey,String credentialProfileId,DeviceAdapterFactory factory) {
        public Binding { Objects.requireNonNull(factory); }
    }
}
