package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.i18n.UiText;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.AppPaths;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Докачка ffmpeg из окна «Модули…» (для модуля «Контент превью», когда установщик его не поставил). Источники и
 * SHA-256 — из {@code /components.json} (тот же манифест, что у установщика): сначала репозиторий компонентов на GitHub,
 * затем зеркало на нашем сервере. Архив проверяется по хешу и распаковывается в {@code <каталог данных>/ffmpeg/} (его
 * находит {@link FfmpegTool#locate()}).
 */
public final class FfmpegInstaller {

    private FfmpegInstaller() {
    }

    /** Источники архива и ожидаемый хеш из манифеста. */
    record Manifest(List<String> urls, String sha256) {
    }

    /** Манифест на нашем сервере: новую версию ffmpeg можно выкатить без релиза клиента. */
    static final String REMOTE_MANIFEST_URL = "https://ledschemedesigner.ru:8443/components/components.json";

    /** Сначала манифест с сервера (короткий таймаут), при любой неудаче — встроенный в приложение. */
    static Manifest manifest() throws IOException {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows"))
            throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.platformManual"));
        Manifest remote = remoteManifest();
        return remote != null ? remote : bundledManifest();
    }

    private static Manifest remoteManifest() {
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();
            HttpResponse<InputStream> r = c.send(HttpRequest.newBuilder(URI.create(REMOTE_MANIFEST_URL))
                    .timeout(java.time.Duration.ofSeconds(8)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() != 200) {
                return null;
            }
            try (InputStream in = r.body()) {
                return parse(in);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static Manifest bundledManifest() throws IOException {
        try (InputStream in = FfmpegInstaller.class.getResourceAsStream("/components.json")) {
            if (in == null) {
                throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.manifestMissing"));
            }
            Manifest m = parse(in);
            if (m == null) {
                throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.manifestInvalid"));
            }
            return m;
        }
    }

    /** Разбор секции ffmpeg; {@code null}, если нет источников или хеша (чужой/битый ответ не принимаем). */
    static Manifest parse(InputStream in) throws IOException {
        JsonNode f = new ObjectMapper().readTree(in).path("ffmpeg");
        List<String> urls = new ArrayList<>();
        f.path("urls").forEach(n -> urls.add(n.asText()));
        String sha = f.path("sha256").asText();
        if (urls.isEmpty() || !sha.matches("(?i)[0-9a-f]{64}")) {
            return null;
        }
        return new Manifest(urls, sha);
    }

    /**
     * Скачивает, проверяет и распаковывает ffmpeg; блокирует вызывающий поток — запускать в фоне.
     *
     * @param progress доля 0–1 (по байтам первого удавшегося источника)
     * @throws IOException ни один источник не доступен или хеш не сошёлся
     */
    public static File install(DoubleConsumer progress) throws IOException {
        Manifest m = manifest();
        File zip = File.createTempFile("ffmpeg", ".zip");
        try {
            IOException last = null;
            boolean ok = false;
            for (String url : m.urls()) {
                try {
                    download(url, zip, progress);
                    String actual = sha256(zip);
                    if (!actual.equalsIgnoreCase(m.sha256())) {
                        throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.hash", actual));
                    }
                    ok = true;
                    break;
                } catch (IOException e) {
                    last = e;
                }
            }
            if (!ok) {
                throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.downloadFailed", last != null ? last.getMessage() : UiText.get("sceneMedia", "ffmpegInstall.noSources")));
            }
            File dest = new File(AppPaths.dataDir(), "ffmpeg");
            extract(zip, dest);
            return dest;
        } finally {
            zip.delete();
        }
    }

    /**
     * Докачивает в {@code dir} только недостающие файлы из нашего архива (ffmpeg.exe, ffprobe.exe, DLL): уже имеющиеся
     * файлы пользователя не трогаются. Возвращает имена добавленных файлов. Блокирует поток — запускать в фоне.
     */
    public static List<String> completeMissing(File dir, DoubleConsumer progress) throws IOException {
        Manifest m = manifest();
        File zip = fetchVerified(m, progress);
        try {
            return extractMissing(zip, dir);
        } finally {
            zip.delete();
        }
    }

    /** Скачивает архив из первого доступного источника и проверяет хеш. */
    private static File fetchVerified(Manifest m, DoubleConsumer progress) throws IOException {
        File zip = File.createTempFile("ffmpeg", ".zip");
        IOException last = null;
        for (String url : m.urls()) {
            try {
                download(url, zip, progress);
                String actual = sha256(zip);
                if (!actual.equalsIgnoreCase(m.sha256())) {
                    throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.hash", actual));
                }
                return zip;
            } catch (IOException e) {
                last = e;
            }
        }
        zip.delete();
        throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.downloadFailed", last != null ? last.getMessage() : UiText.get("sceneMedia", "ffmpegInstall.noSources")));
    }

    /** Распаковывает из архива только те файлы, которых ещё нет в {@code dest}. */
    static List<String> extractMissing(File zip, File dest) throws IOException {
        Files.createDirectories(dest.toPath());
        String root = dest.getCanonicalPath() + File.separator;
        List<String> added = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip.toPath()))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                File out = new File(dest, e.getName());
                if (!out.getCanonicalPath().startsWith(root)) {
                    throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.invalidEntry", e.getName()));
                }
                if (out.exists()) {
                    continue;
                }
                Files.createDirectories(out.getParentFile().toPath());
                Files.copy(in, out.toPath());
                added.add(e.getName());
            }
        }
        return added;
    }

    private static void download(String url, File target, DoubleConsumer progress) throws IOException {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(java.time.Duration.ofSeconds(15)).build();
        try {
            HttpResponse<InputStream> r = client.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() != 200) {
                throw new IOException("HTTP " + r.statusCode() + " (" + url + ")");
            }
            long total = r.headers().firstValueAsLong("Content-Length").orElse(-1);
            try (InputStream in = r.body(); OutputStream out = Files.newOutputStream(target.toPath())) {
                byte[] buf = new byte[1 << 16];
                long done = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0 && progress != null) {
                        progress.accept(Math.min(1, done / (double) total));
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.interrupted"));
        }
    }

    static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(f.toPath())) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Плоская распаковка архива в {@code dest} (защита от {@code ../} в именах). */
    static void extract(File zip, File dest) throws IOException {
        Files.createDirectories(dest.toPath());
        String root = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip.toPath()))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                File out = new File(dest, e.getName());
                if (!out.getCanonicalPath().startsWith(root)) {
                    throw new IOException(UiText.get("sceneMedia", "ffmpegInstall.invalidEntry", e.getName()));
                }
                Files.createDirectories(out.getParentFile().toPath());
                Files.copy(in, out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
