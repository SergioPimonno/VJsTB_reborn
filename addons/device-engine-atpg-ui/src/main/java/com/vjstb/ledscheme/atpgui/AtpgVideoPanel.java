package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.undo.UndoManager;

/** Video settings operate on an immutable copy of the explicitly selected pattern. */
public final class AtpgVideoPanel extends JPanel implements AutoCloseable {
    interface Work { AtpgVideoExporter.Result export(PatternSequence sequence,Path target,BooleanSupplier cancelled,LongConsumer progress)throws IOException; }
    private final Supplier<PatternFrame.Spec> source;
    private final AtpgPanel.SaveDialog dialog;
    private final Work work;
    private final ResourceBundle strings,patterns;
    private final JTextField fps=new JTextField("60000/1001",18),frames=new JTextField("300",18);
    private final JTextArea caption=area(2),status=area(3);
    private final JButton save,cancel,undoButton;
    private final UndoManager undo=new UndoManager();
    private final JProgressBar progress=new JProgressBar(0,1000);
    private final AtomicBoolean progressQueued=new AtomicBoolean();
    private volatile long completedFrames;
    private volatile Thread worker;
    private volatile AtomicBoolean stop;
    private volatile boolean closed;
    private boolean busy;
    private long revision;
    public AtpgVideoPanel(Locale locale,Supplier<PatternFrame.Spec> source,AtpgPanel.SaveDialog dialog){
        this(locale,source,dialog,(sequence,target,cancelled,progress)->new AtpgVideoExporter().exportInstalled(sequence,target,Long.MAX_VALUE,cancelled,progress));
    }
    AtpgVideoPanel(Locale locale,Supplier<PatternFrame.Spec> source,AtpgPanel.SaveDialog dialog,Work work){
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Swing EDT required");this.source=Objects.requireNonNull(source);this.work=Objects.requireNonNull(work);
        strings=ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.video",locale,AtpgPanel.class.getClassLoader(),new AtpgPanel.LocalBundles());
        patterns=ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.messages",locale,AtpgPanel.class.getClassLoader(),new AtpgPanel.LocalBundles());
        this.dialog=dialog!=null?dialog:owner->{var c=new JFileChooser();c.setDialogTitle(text("save"));c.setFileFilter(new FileNameExtensionFilter("AVI","avi"));return c.showSaveDialog(owner)==JFileChooser.APPROVE_OPTION?c.getSelectedFile().toPath():null;};
        setLayout(new BorderLayout(12,12));setBorder(BorderFactory.createEmptyBorder(20,20,20,20));setPreferredSize(new Dimension(1000,660));
        var top=new JPanel(new BorderLayout());var title=new JLabel(text("title"));title.setFont(title.getFont().deriveFont(Font.BOLD,title.getFont().getSize2D()+4));top.add(title,BorderLayout.CENTER);
        var guide=new JButton(text("guide"));guide.addActionListener(e->guide());top.add(guide,BorderLayout.EAST);add(top,BorderLayout.NORTH);
        var form=new JPanel(new GridBagLayout());var c=new GridBagConstraints();c.gridx=0;c.gridy=0;c.gridwidth=2;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;c.insets=new Insets(8,0,8,16);
        caption.setName("videoSource");form.add(caption,c);c.gridwidth=1;
        field(form,"fps",fps,1,c);field(form,"frames",frames,2,c);fps.setToolTipText(text("fpsHint"));frames.setToolTipText(text("framesHint"));
        c.gridx=0;c.gridy=3;c.gridwidth=2;progress.setName("videoProgress");progress.setStringPainted(true);progress.setString("");form.add(progress,c);
        var middle=new JPanel(new BorderLayout());middle.add(form,BorderLayout.NORTH);status.setName("videoStatus");middle.add(status,BorderLayout.CENTER);add(middle,BorderLayout.CENTER);
        save=new JButton(text("save"));save.setName("videoSave");save.addActionListener(e->start());cancel=new JButton(text("cancel"));cancel.setName("videoCancel");cancel.addActionListener(e->cancel());
        undoButton=new JButton(text("undo"));undoButton.setName("videoUndo");undoButton.addActionListener(e->undo());var actions=new JPanel(new GridLayout(1,3,8,0));actions.add(undoButton);actions.add(save);actions.add(cancel);add(actions,BorderLayout.SOUTH);
        undo.setLimit(100);for(var input:java.util.List.of(fps,frames)){input.getDocument().addUndoableEditListener(e->{undo.addEdit(e.getEdit());update();});input.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){edited();}public void removeUpdate(DocumentEvent e){edited();}public void changedUpdate(DocumentEvent e){edited();}});}
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"),"undo");getActionMap().put("undo",new AbstractAction(){public void actionPerformed(ActionEvent e){undo();}});update();
    }
    private String text(String key){return strings.getString(key);}
    private static JTextArea area(int lines){var a=new JTextArea(lines,1);a.setEditable(false);a.setLineWrap(true);a.setWrapStyleWord(true);a.setOpaque(false);a.setFont(UIManager.getFont("Label.font"));a.setForeground(UIManager.getColor("Label.foreground"));return a;}
    private void field(JPanel form,String key,JTextField input,int row,GridBagConstraints c){var label=new JLabel(text(key));label.setLabelFor(input);input.setName("video"+Character.toUpperCase(key.charAt(0))+key.substring(1));input.getAccessibleContext().setAccessibleName(label.getText());c.gridy=row;c.gridx=0;c.weightx=0;form.add(label,c);c.gridx=1;c.weightx=1;form.add(input,c);}
    private void edited(){revision++;status.setText("");progress.setValue(0);progress.setString("");update();}
    private void undo(){if(!closed&&!busy&&undo.canUndo())undo.undo();update();}
    public void activate(){if(closed||busy)return;try{describe(source.get());status.setText("");}catch(IllegalArgumentException failure){caption.setText("");status.setText(failure.getMessage());}}
    private void describe(PatternFrame.Spec selected){caption.setText(patterns.getString("pattern."+selected.pattern())+" · "+selected.width()+" × "+selected.height()+"\n"+text("firstFrame")+" "+Long.toUnsignedString(selected.frameId()));}
    public boolean busy(){return busy;}
    private PatternSequence sequence(PatternFrame.Spec selected){
        FrameRate rate;try{rate=FrameRate.parse(fps.getText());}catch(IllegalArgumentException failure){fps.requestFocusInWindow();throw new IllegalArgumentException(text("fpsError"));}
        String input=frames.getText();Double count=input.length()<=128?MathExpr.tryEval(input):null;
        if(count==null||!Double.isFinite(count)||count<1||count>Integer.MAX_VALUE||count!=Math.rint(count)){frames.requestFocusInWindow();throw new IllegalArgumentException(text("framesError"));}
        try{return new PatternSequence(selected,PatternFrame.Budget.DEFAULT,rate,count.longValue());}catch(IllegalArgumentException failure){throw new IllegalArgumentException(text("sequenceError"));}
    }
    private void start(){
        if(closed||busy)return;
        try{
            var selected=source.get();var sequence=sequence(selected);long token=revision;Path file=dialog.choose(this);if(file==null)return;
            if(closed||token!=revision||!selected.equals(source.get()))return;
            if(file.getFileName()==null||!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".avi"))throw new IllegalArgumentException(text("aviName"));
            describe(selected);var cancellation=new AtomicBoolean();stop=cancellation;busy=true;completedFrames=0;progress.setValue(0);progress.setString("0 / "+sequence.count());status.setText(text("exporting"));update();
            worker=new Thread(()->{
                AtpgVideoExporter.Result result=null;Exception failure=null;
                try{result=work.export(sequence,file,cancellation::get,done->{completedFrames=done;if(progressQueued.compareAndSet(false,true))SwingUtilities.invokeLater(()->{progressQueued.set(false);if(closed||!busy||revision!=token)return;
                    long current=completedFrames;progress.setValue((int)Math.min(1000,current*1000/sequence.count()));progress.setString(current+" / "+sequence.count());});});}
                catch(Exception error){failure=error;}
                var saved=result;var problem=failure;SwingUtilities.invokeLater(()->{worker=null;stop=null;busy=false;if(closed)return;
                    if(problem==null){progress.setValue(1000);progress.setString(sequence.count()+" / "+sequence.count());status.setText(text("saved")+"\n"+saved.file());}
                    else status.setText(problem instanceof CancellationException||problem instanceof InterruptedIOException||problem instanceof InterruptedException?text("cancelled"):
                        problem instanceof FileAlreadyExistsException?text("exists"):problem instanceof FileNotFoundException?text("missingRuntime"):text("failed"));update();
                });
            },"AVE-ATPG-video");worker.setDaemon(true);worker.start();
        }catch(IllegalArgumentException failure){status.setText(failure.getMessage());}
    }
    private void cancel(){var cancellation=stop;if(cancellation!=null)cancellation.set(true);Thread task=worker;if(task!=null)task.interrupt();}
    private void update(){boolean enabled=!closed&&!busy;fps.setEnabled(enabled);frames.setEnabled(enabled);save.setEnabled(enabled);cancel.setEnabled(!closed&&busy);undoButton.setEnabled(enabled&&undo.canUndo());}
    private void guide(){var help=area(18);help.setText(text("guideText"));help.setCaretPosition(0);var scroll=new JScrollPane(help);scroll.setPreferredSize(new Dimension(620,400));JOptionPane.showMessageDialog(this,scroll,text("guide"),JOptionPane.PLAIN_MESSAGE);}
    public void close(){closed=true;cancel();Runnable cleanup=()->{undo.discardAllEdits();caption.setText("");status.setText("");update();};if(SwingUtilities.isEventDispatchThread())cleanup.run();else SwingUtilities.invokeLater(cleanup);}
}
