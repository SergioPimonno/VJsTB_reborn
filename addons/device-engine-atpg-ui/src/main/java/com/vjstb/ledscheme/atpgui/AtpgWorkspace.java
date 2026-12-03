package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.addon.AddonHost;
import java.awt.BorderLayout;
import java.util.Locale;
import javax.swing.*;

/** A single optional window; project access starts only on its explicit project tab. */
public final class AtpgWorkspace extends JPanel implements AutoCloseable {
    private final AtpgPanel patterns;
    private final AtpgProjectPanel project;
    private final AtpgVideoPanel video;
    public AtpgWorkspace(Locale locale, AddonHost host) {
        setLayout(new BorderLayout()); patterns = new AtpgPanel(locale); project = new AtpgProjectPanel(locale,host,null,null);
        video = new AtpgVideoPanel(locale,patterns::spec,null);
        var tabs = new JTabbedPane(); tabs.setName("atpgTabs");
        boolean ru = locale.getLanguage().equals("ru");
        tabs.addTab(ru ? "Тестовые изображения" : "Test patterns",patterns);
        tabs.addTab(ru ? "Маски проекта" : "Project masks",project);
        tabs.addTab(ru ? "Видео" : "Video",video);
        tabs.addChangeListener(e -> { if(tabs.getSelectedIndex()==1) project.activate(); if(tabs.getSelectedIndex()==2) video.activate(); }); add(tabs);
    }
    public void close() { patterns.close(); project.close(); video.close(); }
}
