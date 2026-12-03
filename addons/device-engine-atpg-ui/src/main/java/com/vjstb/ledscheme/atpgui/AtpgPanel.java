package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.PatternFrame;
import com.vjstb.ledscheme.deviceatpg.PatternFrame.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.NumberFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.undo.*;

/** Explicit preview/export only; no playback loop, network, project writes or output device. */
public final class AtpgPanel extends JPanel implements AutoCloseable {
    public interface SaveDialog { Path choose(Component owner); }
    interface Work {
        BufferedImage preview(PatternFrame frame, BooleanSupplier cancelled) throws Exception;
        void export(PatternFrame frame, Path file, BooleanSupplier cancelled) throws Exception;
    }
    private static final Work WORK = new Work() {
        public BufferedImage preview(PatternFrame frame, BooleanSupplier cancelled) { return AtpgPreview.render(frame, cancelled); }
        public void export(PatternFrame frame, Path file, BooleanSupplier cancelled) throws IOException { frame.writePng(file, cancelled); }
    };
    private final ResourceBundle strings;
    private final NumberFormat numbers;
    private final SaveDialog dialog;
    private final Work work;
    private final JComboBox<Pattern> pattern = new JComboBox<>(Pattern.values());
    private final Map<String,JTextField> fields = new LinkedHashMap<>();
    private final Map<String,JButton> buttons = new LinkedHashMap<>();
    private final UndoManager undo = new UndoManager();
    private final JTextArea status = area(2);
    private final JLabel caption = new JLabel();
    private final PreviewCanvas canvas = new PreviewCanvas();
    private BufferedImage preview;
    private Spec previewSpec;
    private volatile Thread worker;
    private volatile AtomicBoolean cancelled;
    private volatile boolean closed;
    private boolean busy, undoing;
    private long revision;

    public AtpgPanel(Locale locale) { this(locale, null); }
    public AtpgPanel(Locale locale, SaveDialog dialog) { this(locale, dialog, WORK); }
    AtpgPanel(Locale locale, SaveDialog dialog, Work work) {
        requireEdt(); this.work = Objects.requireNonNull(work);
        strings = ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.messages", locale, AtpgPanel.class.getClassLoader(), new LocalBundles());
        numbers = NumberFormat.getNumberInstance(locale); numbers.setGroupingUsed(false); numbers.setMaximumFractionDigits(12);
        this.dialog = dialog == null ? owner -> {
            var chooser = new JFileChooser(); chooser.setDialogTitle(text("export")); chooser.setFileFilter(new FileNameExtensionFilter("PNG", "png"));
            return chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        } : dialog;
        setLayout(new BorderLayout(12, 12)); setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16)); setPreferredSize(new Dimension(1000, 660));
        undo.setLimit(100); pattern.setSelectedItem(Pattern.COLOR_BARS);
        var title = new JLabel(text("title")); title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 5));
        var top = new JPanel(new BorderLayout()); top.add(title, BorderLayout.CENTER); top.add(button("guide", this::guide), BorderLayout.EAST); add(top, BorderLayout.NORTH);
        var form = new JPanel(new GridBagLayout()); form.setBorder(BorderFactory.createTitledBorder(text("parameters")));
        pattern.setRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> l, Object value, int i, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(l, value == null ? "" : text("pattern." + ((Pattern) value).name()), i, selected, focus);
            }
        });
        row(form,"pattern",pattern,0); field(form,"width","1920",1); field(form,"height","1080",2); field(form,"cell","8",3);
        field(form,"bar","16",4); field(form,"step","1",5); field(form,"gamma","2.2",6); field(form,"frame","0",7);
        fields.get("frame").setToolTipText(text("frameHint")); fields.get("cell").setToolTipText(text("cellHint"));
        final Pattern[] previous = {(Pattern) pattern.getSelectedItem()};
        pattern.addActionListener(e -> { Pattern before = previous[0], after = (Pattern) pattern.getSelectedItem(); previous[0] = after;
            if (!undoing && before != after) undo.addEdit(new AbstractUndoableEdit() { public void undo() { super.undo(); pattern.setSelectedItem(before); } });
            edited();
        });
        var frames = new JPanel(new GridLayout(1,2,8,0)); frames.add(button("previousFrame", () -> shift(-1))); frames.add(button("nextFrame", () -> shift(1)));
        var left = new JPanel(new BorderLayout(0,8)); left.setPreferredSize(new Dimension(320,480)); left.add(form,BorderLayout.NORTH); left.add(frames,BorderLayout.CENTER);
        var edits = new JPanel(new GridLayout(1,1)); edits.add(button("undo",this::undo)); left.add(edits,BorderLayout.SOUTH);
        // Keep frame navigation compact, rather than stretching buttons into the unused form area.
        var formAndFrames = new JPanel(new BorderLayout(0,8)); formAndFrames.add(form,BorderLayout.NORTH); formAndFrames.add(frames,BorderLayout.SOUTH);
        left.remove(form); left.remove(frames); left.add(formAndFrames,BorderLayout.NORTH);
        var right = new JPanel(new BorderLayout(0,8)); caption.setName("previewCaption"); canvas.setName("previewCanvas");
        caption.putClientProperty("html.disable",true); right.add(caption,BorderLayout.NORTH); right.add(canvas,BorderLayout.CENTER);
        var actions = new JPanel(new GridLayout(1,3,8,0)); actions.add(button("preview",() -> start(false))); actions.add(button("export",() -> start(true))); actions.add(button("cancel",this::cancel)); right.add(actions,BorderLayout.SOUTH);
        var content = new JPanel(new BorderLayout(12,0)); content.add(left,BorderLayout.WEST); content.add(right,BorderLayout.CENTER); add(content,BorderLayout.CENTER);
        status.setName("status"); status.getAccessibleContext().setAccessibleName(text("status")); add(status,BorderLayout.SOUTH);
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"),"undo");
        getActionMap().put("undo",new AbstractAction() { public void actionPerformed(ActionEvent e) { undo(); } });
        updateButtons();
    }
    private String text(String key) { return strings.getString(key); }
    private static JTextArea area(int lines) {
        var a = new JTextArea(lines,1); a.setEditable(false); a.setLineWrap(true); a.setWrapStyleWord(true); a.setOpaque(false);
        a.setFont(UIManager.getFont("Label.font")); a.setForeground(UIManager.getColor("Label.foreground")); return a;
    }
    private void row(JPanel form,String key,JComponent input,int y) {
        var label = new JLabel(text(key)); label.setLabelFor(input); input.setName(key); input.getAccessibleContext().setAccessibleName(label.getText());
        var c = new GridBagConstraints(); c.gridy=y; c.gridx=0; c.insets=new Insets(6,8,6,8); c.anchor=GridBagConstraints.LINE_START; form.add(label,c);
        c.gridx=1; c.weightx=1; c.fill=GridBagConstraints.HORIZONTAL; form.add(input,c);
    }
    private void field(JPanel form,String key,String value,int row) {
        var input=new JTextField(value,10); fields.put(key,input); input.setToolTipText(text("expressionHint")); row(form,key,input,row);
        input.getDocument().addUndoableEditListener(e -> { if (!undoing) undo.addEdit(e.getEdit()); updateButtons(); });
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { edited(); } public void removeUpdate(DocumentEvent e) { edited(); } public void changedUpdate(DocumentEvent e) { edited(); }
        });
    }
    private JButton button(String key,Runnable action) {
        var b=new JButton(text(key)); b.setName(key); buttons.put(key,b); b.addActionListener(e -> {
            if (!closed) try { action.run(); } catch (IllegalArgumentException ex) { status.setText(ex.getMessage()); }
        }); return b;
    }
    private void edited() { revision++; preview=null; previewSpec=null; caption.setText(""); status.setText(""); canvas.repaint(); updateButtons(); }
    private void undo() { if (closed || busy || !undo.canUndo()) return; undoing=true; try { undo.undo(); } finally { undoing=false; edited(); } }
    private void shift(int delta) {
        if (busy) return; String before=fields.get("frame").getText(), after=Long.toUnsignedString(frameId()+delta);
        undoing=true; try { fields.get("frame").setText(after); } finally { undoing=false; }
        undo.addEdit(new AbstractUndoableEdit() { public void undo() { super.undo(); fields.get("frame").setText(before); } }); updateButtons();
    }
    private double value(String key,double min,double max,boolean integer) {
        String raw=fields.get(key).getText(); Double n=raw.length()<=128 ? MathExpr.tryEval(raw) : null;
        if(n==null || !Double.isFinite(n) || n<min || n>max || integer && n!=Math.rint(n)) {
            fields.get(key).requestFocusInWindow(); throw new IllegalArgumentException(text(key)+": "+(max==Double.MAX_VALUE ? text("positiveNumber")
                    : text(integer ? "integerRange" : "numberRange")+" "+numbers.format(min)+"–"+numbers.format(max)));
        }
        return n;
    }
    private long frameId() {
        String raw=fields.get("frame").getText().strip();
        try { if(raw.length()>20 || !raw.matches("[0-9]+")) throw new NumberFormatException(); return Long.parseUnsignedLong(raw); }
        catch(NumberFormatException e) { fields.get("frame").requestFocusInWindow(); throw new IllegalArgumentException(text("frameError")); }
    }
    public Spec spec() {
        requireEdt(); Pattern p=(Pattern)pattern.getSelectedItem();
        int width=(int)value("width",1,Budget.DEFAULT.maxRowPixels(),true), height=(int)value("height",1,Integer.MAX_VALUE,true);
        if((long)width*height>Budget.DEFAULT.maxPixels()) throw new IllegalArgumentException(text("pixelBudget"));
        int cell=usesCell(p)?(int)value("cell",1,Integer.MAX_VALUE,true):1;
        int bar=p==Pattern.MOVING_BAR?(int)value("bar",1,width,true):Math.min(16,width);
        int step=p==Pattern.MOVING_BAR?(int)value("step",1,Integer.MAX_VALUE,true):1;
        double gamma=usesGamma(p)?value("gamma",Double.MIN_VALUE,Double.MAX_VALUE,false):2.2;
        long frame=usesFrame(p)?frameId():0;
        if(p==Pattern.FRAME_ID && ((long)cell*8>width || (long)cell*8>height)) throw new IllegalArgumentException(text("bitGridFit"));
        if(p==Pattern.FRAME_LABEL && ((long)(Long.toUnsignedString(frame).length()*6-1)*cell>width || (long)7*cell>height)) throw new IllegalArgumentException(text("labelFit"));
        return new Spec(p,width,height,cell,bar,step,frame,gamma);
    }
    private static boolean usesCell(Pattern p) { return Set.of(Pattern.CHECKER,Pattern.PIXEL_GRID,Pattern.FRAME_ID,Pattern.FRAME_LABEL).contains(p); }
    private static boolean usesFrame(Pattern p) { return Set.of(Pattern.MOVING_BAR,Pattern.FRAME_ID,Pattern.FRAME_LABEL).contains(p); }
    private static boolean usesGamma(Pattern p) { return p==Pattern.GAMMA_RAMP_H || p==Pattern.GAMMA_RAMP_V; }
    private void start(boolean exporting) {
        if(closed || busy) return; Spec selected=spec(); Path file=exporting?dialog.choose(this):null;
        if(exporting && file==null) return;
        if(exporting && (file.getFileName()==null || !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))) throw new IllegalArgumentException(text("pngName"));
        // A native chooser runs a nested event loop; do not start work after close or a changed form.
        if(closed || !selected.equals(spec())) return;
        long expected=revision; var stop=new AtomicBoolean(); cancelled=stop; busy=true; status.setText(text(exporting?"exporting":"rendering")); updateButtons();
        Thread task=new Thread(() -> {
            BufferedImage rendered=null; Exception error=null;
            try { var frame=new PatternFrame(selected,Budget.DEFAULT); if(exporting) work.export(frame,file,stop::get); else rendered=work.preview(frame,stop::get); }
            catch(Exception e) { error=e; }
            BufferedImage image=rendered; Exception failure=error;
            SwingUtilities.invokeLater(() -> {
                worker=null; busy=false; cancelled=null; if(closed) return;
                if(expected!=revision) { updateButtons(); return; }
                if(failure!=null) status.setText(text(failure instanceof CancellationException || failure instanceof InterruptedIOException || failure instanceof InterruptedException ? "cancelled"
                        : failure instanceof FileAlreadyExistsException ? "exists" : exporting ? "exportError" : "previewError"));
                else if(exporting) status.setText(text("saved")+"\n"+file.toAbsolutePath());
                else if(stop.get()) status.setText(text("cancelled"));
                else { preview=image; previewSpec=selected; caption.setText(selected.width()+" × "+selected.height()+" · "+text("pattern."+selected.pattern())); status.setText(""); canvas.repaint(); }
                updateButtons();
            });
        },"AVE-ATPG-work"); task.setDaemon(true); worker=task; task.start();
    }
    private void cancel() { AtomicBoolean stop=cancelled; if(stop!=null) stop.set(true); Thread task=worker; if(task!=null) task.interrupt(); }
    private void updateButtons() {
        if(!buttons.containsKey("preview")) return;
        Pattern p=(Pattern)pattern.getSelectedItem(); boolean active=!closed && !busy; pattern.setEnabled(active);
        fields.forEach((key,field) -> field.setEnabled(active && switch(key) { case "cell" -> usesCell(p); case "bar","step" -> p==Pattern.MOVING_BAR;
            case "gamma" -> usesGamma(p); case "frame" -> usesFrame(p); default -> true; }));
        buttons.get("preview").setEnabled(active); buttons.get("export").setEnabled(active); buttons.get("cancel").setEnabled(!closed && busy);
        buttons.get("undo").setEnabled(active && undo.canUndo()); buttons.get("previousFrame").setEnabled(active && usesFrame(p)); buttons.get("nextFrame").setEnabled(active && usesFrame(p));
    }
    public boolean busy() { requireEdt(); return busy; }
    public BufferedImage preview() { requireEdt(); return preview; }
    public Spec previewSpec() { requireEdt(); return previewSpec; }
    private void guide() {
        var help=area(20); help.setText(text("guideText")); help.setCaretPosition(0);
        var scroll=new JScrollPane(help); scroll.setPreferredSize(new Dimension(640,420)); JOptionPane.showMessageDialog(this,scroll,text("guide"),JOptionPane.PLAIN_MESSAGE);
    }
    public void close() {
        closed=true; cancel();
        Runnable clear=() -> { preview=null; previewSpec=null; undo.discardAllEdits(); caption.setText(""); status.setText(""); canvas.repaint(); updateButtons(); };
        if(SwingUtilities.isEventDispatchThread()) clear.run(); else SwingUtilities.invokeLater(clear);
    }
    private static void requireEdt() { if(!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing EDT required"); }
    private final class PreviewCanvas extends JPanel {
        PreviewCanvas() { setBackground(Color.BLACK); setPreferredSize(new Dimension(600,400)); getAccessibleContext().setAccessibleName("ATPG preview"); }
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics); BufferedImage image=preview; if(image==null) return;
            double scale=Math.min(getWidth()/(double)image.getWidth(),getHeight()/(double)image.getHeight());
            int w=Math.max(1,(int)Math.floor(image.getWidth()*scale)), h=Math.max(1,(int)Math.floor(image.getHeight()*scale));
            var g=(Graphics2D)graphics.create(); try { g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(image,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null); } finally { g.dispose(); }
        }
    }
    private static final class LocalBundles extends ResourceBundle.Control {
        public List<String> getFormats(String name) { return FORMAT_PROPERTIES; }
        public Locale getFallbackLocale(String name,Locale locale) { return null; }
        public long getTimeToLive(String name,Locale locale) { return TTL_DONT_CACHE; }
        public ResourceBundle newBundle(String name,Locale locale,String format,ClassLoader loader,boolean reload) throws IOException {
            var url=loader.getResource(toResourceName(toBundleName(name,locale),"properties")); if(url==null) return null;
            var connection=url.openConnection(); connection.setUseCaches(false);
            try(var input=new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8)) { return new PropertyResourceBundle(input); }
        }
    }
}
