package com.vjstb.ledscheme.equipment.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.equipment.importer.MappedWorkbook;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Preview and explicit mapping, followed by a complete validation before importing anything. */
final class ImportMappingDialog extends JDialog {
    private final Path file, settings;
    private final String profile;
    private final JComboBox<String> sheets=new JComboBox<>();
    private final JSpinner first=new JSpinner(new SpinnerNumberModel(2,1,100021,1)), last=new JSpinner(new SpinnerNumberModel(100000,1,100021,1));
    private final JTextField warehouse=new JTextField(20), prefix=new JTextField(15), skip=new JTextField(15);
    private final JTextArea warehouseNames=new JTextArea(2,25), ignoredNames=new JTextArea(2,25);
    private final Map<String,JComboBox<String>> columns=new LinkedHashMap<>();
    private final JTable table=new JTable();
    private final JLabel status=new JLabel("Выберите столбцы. Показаны первые 200 строк; проверяется весь диапазон.");
    private final JButton validate=new JButton("Проверить и импортировать"), save=new JButton("Сохранить настройку"), load=new JButton("Загрузить настройку");
    private final Consumer<Map<String,Object>> accept;
    private boolean loading;
    ImportMappingDialog(Window owner,Path file,String profile,Path settings,Consumer<Map<String,Object>> accept) {
        super(owner,"Настройка выгрузки 1С",ModalityType.APPLICATION_MODAL);
        this.file=file;this.profile=profile;this.settings=settings;this.accept=accept;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root=new JPanel(new BorderLayout(8,8));root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));setContentPane(root);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel range=new JPanel(new FlowLayout(FlowLayout.LEFT));range.add(new JLabel("Лист"));range.add(sheets);
        range.add(new JLabel("Первая строка данных"));range.add(first);range.add(new JLabel("Последняя"));range.add(last);top.add(range);
        JPanel mapping=new JPanel(new GridLayout(3,6,6,6));
        String[] labels={"Название *","Артикул","Склад","Всего","Ремонт","На складе","В работе","Резерв","Свободно"};
        for(int i=0;i<MappedWorkbook.FIELDS.size();i++){
            JComboBox<String> combo=new JComboBox<>();combo.addItem("Не задано");
            for(int c=0;c<100;c++)combo.addItem(org.apache.poi.ss.util.CellReference.convertNumToColString(c));
            columns.put(MappedWorkbook.FIELDS.get(i),combo);mapping.add(new JLabel(labels[i]));mapping.add(combo);
        }
        top.add(mapping);
        JPanel rules=new JPanel(new GridLayout(5,2,6,4));
        rules.add(new JLabel("Склад для всего файла (если нет столбца)"));rules.add(warehouse);
        rules.add(new JLabel("Строка названия начинается с → новый склад"));rules.add(prefix);
        rules.add(new JLabel("Пропускать названия с префиксом (например, Итого)"));rules.add(skip);
        rules.add(new JLabel("Точные названия складов в наименовании (по одному в строке)"));rules.add(new JScrollPane(warehouseNames));
        rules.add(new JLabel("Пропускать заголовки (по одному в строке)"));rules.add(new JScrollPane(ignoredNames));top.add(rules);
        JPanel rowRules=new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton markWarehouse=new JButton("Выбранная строка — склад"), markIgnored=new JButton("Выбранная строка — заголовок");
        rowRules.add(markWarehouse);rowRules.add(markIgnored);top.add(rowRules);
        markWarehouse.addActionListener(e->markRow(warehouseNames));markIgnored.addActionListener(e->markRow(ignoredNames));
        warehouseNames.setToolTipText("Точное совпадение без учёта регистра. Склад действует до следующей строки склада.");
        root.add(top,BorderLayout.NORTH);table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);table.setRowHeight(25);root.add(new JScrollPane(table));
        JPanel bottom=new JPanel(new BorderLayout());bottom.add(status,BorderLayout.NORTH);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.add(load);actions.add(save);actions.add(validate);JButton cancel=new JButton("Отмена");actions.add(cancel);bottom.add(actions,BorderLayout.SOUTH);root.add(bottom,BorderLayout.SOUTH);
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(first);com.vjstb.ledscheme.ui.MathFields.enableExpressions(last);
        cancel.addActionListener(e->dispose());sheets.addActionListener(e->{if(!loading)preview((String)sheets.getSelectedItem());});
        load.addActionListener(e->load());save.addActionListener(e->save());validate.addActionListener(e->validateFile());
        setSize(1120,740);setLocationRelativeTo(owner);preview(null);
    }
    private MappedWorkbook.Recipe recipe(){
        try{first.commitEdit();last.commitEdit();}catch(java.text.ParseException ex){throw new IllegalArgumentException("Проверьте номера строк",ex);}
        Map<String,Integer> selected=new LinkedHashMap<>();columns.forEach((key,combo)->{if(combo.getSelectedIndex()>0)selected.put(key,combo.getSelectedIndex()-1);});
        return new MappedWorkbook.Recipe((String)sheets.getSelectedItem(),((Number)first.getValue()).intValue(),((Number)last.getValue()).intValue(),selected,warehouse.getText(),prefix.getText(),skip.getText(),warehouseNames.getText().lines().filter(v->!v.isBlank()).toList(),ignoredNames.getText().lines().filter(v->!v.isBlank()).toList());
    }
    private void markRow(JTextArea target){
        int r=table.getSelectedRow(), c=columns.get("name").getSelectedIndex();
        if(r<0||c<=0||c>=table.getColumnCount()){error(new IllegalArgumentException("Назначьте столбец названия и выберите строку предпросмотра"));return;}
        Object raw=table.getValueAt(r,c);String name=raw==null?"":raw.toString().strip();
        if(name.isEmpty()){error(new IllegalArgumentException("В выбранной строке нет названия"));return;}
        if(target.getText().lines().noneMatch(v->v.strip().equalsIgnoreCase(name)))target.append((target.getText().isBlank()?"":"\n")+name);
    }
    private void busy(boolean b){validate.setEnabled(!b);save.setEnabled(!b);load.setEnabled(!b);sheets.setEnabled(!b);}
    private void preview(String sheet){busy(true);new SwingWorker<MappedWorkbook.Preview,Void>(){
        protected MappedWorkbook.Preview doInBackground()throws Exception{return MappedWorkbook.preview(file,sheet);}
        protected void done(){if(!isDisplayable())return;busy(false);try{
            var data=get();loading=true;if(sheet==null){sheets.removeAllItems();data.sheets().forEach(sheets::addItem);}loading=false;
            int width=data.cells().stream().mapToInt(List::size).max().orElse(0);
            Object[] headings=new Object[width+1];headings[0]="Строка";for(int c=0;c<width;c++)headings[c+1]=org.apache.poi.ss.util.CellReference.convertNumToColString(c);
            DefaultTableModel model=new DefaultTableModel(headings,0){public boolean isCellEditable(int r,int c){return false;}};
            int n=1;for(var row:data.cells()){Object[] v=new Object[width+1];v[0]=n++;for(int c=0;c<row.size();c++)v[c+1]=row.get(c);model.addRow(v);}table.setModel(model);
            for(int c=1;c<table.getColumnCount();c++)table.getColumnModel().getColumn(c).setPreferredWidth(150);
        }catch(Exception ex){error(ex);}}
        }.execute();}
    private void validateFile(){
        MappedWorkbook.Recipe recipe;try{recipe=recipe();}catch(Exception ex){error(ex);return;}
        busy(true);status.setText("Проверка всех строк файла");new SwingWorker<Map<String,Object>,Void>(){
            protected Map<String,Object> doInBackground()throws Exception{return MappedWorkbook.read(file,profile,recipe);}
            protected void done(){if(!isDisplayable())return;busy(false);try{
                var value=get();var rows=(List<?>)value.get("rows");
                DefaultTableModel parsed=new DefaultTableModel(new String[]{"Строка","Название","Артикул","Склад","Свободно"},0){public boolean isCellEditable(int r,int c){return false;}};
                for(Object raw:rows.stream().limit(100).toList()){Map<?,?> row=(Map<?,?>)raw;parsed.addRow(new Object[]{row.get("sourceRow"),row.get("name"),row.get("article"),row.get("reportedWarehouse"),row.get("free")});}
                JPanel confirmation=new JPanel(new BorderLayout());confirmation.add(new JLabel("Проверено позиций: "+rows.size()+". Предпросмотр первых 100. Доступность на даты проекта не проверена."),BorderLayout.NORTH);
                JScrollPane scroll=new JScrollPane(new JTable(parsed));scroll.setPreferredSize(new Dimension(900,350));confirmation.add(scroll);
                if(JOptionPane.showConfirmDialog(ImportMappingDialog.this,confirmation,"Результат распознавания — импортировать?",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                accept.accept(value);dispose();
            }catch(Exception ex){error(ex);}}
        }.execute();
    }
    private void save(){try{
        var value=recipe();Files.createDirectories(settings.getParent());Path tmp=Files.createTempFile(settings.getParent(),"mapping-",".json");
        try{new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(),value);Files.move(tmp,settings,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}
        status.setText("Настройка сохранена для профиля «"+profile+"»");
    }catch(Exception ex){error(ex);}}
    private void load(){try{
        var value=new ObjectMapper().readValue(settings.toFile(),MappedWorkbook.Recipe.class);
        boolean exists=false;for(int i=0;i<sheets.getItemCount();i++)if(sheets.getItemAt(i).equals(value.sheet()))exists=true;
        if(!exists)throw new IllegalArgumentException("Сохранённый лист отсутствует в этом файле");
        sheets.setSelectedItem(value.sheet());first.setValue(value.firstRow());last.setValue(value.lastRow());
        columns.forEach((key,combo)->combo.setSelectedIndex(value.columns().getOrDefault(key,-1)+1));warehouse.setText(value.warehouse());prefix.setText(value.warehousePrefix());skip.setText(value.skipPrefix());warehouseNames.setText(String.join("\n",value.warehouseNames()));ignoredNames.setText(String.join("\n",value.ignoredNames()));
    }catch(Exception ex){error(ex);}}
    private void error(Exception ex){Throwable c=ex.getCause()==null?ex:ex.getCause();status.setText("Ошибка: "+c.getMessage());JOptionPane.showMessageDialog(this,c.getMessage(),"Проверьте настройку",JOptionPane.ERROR_MESSAGE);}
}
