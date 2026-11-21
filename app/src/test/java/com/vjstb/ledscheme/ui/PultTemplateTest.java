package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ParameterContext;
import com.vjstb.ledscheme.theme.ScreenChannels;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The console ("Пульт") look built only from base elements: a strip per screen with a thumbnail, lamps and gauges that
 * follow the model, over the stage bar and the stage panels. Checks that the template is valid, passes the designer's
 * own verification, and that its lamps and gauges read the real power and signal state.
 */
class PultTemplateTest {
    private static final Map<String, String> COLORS = Map.of("background", "#14161A", "surface", "#1C1F24",
            "text", "#D9DDE3", "accent", "#7ED957");

    private AppModel model;
    private SettingsManager settings;
    private Screen left, right;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var cabinet = new CabinetType();
            cabinet.setName("Synthetic");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            cabinet.setPowerConsumptionW(150);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            left = model.addScreen("Center", cabinet.getId(), 2, 4, 0, 0);
            right = model.addScreen("Side", cabinet.getId(), 1, 2, 3000, 0);
            model.selectScreen(left);
        });
    }

    private static NetNode pult() throws Exception {
        try (var in = PultTemplateTest.class.getResourceAsStream("/net/pult.net.json")) {
            assertNotNull(in);
            return NetCodec.parse(new ObjectMapper().readTree(in));
        }
    }

    private ParameterContext ctx(Screen s) {
        return ParameterContext.of(model, settings, "screen:" + s.getId(), new ParameterContext.Cache());
    }

    @Test
    void theTemplateIsValidAndPassesTheDesignersOwnCheck() throws Exception {
        NetNode root = pult();
        assertNull(NetCodec.problem(root));
        JsonNode r = ThemeVerify.check(root, COLORS, false);
        assertEquals(0, r.at("/coverage/counts/missing").asInt(), r.at("/coverage/items").toString());
        for (JsonNode issue : r.path("issues")) assertFalse("error".equals(issue.path("severity").asText()), issue.toString());
        for (JsonNode s : r.path("functionScenarios")) assertEquals("ok", s.path("status").asText(), s.toString());
    }

    @Test
    void thePowerAndSignalChannelsOfAScreenAreReadFromTheModel() throws Exception {
        var scene = model.getCurrentScene();
        List<String> all = new ArrayList<>();
        left.getCabinets().forEach(c -> all.add(c.getId()));
        assertEquals(8, all.size());
        var powered = ParameterCatalog.find("screen.powered");
        var power = ParameterCatalog.find("screen.power.patched");
        assertEquals(0.0, (Double) power.read().apply(ctx(left)), 1e-9);
        assertEquals(Boolean.FALSE, powered.read().apply(ctx(left)));
        assertNull(ParameterCatalog.find("screen.power.load").read().apply(ctx(left)), "no circuit, no load");

        // half the cabinets on one circuit
        scene.getPowerChains().add(new PowerChain(1, all.subList(0, 4)));
        assertEquals(50.0, (Double) power.read().apply(ctx(left)), 1e-9);
        assertEquals(Boolean.FALSE, powered.read().apply(ctx(left)));
        double load = (Double) ParameterCatalog.find("screen.power.load").read().apply(ctx(left));
        assertEquals(100.0 * 8 * 150 / ScreenChannels.CIRCUIT_W, load, 1e-6, "all the screen's power over one circuit");
        scene.getPowerChains().add(new PowerChain(2, all.subList(4, 8)));
        assertEquals(Boolean.TRUE, powered.read().apply(ctx(left)));
        assertEquals(100.0 * 8 * 150 / (2 * ScreenChannels.CIRCUIT_W), (Double) ParameterCatalog.find("screen.power.load").read().apply(ctx(left)), 1e-6);
        assertEquals(Boolean.FALSE, powered.read().apply(ctx(right)), "the other screen is not on those circuits");

        // signal: a numbered port carrying the whole screen
        var chain = new SignalChain();
        chain.setPortNumber(1);
        chain.setCabinetInstanceIds(new ArrayList<>(all));
        scene.getSignalChains().add(chain);
        double signal = (Double) ParameterCatalog.find("screen.signal.load").read().apply(ctx(left));
        assertEquals(100.0 * 512 * 256 / ScreenChannels.PORT_PIXELS, signal, 1e-6);
    }

    @Test
    void theStripsShowLampsGaugesAndThumbnailsThatFollowTheModel() throws Exception {
        var env = new NetScenarioRunnerAccess(model, settings);
        var shell = new NetShell(pult(), COLORS);
        SwingUtilities.invokeAndWait(() -> shell.install(env.context()));
        var labels = NetView.flatten(shell.root()).stream().filter(JLabel.class::isInstance).map(c -> ((JLabel) c).getText()).toList();
        assertTrue(labels.stream().anyMatch(t -> t.equals("4×2 · 8 каб.")), labels.toString());
        assertTrue(labels.stream().anyMatch(t -> t.equals("2×1 · 2 каб.")), labels.toString());
        long gauges = NetView.flatten(shell.root()).stream().filter(JProgressBar.class::isInstance).count();
        assertEquals(4, gauges, "two gauges (power, signal) on each of the two strips");
        long thumbs = NetView.flatten(shell.root()).stream().filter(c -> c instanceof javax.swing.JComponent j
                && j.getClientProperty(NetView.NODE) instanceof NetNode n && n.type().equals("screenThumb")).count();
        assertEquals(2, thumbs);

        // power the left screen fully: its lamp lights on the next refresh, the other strip's does not
        var scene = model.getCurrentScene();
        List<String> ids = new ArrayList<>();
        left.getCabinets().forEach(c -> ids.add(c.getId()));
        SwingUtilities.invokeAndWait(() -> {
            scene.getPowerChains().add(new PowerChain(1, ids));
            shell.runtime().refresh();
        });
        var lamps = NetView.flatten(shell.root()).stream().filter(c -> c instanceof javax.swing.JComponent j
                && j.getClientProperty("ave.net.lit") instanceof java.util.function.BooleanSupplier).toList();
        var lit = lamps.stream().filter(c -> ((java.util.function.BooleanSupplier) ((javax.swing.JComponent) c).getClientProperty("ave.net.lit")).getAsBoolean()).count();
        assertEquals(1, lit, "only the powered screen's power lamp is lit");
    }

    @Test
    void theTemplateGoesThroughTheScenarioWalk() throws Exception {
        var results = NetScenarioRunner.run(pult(), pult(), COLORS);
        for (var r : results) assertFalse(r.status().equals("fail"), r.group() + " / " + r.name() + ": " + r.detail());
    }

    /** The scenario runner's scratch window is private; the strip test needs the same kind of context around its own model. */
    private static final class NetScenarioRunnerAccess {
        private final NetShellTest.Fake fake;

        NetScenarioRunnerAccess(AppModel model, SettingsManager settings) {
            fake = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL,
                    StageSwitcher.VISUALIZATION, StageSwitcher.SCENE_3D, StageSwitcher.OUTPUT, StageSwitcher.LIBRARIES);
        }

        UiShell.Context context() {
            return fake;
        }
    }
}
