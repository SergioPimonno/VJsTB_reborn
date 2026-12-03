package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectImages.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Explicit, window-owned host image reads. No model objects, polling or display output. */
public final class AtpgProjectPanel extends JPanel implements AutoCloseable {
    public interface CropDialog { boolean allow(Component owner); }
    private record Rendered(Preview metadata, BufferedImage image) { }
    private final AddonHost host;
    private final ResourceBundle strings;
    private final AtpgPanel.SaveDialog save;
    private final CropDialog crop;
    private final JComboBox<Source> sources = new JComboBox<>();
    private final Map<String,JButton> buttons = new LinkedHashMap<>();
    private final JLabel caption = new JLabel();
    private final JTextArea status = area(2);
    private final ImageCanvas canvas = new ImageCanvas();
    private ProjectReadView view;
    private AutoCloseable subscription;
    private Catalog catalog;
    private ProjectReadView.Snapshot observed;
    private Rendered rendered;
    private volatile boolean closed;
    private boolean activated,busy;
    private long generation;
    private Thread worker;
    private AtomicBoolean stop;

    public AtpgProjectPanel(Locale locale, AddonHost host, AtpgPanel.SaveDialog save, CropDialog crop) {
        requireEdt(); this.host=host;
        strings=ResourceBundle.getBundle("com.vjstb.ledscheme.atpgui.project",locale,AtpgPanel.class.getClassLoader(),new AtpgPanel.LocalBundles());
        this.save=save!=null?save:owner->{var c=new JFileChooser();c.setDialogTitle(text("export"));c.setFileFilter(new FileNameExtensionFilter("PNG","png"));
            return c.showSaveDialog(owner)==JFileChooser.APPROVE_OPTION?c.getSelectedFile().toPath():null;};
        this.crop=crop!=null?crop:owner->JOptionPane.showOptionDialog(owner,text("cropQuestion"),text("cropTitle"),JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE,null,new String[]{text("cropAllow"),text("cropCancel")},text("cropCancel"))==0;
        setLayout(new BorderLayout(12,12));setBorder(BorderFactory.createEmptyBorder(16,16,16,16));setPreferredSize(new Dimension(1000,660));
        sources.setName("projectSource");sources.setPrototypeDisplayValue(new Source(new Key(Kind.SCREEN_MASK,"prototype"),"XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX"));
        sources.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object value,int i,boolean selected,boolean focus){
            JLabel label=(JLabel)super.getListCellRendererComponent(l,value instanceof Source s?s.label()+" · "+text(s.key().kind().name()):"",i,selected,focus);
            label.putClientProperty("html.disable",true);return label;}});
        var label=new JLabel(text("source"));label.setLabelFor(sources);sources.getAccessibleContext().setAccessibleName(label.getText());
        var title=new JPanel(new BorderLayout(8,0));title.add(label,BorderLayout.WEST);title.add(sources,BorderLayout.CENTER);
        var topActions=new JPanel(new GridLayout(1,2,8,0));topActions.add(button("refresh",this::refresh));topActions.add(button("guide",this::guide));title.add(topActions,BorderLayout.EAST);add(title,BorderLayout.NORTH);
        caption.setName("projectCaption");caption.putClientProperty("html.disable",true);canvas.setName("projectCanvas");canvas.getAccessibleContext().setAccessibleName(text("preview"));
        var middle=new JPanel(new BorderLayout(0,8));middle.add(caption,BorderLayout.NORTH);middle.add(canvas,BorderLayout.CENTER);add(middle,BorderLayout.CENTER);
        var actions=new JPanel(new GridLayout(1,3,8,0));actions.add(button("preview",this::previewSelected));actions.add(button("export",this::exportSelected));actions.add(button("cancel",this::cancel));
        var bottom=new JPanel(new BorderLayout(0,8));bottom.add(actions,BorderLayout.NORTH);status.setName("projectStatus");bottom.add(status,BorderLayout.CENTER);add(bottom,BorderLayout.SOUTH);
        sources.addActionListener(e->{if(!busy){rendered=null;caption.setText("");status.setText("");canvas.repaint();update();}});update();
    }
    private String text(String key){return strings.getString(key);}
    private static JTextArea area(int lines){var a=new JTextArea(lines,1);a.setEditable(false);a.setLineWrap(true);a.setWrapStyleWord(true);a.setOpaque(false);a.setFont(UIManager.getFont("Label.font"));a.setForeground(UIManager.getColor("Label.foreground"));return a;}
    private JButton button(String key,Runnable action){var b=new JButton(text(key));b.setName("project"+Character.toUpperCase(key.charAt(0))+key.substring(1));buttons.put(key,b);b.addActionListener(e->{if(!closed)action.run();});return b;}
    public void activate(){requireEdt();if(!activated){activated=true;refresh();}}
    public boolean busy(){requireEdt();return busy;}
    public Preview preview(){requireEdt();return rendered==null?null:rendered.metadata();}
    private void refresh(){
        requireEdt();if(closed||busy)return;clear();release();
        try{
            if(host==null)throw new AddonException("project_unavailable","Unavailable");
            view=host.projectReadView().orElseThrow(()->new AddonException("project_unavailable","Unavailable"));
            ProjectReadView watched=view;
            run("reading",()->{var s=await(watched.readSnapshot(null));
                // The host sends an initial invalidation on subscription. Compare it with the
                // observed snapshot, while still rejecting any change during catalog rendering.
                var attach=new FutureTask<Void>(()->{
                    if(closed||view!=watched)throw new CancellationException();observed=s;
                    subscription=watched.subscribeInvalidations(event->onEdt(()->{
                        if(closed||view!=watched)return;
                        if(observed!=null&&observed.context().equals(event.context())&&observed.revision()==event.revision())return;
                        projectChanged();
                    }));return null;});
                SwingUtilities.invokeLater(attach);attach.get();
                var c=await(watched.readImageCatalog(s.context(),s.revision()));
                if(!c.context().equals(s.context())||c.revision()!=s.revision()||!c.project().equals(s.project()))throw new IOException("Mismatched catalog");
                var wiring=await(watched.readWiringImageCatalog(s.context(),s.revision()));
                if(!wiring.context().equals(s.context())||wiring.revision()!=s.revision()||!wiring.project().equals(s.project()))throw new IOException("Mismatched wiring catalog");
                var all=new ArrayList<>(c.sources());all.addAll(wiring.sources());return new Catalog(c.context(),c.revision(),c.project(),all);},c->{
                catalog=c;sources.setModel(new DefaultComboBoxModel<>(c.sources().toArray(Source[]::new)));status.setText(c.sources().isEmpty()?text("empty"):"");
            },false);
        }catch(RuntimeException failure){release();status.setText(error(failure));update();}
    }
    private void previewSelected(){
        if(closed||busy||catalog==null||sources.getSelectedItem()==null)return;
        var c=catalog;var source=(Source)sources.getSelectedItem();var current=view;rendered=null;caption.setText("");canvas.repaint();
        run("rendering",()->{var p=await(current.renderImage(c.context(),c.revision(),source.key(),960,540));
            if(!p.context().equals(c.context())||p.revision()!=c.revision()||!p.source().key().equals(source.key()))throw new IOException("Mismatched image");
            BufferedImage image=ImageIO.read(new ByteArrayInputStream(p.png()));
            if(image==null||image.getWidth()!=p.width()||image.getHeight()!=p.height()||p.width()>960||p.height()>540)throw new IOException("Invalid PNG");return new Rendered(p,image);},r->{
                rendered=r;caption.setText(r.metadata().sourceWidth()+" × "+r.metadata().sourceHeight()+" · "+text(source.key().kind().name()));canvas.repaint();
            },false);
    }
    private void exportSelected(){
        if(closed||busy||catalog==null||rendered==null)return;
        var selected=rendered;var c=catalog;var current=view;long token=generation;
        boolean allowCrop=selected.metadata().cropped();
        if(allowCrop&&!crop.allow(this))return;
        if(!same(token,selected))return;
        Path target=save.choose(this);if(target==null||!same(token,selected))return;
        if(target.getFileName()==null||!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")){status.setText(text("pngName"));return;}
        var cancellation=new AtomicBoolean();
        run("exporting",()->{var result=await(current.exportImage(c.context(),c.revision(),selected.metadata().source().key(),target,allowCrop,cancellation::get));
            if(!result.context().equals(c.context())||result.revision()!=c.revision()||!result.source().key().equals(selected.metadata().source().key())
                ||!result.file().toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize()))throw new IOException("Mismatched export");return result;},
            result->status.setText(text("saved")+"\n"+result.file()),true,cancellation);
    }
    private boolean same(long token,Rendered image){return !closed&&!busy&&generation==token&&rendered==image;}
    private <T>void run(String message,Callable<T> action,Consumer<T> success,boolean exporting){run(message,action,success,exporting,new AtomicBoolean());}
    private <T>void run(String message,Callable<T> action,Consumer<T> success,boolean exporting,AtomicBoolean cancellation){
        long token=++generation;busy=true;stop=cancellation;status.setText(text(message));update();
        worker=new Thread(()->{T result=null;Throwable failure=null;try{result=action.call();}catch(Exception e){failure=e;}
            T value=result;Throwable problem=failure;onEdt(()->{
                if(closed||token!=generation)return;worker=null;busy=false;stop=null;
                if(problem!=null)status.setText(error(problem));
                else if(cancellation.get()&&!exporting)status.setText(text("cancelled"));
                else{status.setText("");success.accept(value);}update();
            });},"AVE-ATPG-project");worker.setDaemon(true);worker.start();
    }
    private static <T>T await(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get();}
    private String error(Throwable failure){
        while((failure instanceof ExecutionException||failure instanceof CompletionException)&&failure.getCause()!=null)failure=failure.getCause();
        if(failure instanceof FileAlreadyExistsException)return text("exists");
        if(failure instanceof CancellationException||failure instanceof InterruptedException||failure instanceof InterruptedIOException)return text("cancelled");
        if(failure instanceof AddonException known&&strings.containsKey("error."+known.code()))return text("error."+known.code());
        return text("failed");
    }
    private void cancel(){if(stop!=null)stop.set(true);}
    private void projectChanged(){generation++;if(stop!=null)stop.set(true);if(worker!=null)worker.interrupt();worker=null;busy=false;stop=null;release();clear();status.setText(text("changed"));update();}
    private void clear(){catalog=null;rendered=null;sources.setModel(new DefaultComboBoxModel<>());caption.setText("");canvas.repaint();}
    private void release(){var oldSubscription=subscription;var oldView=view;subscription=null;view=null;observed=null;
        for(AutoCloseable resource:new AutoCloseable[]{oldSubscription,oldView})if(resource!=null)try{resource.close();}catch(Exception failure){java.util.logging.Logger.getLogger(getClass().getName()).warning("Project image cleanup failed");}}
    private void update(){boolean active=!closed&&!busy;sources.setEnabled(active&&catalog!=null);buttons.get("refresh").setEnabled(active);
        buttons.get("preview").setEnabled(active&&catalog!=null&&sources.getSelectedItem()!=null);buttons.get("export").setEnabled(active&&rendered!=null);buttons.get("cancel").setEnabled(!closed&&busy);}
    private void guide(){var help=area(15);help.setText(text("guideText")+"\n\n"+text("wiringGuide"));help.setCaretPosition(0);var scroll=new JScrollPane(help);scroll.setPreferredSize(new Dimension(620,380));JOptionPane.showMessageDialog(this,scroll,text("guide"),JOptionPane.PLAIN_MESSAGE);}
    public void close(){closed=true;onEdt(()->{projectChanged();status.setText("");});}
    private static void requireEdt(){if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Swing EDT required");}
    private static void onEdt(Runnable action){if(SwingUtilities.isEventDispatchThread())action.run();else SwingUtilities.invokeLater(action);}
    private final class ImageCanvas extends JPanel{
        ImageCanvas(){setBackground(Color.BLACK);setPreferredSize(new Dimension(600,400));}
        protected void paintComponent(Graphics graphics){super.paintComponent(graphics);if(rendered==null)return;var image=rendered.image();double scale=Math.min(getWidth()/(double)image.getWidth(),getHeight()/(double)image.getHeight());
            int w=Math.max(1,(int)(image.getWidth()*scale)),h=Math.max(1,(int)(image.getHeight()*scale));var g=(Graphics2D)graphics.create();try{g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);g.drawImage(image,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);}finally{g.dispose();}}
    }
}
