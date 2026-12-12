package com.vjstb.ledscheme.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Measured export-only key. Callers reserve its height outside the drawing before scaling. */
final class DiagramLegend {
    private DiagramLegend() { }

    record Layout(Font font, List<String> lines, int lineHeight, int ascent, int height) {
        void paint(Graphics2D graphics, int x, int y, Color color) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(color);
                g.setFont(font);
                for (int i = 0; i < lines.size(); i++)
                    g.drawString(lines.get(i), x, y + ascent + i * lineHeight);
            } finally { g.dispose(); }
        }
    }

    static Layout layout(int width, int size, List<String> paragraphs) {
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, size);
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            FontMetrics fm = g.getFontMetrics(font);
            List<String> lines = new ArrayList<>();
            for (String paragraph : paragraphs) {
                for (String explicitLine : paragraph.split("\\R", -1)) {
                    StringBuilder line = new StringBuilder();
                    for (String word : explicitLine.split("\\s+")) {
                        if (word.isEmpty()) continue;
                        if (!line.isEmpty() && fm.stringWidth(line + " " + word) > width) {
                            lines.add(line.toString()); line.setLength(0);
                        }
                        if (!line.isEmpty()) line.append(' ');
                        for (int cp : word.codePoints().toArray()) {
                            String ch = new String(Character.toChars(cp));
                            if (!line.isEmpty() && fm.stringWidth(line + ch) > width) {
                                lines.add(line.toString()); line.setLength(0);
                            }
                            line.append(ch);
                        }
                    }
                    lines.add(line.toString());
                }
            }
            int lineHeight = fm.getHeight() + 3;
            return new Layout(font, List.copyOf(lines), lineHeight, fm.getAscent(), lines.size() * lineHeight);
        } finally { g.dispose(); }
    }
}
