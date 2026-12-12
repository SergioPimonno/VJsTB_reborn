package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.CourseCapture.*;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** Isolated localhost-only course session, expires after 30 minutes. */
public final class CourseApiSession {
    public static void main(String[] args)throws Exception {
        File base=new File(args[0]);File data=new File(base,"source/api-demo");data.mkdirs();
        System.setProperty("ave.data",data.getAbsolutePath());System.setProperty("user.home",new File(data,"Demo").getAbsolutePath());
        System.setProperty("flatlaf.uiScale","1.25");UiText.initialize("ru");
        out=new File(base,"frames");
        edt(()->{
            try{UIManager.setLookAndFeel(LafStyle.byId(null).createLaf());}catch(Exception e){throw new RuntimeException(e);}
            Palette.applyTheme(true);
            model=new AppModel(new WorkspaceStore(new File(data,"workspace.json")));
            new com.vjstb.ledscheme.ScenarioShotSpike().buildSampleWorkspace(model);
            settings=new SettingsManager(new SettingsStore(new File(data,"settings.json")));
            frame=new MainFrame(model,settings);frame.setSize(1600,960);frame.setLocation(-12000,-12000);frame.setVisible(true);
            ThemeStudioApi.attach(frame,settings);
        });
        ApiSettings cfg=new ApiSettings(new File(data,"api-config.json"));
        String token="course_"+UUID.randomUUID().toString();cfg.addEphemeral("Course demo",token,EnumSet.allOf(ApiScope.class));
        ExternalApi api=new ExternalApi(model,cfg,false);
        if(!api.start(18796))throw new IllegalStateException("Course port unavailable");
        new com.fasterxml.jackson.databind.ObjectMapper().writeValue(new File(data,"connection.json"),Map.of("designer",api.openDesigner(),"base",api.baseUrl(),"token",token));
        System.out.println("READY isolated course session");
        File stop=new File(data,"stop");long deadline=System.currentTimeMillis()+1800000;
        while(!stop.exists()&&System.currentTimeMillis()<deadline)Thread.sleep(500);
        api.stop();edt(()->{for(java.awt.Window w:java.awt.Window.getWindows())w.dispose();});
        Files.deleteIfExists(new File(data,"connection.json").toPath());
        System.out.println("STOPPED isolated course session");System.exit(0);
    }
}
