package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Native panels as nodes with ports: a stage panel can be placed again as a second instance (the window's workspaces do
 * the same for Power and Signal) and tied to one screen instead of the shared selection. This is the desks look built
 * from nodes: Power and Signal side by side, each on its own screen.
 */
class NetSlotInstancesTest {
    private static final Map<String, String> COLORS = Map.of("background", "#000000", "surface", "#111111",
            "text", "#FFFFFF", "accent", "#00FF00");

    /** A stage panel stand-in that supports a pinned screen and remembers what it was tied to. */
    private static final class Pinnable extends JPanel implements StagePanel {
        final String stage;
        Supplier<Screen> pin;

        Pinnable(String stage) { this.stage = stage; }
        @Override public String stageId() { return stage; }
        @Override public boolean supportsScreenPin() { return true; }
        @Override public void setScreenOverride(Supplier<Screen> screen) { pin = screen; }
    }

    private static NetNode net(String json) throws Exception {
        return NetCodec.parse(new ObjectMapper().readTree(json));
    }

    private static final String DESKS = """
            {"type":"column","children":[
              {"type":"split","params":{"axis":"horizontal","ratio":50,"grow":1},"children":[
                {"type":"slot","params":{"ref":"stage:power"}},
                {"type":"slot","params":{"ref":"stage:power","instance":"extra","pin":"'second'"}}]}]}""";

    @Test
    void aStageCanBePlacedAgainAsAnInstanceTiedToAScreen(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var extras = new ArrayList<Pinnable>();
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP, StageSwitcher.POWER) {
            @Override public StagePanel createExtra(String stage) {
                var p = new Pinnable(stage);
                extras.add(p);
                return p;
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            var cabinet = new CabinetType();
            cabinet.setName("c");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            model.addScreen("first", cabinet.getId(), 1, 1, 0, 0);
        });
        var shell = new NetShell(net(DESKS), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));

        assertEquals(1, extras.size(), "one extra instance was made");
        assertTrue(shell.root().isAncestorOf(extras.get(0)), "and it sits in the network");
        assertTrue(shell.root().isAncestorOf(ctx.panels.get(1).component()), "the main Power panel sits there too");
        assertNotNull(extras.get(0).pin, "the extra is tied to a screen");
        assertNull(extras.get(0).pin.get(), "an unknown screen id ties it to nothing, not to something else");
        // the pin follows the screen it names
        var screen = model.getCurrentScene().getScreens().get(0);
        var pinned = new NetShell(net(DESKS.replace("'second'", "'" + screen.getId() + "'")), Map.of());
        SwingUtilities.invokeAndWait(() -> pinned.install(ctx));
        assertSame(screen, extras.get(1).pin.get());
    }

    @Test
    void aStageWithoutASecondInstanceShowsANoteInsteadOfBreaking() throws Exception {
        var ctx = new NetShellTest.Fake(StageSwitcher.SETUP, StageSwitcher.POWER);
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"slot\",\"params\":{\"ref\":\"stage:setup\",\"instance\":\"extra\"}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        var labels = NetView.flatten(shell.root()).stream().filter(javax.swing.JLabel.class::isInstance)
                .map(c -> ((javax.swing.JLabel) c).getText()).toList();
        assertTrue(labels.stream().anyMatch(t -> t.contains(com.vjstb.ledscheme.i18n.UiText.get("stageNavigation", "stage.noSecondPanel"))), labels.toString());
    }

    @Test
    void theCheckKnowsAnExtraInstanceIsNotThePanelItself() throws Exception {
        // only an extra panel of setup: the stage is still missing, and an extra of an unsupported stage is flagged
        var onlyExtra = net("""
                {"type":"column","children":[
                  {"type":"repeat","params":{"over":"ui.stages"},"children":[{"type":"button","bind":{"label":"item.title","target":"item.id"}}]},
                  {"type":"stack","bind":{"show":"ui.stage"},"children":[
                    {"type":"slot","id":"setup","params":{"ref":"stage:setup","instance":"extra"}}]}]}""");
        var r = ThemeVerify.check(onlyExtra, COLORS, false);
        boolean setupMissing = false;
        for (var f : r.at("/coverage/items")) if ("stage.setup".equals(f.path("id").asText())) setupMissing = "missing".equals(f.path("state").asText());
        assertTrue(setupMissing, "a second instance alone does not place the stage");
        assertTrue(r.path("issues").toString().contains("Второй экземпляр есть только"), r.path("issues").toString());

        // the desks network: the same stage twice is fine once one of them is an extra
        var desks = ThemeVerify.check(net(DESKS), COLORS, false);
        assertFalse(desks.path("issues").toString().contains("дважды"), desks.path("issues").toString());
        var twice = net("{\"type\":\"column\",\"children\":[{\"type\":\"slot\",\"params\":{\"ref\":\"stage:power\"}},{\"type\":\"slot\",\"params\":{\"ref\":\"stage:power\"}}]}");
        assertTrue(ThemeVerify.check(twice, COLORS, false).path("issues").toString().contains("дважды"));
    }

    @Test
    void theParametersAreCheckedByTheCodec() throws Exception {
        assertNotNull(net("{\"type\":\"slot\",\"params\":{\"ref\":\"stage:signal\",\"instance\":\"extra\",\"pin\":\"item.id\"}}"));
        try {
            net("{\"type\":\"slot\",\"params\":{\"ref\":\"stage:signal\",\"instance\":\"third\"}}");
            throw new AssertionError("an unknown instance kind must be refused");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("instance"));
        }
    }
}
