package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.PatternFrame;
import com.vjstb.ledscheme.deviceatpg.PatternFrame.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Controls and actual exports; async completion must respect cancellation, changed input and close. */
class AtpgPanelTest {
    @TempDir Path temp;
    final List<AtpgPanel> panels=new ArrayList<>();
    static <T> T edt(Callable<T> code) throws Exception { var task=new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static Component find(Container p,String name) {
        for(var c:p.getComponents()) { if(name.equals(c.getName())) return c; if(c instanceof Container child) { Component result=find(child,name); if(result!=null)return result; } } return null;
    }
    static JTextField field(AtpgPanel p,String key) { return (JTextField)Objects.requireNonNull(find(p,key)); }
    static JButton button(AtpgPanel p,String key) { return (JButton)Objects.requireNonNull(find(p,key)); }
    static void click(AtpgPanel p,String key) { button(p,key).doClick(0); }
    static void pattern(AtpgPanel p,Pattern value) { ((JComboBox<?>)find(p,"pattern")).setSelectedItem(value); }
    static String status(AtpgPanel p) { return ((JTextArea)find(p,"status")).getText(); }
    AtpgPanel panel(AtpgPanel.SaveDialog dialog) throws Exception { var p=edt(()->new AtpgPanel(Locale.ENGLISH,dialog)); panels.add(p); return p; }
    AtpgPanel panel(AtpgPanel.Work work) throws Exception { var p=edt(()->new AtpgPanel(Locale.ENGLISH,owner->temp.resolve("out.png"),work)); panels.add(p); return p; }
    static void settle(AtpgPanel p) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        while(edt(p::busy) && System.nanoTime()<end) Thread.sleep(5);
        assertFalse(edt(p::busy),"Operation did not finish");
    }
    @AfterEach void close() throws Exception { edt(()->{panels.forEach(AtpgPanel::close);return null;}); }
    @Test void constructorIsIdleAndPreviewUsesMathExpressionsWithoutChangingDimensions() throws Exception {
        var p=panel(owner->null); assertFalse(edt(p::busy)); assertNull(edt(p::preview));
        edt(()->{field(p,"width").setText("3*7");field(p,"height").setText("5");click(p,"preview");return null;});settle(p);
        edt(()->{assertEquals(21,p.preview().getWidth());assertEquals(5,p.preview().getHeight());assertEquals(21,p.previewSpec().width());
            var frame=new PatternFrame(p.previewSpec(),Budget.DEFAULT);
            for(int y=0;y<5;y++)for(int x=0;x<21;x++)assertEquals(frame.rgbAt(x,y),p.preview().getRGB(x,y)&0xffffff);return null;});
    }
    @Test void editedValuesClearPreviewAndControlZRestoresDocumentAndPattern() throws Exception {
        var p=panel(owner->null);edt(()->{click(p,"preview");return null;});settle(p);
        edt(()->{field(p,"width").setText("100");assertNull(p.preview());click(p,"undo");click(p,"undo");assertEquals("1920",field(p,"width").getText());
            pattern(p,Pattern.GAMMA_RAMP_H);assertTrue(field(p,"gamma").isEnabled());assertFalse(field(p,"cell").isEnabled());
            Object key=p.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control Z"));p.getActionMap().get(key).actionPerformed(null);
            assertEquals(Pattern.COLOR_BARS,p.spec().pattern());assertFalse(field(p,"gamma").isEnabled());return null;});
    }
    @Test void exactUnsignedCounterAndSingleUndoWrapWithoutDoubleRounding() throws Exception {
        var p=panel(owner->null);
        edt(()->{pattern(p,Pattern.FRAME_LABEL);field(p,"frame").setText("9007199254740993");assertEquals(9007199254740993L,p.spec().frameId());
            field(p,"frame").setText("18446744073709551615");assertEquals(-1L,p.spec().frameId());click(p,"nextFrame");assertEquals("0",field(p,"frame").getText());
            click(p,"undo");assertEquals("18446744073709551615",field(p,"frame").getText());field(p,"frame").setText("0");click(p,"previousFrame");assertEquals(-1L,p.spec().frameId());return null;});
    }
    @ParameterizedTest @ValueSource(strings={"-1","18446744073709551616","1+1","1.0","NaN",""})
    void invalidFrameIdentifiersNeverStartRendering(String input) throws Exception {
        var p=panel(owner->null);edt(()->{pattern(p,Pattern.FRAME_LABEL);field(p,"frame").setText(input);click(p,"preview");assertFalse(p.busy());assertNull(p.preview());assertTrue(status(p).contains("Frame ID"));return null;});
    }
    @Test void validatesPixelsBudgetAndFrameFitBeforeAnyWork() throws Exception {
        var p=panel(owner->null);edt(()->{
            field(p,"width").setText("12.5");click(p,"preview");assertFalse(p.busy());assertTrue(status(p).contains("integer"));
            field(p,"width").setText("1000000");field(p,"height").setText("1000000");click(p,"preview");assertTrue(status(p).contains("budget"));
            pattern(p,Pattern.FRAME_LABEL);field(p,"width").setText("10");field(p,"height").setText("10");click(p,"preview");assertTrue(status(p).contains("digits"));
            pattern(p,Pattern.GAMMA_RAMP_H);field(p,"gamma").setText("0");click(p,"preview");assertTrue(status(p).contains("positive"));assertFalse(p.busy());return null;});
    }
    @Test void exportsFullSizeAndPreservesExistingFile() throws Exception {
        Path target=temp.resolve("full.png");var p=panel(owner->target);
        edt(()->{pattern(p,Pattern.GAMMA_RAMP_H);field(p,"width").setText("1921");field(p,"height").setText("2");field(p,"gamma").setText("2");click(p,"preview");return null;});settle(p);
        assertEquals(960,edt(p::preview).getWidth());edt(()->{click(p,"export");return null;});settle(p);
        var image=ImageIO.read(target.toFile());assertEquals(1921,image.getWidth());assertEquals(2,image.getHeight());assertEquals(0x808080,image.getRGB(480,1)&0xffffff);
        byte[] before=Files.readAllBytes(target);edt(()->{click(p,"export");return null;});settle(p);assertArrayEquals(before,Files.readAllBytes(target));assertTrue(edt(()->status(p)).contains("already exists"));
    }
    @Test void cancelledOrClosingSaveDialogNeverStartsExport() throws Exception {
        var p=panel(owner->null);edt(()->{click(p,"export");assertFalse(p.busy());return null;});
        var q=panel(owner->{((AtpgPanel)owner).close();return temp.resolve("closed.png");});
        edt(()->{click(q,"export");assertFalse(q.busy());return null;});assertFalse(Files.exists(temp.resolve("closed.png")));
    }
    @Test void cancelDiscardsEvenAWorkerThatReturnsAfterIgnoringInterruption() throws Exception {
        var entered=new CountDownLatch(1);var released=new CountDownLatch(1);var calls=new AtomicInteger();
        var p=panel(new AtpgPanel.Work(){
            public BufferedImage preview(PatternFrame frame,BooleanSupplier cancelled)throws Exception{calls.incrementAndGet();entered.countDown();try{released.await();}catch(InterruptedException ignored){}return new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB);}
            public void export(PatternFrame f,Path path,BooleanSupplier c){fail("No export");}
        });
        edt(()->{click(p,"preview");click(p,"preview");return null;});assertTrue(entered.await(2,TimeUnit.SECONDS));
        edt(()->{assertFalse(button(p,"export").isEnabled());click(p,"cancel");return null;});released.countDown();settle(p);
        assertEquals(1,calls.get());assertNull(edt(p::preview));assertTrue(edt(()->status(p)).contains("cancelled"));
    }
    @Test void completedExportReportsSavedWhenCancellationArrivesAfterPublication() throws Exception {
        var published=new CountDownLatch(1);var p=panel(new AtpgPanel.Work(){
            public BufferedImage preview(PatternFrame f,BooleanSupplier c){throw new AssertionError();}
            public void export(PatternFrame f,Path path,BooleanSupplier c)throws Exception{
                f.writePng(path,c);published.countDown();try{new CountDownLatch(1).await();}catch(InterruptedException ignored){}
            }
        });
        edt(()->{field(p,"width").setText("2");field(p,"height").setText("2");click(p,"export");return null;});assertTrue(published.await(2,TimeUnit.SECONDS));
        edt(()->{click(p,"cancel");return null;});settle(p);assertTrue(Files.exists(temp.resolve("out.png")));assertTrue(edt(()->status(p)).contains("saved"));
    }
    @Test void closeDiscardsLatePreviewWithoutCreatingWindowOrRestoringControls() throws Exception {
        var entered=new CountDownLatch(1);var p=panel(new AtpgPanel.Work(){
            public BufferedImage preview(PatternFrame f,BooleanSupplier c)throws Exception{entered.countDown();try{new CountDownLatch(1).await();}catch(InterruptedException ignored){}return new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);}
            public void export(PatternFrame f,Path path,BooleanSupplier c){throw new AssertionError();}
        });
        edt(()->{click(p,"preview");return null;});assertTrue(entered.await(2,TimeUnit.SECONDS));p.close();settle(p);
        assertNull(edt(p::preview));assertFalse(edt(()->button(p,"preview").isEnabled()));assertEquals(0,Window.getWindows().length);
    }
}
