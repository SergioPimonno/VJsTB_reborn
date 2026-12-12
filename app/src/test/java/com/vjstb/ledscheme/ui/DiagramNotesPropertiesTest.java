package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.settings.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DiagramNotesPropertiesTest {
    @Test void completeMultilineTextCanBeEditedAndCancelPreservesOriginal(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<Throwable> failure=new AtomicReference<>();
        SwingUtilities.invokeAndWait(()->{
            UiText.initialize("ru");AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
            var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            SchemaNote note=new SchemaNote();note.text="Полный текст\n"+"Длинная инструкция для монтажа.\n".repeat(60);
            SchemaNode node=model.addSchemaNote(SchemaMode.POWER,note,50,50,320,180);
            for(boolean save:new boolean[]{false,true}) {
                Timer timer=new Timer(250,null);
                timer.addActionListener(event->{
                    for(Window window:Window.getWindows())if(window instanceof JDialog dialog && dialog.isVisible()) {
                        JTextArea text=(JTextArea)DiagramNotesUiTest.find(dialog,"diagram.note.text");
                        if(text==null)continue;timer.stop();
                        JOptionPane pane=findPane(dialog);
                        try {
                            assertEquals(note.text,text.getText());text.setText("Изменённый текст\nВторая строка");
                            ((JSpinner)DiagramNotesUiTest.find(dialog,"diagram.note.fontSize")).setValue(24d);
                            ((JComboBox<?>)DiagramNotesUiTest.find(dialog,"diagram.note.alignment")).setSelectedIndex(1);
                            Path out=Path.of(System.getProperty("ave31.artifacts",dir.toString()));Files.createDirectories(out);
                            BufferedImage image=new BufferedImage(dialog.getWidth(),dialog.getHeight(),BufferedImage.TYPE_INT_RGB);
                            var g=image.createGraphics();dialog.paint(g);g.dispose();ImageIO.write(image,"png",out.resolve("note-properties.png").toFile());
                        } catch(Throwable ex){failure.set(ex);} finally {pane.setValue(save?JOptionPane.OK_OPTION:JOptionPane.CANCEL_OPTION);}
                    }
                });
                timer.start();SchemaNotes.edit(null,model,settings,SchemaMode.POWER,node);timer.stop();
                assertEquals(save?"Изменённый текст\nВторая строка":note.text,node.getNote().text);
            }
            assertEquals(24,node.getNote().fontSize);assertEquals("CENTER",node.getNote().alignment);
            model.flushPendingSave();
        });
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }
    private static JOptionPane findPane(Container container){
        for(Component c:container.getComponents()){if(c instanceof JOptionPane pane)return pane;if(c instanceof Container child){var p=findPane(child);if(p!=null)return p;}}
        return null;
    }
}
