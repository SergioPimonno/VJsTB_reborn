package com.vjstb.ledscheme.blackbox;

import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.table.*;
import javax.swing.text.*;
import javax.swing.undo.UndoManager;

/** Local journal controls. Closing stops this recorder; no physical monitoring is acquired. */
public final class BlackBoxPanel extends JPanel implements AutoCloseable {
    private final Locale locale;
    private final ResourceBundle texts;
    private final BlackBoxSession session;
    private final JButton start,stop,incident,refresh,older,export;
    private final JTextField note=new JTextField(32);
    private final JCheckBox scene;
    private final JComboBox<String> device=new JComboBox<>(),port=new JComboBox<>(),kind=new JComboBox<>();
    private final DefaultTableModel records;
    private final JTable table;
    private final JTextArea detail=new JTextArea(),status=new JTextArea(2,20);
    private final javax.swing.Timer timer;
    private BlackBoxSession.Page page;
    private boolean busy,closed,applying,refreshAgain;
    private String operationError="";
    private long before=Long.MAX_VALUE;
    private Long selectedSequence;
    private long observedScope;
    private static final List<String> KINDS=List.of("all","incident","change","snapshot","connection","source_error","gap","clock_shift","context","started","stopped");
    public BlackBoxPanel(Locale locale,AddonHost host){
        this.locale=locale;texts=ResourceBundle.getBundle("com.vjstb.ledscheme.blackbox.blackbox",locale,BlackBoxPanel.class.getClassLoader(),new Bundles());
        setLayout(new BorderLayout(8,8));setBorder(BorderFactory.createEmptyBorder(12,12,12,12));setPreferredSize(new Dimension(1080,720));
        start=new JButton(t("start"));stop=new JButton(t("stop"));incident=new JButton(t("incident"));refresh=new JButton(t("refresh"));older=new JButton(t("older"));export=new JButton(t("export"));
        scene=new JCheckBox(t("scene"),true);scene.setToolTipText(t("scene.tip"));start.setToolTipText(t("start.tip"));export.setToolTipText(t("export.tip"));
        session=new BlackBoxSession(host,()->SwingUtilities.invokeLater(this::stateChanged));
        var header=new JPanel(new BorderLayout(8,8));var commands=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));commands.add(start);commands.add(stop);
        var noteLabel=new JLabel(t("note"));noteLabel.setLabelFor(note);commands.add(noteLabel);commands.add(note);commands.add(incident);header.add(commands,BorderLayout.NORTH);
        note.getAccessibleContext().setAccessibleName(t("note"));var undo=new UndoManager();note.getDocument().addUndoableEditListener(undo);
        note.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK),"undo-note");note.getActionMap().put("undo-note",new AbstractAction(){public void actionPerformed(ActionEvent e){if(undo.canUndo())undo.undo();}});
        ((AbstractDocument)note.getDocument()).setDocumentFilter(new DocumentFilter(){public void insertString(FilterBypass fb,int offset,String text,AttributeSet a)throws BadLocationException{replace(fb,offset,0,text,a);}
            public void replace(FilterBypass fb,int offset,int length,String text,AttributeSet a)throws BadLocationException{if(text!=null&&fb.getDocument().getLength()-length+text.length()<=500)super.replace(fb,offset,length,text,a);}});
        var filters=new JPanel(new GridLayout(1,4,8,0));filters.add(scene);combo(filters,"device",device);combo(filters,"port",port);combo(filters,"kind",kind);
        device.setEditable(true);port.setEditable(true);device.addItem(t("all"));port.addItem(t("all"));KINDS.forEach(key->kind.addItem(t("kind."+key)));
        header.add(filters,BorderLayout.CENTER);add(header,BorderLayout.NORTH);
        records=new DefaultTableModel(new Object[]{t("time"),t("device"),t("port"),t("kind"),t("field"),t("quality")},0){public boolean isCellEditable(int r,int c){return false;}};
        table=new JTable(records);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setFillsViewportHeight(true);table.setRowHeight(26);table.getTableHeader().setReorderingAllowed(false);table.getAccessibleContext().setAccessibleName(t("timeline"));
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){public Component getTableCellRendererComponent(JTable source,Object value,boolean selected,boolean focus,int row,int column){
            putClientProperty("html.disable",true);return super.getTableCellRendererComponent(source,value,selected,focus,row,column);}});
        detail.setEditable(false);detail.setLineWrap(true);detail.setWrapStyleWord(true);detail.setFont(UIManager.getFont("Label.font"));detail.getAccessibleContext().setAccessibleName(t("details"));
        var scroll=new JScrollPane(table);scroll.setColumnHeaderView(table.getTableHeader());var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,scroll,new JScrollPane(detail));split.setResizeWeight(.7);split.setDividerLocation(360);add(split,BorderLayout.CENTER);
        var footer=new JPanel(new BorderLayout(0,6));var actions=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));actions.add(refresh);actions.add(older);actions.add(export);footer.add(actions,BorderLayout.NORTH);
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);status.setOpaque(false);status.setFont(UIManager.getFont("Label.font"));status.getAccessibleContext().setAccessibleName(t("status"));footer.add(status,BorderLayout.SOUTH);add(footer,BorderLayout.SOUTH);
        start.addActionListener(e->perform(session.start()));stop.addActionListener(e->perform(session.stop()));
        incident.addActionListener(e->perform(session.incident(note.getText()).thenRun(()->SwingUtilities.invokeLater(()->note.setText("")))));
        refresh.addActionListener(e->{before=Long.MAX_VALUE;operationError="";read();});
        older.addActionListener(e->{if(page!=null&&!page.entries().isEmpty()){before=page.entries().getLast().sequence();read();}});
        export.addActionListener(e->{if(page==null)return;var chooser=new JFileChooser();chooser.setDialogTitle(t("export"));chooser.setSelectedFile(new File("show-black-box.html"));
            if(chooser.showSaveDialog(this)==JFileChooser.APPROVE_OPTION)perform(session.export(page,chooser.getSelectedFile().toPath(),locale));});
        scene.addActionListener(e->filterChanged());for(var combo:List.of(device,port,kind))combo.addActionListener(e->{if(!applying)filterChanged();});
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&!applying)details();});
        timer=new javax.swing.Timer(1000,e->{stateChanged();if(before==Long.MAX_VALUE&&!busy&&session.state().recording())read();});timer.start();read();
    }
    private String t(String key){return texts.containsKey(key)?texts.getString(key):key;}
    private void combo(JPanel panel,String key,JComboBox<String> combo){var box=new JPanel(new BorderLayout(0,3));var label=new JLabel(t(key));label.setLabelFor(combo);combo.getAccessibleContext().setAccessibleName(t(key));
        combo.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){super.getListCellRendererComponent(list,value,index,selected,focus);putClientProperty("html.disable",true);return this;}});
        box.add(label,BorderLayout.NORTH);box.add(combo,BorderLayout.CENTER);panel.add(box);}
    private String chosen(JComboBox<String> combo){var value=Objects.toString(combo.getSelectedItem(),"");return value.isBlank()||value.equals(t("all"))?null:value;}
    private void filterChanged(){before=Long.MAX_VALUE;if(!busy)read();}
    private void read(){
        if(closed||busy)return;busy=true;buttons();String k=KINDS.get(Math.max(0,kind.getSelectedIndex()));
        var filter=new JournalStore.Filter(null,null,chosen(device),chosen(port),k.equals("all")?null:k);
        long requestedScope=session.scopeVersion();
        session.history(filter,before,scene.isSelected()).whenComplete((result,failure)->SwingUtilities.invokeLater(()->{
            if(closed)return;busy=false;
            if(scene.isSelected()&&requestedScope!=session.scopeVersion()){page=null;records.setRowCount(0);details();refreshAgain=true;}
            else if(failure!=null){operationError=error(failure);page=null;records.setRowCount(0);details();}else{page=result;apply();}
            stateChanged();if(refreshAgain&&!busy){refreshAgain=false;read();}
        }));
    }
    private void apply(){
        Long selected=selectedSequence;
        applying=true;try{
            records.setRowCount(0);int index=-1;
            for(var entry:page.entries()){var r=entry.record();if(Objects.equals(selected,entry.sequence()))index=records.getRowCount();
                records.addRow(new Object[]{time(r.recordedAt()),Objects.toString(r.deviceId(),"—"),Objects.toString(r.portId(),"—"),t("kind."+r.kind()),Objects.toString(r.fieldId(),"—"),r.fieldId()==null?"—":t("quality."+r.quality())});}
            updateChoices(device,page.entries().stream().map(e->e.record().deviceId()).filter(Objects::nonNull).distinct().sorted().toList());
            updateChoices(port,page.entries().stream().map(e->e.record().portId()).filter(Objects::nonNull).distinct().sorted().toList());
            if(index<0&&!page.entries().isEmpty())index=0;if(index>=0)table.setRowSelectionInterval(index,index);
        }finally{applying=false;}details();
    }
    private void updateChoices(JComboBox<String> combo,List<String> values){String selected=chosen(combo);var all=new TreeSet<>(values);if(selected!=null)all.add(selected);
        var expected=new ArrayList<String>();expected.add(t("all"));expected.addAll(all);var previous=new ArrayList<String>();for(int i=0;i<combo.getItemCount();i++)previous.add(combo.getItemAt(i));
        if(!previous.equals(expected)){combo.removeAllItems();expected.forEach(combo::addItem);combo.setSelectedItem(selected==null?t("all"):selected);}}
    private void details(){
        int index=table.getSelectedRow();if(page==null||index<0||index>=page.entries().size()){selectedSequence=null;detail.setText("");return;}
        var entry=page.entries().get(index);selectedSequence=entry.sequence();var r=entry.record();var lines=new ArrayList<String>();
        lines.add("#"+entry.sequence()+" · "+t("kind."+r.kind())+" · "+time(r.recordedAt()));
        lines.add(t("elapsed")+": "+String.format(locale,"%.3f s",r.elapsedNanos()/1_000_000_000d));
        if(r.receivedAt()!=null)lines.add(t("received")+": "+time(r.receivedAt()));if(r.deviceTime()!=null)lines.add(t("device.time")+": "+time(r.deviceTime()));
        try{var data=new com.fasterxml.jackson.databind.ObjectMapper().readTree(r.payload());
            if(data.has("partIndex"))lines.add(t("snapshot.part")+": "+data.get("partIndex").asInt()+" / "+data.get("partCount").asInt());
            if(data.has("note"))lines.add(data.get("note").asText());
            else if(data.has("fields"))data.get("fields").fields().forEachRemaining(item->lines.add(item.getKey()+": "+display(item.getValue().get("value"))+" · "+t("quality."+item.getValue().path("quality").asText())));
            else data.fields().forEachRemaining(item->{if(!Set.of("receivedAt","deviceTime","adapterId","sourceKind").contains(item.getKey()))lines.add(t("data."+item.getKey())+": "+display(item.getValue()));});
        }catch(IOException invalid){lines.add(t("error.storage_failed"));}
        detail.setText(String.join("\n",lines));detail.setCaretPosition(0);
    }
    private String display(com.fasterxml.jackson.databind.JsonNode value){return value==null||value.isNull()?t("no.data"):value.isBoolean()?t(value.asBoolean()?"yes":"no"):value.asText();}
    private String time(String utc){try{return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss.SSS",locale).withZone(ZoneId.systemDefault()).format(Instant.parse(utc));}catch(RuntimeException invalid){return utc;}}
    private void perform(CompletionStage<?> action){if(closed)return;busy=true;operationError="";buttons();action.whenComplete((result,failure)->SwingUtilities.invokeLater(()->{
        if(closed)return;busy=false;if(failure!=null)operationError=error(failure);else if(result instanceof Path path)operationError=t("exported")+": "+path;
        before=Long.MAX_VALUE;read();stateChanged();
    }));}
    private String error(Throwable failure){while((failure instanceof CompletionException||failure instanceof ExecutionException)&&failure.getCause()!=null)failure=failure.getCause();
        return t("error."+(failure instanceof AddonException known?known.code():failure instanceof IOException||failure instanceof java.sql.SQLException?"storage_failed":"operation_failed"));}
    private void stateChanged(){
        if(closed)return;
        long version=session.scopeVersion();if(version!=observedScope){observedScope=version;if(scene.isSelected()){
            page=null;records.setRowCount(0);details();before=Long.MAX_VALUE;if(busy)refreshAgain=true;else read();
        }}
        var state=session.state();var message=t(state.recording()?"recording":"stopped")+" · "+t("written")+": "+state.written()+" · "+t("disk")+": "+String.format(locale,"%.1f / 128 MiB",state.bytes()/1048576d);
        if(page!=null)message+=" · "+t("shown")+": "+page.entries().size();
        if(state.error()!=null)message+="\n"+t("error."+state.error());if(!operationError.isEmpty())message+="\n"+operationError;status.setText(message);buttons();
    }
    private void buttons(){boolean active=session.state().recording();start.setEnabled(!closed&&!busy&&!active);stop.setEnabled(!closed&&!busy&&active);incident.setEnabled(!closed&&!busy&&active);
        refresh.setEnabled(!closed&&!busy);older.setEnabled(!closed&&!busy&&page!=null&&page.more());export.setEnabled(!closed&&!busy&&page!=null&&!page.entries().isEmpty());
        for(var control:List.of(scene,device,port,kind))control.setEnabled(!closed&&!busy);}
    public CompletionStage<Void> termination(){return session.termination();}
    @Override public void close(){if(closed)return;closed=true;timer.stop();session.close();buttons();}
    private static final class Bundles extends ResourceBundle.Control{
        public List<String> getFormats(String name){return FORMAT_PROPERTIES;}
        public Locale getFallbackLocale(String name,Locale locale){return null;}
        public long getTimeToLive(String name,Locale locale){return TTL_DONT_CACHE;}
        public ResourceBundle newBundle(String name,Locale locale,String format,ClassLoader loader,boolean reload)throws IOException{
            var url=loader.getResource(toResourceName(toBundleName(name,locale),"properties"));if(url==null)return null;var connection=url.openConnection();connection.setUseCaches(false);
            try(var input=new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8)){return new PropertyResourceBundle(input);}
        }
    }
}
