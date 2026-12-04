package com.vjstb.ledscheme.devicemonitor;

import java.awt.*;
import java.awt.event.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import javax.swing.table.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual Swing controls must preserve source quality and separate reserve flags. */
class MonitorPanelTest {
    static void edt(Runnable action)throws Exception{var task=new FutureTask<Void>(action,null);SwingUtilities.invokeAndWait(task);task.get();}
    static Object field(Object owner,String name){try{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(Exception e){throw new AssertionError(e);}}
    static <T>T onEdt(Callable<T> read)throws Exception {var task=new FutureTask<T>(read);SwingUtilities.invokeAndWait(task);return task.get();}
    static void idle(MonitorPanel panel)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(onEdt(()->(Boolean)field(panel,"busy"))&&System.nanoTime()<end)Thread.sleep(5);
        assertFalse(onEdt(()->(Boolean)field(panel,"busy")));
    }
    static MonitorPanel create(Locale locale,MonitorSessionTest.Bridge bridge)throws Exception{
        var result=new AtomicReference<MonitorPanel>();edt(()->result.set(new MonitorPanel(locale,bridge)));idle(result.get());return result.get();
    }
    static void close(MonitorPanel panel)throws Exception{edt(panel::close);MonitorSessionTest.get(panel.termination());}
    static JButton button(MonitorPanel p,String name){return (JButton)field(p,name);}
    static JTable table(MonitorPanel p,String name){return (JTable)field(p,name);}
    static void click(JButton button){
        button.setSize(button.getPreferredSize());long now=System.currentTimeMillis();int x=button.getWidth()/2,y=button.getHeight()/2;
        button.dispatchEvent(new MouseEvent(button,MouseEvent.MOUSE_PRESSED,now,InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        button.dispatchEvent(new MouseEvent(button,MouseEvent.MOUSE_RELEASED,now+1,0,x,y,1,false,MouseEvent.BUTTON1));
    }
    static Map<String,Object> portCache() {
        var fields=new LinkedHashMap<String,Object>();
        fields.put("ready",MonitorSnapshotTest.field(true,"observed",0,10000));
        fields.put("active",MonitorSnapshotTest.field(false,"observed",0,10000));
        fields.put("count",MonitorSnapshotTest.field(null,"unknown",0,10000));
        fields.put("zero",MonitorSnapshotTest.field(0,"observed",0,10000));
        return MonitorSnapshotTest.snapshot(MonitorSnapshotTest.device(fields,List.of(Map.of("id","p16","label","LED 16","role","LED_DATA",
                "metrics",Map.of("backupReady","ready","backupActive","active","receiverCount","count")))));
    }
    @Test void passiveWindowShowsValuesAndControlsWithoutStartingAnAdapter()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();bridge.snapshot=portCache();var panel=create(Locale.forLanguageTag("ru"),bridge);
        try{edt(()->{
            assertEquals(1,table(panel,"deviceTable").getRowCount());assertEquals(4,table(panel,"metricTable").getRowCount());
            assertEquals("Да",table(panel,"portTable").getValueAt(0,3));assertEquals("Нет",table(panel,"portTable").getValueAt(0,4));
            assertEquals("Нет данных",table(panel,"portTable").getValueAt(0,5));assertEquals("0",table(panel,"metricTable").getValueAt(3,1));
            assertTrue(button(panel,"start").isEnabled());assertFalse(button(panel,"stop").isEnabled());assertEquals(0,bridge.acquired.get());
        });}finally{close(panel);}
    }
    @Test void actualButtonEventsAcquireOnceAndReleaseOnlyThisConsumer()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var panel=create(Locale.ENGLISH,bridge);
        try{
            edt(()->click(button(panel,"start")));idle(panel);assertEquals(1,bridge.acquired.get());
            edt(()->{assertFalse(button(panel,"start").isEnabled());assertTrue(button(panel,"stop").isEnabled());click(button(panel,"stop"));});
            idle(panel);assertEquals(1,bridge.released.get());edt(()->assertFalse(button(panel,"stop").isEnabled()));
        }finally{close(panel);}
    }
    @Test void selectionIsRestoredByIdentityWhenCacheOrderChanges()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var one=MonitorSnapshotTest.device(Map.of(),List.of());var two=new LinkedHashMap<>(one);two.put("deviceId","fixture:2");
        var raw=MonitorSnapshotTest.snapshot(one);raw.put("devices",List.of(one,two));bridge.snapshot=raw;var panel=create(Locale.ENGLISH,bridge);
        try{
            edt(()->table(panel,"deviceTable").setRowSelectionInterval(1,1));raw.put("devices",List.of(two,one));
            edt(()->click(button(panel,"refresh")));idle(panel);
            edt(()->{assertEquals(0,table(panel,"deviceTable").getSelectedRow());assertEquals("fixture:2",((JLabel)field(panel,"selection")).getText().split(" · ")[0]);});
        }finally{close(panel);}
    }
    @Test void sourceFailureShowsOldValueAsStaleAndDoesNotInventProcessFailure()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var panel=create(Locale.ENGLISH,bridge);
        try{
            bridge.failRead=true;edt(()->click(button(panel,"refresh")));idle(panel);
            edt(()->{var table=table(panel,"metricTable");assertEquals(1,table.getRowCount());assertEquals("Yes",table.getValueAt(0,1));assertEquals("Stale",table.getValueAt(0,2));
                assertTrue(((JTextArea)field(panel,"status")).getText().contains("unavailable"));});
        }finally{close(panel);}
    }
    @Test void explicitEnglishDoesNotFallBackToRussianSystemLocale()throws Exception{
        var old=Locale.getDefault();Locale.setDefault(Locale.forLanguageTag("ru"));MonitorPanel panel=null;
        try{panel=create(Locale.ENGLISH,new MonitorSessionTest.Bridge());assertEquals("Start",button(panel,"start").getText());}
        finally{if(panel!=null)close(panel);Locale.setDefault(old);}
    }
    @Test void telemetryIsReadOnlyAndMarkupIsDisplayedAsPlainText()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var device=MonitorSnapshotTest.device(Map.of("process",MonitorSnapshotTest.field("<html>process","observed",0,10000)),List.of());
        bridge.snapshot=MonitorSnapshotTest.snapshot(device);var panel=create(Locale.ENGLISH,bridge);
        try{edt(()->{var table=table(panel,"metricTable");assertFalse(table.isCellEditable(0,1));
            var renderer=(DefaultTableCellRenderer)table.getCellRenderer(0,1);
            renderer.getTableCellRendererComponent(table,table.getValueAt(0,1),false,false,0,1);
            assertEquals(Boolean.TRUE,renderer.getClientProperty("html.disable"));assertEquals("<html>process",renderer.getText());
        });}finally{close(panel);}
    }
    @Test void cacheRefreshKeepsTargetSelectionAndTableHeaders()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var panel=create(Locale.ENGLISH,bridge);var changes=new AtomicInteger();
        try {
            edt(()->((JComboBox<?>)field(panel,"target")).addActionListener(e->changes.incrementAndGet()));
            edt(()->click(button(panel,"refresh")));idle(panel);assertEquals(0,changes.get());
            edt(()->{for(String name:List.of("deviceTable","metricTable","portTable")){
                var table=table(panel,name);var pane=(JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane.class,table);
                assertSame(table.getTableHeader(),pane.getColumnHeader().getView());
            }});
        }finally{close(panel);}
    }
    @Test void closeStopsTimerAndIgnoresLateCallbacks()throws Exception{
        var bridge=new MonitorSessionTest.Bridge();var panel=create(Locale.ENGLISH,bridge);
        close(panel);int reads=bridge.reads.get();bridge.notification.run();edt(()->{});
        assertFalse(((javax.swing.Timer)field(panel,"timer")).isRunning());assertEquals(reads,bridge.reads.get());
        edt(()->{assertFalse(button(panel,"start").isEnabled());assertFalse(button(panel,"refresh").isEnabled());});
    }
    @Test void realFilterControlsRestrictRowsAndKeepScreenIdentityAfterRefresh()throws Exception{
        var host=new MonitorProjectTest.Host();host.engine.snapshot=MonitorSnapshotTest.snapshot(MonitorSnapshotTest.device(Map.of("process.running",MonitorSnapshotTest.field(true,"observed",0,60_000)),List.of()));
        var panel=onEdt(()->new MonitorPanel(Locale.ENGLISH,(com.vjstb.ledscheme.addon.AddonHost)host));idle(panel);
        try{
            edt(()->{var screen=(JComboBox<?>)field(panel,"screenFilter");assertEquals(3,screen.getItemCount());screen.setSelectedIndex(1);
                assertEquals(1,table(panel,"deviceTable").getRowCount());
                ((JComboBox<?>)field(panel,"stateFilter")).setSelectedIndex(6);assertEquals(0,table(panel,"deviceTable").getRowCount());
                ((JComboBox<?>)field(panel,"stateFilter")).setSelectedIndex(0);assertEquals(1,table(panel,"deviceTable").getRowCount());
            });
            edt(()->click(button(panel,"refresh")));idle(panel);
            edt(()->assertEquals(1,((JComboBox<?>)field(panel,"screenFilter")).getSelectedIndex()));
        }finally{close(panel);}
    }
}
