package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.*;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.undo.*;

/** Playback starts only on an explicit action; tab changes and module close stop every owned output. */
public final class AtpgPlaybackPanel extends JPanel implements AutoCloseable {
    interface Factory { AtpgPlayback create(PatternSequence sequence,boolean loop,AtpgPlayback.Listener listener); }
    private final Supplier<PatternFrame.Spec> source;
    private final AtpgOutput.Backend output;
    private final Factory factory;
    private final ResourceBundle strings,patterns;
    private final JTextField fps=new JTextField("60000/1001",15),frames=new JTextField("300",15);
    private final JCheckBox loop=new JCheckBox(),fit=new JCheckBox();
    private final JComboBox<AtpgOutput.Display> displays=new JComboBox<>();
    private final AtpgOutput.Surface preview=new AtpgOutput.Surface(true,true);
    private final JTextArea caption=area(2),status=area(2);
    private final JLabel counter=new JLabel(" ");
    private final JButton play,stop,full,refresh,undoButton;
    private final UndoManager undo=new UndoManager();
    private AtpgPlayback player;
    private AtpgOutput.Session screen;
    private boolean closed,undoing,playing;
    private long generation;

    public AtpgPlaybackPanel(Locale locale,Supplier<PatternFrame.Spec> source) {
        this(locale,source,new AtpgOutput.Desktop(),AtpgPlayback::new);
    }
    AtpgPlaybackPanel(Locale locale,Supplier<PatternFrame.Spec> source,AtpgOutput.Backend output,Factory factory) {
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Swing EDT required");
        this.source=Objects.requireNonNull(source);this.output=Objects.requireNonNull(output);this.factory=Objects.requireNonNull(factory);
        strings=ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.playback",locale,AtpgPanel.class.getClassLoader(),new AtpgPanel.LocalBundles());
        patterns=ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.messages",locale,AtpgPanel.class.getClassLoader(),new AtpgPanel.LocalBundles());
        setLayout(new BorderLayout(12,12));setBorder(BorderFactory.createEmptyBorder(16,16,16,16));setPreferredSize(new Dimension(1000,660));
        var top=new JPanel(new BorderLayout());var title=new JLabel(text("title"));title.setFont(title.getFont().deriveFont(Font.BOLD,title.getFont().getSize2D()+4));
        top.add(title,BorderLayout.CENTER);var help=new JButton(text("guide"));help.addActionListener(e->guide());top.add(help,BorderLayout.EAST);add(top,BorderLayout.NORTH);
        var form=new JPanel(new GridBagLayout());row(form,"fps",fps,0);row(form,"frames",frames,1);
        fps.setName("playbackFps");frames.setName("playbackFrames");fps.setToolTipText(text("fpsHint"));frames.setToolTipText(text("framesHint"));
        loop.setText(text("loop"));loop.setName("playbackLoop");loop.setSelected(true);row(form,null,loop,2);
        fit.setText(text("fit"));fit.setName("playbackFit");fit.setToolTipText(text("fitHint"));row(form,null,fit,3);
        displays.setName("playbackDisplays");displays.setPrototypeDisplayValue(new AtpgOutput.Display("","Display 2 · 3840 × 2160"));
        row(form,"display",displays,4);refresh=new JButton(text("refresh"));refresh.setName("playbackRefresh");refresh.addActionListener(e->refresh());row(form,null,refresh,5);
        undoButton=new JButton(text("undo"));undoButton.setName("playbackUndo");undoButton.addActionListener(e->undo());row(form,null,undoButton,6);
        var left=new JPanel(new BorderLayout());left.setPreferredSize(new Dimension(290,360));left.add(form,BorderLayout.NORTH);
        caption.setName("playbackSource");preview.setName("playbackPreview");counter.setName("playbackCounter");
        counter.setFont(new Font(Font.MONOSPACED,Font.PLAIN,counter.getFont().getSize()));counter.setPreferredSize(new Dimension(300,24));
        var right=new JPanel(new BorderLayout(0,8));right.add(caption,BorderLayout.NORTH);right.add(preview,BorderLayout.CENTER);right.add(counter,BorderLayout.SOUTH);
        var middle=new JPanel(new BorderLayout(12,0));middle.add(left,BorderLayout.WEST);middle.add(right,BorderLayout.CENTER);add(middle,BorderLayout.CENTER);
        play=new JButton(text("play"));play.setName("playbackPlay");play.addActionListener(e->start(false));
        stop=new JButton(text("stop"));stop.setName("playbackStop");stop.addActionListener(e->stop());
        full=new JButton(text("full"));full.setName("playbackFull");full.addActionListener(e->start(true));full.setToolTipText(text("fullHint"));
        var actions=new JPanel(new GridLayout(1,3,8,0));actions.add(play);actions.add(full);actions.add(stop);
        var bottom=new JPanel(new BorderLayout(0,8));status.setName("playbackStatus");bottom.add(status,BorderLayout.NORTH);bottom.add(actions,BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);
        undo.setLimit(100);
        for(var field:java.util.List.of(fps,frames)) {
            field.getDocument().addUndoableEditListener(e->{if(!undoing)undo.addEdit(e.getEdit());update();});
            field.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){edited();}public void removeUpdate(DocumentEvent e){edited();}public void changedUpdate(DocumentEvent e){edited();}});
        }
        for(var check:java.util.List.of(loop,fit))check.addActionListener(e->{
            boolean value=check.isSelected();
            if(!undoing)undo.addEdit(new AbstractUndoableEdit(){public void undo(){super.undo();check.setSelected(!value);edited();}});
            edited();
        });
        displays.addActionListener(e->update());
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"),"undo");
        getActionMap().put("undo",new AbstractAction(){public void actionPerformed(ActionEvent e){undo();}});
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"stop");
        getActionMap().put("stop",new AbstractAction(){public void actionPerformed(ActionEvent e){stop();}});
        update();
    }
    private String text(String key){return strings.getString(key);}
    private static JTextArea area(int lines){var a=new JTextArea(lines,1);a.setEditable(false);a.setLineWrap(true);a.setWrapStyleWord(true);a.setOpaque(false);a.setFont(UIManager.getFont("Label.font"));a.setForeground(UIManager.getColor("Label.foreground"));return a;}
    private void row(JPanel form,String key,JComponent component,int row) {
        var c=new GridBagConstraints();c.gridx=0;c.gridy=row;c.insets=new Insets(7,0,7,10);c.fill=GridBagConstraints.HORIZONTAL;
        if(key!=null){var label=new JLabel(text(key));label.setLabelFor(component);form.add(label,c);component.getAccessibleContext().setAccessibleName(label.getText());c.gridx=1;}
        else c.gridwidth=2;
        c.weightx=1;form.add(component,c);
    }
    public void activate() {
        if(closed||playing)return;
        try{describe(source.get());status.setText("");}catch(IllegalArgumentException failure){caption.setText("");status.setText(failure.getMessage());}
    }
    private void describe(PatternFrame.Spec selected){caption.setText(patterns.getString("pattern."+selected.pattern())+" · "+selected.width()+" × "+selected.height());}
    private void edited(){if(playing)stop();preview.setFrame(null);counter.setText(" ");status.setText("");update();}
    private void undo(){if(closed||playing||!undo.canUndo())return;undoing=true;try{undo.undo();}finally{undoing=false;}update();}
    private void refresh() {
        if(closed||playing)return;
        try {
            AtpgOutput.Display selected=(AtpgOutput.Display)displays.getSelectedItem();var available=output.displays();
            displays.setModel(new DefaultComboBoxModel<>(available.toArray(AtpgOutput.Display[]::new)));
            // Require an explicit selection on the first scan; never silently target the primary display.
            displays.setSelectedIndex(-1);
            if(selected!=null)available.stream().filter(d->d.id().equals(selected.id())).findFirst().ifPresent(displays::setSelectedItem);
            status.setText(available.isEmpty()?text("noDisplays"):"");
        } catch(RuntimeException failure){status.setText(text("displayFailed"));}
        update();
    }
    private PatternSequence sequence(PatternFrame.Spec spec) {
        FrameRate rate;try{rate=FrameRate.parse(fps.getText());}catch(IllegalArgumentException failure){fps.requestFocusInWindow();throw new IllegalArgumentException(text("fpsError"));}
        String expression=frames.getText();Double count=expression.length()<=128?MathExpr.tryEval(expression):null;
        if(count==null||!Double.isFinite(count)||count<1||count>Integer.MAX_VALUE||count!=Math.rint(count)){frames.requestFocusInWindow();throw new IllegalArgumentException(text("framesError"));}
        if((long)spec.width()*spec.height()>AtpgPlayback.MAX_PIXELS)throw new IllegalArgumentException(text("sizeError"));
        try{return new PatternSequence(spec,PatternFrame.Budget.DEFAULT,rate,count.longValue());}catch(IllegalArgumentException failure){throw new IllegalArgumentException(text("sequenceError"));}
    }
    private void start(boolean fullscreen) {
        if(closed||playing)return;
        try {
            var selected=source.get();var sequence=sequence(selected);
            var display=(AtpgOutput.Display)displays.getSelectedItem();
            if(fullscreen&&display==null)throw new IllegalArgumentException(text("selectDisplay"));
            long token=++generation;
            var next=factory.create(sequence,loop.isSelected(),new AtpgPlayback.Listener(){
                public void frame(AtpgPlayback.Frame frame){
                    if(closed||generation!=token)return;
                    preview.setFrame(frame.image());counter.setText(text("frame")+" "+Long.toUnsignedString(frame.id()));
                    try{if(screen!=null)screen.frame(frame.image());}
                    catch(RuntimeException failure){stopInternal();preview.setFrame(null);counter.setText(" ");status.setText(text("displayFailed"));update();}
                }
                public void ended(Exception failure){
                    if(closed||generation!=token)return;
                    playing=false;player=null;closeScreen();
                    status.setText(failure==null?text("finished"):text("failed"));update();
                }
            });
            player=next;
            if(fullscreen)screen=output.open(display,fit.isSelected(),this::stop);
            if(closed||generation!=token){next.close();closeScreen();player=null;return;}
            playing=true;preview.setFrame(null);counter.setText(" ");describe(selected);status.setText("");update();next.start();
        }catch(IllegalArgumentException failure){stopInternal();status.setText(failure.getMessage());update();}
        catch(RuntimeException failure){stopInternal();status.setText(fullscreen?text("displayFailed"):text("failed"));update();}
    }
    private void closeScreen(){var current=screen;screen=null;if(current!=null)current.close();}
    private void stopInternal(){generation++;if(player!=null)player.close();player=null;playing=false;closeScreen();}
    public void stop(){stopInternal();preview.setFrame(null);counter.setText(" ");if(!closed)status.setText(text("stopped"));update();}
    public boolean busy(){return playing;}
    private void update() {
        boolean enabled=!closed&&!playing;
        for(var input:java.util.List.of(fps,frames,loop,fit,displays,refresh,play))input.setEnabled(enabled);
        full.setEnabled(enabled&&displays.getSelectedItem()!=null);stop.setEnabled(!closed&&playing);undoButton.setEnabled(enabled&&undo.canUndo());
    }
    private void guide(){var help=area(20);help.setText(text("guideText"));help.setCaretPosition(0);var scroll=new JScrollPane(help);scroll.setPreferredSize(new Dimension(640,430));JOptionPane.showMessageDialog(this,scroll,text("guide"),JOptionPane.PLAIN_MESSAGE);}
    public void close() {
        Runnable cleanup=()->{if(closed)return;closed=true;stopInternal();preview.setFrame(null);caption.setText("");status.setText("");counter.setText(" ");undo.discardAllEdits();update();};
        if(SwingUtilities.isEventDispatchThread())cleanup.run();else SwingUtilities.invokeLater(cleanup);
    }
}
