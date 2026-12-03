package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Output must remain explicit and close on stop, tab switch, cancellation or module disable. */
class AtpgPlaybackPanelTest {
    final List<AtpgPlaybackPanel> panels=new ArrayList<>();
    final AtomicReference<PatternFrame.Spec> source=new AtomicReference<>(new PatternFrame.Spec(PatternFrame.Pattern.MOVING_BAR,127,63,1,7,3,17));
    static <T>T edt(Callable<T> code)throws Exception{return AtpgPanelTest.edt(code);}
    static JComponent component(Container p,String key){return (JComponent)AtpgPanelTest.find(p,"playback"+key);}
    static void click(Container p,String key){((JButton)component(p,key)).doClick(0);}
    static void field(Container p,String key,String value){((JTextField)component(p,key)).setText(value);}
    static String status(Container p){return ((JTextArea)component(p,"Status")).getText();}
    static final class Output implements AtpgOutput.Backend {
        int scans,opens,closed,frames;boolean failOpen,failFrame;Runnable stopped;
        public List<AtpgOutput.Display> displays(){scans++;return List.of(new AtpgOutput.Display("secondary","Screen 2 · 1920 × 1080"));}
        public AtpgOutput.Session open(AtpgOutput.Display display,boolean fit,Runnable stopped){
            assertEquals("secondary",display.id());opens++;this.stopped=stopped;if(failOpen)throw new IllegalStateException();
            return new AtpgOutput.Session(){boolean done;
                public void frame(BufferedImage image){if(failFrame)throw new IllegalStateException();assertFalse(done);frames++;}
                public void close(){if(!done){done=true;closed++;}}
            };
        }
    }
    AtpgPlaybackPanel panel(Output output)throws Exception{return panel(output,AtpgPlayback::new);}
    AtpgPlaybackPanel panel(Output output,AtpgPlaybackPanel.Factory factory)throws Exception {
        var p=edt(()->new AtpgPlaybackPanel(Locale.ENGLISH,source::get,output,factory));panels.add(p);return p;
    }
    void choose(AtpgPlaybackPanel p)throws Exception{edt(()->{click(p,"Refresh");((JComboBox<?>)component(p,"Displays")).setSelectedIndex(0);return null;});}
    static void waitFor(Callable<Boolean> condition)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        while(!condition.call()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(condition.call());
    }
    @AfterEach void close()throws Exception {
        edt(()->{panels.forEach(AtpgPlaybackPanel::close);return null;});
        waitFor(()->Thread.getAllStackTraces().keySet().stream().noneMatch(t->t.isAlive()&&t.getName().equals("AVE-ATPG-playback")));
    }
    @Test void idleActivationAndRefreshCannotStartOutputOrChooseThePrimaryDisplay()throws Exception {
        var output=new Output();var p=panel(output);edt(()->{p.activate();return null;});
        assertEquals(0,output.scans);assertEquals(0,output.opens);assertFalse(edt(p::busy));
        edt(()->{click(p,"Refresh");assertEquals(-1,((JComboBox<?>)component(p,"Displays")).getSelectedIndex());assertFalse(component(p,"Full").isEnabled());return null;});
        assertEquals(1,output.scans);assertEquals(0,output.opens);
    }
    @Test void previewPlaysExactSelectedSettingsAndFinishesWithFinalFrame()throws Exception {
        var output=new Output();var received=new AtomicReference<PatternSequence>();
        var p=panel(output,(s,l,n)->{received.set(s);return new AtpgPlayback(s,l,n);});
        edt(()->{field(p,"Fps","60000/1001");field(p,"Frames","2+3");((JCheckBox)component(p,"Loop")).doClick(0);click(p,"Play");return null;});
        waitFor(()->!edt(p::busy));assertEquals(new FrameRate(60000,1001),received.get().rate());assertEquals(5,received.get().count());assertEquals(source.get(),received.get().first());
        edt(()->{assertEquals("Frame 21",((JLabel)component(p,"Counter")).getText());assertEquals("Playback finished",status(p));assertNotNull(((AtpgOutput.Surface)component(p,"Preview")).frame());return null;});
        assertEquals(0,output.opens);
    }
    @Test void stopClosesOutputClearsPixelsAndAllowsAnotherExplicitStart()throws Exception {
        var output=new Output();var p=panel(output);choose(p);edt(()->{click(p,"Full");return null;});
        waitFor(()->edt(()->output.frames>0));assertEquals(1,output.opens);
        edt(()->{click(p,"Stop");assertNull(((AtpgOutput.Surface)component(p,"Preview")).frame());assertEquals("Playback stopped",status(p));return null;});
        assertEquals(1,output.closed);assertFalse(edt(p::busy));
        edt(()->{click(p,"Play");return null;});assertTrue(edt(p::busy));edt(()->{p.close();return null;});assertEquals(1,output.opens);
    }
    @Test void outputEscapeCallbackStopsPlayerAndDisposesOwnedSession()throws Exception {
        var output=new Output();var p=panel(output);choose(p);edt(()->{click(p,"Full");output.stopped.run();return null;});
        assertFalse(edt(p::busy));assertEquals(1,output.closed);assertEquals("Playback stopped",edt(()->status(p)));
    }
    @Test void missingDisplayOrInvalidSequenceCannotStartRendering()throws Exception {
        var output=new Output();var calls=new AtomicInteger();var p=panel(output,(s,l,n)->{calls.incrementAndGet();return new AtpgPlayback(s,l,n);});
        edt(()->{field(p,"Fps","0");click(p,"Play");assertTrue(status(p).contains("positive FPS"));field(p,"Fps","25");field(p,"Frames","1/2");click(p,"Play");assertTrue(status(p).contains("whole frame"));return null;});
        assertEquals(0,calls.get());assertEquals(0,output.opens);
        source.set(new PatternFrame.Spec(PatternFrame.Pattern.WHITE,8192,4096,1,1,1,0));
        edt(()->{field(p,"Frames","1");click(p,"Play");assertTrue(status(p).contains("16777216"));return null;});assertEquals(0,calls.get());
    }
    @Test void outputOpenFailureLeavesNoWorkerAndRestoresControls()throws Exception {
        var output=new Output();output.failOpen=true;var p=panel(output);choose(p);edt(()->{click(p,"Full");return null;});
        assertFalse(edt(p::busy));assertTrue(edt(()->status(p)).contains("selected display"));assertTrue(edt(()->component(p,"Play").isEnabled()));
    }
    @Test void undoRestoresTextAndCheckboxWithoutStartingPlayback()throws Exception {
        var output=new Output();var p=panel(output);
        edt(()->{field(p,"Frames","60*10");click(p,"Undo");click(p,"Undo");assertEquals("300",((JTextField)component(p,"Frames")).getText());
            ((JCheckBox)component(p,"Loop")).doClick(0);click(p,"Undo");assertTrue(((JCheckBox)component(p,"Loop")).isSelected());return null;});
        assertFalse(edt(p::busy));assertEquals(0,output.opens);
    }
    @Test void closeWhileRenderingDiscardsLateFramesAndDisposesTheScreen()throws Exception {
        var entered=new CountDownLatch(1);var released=new CountDownLatch(1);var output=new Output();
        var p=panel(output,(s,l,n)->new AtpgPlayback(s,l,n,(f,c)->{entered.countDown();try{released.await();}catch(InterruptedException ignored){}return new BufferedImage(1,1,1);},
                System::nanoTime,java.util.concurrent.locks.LockSupport::parkNanos,SwingUtilities::invokeLater));
        try{choose(p);edt(()->{click(p,"Full");return null;});assertTrue(entered.await(2,TimeUnit.SECONDS));edt(()->{p.close();return null;});released.countDown();
            assertEquals(1,output.closed);assertEquals(0,output.frames);assertEquals("",edt(()->status(p)));assertFalse(edt(()->component(p,"Play").isEnabled()));}
        finally{released.countDown();}
    }
    @Test void switchingTabsStopsTheRealWorkspacePlayer()throws Exception {
        var host=(com.vjstb.ledscheme.addon.AddonHost)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{com.vjstb.ledscheme.addon.AddonHost.class},(p,m,a)->{throw new AssertionError("Playback must not read the project");});
        var workspace=edt(()->new AtpgWorkspace(Locale.ENGLISH,host));
        try {
            edt(()->{var tabs=(JTabbedPane)AtpgPanelTest.find(workspace,"atpgTabs");tabs.setSelectedIndex(3);
                var p=(AtpgPlaybackPanel)tabs.getComponentAt(3);field(p,"Frames","1");click(p,"Play");assertTrue(p.busy());tabs.setSelectedIndex(0);assertFalse(p.busy());return null;});
        } finally {edt(()->{workspace.close();return null;});}
    }
    @Test void outputFrameFailureStopsRenderingAndReportsTheOperationError()throws Exception {
        var output=new Output();output.failFrame=true;var p=panel(output);choose(p);edt(()->{click(p,"Full");return null;});
        waitFor(()->!edt(p::busy));assertEquals(1,output.closed);assertTrue(edt(()->status(p)).contains("selected display"));
    }
}
