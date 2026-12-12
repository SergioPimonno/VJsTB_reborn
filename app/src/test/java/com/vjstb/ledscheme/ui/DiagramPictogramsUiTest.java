package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.settings.*;
import java.awt.*;
import static java.awt.event.MouseEvent.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.security.MessageDigest;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DiagramPictogramsUiTest {
    @TempDir Path dir;
    AppModel model;
    @AfterEach void close(){if(model!=null)model.flushPendingSave();}
    SettingsManager fixture() {
        UiText.initialize("ru");model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        return new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }
    Path output() throws Exception {var p=Path.of(System.getProperty("ave31.artifacts",dir.toString()));Files.createDirectories(p);return p;}

    private static void mouse(SchemaCanvasPanel c, int type, Point modelPoint) {
        var p = c.view.toScreen(modelPoint);
        boolean drag = type == java.awt.event.MouseEvent.MOUSE_DRAGGED;
        c.dispatchEvent(new java.awt.event.MouseEvent(c,type,System.currentTimeMillis(),
                type == MOUSE_RELEASED ? 0 : java.awt.event.MouseEvent.BUTTON1_DOWN_MASK,p.x,p.y,1,false,drag ? 0 : 1));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(SchemaRenderMode.class)
    void matrixToCameraDragAndReverseClicksKeepSocketAndFollowMove(SchemaRenderMode renderer) throws Exception {
        var settings=fixture();var out=output();
        SwingUtilities.invokeAndWait(() -> {
            settings.activeProfile().setSchemaRenderMode(renderer);
            settings.activeProfile().setSignalSocketWiringEnabled(true);
            var matrix=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"SDI Matrix 10×20",70,220,null);
            var sdi=new CardPort("SDI 3G-SDI",PortDirection.OUT,2);
            matrix.setCards(java.util.List.of(new SchemaCard("SDI",java.util.List.of(sdi))));
            var icon=new SchemaPictogram();icon.iconId="cctv";icon.color=0xff34a8d5;
            var camera=model.addSchemaPictogram(SchemaMode.SIGNAL,icon,"Camera A",510,85,110,105);
            var canvas=new SchemaCanvasPanel(model,SchemaMode.SIGNAL,settings);
            canvas.setSize(840,510);canvas.setInteraction(SchemaCanvasPanel.Interaction.CONNECT);
            var image=new BufferedImage(840,510,BufferedImage.TYPE_INT_RGB);
            var g=image.createGraphics();canvas.paint(g);
            var socket=canvas.socketPosition(matrix,sdi.getId(),null);assertNotNull(socket);
            var target=new Point(560,120);
            int depth=model.undoDepth();
            mouse(canvas,MOUSE_PRESSED,socket);mouse(canvas,MOUSE_DRAGGED,target);mouse(canvas,MOUSE_RELEASED,target);
            var edges=model.getCurrentScene().getSchemaEdges();
            assertEquals(1,edges.size());assertEquals(depth+1,model.undoDepth());
            var cable=edges.getFirst();assertEquals(sdi.getId(),cable.getFromPortId());
            assertEquals(camera.getId(),cable.getToNodeId());assertNull(cable.getToPortId());
            assertNull(canvas.connectPendingId);
            canvas.paint(g);
            try {ImageIO.write(image,"png",out.resolve("camera-"+renderer+".png").toFile());}
            catch(Exception e) {throw new AssertionError(e);}
            double[] end=canvas.routePoints(cable).getLast();
            model.moveSchemaNode(camera,600,300);canvas.paint(g);
            assertFalse(java.util.Arrays.equals(end,canvas.routePoints(cable).getLast()));
            var moved=new Point(640,340);
            mouse(canvas,MOUSE_PRESSED,moved);mouse(canvas,MOUSE_RELEASED,moved);mouse(canvas,MOUSE_PRESSED,socket);mouse(canvas,MOUSE_RELEASED,socket);
            assertEquals(2,edges.size());assertEquals(camera.getId(),edges.getLast().getFromNodeId());
            assertEquals(sdi.getId(),edges.getLast().getToPortId());
            assertNotNull(canvas.capacityError(sdi,sdi.getId(),null,null));
            g.dispose();
        });
    }

    @Test void allFourteenAssetsMatchManifestAndHaveVectorGeometry() throws Exception {
        try(var in=getClass().getResourceAsStream("/icons/mdi/manifest.json")) {
            var manifest=new ObjectMapper().readTree(in);assertEquals("7.4.47",manifest.path("version").asText());
            assertEquals(14,manifest.path("icons").size());
            for(String id:SchemaPictogram.ICONS) {
                try(var svg=getClass().getResourceAsStream("/icons/mdi/"+id+".svg")) {
                    assertEquals(manifest.path("icons").path(id).path("sha256").asText(),
                            java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(svg.readAllBytes())));
                }
                assertFalse(SchemaPictograms.shape(id).getBounds2D().isEmpty());
            }
            try(var license=getClass().getResourceAsStream("/icons/mdi/LICENSE")) {
                assertEquals(manifest.path("licenseFiles").path("LICENSE").asText(),
                        java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(license.readAllBytes())));
            }
        }
    }

    @Test void bothStagesAndRenderersExportVectorIconsInTheOriginalLayerOrder() throws Exception {
        var settings=fixture();var out=output();
        for(var mode:SchemaMode.values()) {
            int i=0;
            for(String id:SchemaPictogram.ICONS) {
                var p=new SchemaPictogram();p.iconId=id;p.color=0xff174e77;
                model.addSchemaPictogram(mode,p,SchemaPictograms.t("icon."+id),-60+(i%4)*150,-30+(i/4)*125,140,115);i++;
            }
            // Later opaque note must cover an earlier vector icon; then another icon covers the note.
            var note=new SchemaNote();note.text="Проверка слоёв";note.backgroundColor=0xfff8d6a0;
            model.addSchemaNote(mode,note,250,375,180,60);
            var front=new SchemaPictogram();front.iconId="speaker";front.color=0xff993333;
            model.addSchemaPictogram(mode,front,"",350,385,38,38);
        }
        int depth=model.undoDepth();
        for(var mode:SchemaMode.values())for(var renderer:SchemaRenderMode.values()) {
            settings.activeProfile().setSchemaRenderMode(renderer);
            var canvas=new SchemaCanvasPanel(model,mode,settings);
            var raster=ExportRendering.run(settings,()->canvas.renderImageWithMargin(700,600,false,1));
            var pdf=out.resolve("pictograms-"+mode+"-"+renderer+".pdf");
            ExportRendering.run(settings,()->{canvas.writePdfWithMargin(pdf.toFile(),700,600,false,1);return null;});
            try(var document=Loader.loadPDF(pdf.toFile())) {
                assertEquals(1,document.getNumberOfPages());
                var tokens=new PDFStreamParser(document.getPage(0)).parse();
                long fills=tokens.stream().filter(t->t instanceof Operator op && op.getName().equals("f")).count();
                assertEquals(15,fills,"Each SVG is a vector fill, never only a bitmap");
                var image=new PDFRenderer(document).renderImageWithDPI(0,72);
                ImageIO.write(image,"png",out.resolve(pdf.getFileName()+".png").toFile());
                assertEquals(raster.getWidth(),image.getWidth());assertEquals(raster.getHeight(),image.getHeight());
                int different=0;
                for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++) {
                    Color a=new Color(raster.getRGB(x,y)),b=new Color(image.getRGB(x,y));
                    if(Math.abs(a.getRed()-b.getRed())+Math.abs(a.getGreen()-b.getGreen())+Math.abs(a.getBlue()-b.getBlue())>100)different++;
                }
                assertTrue(different<image.getWidth()*image.getHeight()*.025,"PDF layer order/geometry differs: "+different);
            }
            assertNotNull(DiagramNotesUiTest.find(new SchemaPanel(model,mode,settings),"schema.pictogram.add"));
        }
        assertEquals(depth,model.undoDepth());
    }

    @Test void keyboardPaletteEditsOnlyAfterApplyAndUnknownAssetHasVisibleFallback() throws Exception {
        var settings=fixture();var out=output();
        SwingUtilities.invokeAndWait(()->{
            var editor=new SchemaPictograms.Editor(null,settings,null);
            assertEquals(14,editor.icons.getModel().getSize());assertTrue(editor.icons.isFocusable());
            assertNotNull(editor.icons.getAccessibleContext().getAccessibleName());
            editor.icons.setSelectedValue("projector",true);editor.label.setText("Проектор сцены");
            assertTrue(model.getCurrentScene().getSchemaNodes().isEmpty());
            editor.setSize(520,510);layout(editor);
            var image=new BufferedImage(520,510,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();editor.paint(g);g.dispose();
            try {ImageIO.write(image,"png",out.resolve("pictogram-palette.png").toFile());}catch(Exception ex){throw new RuntimeException(ex);}
            editor.apply(model,SchemaMode.SIGNAL,null);
            var node=model.getCurrentScene().getSchemaNodes().getFirst();assertEquals("projector",node.getPictogram().iconId);
            var draft=new SchemaPictograms.Editor(null,settings,node);draft.icons.setSelectedValue("server",true);
            assertEquals("projector",node.getPictogram().iconId);draft.apply(model,SchemaMode.SIGNAL,node);
            assertEquals("server",node.getPictogram().iconId);model.undo();assertEquals("projector",model.getCurrentScene().getSchemaNodes().getFirst().getPictogram().iconId);
            node.getPictogram().iconId="future-asset";
            var fallback=new BufferedImage(160,160,BufferedImage.TYPE_INT_RGB);var fg=fallback.createGraphics();
            assertDoesNotThrow(()->SchemaPictograms.paint(fg,node,false,Color.BLUE,Color.BLUE));fg.dispose();
            assertEquals("future-asset",node.getPictogram().iconId);
        });
    }
    @Test void diagramActionsRemainVisibleInNarrowCanvas() throws Exception {
        var settings=fixture();
        SwingUtilities.invokeAndWait(()->{
            for(var mode:SchemaMode.values()) {
                var panel=new SchemaPanel(model,mode,settings);
                var add=DiagramNotesUiTest.find(panel,"schema.pictogram.add");var row=add.getParent();
                row.setSize(520,200);row.setSize(520,row.getPreferredSize().height);row.doLayout();
                for(Component c:row.getComponents()) if(c.isVisible()) {
                    assertTrue(c.getY()+c.getHeight()<=row.getHeight(),"Diagram action clipped vertically");
                    assertTrue(c.getX()>=0 && c.getX()+c.getWidth()<=row.getWidth(),"Diagram action clipped horizontally");
                }
            }
        });
    }
    @Test void printPdfAtFractionalDpiKeepsVectorScaleAndPageDimensions() throws Exception {
        var settings=fixture();settings.activeProfile().setExportSchemaStyle(ExportSchemaStyle.PRINT);
        var p=new SchemaPictogram();p.iconId="projector";p.color=0xff174e77;
        model.addSchemaPictogram(SchemaMode.SIGNAL,p,"Проектор — печатный PDF",-75,-30,330,180);
        var canvas=new SchemaCanvasPanel(model,SchemaMode.SIGNAL,settings);
        double dpiScale=150d/72;var out=output();var file=out.resolve("pictogram-print-150dpi.pdf");
        var raster=ExportRendering.run(settings,()->canvas.renderImageWithMargin(600,400,false,dpiScale));
        ExportRendering.run(settings,()->{canvas.writePdfWithMargin(file.toFile(),600,400,false,dpiScale);return null;});
        try(var document=Loader.loadPDF(file.toFile())) {
            assertEquals(raster.getWidth()/dpiScale,document.getPage(0).getMediaBox().getWidth(),.01);
            assertEquals(raster.getHeight()/dpiScale,document.getPage(0).getMediaBox().getHeight(),.01);
            assertTrue(new PDFStreamParser(document.getPage(0)).parse().stream().anyMatch(t->t instanceof Operator op&&op.getName().equals("f")));
            var image=new PDFRenderer(document).renderImageWithDPI(0,150);
            ImageIO.write(image,"png",out.resolve("pictogram-print-150dpi.png").toFile());
            assertEquals(Color.WHITE.getRGB(),image.getRGB(2,2));
            long coloured=0;for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
                if(image.getRGB(x,y)==p.color)coloured++;
            assertTrue(coloured>1000,"Vector icon missing or scaled incorrectly");
        }
    }
    private static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container nested)layout(nested);}
}
