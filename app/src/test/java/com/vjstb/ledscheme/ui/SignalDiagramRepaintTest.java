package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

/** 3.1 blocked the EDT for seconds on every hover by walking every chain for each converter.
 * Count evaluations instead of relying on CPU speed, and exercise both real Swing renderers. */
class SignalDiagramRepaintTest {
    @TempDir Path dir;

    static final class CountingModel extends AppModel {
        int evaluations;
        SignalDiagramLegend last;
        CountingModel(Path dir, SignalPortLegendFixture f) {
            super(new WorkspaceStore(dir.resolve("render.json").toFile()));
            getWorkspace().setLibrary(f.model.getWorkspace().getLibrary());
            getWorkspace().setProjects(f.model.getWorkspace().getProjects());
            selectProject(f.model.getCurrentProject());
            selectScene(f.scene);
            selectScreen(f.screen);
        }
        @Override public SignalDiagramLegend signalDiagramLegend(Scene scene, String sheet, boolean converters, boolean rows) {
            evaluations++;
            return last = super.signalDiagramLegend(scene, sheet, converters, rows);
        }
        @Override public String converterModeLabel(Scene scene, SchemaNode node) {
            throw new AssertionError("Paint must not calculate one label per converter");
        }
    }

    private static void paint(SchemaCanvasPanel canvas, int count) {
        var image = new BufferedImage(900, 450, BufferedImage.TYPE_INT_RGB);
        canvas.setSize(900, 450);
        for (int i = 0; i < count; i++) {
            canvas.repaint();
            var g = image.createGraphics();
            try { canvas.paint(g); } finally { g.dispose(); }
        }
    }

    @ParameterizedTest @EnumSource(SchemaRenderMode.class)
    void onlyDataChangesInvalidateTheVisibleCanvas(SchemaRenderMode mode) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, true);
            f.distinctEndpoints();
            var e = f.connectEndpoint(false, f.first, null, false);
            f.connectEndpoint(true, f.second, null, true);
            f.model.addSignalPortLegendNode(450, 200);
            var m = new CountingModel(dir, f);
            var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            settings.activeProfile().setSchemaRenderMode(mode);
            var canvas = new SchemaCanvasPanel(m, SchemaMode.SIGNAL, settings);
            canvas.addNotify();
            try {
                assertTrue(canvas.isShowing());
                assertEquals(1, m.evaluations, "ready before the first paint");
                var roles = Map.of(f.first.getId(), "Main", f.second.getId(), "Backup");
                assertEquals(roles, m.last.converterModes());
                assertEquals(m.signalPortLegendRows(f.scene), m.last.rows());
                paint(canvas, 20);
                m.moveSchemaNode(f.first, 261, 20);
                m.setSchemaEdgeColor(e, 0x223344);
                m.setSchemaEdgeLabelOffset(e, 9, 6);
                paint(canvas, 2);
                assertEquals(1, m.evaluations);
                m.deleteSchemaEdge(e);
                assertEquals(2, m.evaluations);
                assertEquals(Map.of(f.second.getId(), "Backup"), m.last.converterModes());
                m.undo();
                assertEquals(roles, m.last.converterModes());
                m.redo();
                assertEquals(Map.of(f.second.getId(), "Backup"), m.last.converterModes());
                m.undo();
                int before = m.evaluations;
                var export = canvas.renderImage(900, 450, false);
                assertNotNull(export);
                assertEquals(roles, m.last.converterModes());
                paint(canvas, 2);
                assertEquals(before + 1, m.evaluations, "one independent export, no live rebuild");
                m.deleteSignalChain(f.chain.getId());
                assertTrue(m.last.converterModes().isEmpty());
                assertTrue(m.last.rows().isEmpty());
                m.addSignalChain(3, false, f.chain.getCabinetInstanceIds());
                assertEquals(Map.of(f.first.getId(), "Main"), m.last.converterModes());
                m.setDirectSignalBackup(f.scene.getSignalChains().get(0).getId(), 9);
                assertEquals(roles, m.last.converterModes());
                var other = m.addSchemaSheet(SchemaMode.SIGNAL, "Other");
                m.addSignalPortLegendNode(0, 0);
                assertTrue(m.last.converterModes().isEmpty());
                m.selectSchemaSheet(f.sheet);
                assertEquals(roles, m.last.converterModes());
                canvas.setVisible(false);
                int hidden = m.evaluations;
                m.selectSchemaSheet(other);
                assertEquals(hidden, m.evaluations);
                canvas.setVisible(true);
                assertTrue(m.last.converterModes().isEmpty());
                m.selectScene(null);
                paint(canvas, 1);
                m.selectScene(f.scene);
                assertEquals(roles, m.last.converterModes());
            } finally { canvas.removeNotify(); }
            int detached = m.evaluations;
            m.selectSchemaSheet(f.sheet);
            assertEquals(detached, m.evaluations, "closed canvases must not retain listeners");
        });
    }

    @Test void converterRenameUpdatesMappedLegendAndMixedRoleHasNoSuffix() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, true);
            var main = f.mapping(false, f.first, 1);
            var backup = f.mapping(true, f.first, 3);
            f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup));
            f.model.addSignalPortLegendNode(430, 200);
            var m = new CountingModel(dir, f);
            var canvas = new SchemaCanvasPanel(m, SchemaMode.SIGNAL,
                    new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            paint(canvas, 3);
            assertEquals(1, m.evaluations);
            assertTrue(m.last.converterModes().isEmpty());
            m.updateSchemaNode(f.first, "Renamed", SchemaNodeType.CONVERTER, null);
            paint(canvas, 3);
            assertEquals(2, m.evaluations);
            assertEquals("Renamed P1", m.last.rows().get(0).main());
            assertEquals("Renamed P3", m.last.rows().get(0).backup());
            m.setSignalPortLegend(f.sheet, true, List.of(main));
            paint(canvas, 2);
            assertEquals(Map.of(f.first.getId(), "Main"), m.last.converterModes());
        });
    }

    @Test void manyCardsAndChainsDoNotMultiplyWorkPerConverterOrPerFrame() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, true);
            class CountedController extends ControllerInstance {
                int lookups;
                @Override public int[] ethernetPoolLocalPort(int port) {
                    lookups++;
                    return super.ethernetPoolLocalPort(port);
                }
            }
            var ci = new CountedController();
            ci.setId(f.controller.getId());
            ci.setLabel("Multi");
            var cards = new java.util.ArrayList<SchemaCard>();
            for (int i = 0; i < 15; i++) cards.add(new SchemaCard("Card " + i, List.of(
                    new CardPort("Fiber", PortDirection.OUT, 4), new CardPort("Ethernet", PortDirection.OUT, 16))));
            ci.setCards(cards);
            f.screen.getControllers().set(0, ci);
            f.scene.getSignalChains().clear();
            for (int i = 0; i < 28; i++) {
                var chain = new SignalChain(ci.globalPortFor(i / 16, i % 16 + 1), false, List.of());
                chain.setBackupPortNumber(ci.globalPortFor(2 + i / 16, i % 16 + 1));
                f.scene.getSignalChains().add(chain);
            }
            for (int i = 2; i < 24; i++) {
                var cvt = f.first.copy();
                cvt.setId(java.util.UUID.randomUUID().toString());
                f.scene.getSchemaNodes().add(cvt);
            }
            var m = new CountingModel(dir, f);
            var canvas = new SchemaCanvasPanel(m, SchemaMode.SIGNAL,
                    new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            ci.lookups = 0;
            paint(canvas, 1);
            assertEquals(56, ci.lookups, "one address lookup per assigned end");
            paint(canvas, 10);
            assertEquals(56, ci.lookups, "no address lookup during repaint");
            assertEquals(1, m.evaluations);
        });
    }
}
