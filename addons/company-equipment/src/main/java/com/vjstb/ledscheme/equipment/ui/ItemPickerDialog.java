package com.vjstb.ledscheme.equipment.ui;
import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Search stays open while the engineer compares alternatives; selection is always explicit. */
final class ItemPickerDialog extends JDialog {
    private Map<String,Object> answer=Map.of();
    private List<Map<String,Object>> candidates=List.of();
    private final JTable table=new JTable();
    private final JTextField query=new JTextField(30), warehouse=new JTextField(14);
    private final JLabel status=new JLabel("Введите часть модели или артикул; склад фильтрует результаты.");
    private final JButton search=new JButton("Найти"), select=new JButton("Выбрать позицию");
    private final JCheckBox remember=new JCheckBox("Запомнить соответствие модели"), replace=new JCheckBox("Разрешить замену сохранённого соответствия");
    private final EquipmentService service; private final Map<String,Object> draft;
    ItemPickerDialog(Window owner,EquipmentService service,Map<String,Object> draft,String initial,String sourceKey){
        super(owner,"Подбор позиции / аналога",ModalityType.APPLICATION_MODAL);this.service=service;this.draft=draft;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);query.setText(initial);
        JPanel root=new JPanel(new BorderLayout(8,8));root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));setContentPane(root);
        JPanel top=new JPanel(new FlowLayout(FlowLayout.LEFT));top.add(new JLabel("Поиск"));top.add(query);top.add(new JLabel("Склад / раздел"));top.add(warehouse);top.add(search);root.add(top,BorderLayout.NORTH);
        table.setAutoCreateRowSorter(true);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setRowHeight(28);root.add(new JScrollPane(table));
        JPanel bottom=new JPanel();bottom.setLayout(new BoxLayout(bottom,BoxLayout.Y_AXIS));bottom.add(status);bottom.add(new JLabel("Проверьте модель, длину, разъёмы и комплектность. Выбор аналога не меняет схему."));
        remember.setEnabled(!sourceKey.isBlank()&&!"catalogue".equals(draft.get("mode")));replace.setEnabled(false);remember.addActionListener(e->{replace.setEnabled(remember.isSelected());if(!remember.isSelected())replace.setSelected(false);});
        bottom.add(remember);bottom.add(replace);JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));JButton cancel=new JButton("Отмена");actions.add(cancel);actions.add(select);bottom.add(actions);root.add(bottom,BorderLayout.SOUTH);
        cancel.addActionListener(e->dispose());search.addActionListener(e->search());query.addActionListener(e->search());warehouse.addActionListener(e->search());
        select.setEnabled(false);table.getSelectionModel().addListSelectionListener(e->select.setEnabled(table.getSelectedRow()>=0&&search.isEnabled()));
        select.addActionListener(e->{int index=table.getSelectedRow();if(index<0)return;
            if(replace.isSelected()&&JOptionPane.showConfirmDialog(this,"Заменить сохранённое соответствие?","Карта моделей",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
            answer=copy(candidates.get(table.convertRowIndexToModel(index)));answer.put("_rememberMapping",remember.isSelected());answer.put("_replaceMapping",replace.isSelected());dispose();});
        setSize(1120,650);setLocationRelativeTo(owner);search();
    }
    Map<String,Object> result(){return answer;}
    private String stock(Map<String,Object> item){
        if(item.get("reportedQuantities")instanceof Map<?,?> r)return "≈ "+r.get("free")+" (из отчёта)";
        return rows(item.get("stocks")).stream().map(s->warehouseName(text(s,"warehouseId"))+": "+s.get("availableQuantity")).collect(java.util.stream.Collectors.joining("; "));
    }
    private String warehouseName(String id){return rows(draft.get("warehouses")).stream().filter(w->id.equals(w.get("warehouseId"))).map(w->text(w,"name")).findFirst().orElse(id);}
    private String location(Map<String,Object> item){String label=text(item,"reportedWarehouse");return !label.isBlank()?label:item.get("groupPath")==null?"":item.get("groupPath").toString();}
    private void search(){String text=query.getText(),filter=warehouse.getText().strip().toLowerCase(Locale.ROOT);search.setEnabled(false);select.setEnabled(false);status.setText("Поиск");
        new SwingWorker<Map<String,Object>,Void>(){
            protected Map<String,Object> doInBackground(){return service.call("equipment.search",object("snapshotId",draft.get("snapshotId"),"query",text,"limit",200));}
            protected void done(){if(!isDisplayable())return;search.setEnabled(true);try{
                var found=rows(get().get("items"));candidates=found.stream().filter(i->filter.isEmpty()||(location(i)+" "+stock(i)).toLowerCase(Locale.ROOT).contains(filter)).toList();
                DefaultTableModel model=new DefaultTableModel(new String[]{"Код","Название","Характеристика","Склад / раздел","Остатки","Строка файла"},0){public boolean isCellEditable(int r,int c){return false;}};
                for(var item:candidates)model.addRow(new Object[]{item.get("code"),item.get("name"),item.get("variantName"),location(item),stock(item),item.get("sourceRow")});table.setModel(model);
                status.setText("Найдено: "+candidates.size()+(found.size()>=200?". Показаны первые 200; уточните запрос.":". Выберите строку."));
            }catch(Exception ex){status.setText("Ошибка: "+ex.getMessage());}}
        }.execute();
    }
}
