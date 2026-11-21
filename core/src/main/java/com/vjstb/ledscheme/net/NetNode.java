package com.vjstb.ledscheme.net;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/**
 * One node of an interface network (docs/themes/BUILDER_PLAN.md): a container or a base element with parameters,
 * optional data bindings and a style. Pure data; the host turns it into components after {@link NetCodec} validation.
 *
 * <p>{@code params} hold constants, {@code bind} maps a parameter name to a {@link NetExpr} that is re-evaluated when
 * its inputs change, {@code style} holds presentation tokens.</p>
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record NetNode(String id, String type, Map<String, Object> params, Map<String, String> bind,
                      Map<String, Object> style, List<NetNode> children) {
    public NetNode {
        params = params == null ? Map.of() : Map.copyOf(params);
        bind = bind == null ? Map.of() : Map.copyOf(bind);
        style = style == null ? Map.of() : Map.copyOf(style);
        children = children == null ? List.of() : List.copyOf(children);
    }

    public NetNode(String type, Map<String, Object> params, List<NetNode> children) {
        this(null, type, params, null, null, children);
    }

    /** Number of nodes in this subtree (the node itself included). */
    public int size() {
        int n = 1;
        for (NetNode c : children) n += c.size();
        return n;
    }

    public String text(String key) {
        return params.get(key) instanceof String s ? s : null;
    }

    public int integer(String key, int fallback) {
        return params.get(key) instanceof Number n ? n.intValue() : fallback;
    }
}
