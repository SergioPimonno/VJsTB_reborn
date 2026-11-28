package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.theme.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;

/** Each preview owns its Swing defaults, plugin state and disposable copy of the current scene. */
public final class ThemeStudioSession {
    private ThemeStudioSession() {}
    static final int SWITCH_BASE = 42;
    static final String FLAG = "--theme-studio";
    private static final String SESSION = "ave.studio.session";

    public static boolean initialize(String[] args) {
        if (args.length != 2 || !FLAG.equals(args[0])) return false;
        Path dir = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(dir.resolve("draft.json"))) throw new IllegalArgumentException("Missing theme draft");
        System.setProperty(SESSION, dir.toString());
        System.setProperty("ave.data",dir.toString());
        System.setProperty("ave.app",dir.toString());
        try { ThemeLibrary.install(Files.readString(dir.resolve("draft.json"))); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
        return true;
    }

    static void launch(MainFrame owner, SettingsManager settings, String source, boolean copy,
                       Consumer<String> saved, Runnable finished, Consumer<IOException> error) throws IOException {
        launch(owner,settings,source,copy,draft(source,copy,settings),false,saved,finished,error);
    }

    static void launch(MainFrame owner, SettingsManager settings, String source, boolean copy, ObjectNode draft,
                       boolean previewOnly, Consumer<String> saved, Runnable finished, Consumer<IOException> error) throws IOException {
        launch(owner,settings,source,copy,draft,previewOnly,saved,finished,error,null);
    }

    static void thumbnail(MainFrame owner,SettingsManager settings,ObjectNode draft,
                          Consumer<java.awt.image.BufferedImage> result,Runnable finished,Consumer<IOException> error) throws IOException {
        launch(owner,settings,null,true,draft,true,id -> {},finished,error,result);
    }

    private static void launch(MainFrame owner, SettingsManager settings,String source,boolean copy,ObjectNode draft,
                               boolean previewOnly, Consumer<String> saved,Runnable finished,Consumer<IOException> error,
                               Consumer<java.awt.image.BufferedImage> thumbnail) throws IOException {
        Path dir = prepare(owner, settings, draft, previewOnly, thumbnail != null, null);
        try {
            List<String> cmd = command(dir);
            new SwingWorker<String,Void>() {
                @Override protected String doInBackground() throws Exception {
                    int exit;
                    do {
                        Process p = new ProcessBuilder(cmd).redirectErrorStream(true)
                                .redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve("preview.log").toFile())).start();
                        if (thumbnail != null && !p.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)) {
                            p.destroyForcibly().waitFor();
                            throw new IOException("Theme thumbnail timed out");
                        }
                        exit = p.waitFor();
                    } while (exit == SWITCH_BASE);
                    if (exit != 0) {
                        Path log=Files.createTempFile("ave-theme-preview-", ".log");
                        Files.copy(dir.resolve("preview.log"), log, StandardCopyOption.REPLACE_EXISTING);
                        throw new IOException(ThemeStudioTools.t("previewFailed",exit)+" "+log);
                    }
                    if (previewOnly) return null;
                    Path result=dir.resolve("saved.json");
                    return Files.exists(result)?ThemeLibrary.save(copy?null:source,Files.readString(result)).id():null;
                }
                @Override protected void done() {
                    try {
                        String id = get();
                        if (id != null) saved.accept(id);
                        if (thumbnail != null) thumbnail.accept(javax.imageio.ImageIO.read(dir.resolve("thumbnail.png").toFile()));
                    }
                    catch(Exception ex) { error.accept(new IOException(ex.getCause()==null?ex:ex.getCause())); }
                    finally { cleanup(dir); finished.run(); }
                }
            }.execute();
        } catch (RuntimeException ex) { cleanup(dir); throw ex; }
    }
    /**
     * Files of one disposable preview process: the draft, a copy of the current project and the profile. Shared by the
     * library's own previews and the external API. {@code stage} (a native stage name) overrides the current stage.
     */
    static Path prepare(MainFrame owner, SettingsManager settings, ObjectNode draft, boolean previewOnly, boolean thumbnail,
                        String stage) throws IOException {
        Path dir = Files.createTempDirectory("ave-theme-studio-");
        try {
            var json = ThemeDraft.JSON;
            var userStyles = previewOnly ? Map.of() : ThemeLibrary.styles();
            if (!userStyles.isEmpty()) json.writeValue(dir.resolve("studio-styles.json").toFile(), userStyles.values());
            var model = owner == null ? null : owner.studioModel();
            // The stored workspace and library are separate on disk, including for a preview.
            var snapshot = json.createObjectNode();
            var projects = snapshot.putArray("projects");
            if (model!=null && model.getCurrentProject()!=null) projects.add(json.<com.fasterxml.jackson.databind.JsonNode>valueToTree(model.getCurrentProject()));
            json.writeValue(dir.resolve("workspace.json").toFile(),snapshot);
            if (model!=null) json.writeValue(dir.resolve("library.json").toFile(),model.getWorkspace().getLibrary());
            var profile = new AppSettings();
            profile.setInterfaceLanguage(settings.getSettings().getInterfaceLanguage());
            profile.setProfiles(List.of(settings.activeProfile()));
            profile.setActiveProfileId(settings.activeProfile().getId());
            json.writeValue(dir.resolve("settings.json").toFile(),profile);
            Properties flags = new Properties();
            for (var module : Modules.optional()) flags.setProperty(module.id(), Boolean.toString(Modules.isEnabled(module.id())));
            try (var out=Files.newOutputStream(dir.resolve("modules.properties"))) { flags.store(out,null); }
            var context = json.createObjectNode().put("thumbnail",thumbnail).put("previewOnly",previewOnly).put("stage",stage != null ? stage : owner==null ? StageSwitcher.SETUP : owner.designerStage());
            if (model!=null && model.getCurrentScene()!=null) context.put("scene",model.getCurrentScene().getId());
            if (model!=null && model.getCurrentScreen()!=null) context.put("screen",model.getCurrentScreen().getId());
            json.writeValue(dir.resolve("context.json").toFile(),context);
            json.writeValue(dir.resolve("draft.json").toFile(),draft);
            return dir;
        } catch (IOException | RuntimeException ex) { cleanup(dir); throw ex; }
    }

    /** Starts a preview window process; the files are removed when it ends and it never outlives the application. */
    static Process open(Path dir) throws IOException {
        Process p = new ProcessBuilder(command(dir)).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve("preview.log").toFile())).start();
        Runtime.getRuntime().addShutdownHook(new Thread(p::destroy));
        p.onExit().thenRun(() -> cleanup(dir));
        return p;
    }

    /** Renders the draft in a separate process and returns its window picture. Blocks: call off the Swing thread. */
    static java.awt.image.BufferedImage render(Path dir) throws IOException, InterruptedException {
        try {
            List<String> cmd = command(dir);
            int exit;
            do {
                Process p = new ProcessBuilder(cmd).redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve("preview.log").toFile())).start();
                if (!p.waitFor(35,java.util.concurrent.TimeUnit.SECONDS)) {
                    p.destroyForcibly().waitFor();
                    throw new IOException("Theme thumbnail timed out");
                }
                exit = p.exitValue();
            } while (exit == SWITCH_BASE);
            if (exit != 0) throw new IOException(ThemeStudioTools.t("previewFailed",exit));
            return javax.imageio.ImageIO.read(dir.resolve("thumbnail.png").toFile());
        } finally { cleanup(dir); }
    }

    static ObjectNode draft(String source, boolean copy, SettingsManager settings) throws IOException {
        boolean blank = BuiltInThemes.NEW.equals(source);
        ObjectNode draft = ThemeDraft.initial(source == null || blank ? null : ThemeLibrary.load(source));
        if (blank) { draft.put("shell","classic"); draft.putArray("stages").add(ThemeContract.SETUP); }
        if (!draft.has("shell")) draft.put("shell",UiShellKind.byId(settings.activeProfile().getUiShell()).id());
        if (copy && source != null && !blank) {
            String name = UiText.get("themeLibrary","copyName",draft.path("name").asText());
            draft.put("name",name.length() <= 80 ? name : ThemeDraft.t("newTheme"));
        }
        return draft;
    }
    static List<String> command(Path dir) {
        String launcher=System.getProperty("jpackage.app-path");
        var command=new ArrayList<String>();
        if (launcher!=null && Files.isRegularFile(Path.of(launcher))) command.add(launcher);
        else {
            boolean win=System.getProperty("os.name","").startsWith("Windows");
            String exe = Path.of(System.getProperty("java.home"),"bin",win?"javaw.exe":"java").toString();
            command.addAll(List.of(exe,"-cp",System.getProperty("java.class.path"),"com.vjstb.ledscheme.App"));
        }
        command.add(FLAG); command.add(dir.toString()); return command;
    }

    private static void cleanup(Path dir) {
        try (var paths=Files.walk(dir)) {
            for (Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        } catch(IOException ex) { java.util.logging.Logger.getLogger(ThemeStudioSession.class.getName()).warning(ex.toString()); }
    }
    public static void show(MainFrame frame, AppModel model, SettingsManager settings) {
        try {
            Path dir=Path.of(System.getProperty(SESSION));
            var json=ThemeDraft.JSON;
            var context=json.readTree(dir.resolve("context.json").toFile());
            if (!model.getWorkspace().getProjects().isEmpty()) {
                var project=model.getWorkspace().getProjects().getFirst();
                model.selectProject(project);
                project.getScenes().stream().filter(s->s.getId().equals(context.path("scene").asText())).findFirst().ifPresent(model::selectScene);
                if(model.getCurrentScene()!=null) model.getCurrentScene().getScreens().stream()
                        .filter(s->s.getId().equals(context.path("screen").asText())).findFirst().ifPresent(model::selectScreen);
            }
            String stage = context.path("stage").asText(StageSwitcher.SETUP);
            if (frame.designerStages().contains(stage)) frame.gotoStage(stage);
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            if (context.path("thumbnail").asBoolean()) {
                frame.setAutoRequestFocus(false);
                frame.setFocusableWindowState(false);
                if (!frame.isDisplayable()) frame.setType(java.awt.Window.Type.UTILITY);
                frame.setSize(1192,760);
                int left = java.util.Arrays.stream(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                        .mapToInt(d -> d.getDefaultConfiguration().getBounds().x).min().orElse(0);
                frame.setLocation(left-frame.getWidth()-80,0);
                frame.setVisible(true);
                var timer = new javax.swing.Timer(200, e -> {
                    try {
                        var image = new java.awt.image.BufferedImage(frame.getWidth(),frame.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);
                        var g = image.createGraphics();
                        try {
                            frame.printAll(g);
                            for (var window : StartupTheme.active().windows()) if (window.floating() != null) {
                                var palette = new ThemeWindowDialog(frame,window);
                                var surface = g.create(window.floating().x(),window.floating().y(),palette.getWidth(),palette.getHeight());
                                try { palette.printAll(surface); }
                                finally { surface.dispose(); palette.dispose(); }
                            }
                        } finally { g.dispose(); }
                        javax.imageio.ImageIO.write(image,"png",dir.resolve("thumbnail.png").toFile());
                        System.exit(0);
                    } catch (Exception ex) { ex.printStackTrace(); System.exit(1); }
                });
                timer.setRepeats(false);timer.start();return;
            }
            frame.setVisible(true);
            ObjectNode draft = ThemeDraft.initial(ThemeCodec.parse(Files.readString(dir.resolve("draft.json"))));
            if (context.path("previewOnly").asBoolean()) {
                frame.setTitle(ThemeStudioTools.t("previewTheme",draft.path("name").asText()));
                frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
                for (var window : StartupTheme.active().windows()) if (window.floating() != null)
                    ThemeWindowDialog.open(frame,window);
            } else {
                Path styles = dir.resolve("studio-styles.json");
                if (Files.exists(styles) && ThemeLibrary.styles().isEmpty()) {
                    for (var style : json.readTree(styles.toFile())) ThemeLibrary.saveStyle(style.toString());
                }
                new LiveThemeStudio(frame,settings,dir,draft).setVisible(true);
            }
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
}
