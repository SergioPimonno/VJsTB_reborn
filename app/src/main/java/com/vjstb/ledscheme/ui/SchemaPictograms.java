package com.vjstb.ledscheme.ui;

import com.github.weisj.jsvg.geometry.path.BuildHistory;
import com.github.weisj.jsvg.geometry.path.PathParser;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.*;
import java.awt.geom.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import javax.swing.*;

/** Pictogrammers 7.4.47: local paths shared by canvas, palette and vector PDF. */
final class SchemaPictograms {
    private SchemaPictograms() { }
    private static final ConcurrentHashMap<String,Shape> PATHS = new ConcurrentHashMap<>();
    static String t(String key) { return UiText.get("diagramPictograms",key); }

    static Shape shape(String id) {
        if (id == null || !SchemaPictogram.ICONS.contains(id)) return null;
        return PATHS.computeIfAbsent(id, key -> {
            try (var in = SchemaPictograms.class.getResourceAsStream("/icons/mdi/"+key+".svg")) {
                if (in == null) throw new IllegalStateException("Missing local pictogram: "+key);
                String svg = new String(in.readAllBytes(),StandardCharsets.UTF_8);
                var matcher = Pattern.compile("<path\\b[^>]*\\sd=\"([^\"]+)\"").matcher(svg);
                Path2D path = new Path2D.Double(); int count = 0;
                while (matcher.find()) {
                    BuildHistory history = new BuildHistory();
                    for (var command : new PathParser(matcher.group(1)).parsePathCommand()) command.appendPath(path,history);
                    count++;
                }
                if (count == 0) throw new IllegalStateException("Empty local pictogram: "+key);
                return path;
            } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        });
    }

    static Icon icon(String id) {
        return new Icon() {
            public int getIconWidth() { return 28; }
            public int getIconHeight() { return 28; }
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D)graphics.create();
                try { g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.translate(x+2,y+2); g.setColor(c.getForeground()); var path=shape(id); if(path!=null)g.fill(path);
                } finally { g.dispose(); }
            }
        };
    }

    static final class Editor extends JPanel {
        final JList<String> icons = new JList<>(SchemaPictogram.ICONS.toArray(String[]::new));
        final JTextField label = new JTextField();
        final JSpinner x,y,width,height;
        final SchemaPictogram value;
        Editor(Component parent, SettingsManager settings, SchemaNode node) {
            super(new BorderLayout(8,8));
            value = node == null ? new SchemaPictogram() : node.getPictogram().copy();
            if (node == null) value.color = Palette.TEXT.getRGB();
            icons.setName("schema.pictogram.palette"); icons.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            icons.getAccessibleContext().setAccessibleName(t("palette"));
            icons.setLayoutOrientation(JList.HORIZONTAL_WRAP); icons.setVisibleRowCount(7);
            icons.setFixedCellWidth(230); icons.setFixedCellHeight(38);
            icons.setCellRenderer(new DefaultListCellRenderer() {
                public Component getListCellRendererComponent(JList<?> list,Object id,int index,boolean selected,boolean focus) {
                    JLabel cell=(JLabel)super.getListCellRendererComponent(list,t("icon."+id),index,selected,focus);
                    cell.setIcon(icon(String.valueOf(id))); cell.setIconTextGap(10); return cell;
                }
            });
            icons.setSelectedValue(value.iconId,true);
            var scroll=new JScrollPane(icons); scroll.setPreferredSize(new Dimension(485,280)); add(scroll,BorderLayout.CENTER);
            label.setName("schema.pictogram.label"); label.setText(node==null ? "" : node.getLabel());
            x=number(node==null?60:node.getX(),-1000000); y=number(node==null?60:node.getY(),-1000000);
            width=number(node==null?120:node.getWidth(),32); height=number(node==null?110:node.getHeight(),32);
            x.setEnabled(node==null||!node.isPositionLocked());y.setEnabled(x.isEnabled());
            JPanel fields=new JPanel(new GridLayout(0,2,8,6));
            field(fields,t("label"),label); field(fields,"X",x); field(fields,"Y",y);
            field(fields,t("width"),width); field(fields,t("height"),height);
            JButton color=new JButton(t("color")); color.setName("schema.pictogram.color");
            color.addActionListener(e->{Color chosen=UiKit.showColorChooser(parent,t("color"),new Color(value.color),settings);
                if(chosen!=null)value.color=chosen.getRGB();}); fields.add(color);
            add(fields,BorderLayout.SOUTH);
        }
        private static JSpinner number(double value,double min) {return new JSpinner(new SpinnerNumberModel(Math.max(min,value),min,1000000,1d));}
        private static void field(JPanel panel,String text,JComponent field) {
            JLabel label=new JLabel(text);label.setLabelFor(field);panel.add(label);panel.add(field);
        }
        private static double number(JSpinner value) {return ((Number)value.getValue()).doubleValue();}
        void apply(AppModel model,SchemaMode mode,SchemaNode node) {
            value.iconId=icons.getSelectedValue();
            if(node==null)model.addSchemaPictogram(mode,value,label.getText(),number(x),number(y),number(width),number(height));
            else model.updateSchemaPictogram(node,value,label.getText(),number(x),number(y),number(width),number(height));
        }
    }

    static void edit(Component parent,AppModel model,SettingsManager settings,SchemaMode mode,SchemaNode node) {
        Editor editor=new Editor(parent,settings,node);
        while(JOptionPane.showConfirmDialog(parent,editor,node==null?t("add"):t("edit"),
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
            if(editor.icons.getSelectedValue()==null) {JOptionPane.showMessageDialog(parent,t("select"));continue;}
            editor.apply(model,mode,node);return;
        }
    }

    private static double captionHeight(SchemaNode node) {
        return node.getLabel() == null || node.getLabel().isBlank() ? 0 : 22;
    }

    private static double iconSize(SchemaNode node) {
        return Math.max(1, Math.min(node.getWidth() - 12, node.getHeight() - 12 - captionHeight(node)));
    }

    /** The selection rectangle includes transparent padding. Terminate at the visible icon
     * instead. A bottom approach stops below the caption so the line never crosses text. */
    static double[] anchor(SchemaNode node, NodeSide side) {
        double size = iconSize(node);
        double x = node.getX() + node.getWidth() / 2, y = node.getY() + 6 + size / 2;
        return switch (side) {
            case LEFT -> new double[]{x - size / 2, y};
            case RIGHT -> new double[]{x + size / 2, y};
            case TOP -> new double[]{x, y - size / 2};
            case BOTTOM -> new double[]{x, captionHeight(node) == 0 ? y + size / 2 : node.getY() + node.getHeight()};
        };
    }

    static void paint(Graphics2D graphics,SchemaNode node,boolean selected,Color selection,Color handle) {
        Graphics2D g=(Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            var value=node.getPictogram();var path=shape(value.iconId);
            double caption=captionHeight(node);
            double size=iconSize(node);
            AffineTransform transform=new AffineTransform();
            transform.translate(node.getX()+(node.getWidth()-size)/2,node.getY()+6);transform.scale(size/24,size/24);
            Color color = new Color(value.color);
            // A pale screen icon and its label would otherwise disappear on a white print sheet.
            if (ExportRendering.isPrint() && color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114 > 180000)
                color = color.darker().darker();
            g.setColor(color);
            if(path!=null) {
                Shape ink=transform.createTransformedShape(path);
                if(!PictogramPdfLayers.capture(g,ink))g.fill(ink);
            } else {
                g.draw(new Rectangle2D.Double(node.getX()+6,node.getY()+6,node.getWidth()-12,node.getHeight()-12));
                g.drawString(t("missing"),(float)node.getX()+8,(float)node.getY()+22);
            }
            if(caption>0) {
                g.setFont(new Font("Dialog",Font.PLAIN,node.getFontSize()==null?14:node.getFontSize()));
                Shape outline=g.getFont().createGlyphVector(g.getFontRenderContext(),node.getLabel()).getOutline();
                var bounds=outline.getBounds2D(); double scale=Math.min(1,(node.getWidth()-12)/Math.max(1,bounds.getWidth()));
                AffineTransform text=new AffineTransform();text.translate(node.getX()+(node.getWidth()-bounds.getWidth()*scale)/2,
                        node.getY()+node.getHeight()-7);text.scale(scale,scale);text.translate(-bounds.getX(),0);
                g.fill(text.createTransformedShape(outline));
            }
            if(selected) {
                g.setColor(selection);g.setStroke(new BasicStroke(2));
                g.draw(new Rectangle2D.Double(node.getX(),node.getY(),node.getWidth(),node.getHeight()));
                int x=(int)(node.getX()+node.getWidth()),y=(int)(node.getY()+node.getHeight());g.setColor(handle);
                g.fillPolygon(new int[]{x-12,x,x},new int[]{y,y-12,y},3);
            }
        } finally {g.dispose();}
    }
}
