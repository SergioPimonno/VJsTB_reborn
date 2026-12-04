package com.vjstb.ledscheme.blackbox;

import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BlackBoxPanelTest {
    @TempDir Path temp;
    static <T>T edt(Callable<T> read)throws Exception{var task=new FutureTask<T>(read);SwingUtilities.invokeAndWait(task);return task.get();}
    static Object field(Object owner,String name){try{var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(Exception failed){throw new AssertionError(failed);}}
    static JButton button(BlackBoxPanel panel,String name){return (JButton)field(panel,name);}
    static void click(JButton b){assertTrue(b.isEnabled());b.setSize(b.getPreferredSize());int x=b.getWidth()/2,y=b.getHeight()/2;long now=System.currentTimeMillis();
        b.dispatchEvent(new MouseEvent(b,MouseEvent.MOUSE_PRESSED,now,InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        b.dispatchEvent(new MouseEvent(b,MouseEvent.MOUSE_RELEASED,now+1,0,x,y,1,false,MouseEvent.BUTTON1));}
    static void idle(BlackBoxPanel panel)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(edt(()->(Boolean)field(panel,"busy"))&&System.nanoTime()<end)Thread.sleep(5);assertFalse(edt(()->(Boolean)field(panel,"busy")));}
    BlackBoxSessionTest.Host host(){var owner=new BlackBoxSessionTest();owner.temp=temp;return owner.new Host();}
    static void close(BlackBoxPanel p)throws Exception{edt(()->{p.close();return null;});BlackBoxSessionTest.get(p.termination());}
    @Test void passiveWindowShowsControlsWithoutCreatingDatabaseOrAcquiringSources()throws Exception{
        var host=host();var panel=edt(()->new BlackBoxPanel(Locale.forLanguageTag("ru"),host));idle(panel);
        try{assertEquals(0,host.reads.get());assertFalse(Files.exists(temp.resolve("journal")));assertEquals("Начать запись",button(panel,"start").getText());
            assertFalse(button(panel,"stop").isEnabled());assertFalse(button(panel,"incident").isEnabled());}
        finally{close(panel);}
    }
    @Test void actualControlsRecordIncidentFilterHistoryAndStop()throws Exception{
        var panel=edt(()->new BlackBoxPanel(Locale.ENGLISH,host()));idle(panel);
        try{
            edt(()->{click(button(panel,"start"));return null;});idle(panel);
            edt(()->{((JTextField)field(panel,"note")).setText("Cabinet went dark");click(button(panel,"incident"));return null;});idle(panel);
            edt(()->{click(button(panel,"stop"));return null;});idle(panel);
            edt(()->{((JComboBox<?>)field(panel,"kind")).setSelectedIndex(1);return null;});idle(panel);
            edt(()->{var table=(JTable)field(panel,"table");assertEquals(1,table.getRowCount());assertFalse(table.isCellEditable(0,0));
                assertTrue(((JTextArea)field(panel,"detail")).getText().contains("Cabinet went dark"));assertTrue(button(panel,"export").isEnabled());return null;});
        }finally{close(panel);}
        assertFalse(((javax.swing.Timer)field(panel,"timer")).isRunning());
    }
    @Test void selectionTracksSequenceWhenNewRecordsPrependAndNoteUndoStaysLocal()throws Exception{
        var panel=edt(()->new BlackBoxPanel(Locale.ENGLISH,host()));idle(panel);
        try{
            edt(()->{click(button(panel,"start"));return null;});idle(panel);
            Long selected=edt(()->(Long)field(panel,"selectedSequence"));
            edt(()->{var note=(JTextField)field(panel,"note");note.setText("Typed");note.getActionMap().get("undo-note").actionPerformed(new ActionEvent(note,0,"undo"));assertEquals("",note.getText());
                click(button(panel,"incident"));return null;});idle(panel);
            assertEquals(selected,edt(()->field(panel,"selectedSequence")));
        }finally{close(panel);}
    }
}
