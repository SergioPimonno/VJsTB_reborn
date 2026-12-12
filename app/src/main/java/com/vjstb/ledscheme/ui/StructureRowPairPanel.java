package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.*;
import java.util.Objects;
import javax.swing.*;

/** Roles refer to actual authoring endpoints; picking one also highlights it in the same 3D view. */
final class StructureRowPairPanel extends JPanel {
    private record Choice(Endpoint endpoint,String label){@Override public String toString(){return label;}}
    private final JComboBox<Choice> left=new JComboBox<>(),right=new JComboBox<>();
    private final FreeStructureEditorPanel editor;
    private final AppModel.Listener listener=this::refresh;
    private boolean syncing;
    StructureRowPairPanel(FreeStructureEditorPanel editor,Template template){
        super(new BorderLayout(6,4));this.editor=editor;
        JPanel fields=new JPanel(new GridLayout(1,4,6,0));
        JLabel l=new JLabel(t("rowLeft")),r=new JLabel(t("rowRight"));l.setLabelFor(left);r.setLabelFor(right);
        left.setName("structure.rowLeft");right.setName("structure.rowRight");fields.add(l);fields.add(left);fields.add(r);fields.add(right);add(fields,BorderLayout.NORTH);
        JLabel hint=new JLabel("<html>"+t("rowPairHint")+"</html>");add(hint,BorderLayout.SOUTH);
        for(var box:java.util.List.of(left,right))box.addActionListener(e->{if(!syncing&&box.getSelectedItem() instanceof Choice c&&c.endpoint()!=null){
            Assembly a=editor.assembly();Endpoint p=c.endpoint();
            if(a!=null&&a.instances().stream().anyMatch(i->i.id().equals(p.instanceId())&&i.templateSnapshot().connectors().stream().anyMatch(x->x.connectorId().equals(p.connectorId()))))editor.select(p.instanceId(),p.connectorId());
        }});
        refresh();
        if(template!=null&&template.rowPair()!=null){String id=editor.assembly().instances().getFirst().id();
            restore(left,new Endpoint(id,template.rowPair().leftConnectorId()));restore(right,new Endpoint(id,template.rowPair().rightConnectorId()));}
        editor.model.addListener(listener);
    }
    private Endpoint selected(JComboBox<Choice> box){return box.getSelectedItem() instanceof Choice c?c.endpoint():null;}
    Endpoint left(){return selected(left);}Endpoint right(){return selected(right);}
    private void restore(JComboBox<Choice> box,Endpoint endpoint){
        for(int n=0;n<box.getItemCount();n++)if(Objects.equals(box.getItemAt(n).endpoint(),endpoint)){box.setSelectedIndex(n);return;}
        box.addItem(new Choice(endpoint,t("rowMissing")));box.setSelectedIndex(box.getItemCount()-1);
    }
    private void refresh(){if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::refresh);return;}
        syncing=true;Endpoint l=left(),r=right();
        for(var box:java.util.List.of(left,right)){box.removeAllItems();box.addItem(new Choice(null,t("rowNotAssigned")));
            Assembly a=editor.assembly();if(a!=null)for(Instance i:a.instances())for(Connector c:i.templateSnapshot().connectors()){
                boolean internal=a.joints().stream().anyMatch(j->j.aInstanceId().equals(i.id())&&j.aConnectorId().equals(c.connectorId())||j.bInstanceId().equals(i.id())&&j.bConnectorId().equals(c.connectorId()));
                if(!internal)box.addItem(new Choice(new Endpoint(i.id(),c.connectorId()),i.templateSnapshot().name()+" / "+c.name()));
            }
        }
        restore(left,l);restore(right,r);syncing=false;
    }
    void dispose(){editor.model.removeListener(listener);}
}
