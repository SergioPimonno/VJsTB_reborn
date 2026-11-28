package com.vjstb.ledscheme.equipment.ui;
import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** A reusable checklist saves only descriptions and quantities, never stale catalogue identities. */
final class ChecklistDialog extends JDialog {
    private List<Map<String,Object>> result=List.of();
    private final DefaultTableModel model=new DefaultTableModel(new String[]{"Включить","Позиция вне схем","Количество, шт."},0){
        public Class<?> getColumnClass(int c){return c==0?Boolean.class:String.class;}
    };
    private final JTable table=new JTable(model);
    ChecklistDialog(Window owner,Path file){
        super(owner,"Шаблон-чеклист площадки",ModalityType.APPLICATION_MODAL);setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root=new JPanel(new BorderLayout(8,8));root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));setContentPane(root);
        root.add(new JLabel("Отметьте нужные позиции и задайте количество. Шаблон можно редактировать и сохранять."),BorderLayout.NORTH);
        table.setRowHeight(28);table.putClientProperty("terminateEditOnFocusLost",true);table.getColumnModel().getColumn(2).setCellEditor(com.vjstb.ledscheme.ui.MathFields.integerCellEditor());root.add(new JScrollPane(table));
        try{if(Files.exists(file)){List<Map<String,Object>> saved=new ObjectMapper().readValue(file.toFile(),new TypeReference<>(){});for(var row:saved)model.addRow(new Object[]{false,row.get("text"),row.get("quantity").toString()});}
            else for(String label:List.of("Инструменты — комплект","Кабельные стяжки — упаковка","Маркировочная лента","Удлинитель","Запасной сигнальный кабель"))model.addRow(new Object[]{false,label,"1"});
        }catch(Exception ex){JOptionPane.showMessageDialog(this,"Не удалось прочитать шаблон: "+ex.getMessage());}
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));JButton add=new JButton("Добавить строку"),remove=new JButton("Удалить строку"),save=new JButton("Сохранить шаблон"),apply=new JButton("Добавить отмеченные"),cancel=new JButton("Отмена");
        for(JButton b:List.of(add,remove,save,apply,cancel))actions.add(b);root.add(actions,BorderLayout.SOUTH);
        add.addActionListener(e->model.addRow(new Object[]{true,"Новая позиция","1"}));remove.addActionListener(e->{if(table.getSelectedRow()>=0)model.removeRow(table.getSelectedRow());});cancel.addActionListener(e->dispose());
        save.addActionListener(e->{try{var values=values(false);Files.createDirectories(file.getParent());Path tmp=Files.createTempFile(file.getParent(),"checklist-",".json");try{new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(),values);Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}JOptionPane.showMessageDialog(this,"Шаблон сохранён");}catch(Exception ex){error(ex);}});
        apply.addActionListener(e->{try{result=values(true);dispose();}catch(Exception ex){error(ex);}});setSize(850,530);setLocationRelativeTo(owner);
    }
    List<Map<String,Object>> result(){return result;}
    private List<Map<String,Object>> values(boolean selected){
        if(table.isEditing())table.getCellEditor().stopCellEditing();List<Map<String,Object>> values=new ArrayList<>();
        for(int r=0;r<model.getRowCount();r++){if(selected&&!Boolean.TRUE.equals(model.getValueAt(r,0)))continue;String label=model.getValueAt(r,1).toString().strip();int qty=Integer.parseInt(model.getValueAt(r,2).toString().strip());if(label.isEmpty()||qty<=0)throw new IllegalArgumentException("Строка "+(r+1)+": нужны название и положительное целое количество");values.add(object("lineId",UUID.randomUUID().toString(),"text",label,"quantity",qty,"unit","pcs","sourceIds",List.of("checklist:manual")));}return values;
    }
    private void error(Exception ex){JOptionPane.showMessageDialog(this,ex.getMessage(),"Проверьте строку",JOptionPane.ERROR_MESSAGE);}
}
