package com.vjstb.ledscheme.equipment.ui;
import com.vjstb.ledscheme.equipment.core.SiteChecklist;
import org.junit.jupiter.api.Test;
import java.util.Map;
import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
/** Creates the real questionnaire and paints it to catch constructor/layout regressions without a user desktop session. */
class QuestionnaireDialogTest {
    @Test void questionnaireCanBeConstructedAndRendered()throws Exception{
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(()->{try{
            var dialog=new QuestionnaireDialog(null,SiteChecklist.defaults(),Map.of());
            try{dialog.addNotify();dialog.validate();var image=new BufferedImage(dialog.getWidth(),dialog.getHeight(),BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();dialog.getContentPane().printAll(graphics);graphics.dispose();Path file=Path.of("target/questionnaire-preview.png");Files.createDirectories(file.getParent());ImageIO.write(image,"png",file.toFile());}finally{dialog.dispose();}
        }catch(Exception ex){throw new RuntimeException(ex);}});
    }
}
