package com.vjstb.ledscheme.equipment.ui;
import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import com.vjstb.ledscheme.equipment.core.SiteChecklist;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
/** Answers propose equipment, quantities and actual models are confirmed by the engineer. */
final class QuestionnaireDialog extends JDialog {
    private boolean accepted;
    private List<Map<String,Object>> result=List.of();
    private final Map<String,Boolean> answers=new LinkedHashMap<>();
    private final Map<String,JComboBox<String>> controls=new LinkedHashMap<>();
    private final SiteChecklist.Config config;
    private final DefaultTableModel model=new DefaultTableModel(new String[]{"Добавить","Позиция","Количество, шт.","Условие"},0){
        public Class<?> getColumnClass(int c){return c==0?Boolean.class:String.class;}
        public boolean isCellEditable(int r,int c){return c<3;}
    };
    private List<SiteChecklist.Rule> active=List.of();
    QuestionnaireDialog(Window owner,String json,Map<String,Object> draft)throws Exception{
        super(owner,"Опросник площадки",ModalityType.APPLICATION_MODAL);setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        config=SiteChecklist.parse(json==null?SiteChecklist.defaults():json);
        JPanel root=new JPanel(new BorderLayout(8,8));root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));setContentPane(root);
        JPanel questions=new JPanel(new GridLayout(0,2,8,4));
        Map<String,Object> previous=map(draft.get("checklistAnswers"));
        for(var q:config.questions()){
            questions.add(new JLabel(q.label()));JComboBox<String> value=new JComboBox<>(new String[]{"Выберите ответ","Да","Нет"});
            if(previous.get(q.id()) instanceof Boolean b)value.setSelectedIndex(b?1:2);controls.put(q.id(),value);questions.add(value);
        }
        JPanel top=new JPanel(new BorderLayout());top.add(new JScrollPane(questions));JButton calculate=new JButton("Составить чеклист по ответам");top.add(calculate,BorderLayout.SOUTH);root.add(top,BorderLayout.NORTH);
        JTable table=new JTable(model);table.setRowHeight(28);table.putClientProperty("terminateEditOnFocusLost",true);table.getColumnModel().getColumn(2).setCellEditor(com.vjstb.ledscheme.ui.MathFields.integerCellEditor());root.add(new JScrollPane(table));
        JPanel bottom=new JPanel(new BorderLayout());bottom.add(new JLabel("Проверьте состав и задайте количество. Подбор точных моделей выполняется в списке."),BorderLayout.NORTH);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));JButton apply=new JButton("Применить чеклист"),cancel=new JButton("Отмена");actions.add(cancel);actions.add(apply);bottom.add(actions,BorderLayout.SOUTH);root.add(bottom,BorderLayout.SOUTH);apply.setEnabled(false);
        for(var c:controls.values())c.addActionListener(e->apply.setEnabled(false));
        calculate.addActionListener(e->{try{
            answers.clear();controls.forEach((id,control)->{if(control.getSelectedIndex()>0)answers.put(id,control.getSelectedIndex()==1);});
            active=SiteChecklist.evaluate(config,answers);model.setRowCount(0);
            for(var rule:active){var existing=rows(draft.get("lines")).stream().filter(l->l.get("sourceIds") instanceof List<?> ids&&ids.contains("questionnaire:"+rule.id())).findFirst().orElse(Map.of());
                model.addRow(new Object[]{true,existing.getOrDefault("text",rule.text()),existing.getOrDefault("quantity",rule.quantity())==null?"":existing.getOrDefault("quantity",rule.quantity()).toString(),config.questions().stream().filter(q->q.id().equals(rule.questionId())).findFirst().orElseThrow().label()+" — "+(rule.answer()?"Да":"Нет")});}
            apply.setEnabled(true);
        }catch(Exception ex){JOptionPane.showMessageDialog(this,ex.getMessage());}});
        cancel.addActionListener(e->dispose());apply.addActionListener(e->{try{
            if(table.isEditing()&&!table.getCellEditor().stopCellEditing())return;List<Map<String,Object>> selected=new ArrayList<>();
            for(int i=0;i<model.getRowCount();i++){if(!Boolean.TRUE.equals(model.getValueAt(i,0)))continue;
                String label=model.getValueAt(i,1).toString().strip();int qty=Integer.parseInt(model.getValueAt(i,2).toString());if(label.isBlank()||qty<=0)throw new IllegalArgumentException("Укажите положительное количество в строке "+(i+1));
                String marker="questionnaire:"+active.get(i).id();Map<String,Object> line=rows(draft.get("lines")).stream().filter(l->l.get("sourceIds") instanceof List<?> ids&&ids.contains(marker)).findFirst().map(l->new LinkedHashMap<>(l)).orElseGet(LinkedHashMap::new);
                if(!label.equals(line.get("text"))){line.remove("itemId");line.remove("characteristicId");line.remove("sourceKey");}
                line.putIfAbsent("lineId",UUID.randomUUID().toString());line.putAll(object("text",label,"quantity",qty,"unit","pcs","sourceIds",List.of(marker)));selected.add(line);
            }
            if(JOptionPane.showConfirmDialog(this,"Обновить позиции опросника в списке? Ручные строки и схемы сохранятся.","Чеклист",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
            result=selected;accepted=true;dispose();
        }catch(Exception ex){JOptionPane.showMessageDialog(this,"Проверьте количество: "+ex.getMessage());}});
        setSize(950,650);setLocationRelativeTo(owner);
    }
    boolean accepted(){return accepted;} List<Map<String,Object>> result(){return result;} Map<String,Boolean> answers(){return answers;}
}
