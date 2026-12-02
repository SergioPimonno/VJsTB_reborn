import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.settings.*;
import java.nio.file.*;
import java.net.ServerSocket;
import java.util.EnumSet;

/** Prepare only a fresh local preview profile. No real credentials or device addresses. */
public final class PrepareDeviceEnginePreview {
    public static void main(String[] args) throws Exception {
        Path run = Path.of(args[0]).toAbsolutePath();
        if (Files.exists(run.resolve("data/settings.json"))) throw new IllegalArgumentException("Use a fresh preview directory");
        Files.createDirectories(run.resolve("data"));
        SettingsManager settings = new SettingsManager(new SettingsStore(run.resolve("data/settings.json").toFile()));
        settings.markOnboardingDone(AppInfo.VERSION); settings.setControllerLibraryMigrated(true);
        settings.setSyncServerUrlOverride("http://127.0.0.1:9"); // no production sync/update traffic
        ApiSettings api = new ApiSettings(run.resolve("data/api/config.json").toFile());
        try (ServerSocket free = new ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress())) { api.setPort(free.getLocalPort()); }
        api.setEnabled(true);
        String token = api.createToken("isolated-preview-read", EnumSet.of(ApiScope.READ)).token();
        Files.writeString(run.resolve("read-token.txt"), token, StandardOpenOption.CREATE_NEW);
        System.out.println("Prepared isolated preview at " + run + "; API port " + api.port());
    }
}
