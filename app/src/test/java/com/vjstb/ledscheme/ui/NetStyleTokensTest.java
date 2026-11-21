package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import java.awt.Color;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Extended colour tokens derive from the four base colours; text can be upper-cased and spaced out. */
class NetStyleTokensTest {
    private static NetNode net(String json) throws Exception {
        return NetCodec.parse(new ObjectMapper().readTree(json));
    }

    @Test
    void extendedTokensAndTextStyleWork() throws Exception {
        var node = net("{\"type\":\"column\",\"children\":[{\"type\":\"text\",\"params\":{\"text\":\"screens\"},"
                + "\"style\":{\"fg\":\"$mute\",\"border\":\"$line\",\"bg\":\"$raise\",\"upper\":true,\"tracking\":8}},"
                + "{\"type\":\"led\",\"params\":{\"on\":\"true\",\"glow\":false}}]}");
        var shell = new NetShell(node, Map.of("background", "#101010", "surface", "#202020", "text", "#F0F0F0", "accent", "#FF6B9A"));
        SwingUtilities.invokeAndWait(() -> shell.install(new NetShellTest.Fake(StageSwitcher.SETUP)));
        JLabel label = (JLabel) NetView.flatten(shell.root()).stream().filter(JLabel.class::isInstance).findFirst().orElseThrow();
        assertEquals("SCREENS", label.getText());
        assertNotNull(label.getFont().getAttributes().get(java.awt.font.TextAttribute.TRACKING));
        Color mute = label.getForeground();
        assertTrue(mute.getRed() > 0x10 && mute.getRed() < 0xF0, "mute sits between background and text: " + mute);
    }
}
