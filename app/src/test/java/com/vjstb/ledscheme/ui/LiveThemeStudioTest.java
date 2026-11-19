package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LiveThemeStudioTest {
    @Test void firstClickCanInspectAButtonBeforeWindowDiscovery() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var b = new JButton(com.vjstb.ledscheme.i18n.UiText.get("stageSetup","project.addShort"));
            assertNotNull(ThemeControls.keyOf(b));
        });
    }

    @Test void setupIsRestoredForLegacyStageSelections() throws Exception {
        ObjectNode draft=ThemeDraft.initial(null);
        assertNull(ThemeStore.parse(draft.toString()).stages());
        var stages = draft.putArray("stages");
        assertEquals(List.of("setup"), ThemeStore.parse(draft.toString()).stages());
        stages.add("signal");
        assertEquals(List.of("setup","signal"), ThemeStore.parse(draft.toString()).stages());
        stages.add("signal");
        assertThrows(java.io.IOException.class, () -> ThemeStore.parse(draft.toString()));
        for(String id:BuiltInThemes.IDS) {
            var builtin=ThemeDraft.initial(BuiltInThemes.load(id));
            assertEquals(BuiltInThemes.STAGES,ThemeStore.parse(builtin.toString()).stages());
        }
    }

    @Test void newStudioKeepsSetupWhileOtherStagesAreToggled(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var previous=StartupTheme.active();
        var prop=System.getProperty("ave.studio.session");
        System.setProperty("ave.studio.session",dir.toString());
        try {
            var task=new FutureTask<Void>(()->{
                var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
                var draft=ThemeStudioSession.draft(BuiltInThemes.NEW,false,settings);
                StartupTheme.preview(ThemeStore.parse(draft.toString()));
                var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
                MainFrame frame=new MainFrame(model,settings);
                LiveThemeStudio studio=null;
                try{
                    frame.setVisible(true);
                    studio=new LiveThemeStudio(frame,settings,dir,draft);
                    studio.setVisible(true);
                    JButton notes=(JButton)find(studio,c->"requiredStages".equals(c.getName()));
                    assertNotNull(notes);
                    assertEquals(ThemeStudioTools.t("reviewOk"), notes.getToolTipText());
                    assertEquals(List.of("setup"), ThemeStore.parse(draft.toString()).stages());
                    assertTrue(find(studio,c->c instanceof JButton b && ThemeStudioTools.t("applyClassic").equals(b.getText())).isShowing());
                    ((JButton)find(studio,c->c instanceof JButton b && ThemeStudioTools.t("appearance").equals(b.getText()))).doClick();
                    assertTrue(find(studio,c->c instanceof JLabel l && ThemeDraft.t("background").equals(l.getText())).isShowing());
                    boolean[] locked = {false};
                    for(int pass=0;pass<2;pass++) {
                        Timer select=new Timer(20,e->{
                            for(Window w:Window.getWindows()) if(w instanceof JDialog d && d.isShowing() && d.getTitle().equals(ThemeStudioTools.t("chooseStages"))) {
                                var box=(JCheckBox)find(d,c->c instanceof JCheckBox b && b.getText().equals(StageSwitcher.displayName(StageSwitcher.POWER)));
                                JCheckBox setup=(JCheckBox)find(d,c->c instanceof JCheckBox b && b.getText().equals(ThemeStudioTools.t("setupRequired")));
                                locked[0] = setup != null && setup.isSelected() && !setup.isEnabled();
                                box.doClick();
                                ((JOptionPane)find(d,JOptionPane.class::isInstance)).setValue(JOptionPane.OK_OPTION);
                                ((Timer)e.getSource()).stop();break;
                            }
                        });
                        select.start();
                        try{notes.doClick();}finally{select.stop();}
                        assertTrue(locked[0]);
                        assertTrue(frame.designerStages().contains(StageSwitcher.SETUP));
                        assertEquals(pass==0,frame.designerStages().contains(StageSwitcher.POWER));
                        if (pass==0) {
                            var project = model.addProject("Sound");
                            model.selectProject(project);
                            var scene = model.addScene("Stage");
                            model.selectScene(scene);
                            frame.gotoStage(StageSwitcher.POWER);
                            var schema = (JToggleButton)find(frame,c -> c instanceof JToggleButton b && b.isShowing()
                                    && b.getText().equals(com.vjstb.ledscheme.i18n.UiText.get("stageWiring","power.diagram")));
                            assertNotNull(schema);
                            schema.doClick();
                            var mode = com.vjstb.ledscheme.model.SchemaMode.POWER;
                            var type = com.vjstb.ledscheme.model.SchemaNodeType.DISTRO;
                            var source = model.addSchemaNode(mode, type, "A", 10, 20, null);
                            var load = model.addSchemaNode(mode, type, "B", 300, 20, null);
                            assertNotNull(model.addSchemaEdge(mode,source.getId(),load.getId(),"Feed"));
                            assertEquals(1,model.schemaEdgesForCurrentScene(mode).size());
                            assertTrue(scene.getScreens().isEmpty());
                        }
                    }
                    assertEquals(List.of("setup"),ThemeStore.parse(draft.toString()).stages());
                } finally { if(studio!=null)studio.dispose();frame.dispose(); }
                return null;
            });
            SwingUtilities.invokeAndWait(task);task.get();
        } finally {
            StartupTheme.preview(previous);
            if(prop==null)System.clearProperty("ave.studio.session");else System.setProperty("ave.studio.session",prop);
        }
    }
    @Test void customPalettesAndMenuSurviveExportAndKeepPerPanelCoordinates() throws Exception {
        var draft=ThemeDraft.initial(BuiltInThemes.load("builtin-guide"));
        var win=draft.withArray("windows").addObject().put("id","tools");
        win.putObject("title").put("ru","Монтаж").put("en","Setup");
        win.putObject("floating").put("x",120).put("y",240);
        var button=win.putArray("buttons").addObject();
        button.putObject("label").put("ru","Кнопка").put("en","Button");
        String suffix="0123456789abcdef0123456789abcdef";
        button.put("action","element:live/guide/"+suffix);
        var pos=draft.withObject("/elements").putObject("live/guide/"+suffix)
                .put("x",300).put("y",500).put("w",300).put("h",400).put("hidden",false);
        pos.putObject("anchor").put("panel","live/guide/"+suffix.replace('a','0'))
                .put("x",1000).put("y",2500).put("w",5000).put("h",5000);
        draft.putArray("cabinetMenu").add("type").add("add");
        var parsed=ThemeStore.parse(draft.toString());
        assertEquals(new VisualTheme.FloatPosition(120,240),parsed.windows().getFirst().floating());
        assertEquals(new Rectangle(30,50,100,80),ThemeElementRuntime.anchored(new Rectangle(10,10,200,160),
                parsed.elements().values().iterator().next().anchor()));
        assertEquals(List.of("Type","Add"),ThemeStudioTools.cabinetItems(java.util.Map.of("add","Add","type","Type","shape","Shape"),parsed));
    }

    @Test void fourInspectorLayersUseDifferentFormsAndReleaseTheirModes(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var old = StartupTheme.active();
        String session = System.setProperty("ave.studio.session",dir.toString());
        var run = new FutureTask<Void>(() -> {
            var draft = ThemeDraft.initial(BuiltInThemes.load("builtin-classic"));
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            model.selectProject(model.addProject("Test"));
            model.selectScene(model.addScene("Stage"));
            var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            StartupTheme.preview(ThemeStore.parse(draft.toString()));
            MainFrame frame = new MainFrame(model, settings);
            LiveThemeStudio studio = null;
            try {
                frame.setVisible(true);
                studio = new LiveThemeStudio(frame,settings,dir,draft);
                studio.setVisible(true);
                var toggle = (JToggleButton)find(studio,c -> "layerEditor".equals(c.getName()));
                if (!toggle.isSelected()) toggle.doClick();
                var add = (JButton)find(studio,c -> "addLayer".equals(c.getName()));
                for (String mode : List.of("screen","rigging","surface","defaults")) {
                    add.doClick();
                    var path = MenuSelectionManager.defaultManager().getSelectedPath();
                    var popup = (JPopupMenu)path[path.length-1];
                    var submenu = (JMenu)popup.getComponent(0);
                    JMenuItem choice = null;
                    for (Component c : submenu.getMenuComponents()) {
                        if (("addInspector."+mode).equals(c.getName())) choice=(JMenuItem)c;
                        if (!mode.equals("screen")) assertNotEquals("addInspector.screen",c.getName());
                    }
                    assertNotNull(choice);
                    MenuSelectionManager.defaultManager().clearSelectedPath();
                    choice.doClick();
                }
                assertEquals(4,ThemeStore.parse(draft.toString()).inspectors().size());
                var bounds = new java.util.HashSet<Rectangle>();
                for (var item : ThemeElementCatalog.scan(frame)) {
                    if (item.component().getClientProperty("ave.theme.inspectorLayer") != null) bounds.add(item.bounds());
                }
                assertEquals(4,bounds.size());
                var remove=(AbstractButton)find(studio,c -> c instanceof JButton b && b.isShowing()
                        && ThemeStudioTools.t("deleteLayer").equals(b.getText()));
                assertNotNull(remove);
                remove.doClick();
                assertEquals(3,draft.path("inspectors").size());
                add.doClick();
                var path = MenuSelectionManager.defaultManager().getSelectedPath();
                var submenu = (JMenu)((JPopupMenu)path[path.length-1]).getComponent(0);
                assertTrue(java.util.Arrays.stream(submenu.getMenuComponents()).anyMatch(c -> "addInspector.defaults".equals(c.getName())));
                MenuSelectionManager.defaultManager().clearSelectedPath();
                var layers = draft.withArray("inspectors");
                layers.addObject().put("id","duplicate").put("mode","rigging");
                assertThrows(java.io.IOException.class,()->ThemeStore.parse(draft.toString()));
            } finally {
                if (studio != null) studio.dispose();
                frame.dispose();
            }
            return null;
        });
        try { SwingUtilities.invokeAndWait(run); run.get(); }
        finally {
            StartupTheme.preview(old);
            if (session==null) System.clearProperty("ave.studio.session"); else System.setProperty("ave.studio.session",session);
        }
    }

    @Test void purposeControlsWarningsAndNeverPreventsSaving() throws Exception {
        var draft=ThemeDraft.initial(BuiltInThemes.load("builtin-classic"));
        draft.putArray("stages").add("setup");
        var hidden=java.util.Map.of("setup.tree",false,"power.canvas",false);
        assertEquals(List.of(ThemeStudioTools.t("hidden.setup.tree")),ThemeWorkflowReview.notes(draft,"selected",hidden,true,true));
        assertEquals(List.of(ThemeStudioTools.t("hidden.setup.tree")),ThemeWorkflowReview.notes(draft,"wiring",hidden,true,true));
        assertEquals(1,ThemeWorkflowReview.notes(draft,"output",hidden,false,false).size());
        draft.put("workflow","content");
        assertEquals("content",ThemeStore.parse(draft.toString()).workflow());
    }

    @Test void radialStageCommandRoundTripsAndSwitchesTheLiveFrame(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var old=StartupTheme.active();
        String session=System.setProperty("ave.studio.session",dir.toString());
        var task=new FutureTask<Void>(() -> {
            var draft=ThemeDraft.initial(BuiltInThemes.load("builtin-classic"));
            var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            StartupTheme.preview(ThemeStore.parse(draft.toString()));
            var frame=new MainFrame(model,settings);
            try {
                frame.setAutoRequestFocus(false);
                frame.setLocation(-12000,-12000);
                frame.setVisible(true);
                var tree=ThemeElementCatalog.scan(frame).stream()
                        .filter(i->"setup.tree".equals(i.component().getClientProperty(ThemeElementCatalog.CAPABILITY)))
                        .findFirst().orElseThrow();
                var mask=draft.withObject("/elements").putObject(tree.id());
                mask.put("x",0).put("y",0).put("w",1000).put("h",1000).put("hidden",true);
                var access=ThemeWorkflowReview.access(frame,draft);
                assertEquals(Boolean.FALSE,access.get("setup.tree"));
                assertTrue(ThemeWorkflowReview.notes(draft,"setup",access,true,true).contains(ThemeStudioTools.t("hidden.setup.tree")));
                draft.remove("elements");
                var catalog = ThemeRadialCommands.catalog(frame,true);
                assertTrue(catalog.keySet().stream().anyMatch(k -> k.startsWith("key:") && k.endsWith("/artist.brush")));
                var win = draft.withArray("windows").addObject().put("id","dispatch");
                win.putObject("title").put("ru","Операции").put("en","Operations");
                var command = win.putArray("buttons").addObject().put("action","stage:signal").put("style","filled");
                command.putObject("label").put("ru","Сигнал").put("en","Signal");
                var parsed = ThemeStore.parse(draft.toString());
                var floating = new ThemeWindowDialog(frame,parsed.windows().getLast());
                try {
                    floating.setVisible(true);
                    var signal = (JButton)find(floating,c -> c instanceof JButton b && "stage:signal".equals(b.getActionCommand()));
                    assertTrue(signal.isEnabled());
                    signal.doClick();
                    assertEquals(StageSwitcher.SIGNAL,frame.designerStage());
                    frame.gotoStage(StageSwitcher.SETUP);
                } finally { floating.dispose(); }
                var editor=ThemeStudioTools.radial(frame,draft,before->{});
                var choice=(JComboBox<?>)find(editor,c->"radialChoices".equals(c.getName()));
                choice.setSelectedItem("stage:signal");
                ((JButton)find(editor,c->c instanceof JButton b && b.getText().equals(ThemeStudioTools.t("addSector")))).doClick();
                assertTrue(draft.path("cabinetMenu").toString().contains("stage:signal"));
                StartupTheme.preview(ThemeStore.parse(draft.toString()));
                var sectors=new java.util.LinkedHashMap<String,RadialMenu.Item>();
                ThemeRadialCommands.addConfigured(frame,sectors);
                frame.gotoStage(StageSwitcher.SETUP);
                sectors.get("stage:signal").action.run();
                assertEquals(StageSwitcher.SIGNAL,frame.designerStage());
                draft.putArray("stages").add("setup");
                StartupTheme.preview(ThemeStore.parse(draft.toString()));
                frame.studioStagesChanged();sectors.clear();
                ThemeRadialCommands.addConfigured(frame,sectors);
                assertFalse(sectors.containsKey("stage:signal"));
                assertThrows(java.io.IOException.class,()->ThemeStore.parse(draft.toString().replace("stage:signal","stage:unknown")));
            } finally { frame.dispose(); StartupTheme.preview(old); }
            return null;
        });
        try { SwingUtilities.invokeAndWait(task);task.get(); }
        finally { if(session==null) System.clearProperty("ave.studio.session"); else System.setProperty("ave.studio.session",session); }
    }

    @Test void instrumentsStayOnSignalAndShareTheirBindings(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var previous=StartupTheme.active();
        var location=System.setProperty("ave.studio.session",dir.toString());
        var task=new FutureTask<Void>(() -> {
            var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var model=new AppModel(new WorkspaceStore(dir.resolve("project.json").toFile()));
            var draft=ThemeDraft.initial(BuiltInThemes.load("builtin-classic"));
            StartupTheme.preview(ThemeStore.parse(draft.toString()));
            MainFrame frame=new MainFrame(model,settings);
            LiveThemeStudio studio=new LiveThemeStudio(frame,settings,dir,draft);
            try {
                frame.setVisible(true);
                frame.gotoStage(StageSwitcher.SIGNAL);
                studio.setVisible(true);
                var add=(JButton)find(studio,c -> "addElement".equals(c.getName()));
                for (String choice : List.of("indicator.patched","indicator.snapStrength","slider.snapStrength","number.snapStrength")) {
                    add.doClick();
                    var path=MenuSelectionManager.defaultManager().getSelectedPath();
                    var menu=(JPopupMenu)path[path.length-1];
                    JMenuItem entry=null;
                    for (var child:menu.getComponents()) if(child instanceof JMenu group)
                        for (var row:group.getMenuComponents()) if (("add."+choice).equals(row.getName())) entry=(JMenuItem)row;
                    assertNotNull(entry);
                    MenuSelectionManager.defaultManager().clearSelectedPath();
                    entry.doClick();
                    assertEquals(StageSwitcher.SIGNAL,frame.designerStage());
                }
                var theme=ThemeStore.parse(draft.toString());
                assertEquals(theme.instruments(),ThemeStore.parse(ThemeDraft.initial(theme).toString()).instruments());
                assertTrue(theme.instruments().stream().allMatch(i -> i.stage().equals("signal")));
                var slider=(JSlider)find(frame,c -> c instanceof JSlider && c.isShowing() && SwingUtilities.getAncestorOfClass(BoundInstrument.class,c)!=null);
                var number=(JSpinner)find(frame,c -> c instanceof JSpinner && c.isShowing() && SwingUtilities.getAncestorOfClass(BoundInstrument.class,c)!=null);
                assertNotNull(slider); assertNotNull(number);
                slider.setValue(65);
                assertEquals(65,settings.activeProfile().getSnapStrengthPercent());
                assertEquals(65,number.getValue());
                number.setValue(75);
                assertEquals(75,slider.getValue());
                frame.gotoStage(StageSwitcher.SETUP);
                assertFalse(slider.isShowing());
                ((ObjectNode)draft.withArray("instruments").get(2)).put("binding","sceneWeight");
                assertThrows(java.io.IOException.class,()->ThemeStore.parse(draft.toString()));
            } finally { studio.dispose();frame.dispose(); }
            return null;
        });
        try { SwingUtilities.invokeAndWait(task);task.get(); }
        finally {
            StartupTheme.preview(previous);
            if(location==null) System.clearProperty("ave.studio.session"); else System.setProperty("ave.studio.session",location);
        }
    }

    private static Component find(Component c,java.util.function.Predicate<Component> matches){
        if(matches.test(c))return c;
        if(c instanceof Container p) for(Component child:p.getComponents()){
            Component result=find(child,matches);
            if(result!=null)return result;
        }
        return null;
    }
}
