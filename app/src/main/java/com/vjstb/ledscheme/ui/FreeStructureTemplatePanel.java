package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.FreeStructure;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.PhysicalPart;
import com.vjstb.ledscheme.service.StructureOrient;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Metadata and connector frames only. Primitive editing is delegated to the planner's RoomPartsDialog. */
final class FreeStructureTemplatePanel extends JPanel {
    private final Template original;
    private final JTextField name = new JTextField(30);
    private List<PhysicalPart> parts;
    private final List<String> connectorIds = new ArrayList<>();
    private final DefaultTableModel rows;
    private final JTable table;
    private final JButton geometry = new JButton();
    private final JLabel error = new JLabel(" ");

    FreeStructureTemplatePanel(Template template) {
        super(new BorderLayout(8,8)); original=template;
        parts=template == null ? List.of(new PhysicalPart(t("body"),100,100,100,0,0,0,null)) : template.parts();
        name.setName("freeTemplateName"); name.setText(template == null ? "" : template.name());
        JPanel header=new JPanel(new BorderLayout(8,8));
        JLabel label=new JLabel(t("name")); label.setLabelFor(name);
        header.add(label,BorderLayout.WEST); header.add(name,BorderLayout.CENTER);
        geometry.setName("freeTemplateGeometry"); geometry.setToolTipText(t("geometryTip"));
        if(template!=null && (!template.partPoses().isEmpty() || !template.hiddenParts().isEmpty())) {
            geometry.setEnabled(false);geometry.setToolTipText(t("editInConstructor"));
        }
        geometry.addActionListener(e -> {
            var edited=RoomPartsDialog.showTemplate(SwingUtilities.getWindowAncestor(this),parts);
            if (edited != null) { parts=PhysicalPart.copyOf(edited); refreshGeometry(); }
        });
        header.add(geometry,BorderLayout.SOUTH); add(header,BorderLayout.NORTH);
        rows=new DefaultTableModel(new Object[]{t("connector"),t("group"),"X, mm","Y, mm","Z, mm",t("yaw"),t("pitch"),t("roll")},0) {
            @Override public Class<?> getColumnClass(int column) { return column < 2 ? String.class : Double.class; }
        };
        table=new JTable(rows); table.setName("freeTemplateConnectors");
        table.putClientProperty("terminateEditOnFocusLost",Boolean.TRUE);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(Math.max(24,table.getRowHeight()));
        table.getColumnModel().getColumn(0).setPreferredWidth(145);
        table.getColumnModel().getColumn(1).setPreferredWidth(145);
        if (template != null) for (Connector c : template.connectors()) addConnector(c);
        JPanel center=new JPanel(new BorderLayout(8,8));
        JLabel hint=new JLabel("<html>"+t("connectorHint")+"</html>");
        hint.setPreferredSize(new Dimension(760,64)); center.add(hint,BorderLayout.NORTH);
        center.add(new JScrollPane(table),BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
        JButton add=new JButton(t("addConnector")); add.setName("freeTemplateAddConnector");
        // Empty group is a draft value only; it is rejected before constructing a persisted Connector.
        add.addActionListener(e -> { if (!commitCell()) return; connectorIds.add(FreeStructure.newId());
            rows.addRow(new Object[]{t("connector"),"",0d,0d,0d,0d,0d,0d}); table.setRowSelectionInterval(rows.getRowCount()-1,rows.getRowCount()-1); });
        JButton remove=new JButton(t("removeConnector")); remove.setName("freeTemplateRemoveConnector");
        remove.addActionListener(e -> { if (!commitCell()) return; int row=table.getSelectedRow();
            if (row>=0) { connectorIds.remove(row); rows.removeRow(row); } });
        actions.add(add); actions.add(remove); center.add(actions,BorderLayout.SOUTH); add(center,BorderLayout.CENTER);
        error.setName("freeTemplateError"); error.setForeground(Palette.WARN); add(error,BorderLayout.SOUTH);
        setBorder(BorderFactory.createEmptyBorder(12,12,12,12)); setPreferredSize(new Dimension(880,410)); refreshGeometry();
    }
    private void refreshGeometry() { geometry.setText(UiText.get("freeStructure","geometry",parts.size())); }
    private void addConnector(Connector c) {
        connectorIds.add(c.connectorId()); Pose p=c.localPose();
        Pose r=new Pose(0,0,0,p.qx(),p.qy(),p.qz(),p.qw());
        Vec x=r.point(1,0,0), y=r.point(0,1,0), z=r.point(0,0,1);
        double[] a=StructureOrient.euler(new double[][]{{x.x(),y.x(),z.x()},{x.y(),y.y(),z.y()},{x.z(),y.z(),z.z()}});
        rows.addRow(new Object[]{c.name(),c.group(),p.x(),p.y(),p.z(),a[0],a[1],a[2]});
    }
    private boolean commitCell() { return !table.isEditing() || table.getCellEditor().stopCellEditing(); }
    Template read() {
        if (!commitCell()) throw new IllegalArgumentException(t("invalidNumber"));
        if (name.getText().isBlank()) throw new IllegalArgumentException(t("nameRequired"));
        if (parts.isEmpty()) throw new IllegalArgumentException(t("geometryRequired"));
        var connectors=new ArrayList<Connector>();
        for (int row=0; row<rows.getRowCount(); row++) {
            String n=String.valueOf(rows.getValueAt(row,0)).trim(), group=String.valueOf(rows.getValueAt(row,1)).trim();
            if (rows.getValueAt(row,0)==null || rows.getValueAt(row,1)==null || n.isBlank() || group.isBlank())
                throw new IllegalArgumentException(t("connectorRequired"));
            double[] v=new double[6];
            for (int k=0;k<6;k++) {
                Object value=rows.getValueAt(row,k+2);
                if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) throw new IllegalArgumentException(t("invalidNumber"));
                v[k]=number.doubleValue();
            }
            connectors.add(new Connector(connectorIds.get(row),n,group,Pose.of(v[0],v[1],v[2],v[3],v[4],v[5])));
        }
        return new Template(original==null ? FreeStructure.newId() : original.templateId(),original==null ? 1 : original.revision()+1,
                name.getText().trim(),parts,connectors,original==null?List.of():original.partPoses(),original==null?List.of():original.hiddenParts(),original==null?null:original.rowPair());
    }
    void showError(String message) { error.setText(message); }
    static String t(String key) { return UiText.get("freeStructure",key); }
}
