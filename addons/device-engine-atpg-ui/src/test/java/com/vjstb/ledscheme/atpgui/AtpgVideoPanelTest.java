package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import java.awt.Container;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Video actions must retain exact settings and stop safely across modal edits, cancellation and close. */
class AtpgVideoPanelTest {
    @TempDir Path temp;
    final List<AtpgVideoPanel> panels=new ArrayList<>();
    final AtomicReference<PatternFrame.Spec> source=new AtomicReference<>(new PatternFrame.Spec(PatternFrame.Pattern.MOVING_BAR,127,63,1,7,3,17));
    static <T>T edt(Callable<T> code)throws Exception{return AtpgPanelTest.edt(code);}
    static JTextField field(Container p,String key){return (JTextField)AtpgPanelTest.find(p,"video"+key);}
    static void click(Container p,String key){((JButton)AtpgPanelTest.find(p,"video"+key)).doClick(0);}
    static String status(Container p){return ((JTextArea)AtpgPanelTest.find(p,"videoStatus")).getText();}
    AtpgVideoPanel panel(AtpgPanel.SaveDialog dialog,AtpgVideoPanel.Work work)throws Exception{var p=edt(()->new AtpgVideoPanel(Locale.ENGLISH,source::get,dialog,work));panels.add(p);return p;}
    AtpgVideoPanel panel(AtpgVideoPanel.Work work)throws Exception{return panel(owner->temp.resolve("out.avi"),work);}
    void settle(AtpgVideoPanel p)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(edt(p::busy)&&System.nanoTime()<end)Thread.sleep(5);assertFalse(edt(p::busy));}
    @AfterEach void close()throws Exception{edt(()->{panels.forEach(AtpgVideoPanel::close);return null;});}
    @Test void constructionAndActivationNeverStartAnEncoder()throws Exception{
        var calls=new AtomicInteger();var p=panel((s,f,c,n)->{calls.incrementAndGet();throw new AssertionError();});edt(()->{p.activate();return null;});
        assertEquals(0,calls.get());assertFalse(edt(p::busy));assertTrue(edt(()->((JTextArea)AtpgPanelTest.find(p,"videoSource")).getText()).contains("127 × 63"));
    }
    @Test void exactFpsAndExpressionCountReachExporterWithoutChangingPattern()throws Exception{
        var received=new AtomicReference<PatternSequence>();var p=panel((s,f,c,n)->{received.set(s);n.accept(s.count());return new AtpgVideoExporter.Result(f,10,s.count(),s.rate());});
        edt(()->{field(p,"Fps").setText("60000/1001");field(p,"Frames").setText("2*3");click(p,"Save");return null;});settle(p);
        assertEquals(new FrameRate(60000,1001),received.get().rate());assertEquals(6,received.get().count());assertEquals(source.get(),received.get().first());assertTrue(edt(()->status(p)).startsWith("Video saved"));
    }
    @Test void invalidInputsFailBeforeOpeningChooserOrStartingEncoder()throws Exception{
        var p=panel(owner->{throw new AssertionError("Invalid input opened chooser");},(s,f,c,n)->{throw new AssertionError();});
        edt(()->{field(p,"Fps").setText("0/1");click(p,"Save");assertTrue(status(p).contains("positive FPS"));field(p,"Fps").setText("25");field(p,"Frames").setText("1.5");click(p,"Save");assertTrue(status(p).contains("whole frame"));return null;});
    }
    @Test void sourceOrSettingsChangedInsideChooserPreventExport()throws Exception{
        var calls=new AtomicInteger();var p=panel(owner->{source.set(new PatternFrame.Spec(PatternFrame.Pattern.RED,127,63,1,7,3,17));return temp.resolve("changed.avi");},(s,f,c,n)->{calls.incrementAndGet();return null;});
        edt(()->{click(p,"Save");return null;});assertEquals(0,calls.get());
        var other=panel(owner->{field((Container)owner,"Frames").setText("10");return temp.resolve("edited.avi");},(s,f,c,n)->{calls.incrementAndGet();return null;});edt(()->{click(other,"Save");return null;});assertEquals(0,calls.get());
    }
    @Test void closeInsideChooserCannotStartExport()throws Exception{
        var p=panel(owner->{((AtpgVideoPanel)owner).close();return temp.resolve("closed.avi");},(s,f,c,n)->{throw new AssertionError("Export after close");});edt(()->{click(p,"Save");return null;});assertFalse(edt(p::busy));
    }
    @Test void undoRestoresExpressionText()throws Exception{
        var p=panel((s,f,c,n)->{throw new AssertionError();});edt(()->{field(p,"Frames").setText("25*10");click(p,"Undo");click(p,"Undo");assertEquals("300",field(p,"Frames").getText());return null;});
    }
    @Test void missingRuntimeAndExistingFileHaveSpecificMessages()throws Exception{
        var p=panel((s,f,c,n)->{throw new FileNotFoundException();});edt(()->{click(p,"Save");return null;});settle(p);assertTrue(edt(()->status(p)).contains("FFmpeg is unavailable"));
        var other=panel((s,f,c,n)->{throw new FileAlreadyExistsException(f.toString());});edt(()->{click(other,"Save");return null;});settle(other);assertTrue(edt(()->status(other)).contains("already exists"));
    }
    @Test void cancellationReachesWorkerAndRestoresControls()throws Exception{
        var started=new CountDownLatch(1);var p=panel((s,f,c,n)->{started.countDown();try{while(!c.getAsBoolean())Thread.sleep(10);}catch(InterruptedException e){Thread.currentThread().interrupt();}assertTrue(c.getAsBoolean());throw new InterruptedIOException();});
        edt(()->{click(p,"Save");return null;});assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->{click(p,"Cancel");return null;});settle(p);
        assertEquals("Export cancelled",edt(()->status(p)));assertTrue(edt(()->field(p,"Frames").isEnabled()));
    }
    @Test void successfulPublicationWinsOverALateCancel()throws Exception{
        var started=new CountDownLatch(1);var released=new CountDownLatch(1);var p=panel((s,f,c,n)->{started.countDown();try{released.await();}catch(InterruptedException ignored){}return new AtpgVideoExporter.Result(f,10,s.count(),s.rate());});
        try{edt(()->{click(p,"Save");return null;});assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->{click(p,"Cancel");return null;});released.countDown();settle(p);assertTrue(edt(()->status(p)).startsWith("Video saved"));}
        finally{released.countDown();}
    }
    @Test void closingDropsLateCompletionsAndDoesNotReenableControls()throws Exception{
        var started=new CountDownLatch(1);var released=new CountDownLatch(1);var p=panel((s,f,c,n)->{started.countDown();try{released.await();}catch(InterruptedException ignored){}return new AtpgVideoExporter.Result(f,10,s.count(),s.rate());});
        try{edt(()->{click(p,"Save");return null;});assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->{p.close();return null;});released.countDown();settle(p);assertEquals("",edt(()->status(p)));assertFalse(edt(()->field(p,"Frames").isEnabled()));}
        finally{released.countDown();}
    }
}
