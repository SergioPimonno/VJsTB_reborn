package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import javax.swing.table.*;

/** Read-only overview. No project edits, discovery or monitoring until explicit Start. */
public final class MonitorPanel extends JPanel implements AutoCloseable {
    private final Locale locale;
    private final ResourceBundle texts;
    private final MonitorSession session;
    private final JComboBox<MonitorSession.Target> target=new JComboBox<>();
    private final JButton start,stop,refresh;
    private final DefaultTableModel devices,metrics,ports;
    private final JTable deviceTable,metricTable,portTable;
    private final JTextArea status=new JTextArea(2,20);
    private final JLabel selection=new JLabel();
    private record Choice(String id,String label){public String toString(){return label;}}
    private final JComboBox<Choice> screenFilter=new JComboBox<>(),sheetFilter=new JComboBox<>(),sourceFilter=new JComboBox<>(),stateFilter=new JComboBox<>();
    private final JComboBox<ProjectDiagrams.Source> diagramChoice=new JComboBox<>();
    private final MonitorDiagram diagram;
    private final javax.swing.Timer timer;
    private final AtomicBoolean invalidationQueued=new AtomicBoolean();
    private MonitorSession.State state;
    private List<MonitorSnapshot.Device> rows=List.of();
    private boolean busy,refreshAgain,closed,applying;
    private String actionError="";
    private ProjectDiagrams.Key pendingDiagram;

    public MonitorPanel(Locale locale,AddonServices services) {
        this(locale,services,null);
    }
    public MonitorPanel(Locale locale,AddonHost host){
        this(locale,host.addonServices().orElseThrow(()->new AddonException("service_unavailable","Device Engine unavailable")),host);
    }
    private MonitorPanel(Locale locale,AddonServices services,AddonHost host) {
        this.locale=Objects.requireNonNull(locale);
        texts=ResourceBundle.getBundle("com.vjstb.ledscheme.devicemonitor.monitor",locale,
                MonitorPanel.class.getClassLoader(),new LocalBundles());
        setLayout(new BorderLayout(8,8));setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        setPreferredSize(new Dimension(980,650));
        start=new JButton(t("start"));stop=new JButton(t("stop"));refresh=new JButton(t("refresh"));
        start.setToolTipText(t("start.tip"));stop.setToolTipText(t("stop.tip"));
        devices=model("device","source","connection","coverage");
        metrics=model("metric","value","quality","age","source");
        ports=model("port","link","backup.role","backup.ready","backup.active","receivers","backup.for");
        deviceTable=table(devices,"devices");metricTable=table(metrics,"metrics");portTable=table(ports,"ports");
        var commands=new JPanel(new BorderLayout(8,4));var label=new JLabel(t("target"));
        label.setLabelFor(target);target.getAccessibleContext().setAccessibleName(t("target"));commands.add(label,BorderLayout.WEST);
        target.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
            super.getListCellRendererComponent(list,value,index,selected,focus);putClientProperty("html.disable",Boolean.TRUE);
            setText(value instanceof MonitorSession.Target item?item.label():t("no.targets"));return this;
        }});
        target.setPreferredSize(new Dimension(400,target.getPreferredSize().height));commands.add(target,BorderLayout.CENTER);
        var actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));actions.add(start);actions.add(stop);actions.add(refresh);commands.add(actions,BorderLayout.EAST);
        var top=new JPanel(new BorderLayout(0,8));top.add(commands,BorderLayout.NORTH);
        var filters=new JPanel(new GridLayout(1,4,8,0));
        filterControl(filters,"filter.screen",screenFilter);filterControl(filters,"filter.sheet",sheetFilter);
        filterControl(filters,"filter.source",sourceFilter);filterControl(filters,"filter.state",stateFilter);
        for(var item:MonitorProjection.Status.values())stateFilter.addItem(new Choice(item.name(),t("filter."+item)));
        screenFilter.setToolTipText(t("filter.screen.tip"));sheetFilter.setToolTipText(t("filter.sheet.tip"));
        top.add(filters,BorderLayout.CENTER);add(top,BorderLayout.NORTH);
        selection.putClientProperty("html.disable",Boolean.TRUE);
        var tabs=new JTabbedPane();tabs.addTab(t("metrics"),scroll(metricTable));tabs.addTab(t("ports"),scroll(portTable));
        var detail=new JPanel(new BorderLayout(0,6));detail.add(selection,BorderLayout.NORTH);detail.add(tabs,BorderLayout.CENTER);
        var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,scroll(deviceTable),detail);split.setResizeWeight(.35);split.setDividerLocation(195);add(split,BorderLayout.CENTER);
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);status.setOpaque(false);status.setFocusable(false);
        status.setFont(UIManager.getFont("Label.font"));status.getAccessibleContext().setAccessibleName(t("status"));add(status,BorderLayout.SOUTH);
        Runnable invalidated=()->{
            if(invalidationQueued.compareAndSet(false,true))SwingUtilities.invokeLater(()->{invalidationQueued.set(false);invalidateProject();requestRefresh();});
        };
        session=host==null?new MonitorSession(services,invalidated):new MonitorSession(host,invalidated);
        diagram=new MonitorDiagram(this::t,this::selectDevice,()->session.projectCurrent(state));
        var diagramTab=new JPanel(new BorderLayout(0,6));diagramTab.add(diagramChoice,BorderLayout.NORTH);diagramTab.add(diagram,BorderLayout.CENTER);
        tabs.addTab(t("diagram"),diagramTab);
        diagramChoice.getAccessibleContext().setAccessibleName(t("diagram"));
        diagramChoice.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
            super.getListCellRendererComponent(list,value,index,selected,focus);putClientProperty("html.disable",Boolean.TRUE);
            setText(value instanceof ProjectDiagrams.Source source?(source.key().kind()==ProjectDiagrams.Kind.NETWORK?t("network"):source.label()):t("no.diagram"));return this;
        }});
        diagramChoice.addActionListener(event->{if(!applying&&diagramChoice.getSelectedItem() instanceof ProjectDiagrams.Source source){
            pendingDiagram=source.key();session.selectDiagram(source.key());diagram.update(null,null,filter(),"loading");requestRefresh();
        }});
        for(var combo:List.of(screenFilter,sheetFilter,sourceFilter,stateFilter))combo.addActionListener(event->{if(!applying&&state!=null){apply();showStatus();}});
        target.addActionListener(event->{if(!applying)buttons();});
        deviceTable.getSelectionModel().addListSelectionListener(event->{if(!event.getValueIsAdjusting()&&!applying)details();});
        start.addActionListener(event->{if(!busy&&state!=null&&target.getSelectedItem() instanceof MonitorSession.Target selected)perform(session.start(state,selected));});
        stop.addActionListener(event->{if(!busy&&target.getSelectedItem() instanceof MonitorSession.Target selected)perform(session.stop(selected.id()));});
        refresh.addActionListener(event->{actionError="";requestRefresh();});
        timer=new javax.swing.Timer(1000,event->{if(state!=null&&!closed){apply();showStatus();}requestRefresh();});timer.start();requestRefresh();
    }
    private String t(String key){return texts.containsKey(key)?texts.getString(key):key;}
    private void filterControl(JPanel parent,String label,JComboBox<Choice> control){
        var panel=new JPanel(new BorderLayout(0,3));var name=new JLabel(t(label));name.setLabelFor(control);
        control.getAccessibleContext().setAccessibleName(t(label));
        control.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
            super.getListCellRendererComponent(list,value,index,selected,focus);putClientProperty("html.disable",Boolean.TRUE);return this;
        }});
        panel.add(name,BorderLayout.NORTH);panel.add(control,BorderLayout.CENTER);parent.add(panel);
    }
    private String chosen(JComboBox<Choice> control){return control.getSelectedItem() instanceof Choice choice?choice.id():null;}
    private MonitorProjection.Filter filter(){
        var status=chosen(stateFilter);return new MonitorProjection.Filter(chosen(screenFilter),chosen(sheetFilter),chosen(sourceFilter),
                status==null?MonitorProjection.Status.ALL:MonitorProjection.Status.valueOf(status));
    }
    private void choices(JComboBox<Choice> control,List<Choice> values){
        var previous=chosen(control);var all=new ArrayList<Choice>();all.add(new Choice(null,t("filter.ALL")));all.addAll(values);
        var before=new ArrayList<Choice>();for(int i=0;i<control.getItemCount();i++)before.add(control.getItemAt(i));
        if(before.equals(all))return;control.removeAllItems();all.forEach(control::addItem);
        for(int i=0;i<control.getItemCount();i++)if(Objects.equals(previous,control.getItemAt(i).id())){control.setSelectedIndex(i);break;}
    }
    private void invalidateProject(){
        if(state!=null&&!session.projectCurrent(state)){diagram.update(null,null,filter(),"loading");if(chosen(screenFilter)!=null||chosen(sheetFilter)!=null){rows=List.of();devices.setRowCount(0);details();}}
    }
    private void selectDevice(String id){for(int i=0;i<rows.size();i++)if(rows.get(i).id().equals(id)){deviceTable.setRowSelectionInterval(i,i);break;}}
    private static JScrollPane scroll(JTable table) {
        var pane=new JScrollPane(table);pane.setColumnHeaderView(table.getTableHeader());return pane;
    }
    private DefaultTableModel model(String... keys){
        return new DefaultTableModel(Arrays.stream(keys).map(this::t).toArray(),0){public boolean isCellEditable(int r,int c){return false;}};
    }
    private JTable table(DefaultTableModel model,String accessible) {
        var table=new JTable(model);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);table.setRowHeight(Math.max(24,table.getRowHeight()+6));
        table.getTableHeader().setReorderingAllowed(false);table.getAccessibleContext().setAccessibleName(t(accessible));
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
            public Component getTableCellRendererComponent(JTable source,Object value,boolean selected,boolean focus,int row,int column){
                putClientProperty("html.disable",Boolean.TRUE);return super.getTableCellRendererComponent(source,value,selected,focus,row,column);
            }
        });
        return table;
    }
    private void requestRefresh() {
        if(closed)return;if(busy){refreshAgain=true;return;}busy=true;buttons();
        session.refresh().whenComplete((value,failure)->SwingUtilities.invokeLater(()->{
            if(closed)return;busy=false;
            if(failure!=null)actionError=operationError(failure);else state=value;
            if(state!=null)apply();
            buttons();showStatus();
            if(refreshAgain){refreshAgain=false;requestRefresh();}
        }));
    }
    private void apply() {
        String chosen=selected()==null?null:selected().id();
        String chosenTarget=target.getSelectedItem() instanceof MonitorSession.Target current?current.id():null;
        applying=true;
        try {
            var displayed=new ArrayList<MonitorSession.Target>();
            for(int i=0;i<target.getItemCount();i++)displayed.add(target.getItemAt(i));
            if(!displayed.equals(state.targets())){
                target.removeAllItems();state.targets().forEach(target::addItem);
                for(int i=0;i<target.getItemCount();i++)if(target.getItemAt(i).id().equals(chosenTarget)){target.setSelectedIndex(i);break;}
            }
            var snapshot=state.snapshotAt(System.nanoTime());var project=session.projectCurrent(state)?state.project():null;
            choices(screenFilter,project==null?List.of():project.catalog().screens().stream().map(s->new Choice(s.id(),s.label())).toList());
            choices(sheetFilter,project==null?List.of():project.catalog().sources().stream().filter(s->s.key().kind()==ProjectDiagrams.Kind.SIGNAL).map(s->new Choice(s.key().id(),s.label())).toList());
            choices(sourceFilter,snapshot==null?List.of():snapshot.devices().stream().map(MonitorSnapshot.Device::adapterId).distinct().sorted().map(s->new Choice(s,s)).toList());
            rows=MonitorProjection.devices(snapshot,project,filter(),System.nanoTime());
            var sources=project==null?List.<ProjectDiagrams.Source>of():project.catalog().sources();
            var before=new ArrayList<ProjectDiagrams.Source>();for(int i=0;i<diagramChoice.getItemCount();i++)before.add(diagramChoice.getItemAt(i));
            if(!before.equals(sources)){diagramChoice.removeAllItems();sources.forEach(diagramChoice::addItem);}
            if(pendingDiagram!=null&&sources.stream().noneMatch(s->s.key().equals(pendingDiagram)))pendingDiagram=null;
            boolean waiting=pendingDiagram!=null&&(project==null||project.preview()==null||!pendingDiagram.equals(project.preview().key()));
            if(!waiting&&project!=null&&project.preview()!=null){pendingDiagram=null;for(int i=0;i<diagramChoice.getItemCount();i++)if(diagramChoice.getItemAt(i).key().equals(project.preview().key())){diagramChoice.setSelectedIndex(i);break;}}
            diagram.update(waiting?null:project,snapshot,filter(),waiting?"loading":project==null?"no.project":"no.diagram");
            var values=new ArrayList<Object[]>();
            for(var d:rows)values.add(new Object[]{state.targets().stream().filter(item->item.deviceId().equals(d.id())).map(MonitorSession.Target::label)
                    .findFirst().orElse(d.model()==null?d.id():d.model()),d.adapterId(),t("connection."+d.sourceConnection()),t("coverage."+d.coverage().name())});
            update(devices,values);
            int index=-1;for(int i=0;i<rows.size();i++)if(rows.get(i).id().equals(chosen)){index=i;break;}
            if(index<0&&!rows.isEmpty())index=0;
            if(index>=0&&deviceTable.getSelectedRow()!=index)deviceTable.setRowSelectionInterval(index,index);
        }finally{applying=false;}
        details();
    }
    private MonitorSnapshot.Device selected(){
        int index=deviceTable.getSelectedRow();return index<0||index>=rows.size()?null:rows.get(index);
    }
    private void details() {
        var device=selected();
        selection.setText(device==null?t("select.device"):device.id()+(device.firmware()==null?"":" · "+t("firmware")+" "+device.firmware()));
        if(device==null){metrics.setRowCount(0);ports.setRowCount(0);return;}
        var metricRows=new ArrayList<Object[]>();var portRows=new ArrayList<Object[]>();
        for(var field:device.fields().values().stream().sorted(Comparator.comparing(MonitorSnapshot.Field::id)).toList())metricRows.add(new Object[]{metricName(device,field),value(field),
                t("quality."+field.quality().name()),age(field.ageMs()),field.adapterId()+(field.sourceKind().equals("simulation")?" · "+t("simulation"):"")});
        for(var port:device.ports())portRows.add(new Object[]{port.label(),portValue(device,port,"link"),
                portValue(device,port,"backupRole"),portValue(device,port,"backupReady"),portValue(device,port,"backupActive"),
                portValue(device,port,"receiverCount"),portValue(device,port,"backupFor")});
        update(metrics,metricRows);update(ports,portRows);
    }
    private static void update(DefaultTableModel model,List<Object[]> rows) {
        model.setRowCount(rows.size());
        for(int r=0;r<rows.size();r++)for(int c=0;c<rows.get(r).length;c++)
            if(!Objects.equals(model.getValueAt(r,c),rows.get(r)[c]))model.setValueAt(rows.get(r)[c],r,c);
    }
    private String metricName(MonitorSnapshot.Device device,MonitorSnapshot.Field field) {
        for(var port:device.ports())for(var mapping:port.metrics().entrySet())if(mapping.getValue().equals(field.id()))
            return port.label()+" · "+(texts.containsKey("semantic."+mapping.getKey())?t("semantic."+mapping.getKey()):mapping.getKey());
        return texts.containsKey("metric."+field.id())?t("metric."+field.id()):field.id();
    }
    private String value(MonitorSnapshot.Field field) {
        if(field.value()==null)return t(field.quality()==MonitorSnapshot.Quality.UNSUPPORTED?"unsupported":"no.data");
        String value=field.value() instanceof Boolean b?t(b?"yes":"no"):field.value().toString();
        return value+(field.unit()==null?"":" "+(texts.containsKey("unit."+field.unit())?t("unit."+field.unit()):field.unit()));
    }
    private String portValue(MonitorSnapshot.Device device,MonitorSnapshot.Port port,String semantic) {
        var field=device.metric(port,semantic);if(field==null)return "—";
        String value=value(field);
        if(semantic.equals("receiverCount")&&field.value()!=null)value=field.value().toString();
        if(field.value() instanceof String word&&(semantic.equals("backupRole")||semantic.equals("link")))
            value=texts.containsKey("port.value."+word)?t("port.value."+word):word;
        return field.quality()==MonitorSnapshot.Quality.STALE?value+" · "+t("stale"):value;
    }
    private String age(Long value){return value==null?"—":value<1000?value+" "+t("ms"):String.format(locale,"%.1f %s",value/1000d,t("seconds"));}
    private void perform(CompletionStage<Void> operation) {
        if(closed)return;busy=true;actionError="";buttons();showStatus();
        operation.whenComplete((unused,failure)->SwingUtilities.invokeLater(()->{
            if(closed)return;busy=false;if(failure!=null)actionError=operationError(failure);requestRefresh();
        }));
    }
    private String operationError(Throwable failure) {
        while((failure instanceof CompletionException||failure instanceof ExecutionException)&&failure.getCause()!=null)failure=failure.getCause();
        return problem(failure instanceof AddonException known?new MonitorSession.Problem(known.code(),known.getMessage()):
                new MonitorSession.Problem("service_failed",t("error.service_failed")));
    }
    private String problem(MonitorSession.Problem failure) {
        return texts.containsKey("error."+failure.code())?t("error."+failure.code()):failure.message();
    }
    private void showStatus() {
        if(!actionError.isEmpty()){status.setText(actionError);return;}
        if(state==null){status.setText(t(busy?"loading":"no.data"));return;}
        var lines=new ArrayList<String>();
        lines.add(String.format(locale,t("counts"),rows.size(),state.owned().size()));
        if(state.cacheProblem()!=null)lines.add(problem(state.cacheProblem()));
        if(state.controlProblem()!=null)lines.add(problem(state.controlProblem()));
        if(state.projectProblem()!=null)lines.add(problem(state.projectProblem()));
        if(state.project()!=null&&state.project().problem()!=null)lines.add(t("error."+state.project().problem()));
        if(rows.isEmpty()&&state.cacheProblem()==null)lines.add(t(state.snapshot()!=null&&!state.snapshot().devices().isEmpty()?"filter.empty":"empty"));
        status.setText(String.join(" · ",lines));
    }
    private void buttons() {
        var selected=target.getSelectedItem();boolean owned=state!=null&&selected instanceof MonitorSession.Target t&&state.owned().contains(t.id());
        start.setEnabled(!closed&&!busy&&state!=null&&state.controlProblem()==null&&selected!=null&&!owned);
        stop.setEnabled(!closed&&!busy&&owned);refresh.setEnabled(!closed&&!busy);target.setEnabled(!closed&&!busy);
    }
    public CompletionStage<Void> termination(){return session.termination();}
    @Override public void close() {
        if(closed)return;closed=true;timer.stop();session.close();buttons();
        session.termination().whenComplete((unused,failure)->{
            if(failure!=null)java.util.logging.Logger.getLogger(MonitorPanel.class.getName())
                    .warning("Monitor cleanup failed; restart Device Engine");
        });
    }
    /** A default cached JarURLConnection keeps optional package JARs locked on Windows. */
    private static final class LocalBundles extends ResourceBundle.Control {
        public List<String> getFormats(String name){return FORMAT_PROPERTIES;}
        public Locale getFallbackLocale(String name,Locale locale){return null;}
        public long getTimeToLive(String name,Locale locale){return TTL_DONT_CACHE;}
        public ResourceBundle newBundle(String name,Locale locale,String format,ClassLoader loader,boolean reload)throws IOException {
            var url=loader.getResource(toResourceName(toBundleName(name,locale),"properties"));if(url==null)return null;
            var connection=url.openConnection();connection.setUseCaches(false);
            try(var input=new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8)){return new PropertyResourceBundle(input);}
        }
    }
}
