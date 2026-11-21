package com.vjstb.ledscheme.theme;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-screen readiness of the power and signal channels, the numbers a console strip shows: how much of the screen is on
 * a power chain, how loaded those circuits are, how loaded the signal ports are. Read-only and cheap; the same
 * assumptions as the old strips: a circuit carries {@link #CIRCUIT_W} (16 A at 230 V), a port {@link #PORT_PIXELS}
 * pixels. Modular screens whose chains run through receiver cards are counted by their cabinets only.
 */
public final class ScreenChannels {
    public static final double CIRCUIT_W = 3680;
    public static final double PORT_PIXELS = 655_360;

    private ScreenChannels() {}

    private static Set<String> active(Screen screen) {
        var ids = new HashSet<String>();
        for (CabinetInstance c : screen.getCabinets()) if (!c.isHidden()) ids.add(c.getId());
        return ids;
    }

    /** Share (0..100) of the visible cabinets that are on a power chain; {@code null} for a screen with none. */
    public static Double powerPatchedPercent(Screen screen, Scene scene) {
        var ids = active(screen);
        if (ids.isEmpty()) return null;
        var covered = new HashSet<String>();
        for (PowerChain chain : scene.getPowerChains()) for (String id : chain.getCabinetInstanceIds()) if (ids.contains(id)) covered.add(id);
        return 100.0 * covered.size() / ids.size();
    }

    /** Power chains (circuits) that carry at least one cabinet of the screen. */
    public static int circuits(Screen screen, Scene scene) {
        var ids = active(screen);
        int n = 0;
        for (PowerChain chain : scene.getPowerChains()) if (chain.getCabinetInstanceIds().stream().anyMatch(ids::contains)) n++;
        return n;
    }

    /** Load of the screen's circuits in percent of their capacity; {@code null} when no circuit carries the screen. */
    public static Double powerLoadPercent(Screen screen, Scene scene, double screenPowerW) {
        int circuits = circuits(screen, scene);
        return circuits == 0 ? null : 100.0 * screenPowerW / (circuits * CIRCUIT_W);
    }

    /** Distinct numbered ports whose chains carry at least one cabinet of the screen. */
    public static int ports(Screen screen, Scene scene) {
        var ids = active(screen);
        var ports = new HashSet<Integer>();
        List<SignalChain> chains = scene.getSignalChains();
        for (SignalChain chain : chains) {
            if (chain.getPortNumber() != null && chain.getCabinetInstanceIds().stream().anyMatch(ids::contains)) ports.add(chain.getPortNumber());
        }
        return ports.size();
    }

    /** Load of the screen's ports in percent of their pixel capacity; {@code null} when no port carries the screen. */
    public static Double signalLoadPercent(Screen screen, Scene scene, double pixels) {
        int ports = ports(screen, scene);
        return ports == 0 ? null : 100.0 * pixels / (ports * PORT_PIXELS);
    }
}
