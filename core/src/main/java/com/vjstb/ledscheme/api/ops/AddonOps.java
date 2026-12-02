package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.AddonManager;
import com.vjstb.ledscheme.addon.AddonOperation;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Operations from physically installed JARs share the existing HTTP/MCP registry, scopes and journal.
 * Their own state must not enter the scene undo stack: a snapshot import or draft change is not a scene edit.
 * A broken/conflicting addon is skipped as a group; it cannot shadow a built-in operation or disable the API.
 */
public final class AddonOps {
    private static final TypeReference<Map<String, Object>> PARAMETERS = new TypeReference<>() { };
    // In addon contracts null is evidence (unknown stock/unit/project), not an optional DTO field.
    // Convert the entire response to a tree here so both HTTP and MCP retain nested nulls without
    // changing the model API's existing NON_NULL serialization policy.
    private static final ObjectMapper ADDON_JSON = ApiJson.MAPPER.copy()
            .setSerializationInclusion(JsonInclude.Include.ALWAYS);

    private AddonOps() { }

    public static void register(ApiRegistry registry, List<AddonManager.RegisteredOperation> installed) {
        registerOwned(registry, installed);
    }

    /** Own registrations as a group, so disable/close cannot leave MCP handlers retaining a stopped classloader. */
    public static void bind(ApiRegistry registry, AddonManager manager) {
        List<ApiOperation> owned = new ArrayList<>();
        Runnable refresh = () -> {
            synchronized (registry) {
                for (ApiOperation op : owned) registry.unregister(op.name(), op);
                owned.clear(); owned.addAll(registerOwned(registry, manager.operations()));
            }
        };
        manager.onChange(refresh); refresh.run();
    }

    private static List<ApiOperation> registerOwned(ApiRegistry registry, List<AddonManager.RegisteredOperation> installed) {
        List<ApiOperation> owned = new ArrayList<>();
        Map<String, List<AddonOperation>> groups = new LinkedHashMap<>();
        for (var entry : installed) {
            groups.computeIfAbsent(entry.addonId(), ignored -> new ArrayList<>()).add(entry.operation());
        }
        for (var group : groups.entrySet()) {
            try {
                List<ApiOperation> prepared = new ArrayList<>();
                java.util.Set<String> names = new java.util.HashSet<>();
                for (AddonOperation operation : group.getValue()) {
                    if (registry.contains(operation.name()) || !names.add(operation.name())) {
                        throw new IllegalArgumentException("Operation already registered: " + operation.name());
                    }
                    JsonNode schema = ApiJson.MAPPER.valueToTree(operation.inputSchema());
                    if (!schema.isObject() || !"object".equals(schema.path("type").asText())) {
                        throw new IllegalArgumentException("Object input schema required: " + operation.name());
                    }
                    prepared.add(ApiOperation.op(operation.name(), ApiScope.parse(operation.scope()))
                            .title(operation.title()).description(operation.description()).module(group.getKey())
                            .independentState().params(schema).handler((context, params) -> {
                                AddonInputValidator.validate(schema, params);
                                try {
                                    return ADDON_JSON.valueToTree(
                                            operation.handler().call(ApiJson.MAPPER.convertValue(params, PARAMETERS)));
                                } catch (AddonException error) {
                                    throw new ApiException(status(error.code()), error.code(), error.getMessage(), error.details());
                                }
                            }));
                }
                for (ApiOperation operation : prepared) { registry.register(operation); owned.add(operation); }
            } catch (RuntimeException failure) {
                System.err.println("Addon API skipped [" + group.getKey() + "]: " + failure.getMessage());
            }
        }
        return owned;
    }

    private static int status(String code) {
        String value = code.toLowerCase(Locale.ROOT);
        if (value.contains("not_found") || value.equals("unknown_operation")) return 404;
        if (value.contains("conflict") || value.contains("revision") || value.contains("stale")) return 409;
        if (value.contains("forbidden") || value.contains("permission")) return 403;
        if (value.contains("storage") || value.contains("io_error") || value.contains("internal")) return 500;
        return 400;
    }
}
