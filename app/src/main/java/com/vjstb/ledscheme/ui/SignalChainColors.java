package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import java.awt.Color;
import java.util.List;

/** One effective colour for a physical signal chain in all views and exports. */
public final class SignalChainColors {
    private SignalChainColors() { }

    public static Color color(SignalChain chain, List<ControllerInstance> controllers) {
        return chain.getColor() != null ? new Color(chain.getColor())
                : Palette.stableColorFor(key(chain, controllers));
    }

    static String key(SignalChain chain, List<ControllerInstance> controllers) {
        String role = chain.isBackup() ? ":backup" : ":main";
        var route = chain.getRoutedPort();
        if (route != null) {
            return "optical:" + route.controllerId() + ":" + route.cardId() + ":" + route.fiberGroupId()
                    + ":" + route.fiberSocket() + ":" + route.converterNodeId() + ":" + route.groupId()
                    + ":" + route.port() + role;
        }
        String port = physicalPort(controllers, chain.getPortNumber());
        return (port != null ? port : "unbound:" + chain.getId()) + role;
    }

    /** Translate the legacy scene ordinal once, then use stable controller/card/group identities. */
    static String physicalPort(List<ControllerInstance> controllers, Integer globalPort) {
        if (globalPort == null || globalPort < 1 || controllers == null) return null;
        int offset = 0;
        for (ControllerInstance controller : controllers) {
            int local = globalPort - offset;
            if (local > 0 && local <= controller.effectivePortCount()) {
                if (!controller.isEffectivePortEthernet(local)) return null;
                if (controller.getCards().isEmpty()) return "ethernet:" + controller.getId() + ":fixed:" + local;
                int remaining=local;
                for (SchemaCard card:controller.getCards()) for (CardPort group:card.getPorts()) {
                    if (group.getDirection()==PortDirection.IN) continue;
                    if (remaining<=group.getCount()) {
                        return "ethernet:"+controller.getId()+":"+card.getId()+":"+group.getId()+":"+remaining;
                    }
                    remaining-=group.getCount();
                }
                return null;
            }
            offset += controller.effectivePortCount();
        }
        return null;
    }

    static boolean samePort(List<ControllerInstance> controllers, Integer a, Integer b) {
        String key = physicalPort(controllers, a);
        return key != null && key.equals(physicalPort(controllers, b));
    }
}
