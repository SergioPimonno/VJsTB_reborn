package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.*;
import java.awt.font.*;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Shared properties and rendering for notes in both diagram stages and renderers. */
final class SchemaNotes {
    private SchemaNotes() { }
    static String t(String key) { return UiText.get("diagramNotes", key); }

    static JTextArea textArea(String value) {
        JTextArea text = new JTextArea(value, 10, 48);
        text.setLineWrap(true); text.setWrapStyleWord(true);
        text.setName("diagram.note.text");
        text.getAccessibleContext().setAccessibleName(t("text"));
        return text;
    }

    static void editEdge(Component parent, AppModel model, SchemaEdge edge) {
        JTextArea text = textArea(edge.getNote());
        if (JOptionPane.showConfirmDialog(parent, new JScrollPane(text), t("edge.title"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION)
            model.setSchemaEdgeNote(edge, text.getText());
    }

    static void edit(Component parent, AppModel model, SettingsManager settings, SchemaMode mode, SchemaNode node) {
        SchemaNote note = node == null ? new SchemaNote() : node.getNote().copy();
        JTextArea text = textArea(note.text);
        JComboBox<String> family = new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        family.setEditable(true); family.setSelectedItem(note.fontFamily);
        JSpinner size = spinner(note.fontSize, 6, 96);
        size.setName("diagram.note.fontSize");
        JCheckBox bold = new JCheckBox(t("bold"), note.bold);
        JComboBox<String> align = new JComboBox<>(new String[]{t("left"),t("center"),t("right")});
        align.setName("diagram.note.alignment");
        align.setSelectedIndex("CENTER".equals(note.alignment) ? 1 : "RIGHT".equals(note.alignment) ? 2 : 0);
        JCheckBox rounded = new JCheckBox(t("rounded"), note.rounded);
        JSpinner x = spinner(node == null ? 60 : node.getX(), -1000000, 1000000);
        JSpinner y = spinner(node == null ? 60 : node.getY(), -1000000, 1000000);
        JSpinner width = spinner(node == null ? 320 : node.getWidth(), 40, 1000000);
        JSpinner height = spinner(node == null ? 180 : node.getHeight(), 30, 1000000);
        width.setName("diagram.note.width"); height.setName("diagram.note.height");
        x.setEnabled(node == null || !node.isPositionLocked()); y.setEnabled(x.isEnabled());
        JPanel properties = new JPanel(new GridLayout(0,2,8,6));
        add(properties,t("font"),family); add(properties,t("size"),size);
        add(properties,t("alignment"),align); properties.add(bold); properties.add(rounded);
        add(properties,"X",x); add(properties,"Y",y); add(properties,t("width"),width); add(properties,t("height"),height);
        properties.add(color(parent,settings,t("ink"),note.textColor,c -> note.textColor=c));
        properties.add(color(parent,settings,t("background"),note.backgroundColor,c -> note.backgroundColor=c));
        properties.add(color(parent,settings,t("border"),note.borderColor,c -> note.borderColor=c));
        JButton fit = new JButton(t("fit"));
        fit.setToolTipText(t("fit.tip"));
        fit.addActionListener(e -> {
            note.text=text.getText(); note.fontFamily=String.valueOf(family.getSelectedItem());
            note.fontSize=((Number)size.getValue()).intValue(); note.bold=bold.isSelected();
            height.setValue(Math.max(30, Math.ceil(contentHeight(note, ((Number)width.getValue()).doubleValue())+20)));
        });
        properties.add(fit);
        JPanel body = new JPanel(new BorderLayout(8,8));
        body.add(new JScrollPane(text),BorderLayout.CENTER); body.add(properties,BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(parent, body, node == null ? t("add") : t("edit"),
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        note.text=text.getText(); note.fontFamily=String.valueOf(family.getSelectedItem());
        note.fontSize=((Number)size.getValue()).intValue(); note.bold=bold.isSelected();
        note.alignment=new String[]{"LEFT","CENTER","RIGHT"}[align.getSelectedIndex()]; note.rounded=rounded.isSelected();
        if (node == null) model.addSchemaNote(mode,note,value(x),value(y),value(width),value(height));
        else model.updateSchemaNote(node,note,value(x),value(y),value(width),value(height));
    }

    private static double value(JSpinner spinner) { return ((Number)spinner.getValue()).doubleValue(); }
    private static JSpinner spinner(double value, double min, double max) {
        return new JSpinner(new SpinnerNumberModel(Math.max(min,Math.min(max,value)),min,max,1d));
    }
    private static void add(JPanel panel, String label, JComponent field) {
        JLabel caption = new JLabel(label); caption.setLabelFor(field); panel.add(caption); panel.add(field);
    }
    private static JButton color(Component parent, SettingsManager settings, String label, int rgb, java.util.function.IntConsumer change) {
        JButton button = new JButton(label); button.putClientProperty("note.color",rgb);
        button.setToolTipText(String.format("#%06X",rgb & 0xffffff));
        button.addActionListener(e -> { Color chosen = UiKit.showColorChooser(parent,label,new Color((Integer)button.getClientProperty("note.color")),settings);
            if (chosen != null) { button.putClientProperty("note.color",chosen.getRGB());
                button.setToolTipText(String.format("#%06X",chosen.getRGB() & 0xffffff));change.accept(chosen.getRGB()); } });
        return button;
    }

    private static Font font(SchemaNote note) {
        return new Font(note.fontFamily == null ? "Dialog" : note.fontFamily, note.bold ? Font.BOLD : Font.PLAIN,
                Math.max(6,Math.min(96,note.fontSize)));
    }
    static List<TextLayout> lines(SchemaNote note, double width, FontRenderContext context) {
        List<TextLayout> lines = new ArrayList<>(); Font font=font(note);
        for (String paragraph : (note.text == null ? "" : note.text).split("\\R",-1)) {
            if (paragraph.isEmpty()) { lines.add(new TextLayout(" ",font,context)); continue; }
            AttributedString attributed = new AttributedString(paragraph);
            attributed.addAttribute(TextAttribute.FONT,font);
            LineBreakMeasurer measure = new LineBreakMeasurer(attributed.getIterator(),context);
            while (measure.getPosition() < paragraph.length()) lines.add(measure.nextLayout((float)Math.max(1,width-20)));
        }
        return lines;
    }
    static double contentHeight(SchemaNote note, double width) {
        return lines(note,width,new FontRenderContext(null,true,true)).stream()
                .mapToDouble(l -> l.getAscent()+l.getDescent()+l.getLeading()).sum();
    }
    static void paint(Graphics2D graphics, SchemaNode node, boolean selected, Color selection, Color handle) {
        Graphics2D g=(Graphics2D)graphics.create();
        try {
            SchemaNote note=node.getNote(); int x=(int)node.getX(),y=(int)node.getY(),w=(int)node.getWidth(),h=(int)node.getHeight();
            int arc=note.rounded ? 16 : 0;
            g.setColor(new Color(note.backgroundColor)); g.fillRoundRect(x,y,w,h,arc,arc);
            g.setColor(selected ? selection : new Color(note.borderColor)); g.setStroke(new BasicStroke(selected ? 2.5f : 1.4f));
            g.drawRoundRect(x,y,w,h,arc,arc);
            List<TextLayout> lines=lines(note,w,g.getFontRenderContext());
            double total=lines.stream().mapToDouble(l -> l.getAscent()+l.getDescent()+l.getLeading()).sum();
            double scale=Math.min(1,Math.max(1,h-20)/Math.max(1,total));
            g.translate(x+10,y+10); g.scale(scale,scale); g.setColor(new Color(note.textColor));
            float top=0;
            for (TextLayout line:lines) {
                top+=line.getAscent();
                double spare=Math.max(0,(w-20)/scale-line.getAdvance());
                float left=(float)("CENTER".equals(note.alignment) ? spare/2 : "RIGHT".equals(note.alignment) ? spare : 0);
                line.draw(g,left,top); top+=line.getDescent()+line.getLeading();
            }
        } finally { g.dispose(); }
        if (selected) {
            int x=(int)(node.getX()+node.getWidth()),y=(int)(node.getY()+node.getHeight());
            graphics.setColor(handle); graphics.fillPolygon(new int[]{x-12,x,x},new int[]{y,y-12,y},3);
        }
    }
}
