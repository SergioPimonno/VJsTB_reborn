package com.vjstb.ledscheme.ui;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Dev helper, off by default: photographs a guide section as the dialog shows it. */
class GuideShotTest {
    @Test
    void shoot() throws Exception {
        String dir = System.getProperty("guide.shots");
        Assumptions.assumeTrue(dir != null);
        com.formdev.flatlaf.FlatDarkLaf.setup();
        SwingUtilities.invokeAndWait(() -> {
            for (String topic : new String[] {"ground", "components"}) {
                var pane = new JEditorPane();
                pane.setContentType("text/html");
                var styles = ((javax.swing.text.html.HTMLEditorKit) pane.getEditorKit()).getStyleSheet();
                styles.addRule("p { margin-top: 0; margin-bottom: 10px; }");
                styles.addRule("h2 { margin-top: 0; margin-bottom: 12px; }");
                var section = GuideDialog.defaultSections().stream().filter(s -> s.getTitle() != null).toList();
                for (var s : section) {
                    if (!(topic.equals("ground") ? s.getTitle().contains("Наземный") : s.getTitle().contains("Состав"))) continue;
                    pane.setText(GuideFormatter.page(s.getTitle(), s.getBodyHtml()));
                    pane.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 16, 12, 16));
                    pane.setSize(800, 10);
                    pane.setSize(800, pane.getPreferredSize().height);
                    var img = new BufferedImage(800, Math.min(1500, pane.getHeight()), BufferedImage.TYPE_INT_RGB);
                    var g = img.createGraphics();
                    pane.paint(g);
                    g.dispose();
                    try {
                        javax.imageio.ImageIO.write(img, "png", new File(dir, "guide_" + topic + ".png"));
                    } catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                }
            }
        });
    }
}
