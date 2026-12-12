package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.FreeStructure;
import com.vjstb.ledscheme.model.FreeStructure.Template;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import javax.swing.*;

/** Small local template-library entry; assembling in the interactive 3D window is a separate slice. */
public final class FreeStructureLibraryDialog extends JDialog {
    private final AppModel model;
    private final DefaultListModel<Template> entries=new DefaultListModel<>();
    private final JList<Template> list=new JList<>(entries);
    private final JLabel error=new JLabel(" ");

    FreeStructureLibraryDialog(Window owner, AppModel model) {
        super(owner,t("library"),ModalityType.APPLICATION_MODAL); this.model=model;
        list.setName("freeTemplateList"); list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(JList<?> l,Object value,int index,boolean selected,boolean focus) {
                Template item=(Template)value;
                return super.getListCellRendererComponent(l,item.name()+" · v"+item.revision(),index,selected,focus);
            }
        });
        JPanel content=new JPanel(new BorderLayout(8,8)); content.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        content.add(new JScrollPane(list),BorderLayout.CENTER);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
        JButton create=button("new",() -> edit(null));
        JButton edit=button("edit",() -> { if(list.getSelectedValue()!=null) edit(list.getSelectedValue()); });
        JButton copy=button("copy",() -> {
            Template source=list.getSelectedValue(); if(source==null)return;
            Template duplicate=new Template(FreeStructure.newId(),1,source.name()+" "+t("copySuffix"),source.parts(),source.connectors(),source.partPoses(),source.hiddenParts(),source.rowPair());
            model.saveFreeStructureTemplate(duplicate); refresh(duplicate.templateId());
        });
        JButton remove=button("remove",() -> {
            Template selected=list.getSelectedValue(); if(selected==null)return;
            if(JOptionPane.showConfirmDialog(this,t("removeConfirm"),selected.name(),JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION) {
                model.deleteFreeStructureTemplate(selected.templateId()); refresh(null);
            }
        });
        list.addListSelectionListener(e -> { boolean selected=list.getSelectedValue()!=null;
            edit.setEnabled(selected); copy.setEnabled(selected); remove.setEnabled(selected); });
        buttons.add(create); buttons.add(edit); buttons.add(copy); buttons.add(remove);
        JButton close=button("close",this::dispose); buttons.add(close);
        JPanel bottom=new JPanel(new BorderLayout(0,8)); bottom.add(buttons,BorderLayout.NORTH);
        error.setForeground(Palette.WARN); bottom.add(error,BorderLayout.SOUTH); content.add(bottom,BorderLayout.SOUTH);
        setContentPane(content); setDefaultCloseOperation(DISPOSE_ON_CLOSE); setMinimumSize(new Dimension(620,340));
        setSize(700,430); refresh(null); edit.setEnabled(false); copy.setEnabled(false); remove.setEnabled(false);
        getRootPane().registerKeyboardAction(e -> dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        setLocationRelativeTo(owner);
    }
    private JButton button(String key,Runnable action) {
        JButton b=new JButton(t(key)); b.setName("freeLibrary."+key);
        b.addActionListener(e -> { try { action.run(); error.setText(" "); } catch(RuntimeException failure){ error.setText(failure.getMessage()); } });
        return b;
    }
    private void refresh(String id) {
        entries.clear(); model.getFreeStructureTemplates().forEach(entries::addElement);
        for(int i=0;i<entries.size();i++) if(entries.get(i).templateId().equals(id))list.setSelectedIndex(i);
    }
    private void edit(Template existing) {
        JDialog dialog=new JDialog(this,existing==null?t("new"):t("edit"),ModalityType.APPLICATION_MODAL);
        var editor=new FreeStructureTemplatePanel(existing);
        dialog.add(editor,BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton save=new JButton(t("save")); save.setName("freeTemplateSave");
        save.addActionListener(e -> { try { Template updated=editor.read(); model.saveFreeStructureTemplate(updated);
            refresh(updated.templateId()); dialog.dispose(); } catch(RuntimeException failure){ editor.showError(failure.getMessage()); } });
        JButton cancel=new JButton(t("cancel")); cancel.addActionListener(e -> dialog.dispose());
        actions.add(save); actions.add(cancel); dialog.add(actions,BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(DISPOSE_ON_CLOSE); dialog.getRootPane().setDefaultButton(save);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack(); dialog.setMinimumSize(new Dimension(880,470)); dialog.setLocationRelativeTo(this); dialog.setVisible(true);
    }
    public static void showWindow(Window owner,AppModel model) { new FreeStructureLibraryDialog(owner,model).setVisible(true); }
}
