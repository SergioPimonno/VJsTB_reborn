package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.settings.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DiagramNotesUiTest {
    @Test void bothStagesAndRenderersPaintNotesAndExportWithoutChangingTheScene(@TempDir Path dir) throws Exception {
        UiText.initialize("ru");
        AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        SettingsManager settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        SchemaNote power=new SchemaNote();power.text="ПИТАНИЕ\nПроверить маркировку.\nСогласовать ввод до включения.";
        power.textColor=0xff173957;power.backgroundColor=0xfffff4cc;power.borderColor=0xffb37822;power.fontSize=22;
        var a=model.addSchemaNote(SchemaMode.POWER,power,40,40,410,220);
        SchemaNote signal=power.copy();signal.text="СИГНАЛ\nMain и Backup отдельно";signal.alignment="CENTER";signal.rounded=false;
        var b=model.addSchemaNote(SchemaMode.SIGNAL,signal,40,40,410,220);
        Path out=Path.of(System.getProperty("ave31.artifacts",dir.toString()));Files.createDirectories(out);
        int depth=model.undoDepth();
        for(var mode:SchemaMode.values()) for(var render:SchemaRenderMode.values()) {
            settings.activeProfile().setSchemaRenderMode(render);
            SchemaCanvasPanel canvas=new SchemaCanvasPanel(model,mode,settings);
            BufferedImage image=new BufferedImage(600,360,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();try{canvas.paint(g,600,360,false);}finally{g.dispose();}
            assertEquals(power.backgroundColor,image.getRGB(55,245));
            var file=out.resolve("note-"+mode+"-"+render+".png");ImageIO.write(image,"png",file.toFile());
            SchemeImageWriter.write(image,out.resolve("note-"+mode+"-"+render+".pdf").toFile(),SchemeImageWriter.Format.PDF,96,95);
            SchemaPanel panel=new SchemaPanel(model,mode,settings);
            assertNotNull(find(panel,"schema.note.add"));
        }
        assertEquals(depth,model.undoDepth());assertEquals(power.text,a.getNote().text);assertEquals(signal.text,b.getNote().text);
        model.flushPendingSave();
    }
    @Test void edgeHintIsShortEscapedAndCannotReplaceItsFullNote(@TempDir Path dir) {
        AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        var a=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"A",10,10,null);
        var b=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"B",410,10,null);
        var edge=model.addSchemaEdge(SchemaMode.SIGNAL,a.getId(),b.getId(),"Cable");
        String text="<html> & "+"длинный комментарий ".repeat(90);model.setSchemaEdgeNote(edge,text);
        var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        var canvas=new SchemaCanvasPanel(model,SchemaMode.SIGNAL,settings);
        BufferedImage image=new BufferedImage(700,300,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();canvas.paint(g,700,300,false);g.dispose();
        List<double[]> route=canvas.routePointsForTest(edge);double[] first=route.getFirst(),last=route.getLast();
        Point p=canvas.view.toScreen(new Point((int)((first[0]+last[0])/2),(int)((first[1]+last[1])/2)));
        String hint=canvas.getToolTipText(new MouseEvent(canvas,MouseEvent.MOUSE_MOVED,0,0,p.x,p.y,0,false));
        assertNotNull(hint);assertTrue(hint.contains("&lt;html&gt;"));assertTrue(hint.length()<400);assertEquals(text,edge.getNote());
        model.flushPendingSave();
    }
    static Component find(Container parent,String name) {
        for(Component c:parent.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){var found=find(child,name);if(found!=null)return found;}}
        return null;
    }
}
