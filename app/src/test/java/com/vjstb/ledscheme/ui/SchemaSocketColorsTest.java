package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SchemaSocketColorsTest {
    @TempDir Path dir;
    static final Color BLUE = new Color(0x2388FF), ORANGE = new Color(0xFF881A);
    static final Color CUSTOM_IN = new Color(0x01D5AC), CUSTOM_OUT = new Color(0xE43C96);

    private SettingsManager settings() {
        return new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }

    private static JButton button(Container panel, String name) {
        for (var c : panel.getComponents()) {
            if (c instanceof JButton b && name.equals(b.getName())) return b;
            if (c instanceof Container child) {
                JButton found = button(child,name);
                if (found != null) return found;
            }
        }
        return null;
    }

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void profileSwatchesCancelCopyReopenAndReset(String lang) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String old = UiText.locale().getLanguage();
            UiText.initialize(lang);
            var s = settings();
            var dialog = new PersonalizationDialog(null,s,true) {
                Color choice;
                @Override Color chooseSocketColor(JButton b,String title) {
                    assertTrue(title.equals(UiText.get("appearanceDialog", b.getName())));
                    return choice;
                }
            };
            try {
                String original = s.activeProfile().getId();
                var input = button(dialog.appearanceContent(),"look.socket.input");
                var output = button(dialog.appearanceContent(),"look.socket.output");
                assertEquals(BLUE,input.getBackground());
                assertEquals(ORANGE,output.getBackground());
                dialog.choice = CUSTOM_IN;
                input.doClick();
                assertEquals(CUSTOM_IN,input.getBackground());
                assertEquals(ORANGE,output.getBackground());
                dialog.choice = null;
                output.doClick();
                assertNull(s.activeProfile().getSchemaOutputSocketColor());
                dialog.choice = CUSTOM_OUT;
                output.doClick();
                var copy = s.activeProfile().copy();
                assertEquals(CUSTOM_IN,SchemaStyle.inputSocketFill(copy));
                assertEquals(CUSTOM_OUT,SchemaStyle.outputSocketFill(copy));
                var reopened = settings();
                assertEquals(CUSTOM_IN,SchemaStyle.inputSocketFill(reopened.activeProfile()));
                assertEquals(CUSTOM_OUT,SchemaStyle.outputSocketFill(reopened.activeProfile()));
                s.createProfile("Second");
                assertEquals(BLUE,SchemaStyle.inputSocketFill(s.activeProfile()));
                assertEquals(ORANGE,SchemaStyle.outputSocketFill(s.activeProfile()));
                s.setActiveProfile(original);
                assertEquals(CUSTOM_OUT,SchemaStyle.outputSocketFill(s.activeProfile()));
                button(dialog.appearanceContent(),"resetProfileColors").doClick();
                assertEquals(BLUE,input.getBackground());
                assertEquals(ORANGE,output.getBackground());
                assertNull(settings().activeProfile().getSchemaInputSocketColor());
                assertNull(settings().activeProfile().getSchemaOutputSocketColor());
            } finally { dialog.dispose(); UiText.initialize(old); }
        });
    }

    private static BufferedImage draw(SchemaCanvasPanel c, String file) {
        var image = new BufferedImage(1260,540,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        try { g.scale(2,2); c.paint(g,630,270,false); } finally {g.dispose();}
        if (System.getProperty("ave31.artifacts") != null) try {
            var out = Path.of(System.getProperty("ave31.artifacts"),file+".png");
            ImageIO.write(image,"png",out.toFile());
        } catch (IOException e) { throw new AssertionError(e); }
        return image;
    }
    private static void colorAt(BufferedImage img,Point p,Color expected) {
        assertNotNull(p);
        assertEquals(expected,new Color(img.getRGB(2*p.x,2*p.y)),p.toString());
    }
    private static boolean contains(BufferedImage img,Color expected) {
        for (int y=0;y<img.getHeight();y++) for (int x=0;x<img.getWidth();x++)
            if (img.getRGB(x,y)==expected.getRGB()) return true;
        return false;
    }

    @ParameterizedTest @EnumSource(SchemaRenderMode.class)
    void bothDirectionsBothDiagramsLiveAndExport(SchemaRenderMode render) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var s = settings();
            s.setSchemaRenderMode(render);
            var m = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            m.selectProject(m.addProject("Diagram"));
            m.selectScene(m.addScene("Stage"));
            for (var mode : SchemaMode.values()) {
                var in = new CardPort("SDI 3G-SDI",PortDirection.IN,4);
                var out = new CardPort("SDI 3G-SDI",PortDirection.OUT,4);
                var pts = m.addSchemaNode(mode,SchemaNodeType.CUSTOM,"PTS",55,45,null);
                if (mode == SchemaMode.SIGNAL) pts.setCards(List.of(new SchemaCard("",List.of(in,out))));
                else pts.setPowerConnectors(List.of(in,out));
                pts.setWidth(238); pts.setHeight(175);
                s.setSignalGroupDisplay(GroupDisplayMode.ALWAYS_COLLAPSED);
                s.setPowerGroupDisplay(GroupDisplayMode.ALWAYS_COLLAPSED);
                s.setSchemaSocketColors(null,null);
                var canvas = new SchemaCanvasPanel(m,mode,s);
                var name=mode.name()+"-"+render.name();
                var image = draw(canvas,name+"-defaults");
                var left = canvas.socketPosition(pts,in.getId(),null);
                var right = canvas.socketPosition(pts,out.getId(),null);
                colorAt(image,left,BLUE); colorAt(image,right,ORANGE);
                s.setSchemaSocketColors(CUSTOM_IN.getRGB() & 0xFFFFFF,CUSTOM_OUT.getRGB() & 0xFFFFFF);
                image = draw(canvas,name+"-custom");
                colorAt(image,left,CUSTOM_IN); colorAt(image,right,CUSTOM_OUT);
                s.setExportSchemaStyle(ExportSchemaStyle.PRINT);
                var print = canvas.renderImage(980,540,false);
                assertTrue(contains(print,CUSTOM_IN)); assertTrue(contains(print,CUSTOM_OUT));
                var peer = m.addSchemaNode(mode,SchemaNodeType.CUSTOM,"B",365,45,null);
                var input = new CardPort("SDI 3G-SDI",PortDirection.IN,4);
                if (mode == SchemaMode.SIGNAL) peer.setCards(List.of(new SchemaCard("",List.of(input))));
                else peer.setPowerConnectors(List.of(input));
                peer.setWidth(200);peer.setHeight(175);
                s.setSignalGroupDisplay(GroupDisplayMode.ALWAYS_EXPANDED);
                s.setPowerGroupDisplay(GroupDisplayMode.ALWAYS_EXPANDED);
                var edge = m.addSchemaEdge(mode,pts.getId(),out.getId(),peer.getId(),input.getId(),null);
                image = draw(canvas,name+"-connected");
                var used = canvas.socketPosition(pts,out.getId(),edge);
                var free = canvas.socketPosition(pts,out.getId(),null);
                assertNotEquals(used,free);
                colorAt(image,used,canvas.connectorColor(out.getConnectorType()));
                colorAt(image,free,CUSTOM_OUT);
                colorAt(image,canvas.socketPosition(peer,input.getId(),null),CUSTOM_IN);
                m.deleteSchemaEdge(edge);
                colorAt(draw(canvas,name+"-disconnect"),used,CUSTOM_OUT);
            }
            m.flushPendingSave();
        });
    }
}
