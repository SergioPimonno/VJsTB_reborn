package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;

/** Local standalone entry point. Opens only the production structure editor, never App/ManagerShell. */
public final class StructureStandalone {
    private StructureStandalone(){}
    public static void main(String[] args) throws Exception {
        boolean smoke=args.length==3&&args[2].equals("--smoke");
        if((args.length!=2&&!smoke)||!args[0].equals("--workspace"))throw new IllegalArgumentException("--workspace <isolated workspace.json> [--smoke] required");
        Path file=Path.of(args[1]).toAbsolutePath().normalize();
        Path data=Path.of(System.getProperty("ave.data")).toAbsolutePath().normalize();
        if(!file.startsWith(data))throw new IllegalArgumentException("Standalone workspace must be inside ave.data");
        Files.createDirectories(data);
        if(smoke){
            // Explicit non-interactive app-image check. Does not create/show any Window or load a real project.
            if(Files.exists(file))throw new IllegalArgumentException("Smoke requires a fresh synthetic workspace");
            if(!com.vjstb.ledscheme.AppPaths.dataDir().toPath().toAbsolutePath().normalize().equals(data))throw new IllegalStateException("Unexpected data root");
            SwingUtilities.invokeAndWait(()->{
                UiText.initialize(System.getProperty("ave.language","ru"));AppModel m=new AppModel(new WorkspaceStore(file.toFile()));seed(m);
                var template=m.getFreeStructureTemplates().stream().filter(t->t.templateId().equals("sandbox-row-1000")).findFirst().orElseThrow();
                var row=com.vjstb.ledscheme.service.StructureTemplateRow.preview(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),template);
                if(row.assembly().instances().size()!=4||Math.abs(row.end()-4000)>1e-6)throw new IllegalStateException("Synthetic row mismatch");
                AppModel reopened=new AppModel(new WorkspaceStore(file.toFile()));
                if(reopened.getProjects().size()!=1||reopened.getFreeStructureTemplates().size()!=3)throw new IllegalStateException("Synthetic reopen failed");
                try{new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(data.resolve("smoke-result.json").toFile(),
                    java.util.Map.of("status","ok","pid",ProcessHandle.current().pid(),"workspace",file.toString(),"data",data.toString(),
                        "rows",row.assembly().instances().size(),"endMm",row.end(),"headless",java.awt.GraphicsEnvironment.isHeadless(),"windowOpened",false));
                }catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
            });
            System.out.println("SMOKE_OK "+file);System.exit(0);return;
        }
        SwingUtilities.invokeLater(()->{com.formdev.flatlaf.FlatDarkLaf.setup();UiText.initialize(System.getProperty("ave.language","ru"));open(file);});
    }
    private static void open(Path file){
        AppModel model=new AppModel(new WorkspaceStore(file.toFile()));
        if(model.getProjects().isEmpty())seed(model);
        else {model.selectProject(model.getProjects().getFirst());model.selectScene(model.getCurrentProject().getScenes().getFirst());model.selectScreen(model.getCurrentScene().getScreens().getFirst());}
        Structure3DDialog dialog=new Structure3DDialog(null,model);
        JPanel footer=new JPanel(new BorderLayout(6,0));JLabel path=new JLabel(file.toString());path.setToolTipText(file.toString());footer.add(path,BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
        JButton save=new JButton(UiText.locale().getLanguage().equals("ru")?"Сохранить":"Save");save.setName("standalone.save");save.addActionListener(e->{model.flushPendingSave();path.setText("✓ "+file);});actions.add(save);
        JButton reopen=new JButton(UiText.locale().getLanguage().equals("ru")?"Открыть заново":"Reopen");reopen.setName("standalone.reopen");reopen.addActionListener(e->{model.flushPendingSave();dialog.dispose();open(file);});actions.add(reopen);
        footer.add(actions,BorderLayout.EAST);dialog.getContentPane().add(footer,BorderLayout.SOUTH);
        dialog.setVisible(true);
        System.out.println("VISIBLE pid="+ProcessHandle.current().pid()+" title="+dialog.getTitle()+" workspace="+file);
    }
    /** Compact synthetic scene, no cloud IDs, network endpoints or user catalogue. */
    static void seed(AppModel m){
        m.selectProject(m.addProject("Structure sandbox"));m.selectScene(m.addScene("Synthetic stage"));
        CabinetType c=new CabinetType();c.setName("Demo 500 × 500");c.setWidthMm(500);c.setHeightMm(500);c.setDepthMm(100d);c.setResolutionWidth(128);c.setResolutionHeight(128);c.setMaxConcaveAngleDeg(30d);c.setMaxConvexAngleDeg(30d);m.addCabinetType(c);
        StructureFrameType f=new StructureFrameType();f.setName("Demo frame 950");f.setKind(StructureFrameType.Kind.FRAME);f.setHeightMm(950d);f.setWidthMm(500d);f.setDepthMm(51d);m.addStructureFrameType(f);
        String screenName=UiText.locale().getLanguage().equals("ru")?"Экран":"Screen";
        for(int k=0;k<2;k++){
            Screen s=m.addScreen(screenName+" "+(char)('A'+k),c.getId(),3,8,0,0,ScreenMountType.STRUCTURE);
            m.updateScreenStructure(s,2000,4,2,2,1,500,.6,f.getId(),null,null,0,"",ScreenCurveType.FLAT,10000,false,600,2);
            s.setStructurePoseXMm(k*5000);
        }
        m.selectScreen(m.getCurrentScene().getScreens().getFirst());
        Template template=new Template("sandbox-support",1,UiText.locale().getLanguage().equals("ru")?"Плоская опора":"Flat support",
                List.of(new PhysicalPart("plate",600,400,60,0,0,0,null),new PhysicalPart("upright",100,100,900,0,0,60,null)),
                List.of(new Connector("top","Top","visual",Pose.of(0,960,0,0,0,0))));
        m.saveFreeStructureTemplate(template);m.insertScreenSymbol(m.getCurrentScreen(),template,Pose.of(4300,0,-800,20,0,0));
        for(int step:new int[]{1000,1250}){
            boolean ru=UiText.locale().getLanguage().equals("ru");
            Template row=new Template("sandbox-row-"+step,1,(ru?"Ряд · шаг ":"Row · pitch ")+step+" mm",
                List.of(new PhysicalPart("beam",700,100,100,200,-80,200,null),new PhysicalPart("leg",100,100,800,0,-80,300,null)),
                List.of(new Connector("left",ru?"Левый":"Left","row",Pose.of(-200,200,-80,30,15,20)),
                        new Connector("right",ru?"Правый":"Right","row",Pose.of(-200+step,200,-80,30,15,20))),
                List.of(),List.of(),new RowPair("left","right"));
            m.saveFreeStructureTemplate(row);
        }
        m.flushPendingSave();
    }
}
