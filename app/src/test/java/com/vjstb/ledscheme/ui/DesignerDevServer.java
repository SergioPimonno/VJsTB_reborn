package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Developer helper, not a test: serves the browser designer from a scratch data folder on a fixed port so the page can be
 * tried and screenshotted without the desktop window. Prints the page address and the file it also wrote it to.
 * Run: {@code java -Djava.awt.headless=true -cp app/target/led-scheme.jar;app/target/test-classes
 * com.vjstb.ledscheme.ui.DesignerDevServer <port> <address file> [minutes]}.
 */
public final class DesignerDevServer {
    private DesignerDevServer() {}

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        Path out = Path.of(args[1]);
        long minutes = args.length > 2 ? Long.parseLong(args[2]) : 20;
        Path dir = Files.createTempDirectory("designer-dev-");
        System.setProperty("ave.data", dir.toString());
        com.formdev.flatlaf.FlatDarkLaf.setup(); // the real look of the application, not the plain Swing one
        ThemeStudioApi.attach(null, null);
        var api = new ExternalApi(new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json"))),
                new ApiSettings(new File(dir.toFile(), "api/config.json")), true);
        if (!api.start(port)) throw new IllegalStateException(api.lastError());
        String url = api.openDesigner(); // one session only: every call to openDesigner ends the previous one
        Files.writeString(out, url);
        System.out.println(url);
        Thread.sleep(minutes * 60_000);
        api.stop();
    }
}
