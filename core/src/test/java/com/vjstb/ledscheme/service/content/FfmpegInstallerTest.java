package com.vjstb.ledscheme.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.AppPaths;
import com.vjstb.ledscheme.service.Modules;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Докачка ffmpeg и окно «Модули…»: манифест компонентов читается, архив распаковывается плоско и без выхода за каталог
 *  (zip-slip), хеш считается верно; выбор модулей сохраняется в modules.properties и читается обратно. */
class FfmpegInstallerTest {

    @AfterEach
    void reset() {
        System.clearProperty("ave.app");
        System.clearProperty("ave.data");
        Modules.reload();
    }

    /** Mac/Linux must never fetch the Windows-only executable archive. */
    @Test
    void nativePlatformsRequireNativeToolsWithoutDownloadingWindowsArchive() {
        String before = System.getProperty("os.name");
        try {
            for (String os : new String[]{"Mac OS X", "Linux"}) {
                System.setProperty("os.name", os);
                var error = assertThrows(IOException.class, FfmpegInstaller::manifest);
                assertTrue(error.getMessage().contains("ffmpeg"));
            }
        } finally {
            if (before == null) System.clearProperty("os.name");
            else System.setProperty("os.name", before);
        }
    }

    @Test
    void manifestHasSourcesAndHashAndMatchesTheInstallerScript() throws Exception {
        FfmpegInstaller.Manifest m = FfmpegInstaller.bundledManifest();
        assertFalse(m.urls().isEmpty());
        assertEquals(64, m.sha256().length(), "SHA-256 в манифесте заполнен");
        String iss = Files.readString(Path.of("installer/ave_toolbox.iss"));
        assertTrue(iss.contains(m.sha256()), "хеш в установщике и в манифесте приложения совпадает");
    }

    @Test
    void remoteManifestWithoutSourcesOrWithBadHashIsRejected() throws Exception {
        java.util.function.Function<String, FfmpegInstaller.Manifest> p = json -> {
            try {
                return FfmpegInstaller.parse(new java.io.ByteArrayInputStream(json.getBytes()));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
        String hash = "a".repeat(64);
        assertNotNull(p.apply("{\"ffmpeg\":{\"urls\":[\"https://x/y.zip\"],\"sha256\":\"" + hash + "\"}}"));
        assertNull(p.apply("{\"ffmpeg\":{\"urls\":[],\"sha256\":\"" + hash + "\"}}"), "нет источников");
        assertNull(p.apply("{\"ffmpeg\":{\"urls\":[\"https://x\"],\"sha256\":\"zz\"}}"), "битый хеш");
        assertNull(p.apply("{}"), "нет секции ffmpeg");
    }

    private static File zipOf(Path dir, String... namesAndData) throws IOException {
        File zip = dir.resolve("a.zip").toFile();
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            for (int i = 0; i < namesAndData.length; i += 2) {
                out.putNextEntry(new ZipEntry(namesAndData[i]));
                out.write(namesAndData[i + 1].getBytes());
                out.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void archiveIsExtractedAndPathEscapesAreRejected(@TempDir Path dir) throws Exception {
        File ok = zipOf(dir, "ffmpeg.exe", "x", "LICENSE.txt", "l");
        File dest = dir.resolve("out").toFile();
        FfmpegInstaller.extract(ok, dest);
        assertTrue(new File(dest, "ffmpeg.exe").isFile());
        File evil = zipOf(dir.resolve("..").resolve(dir.getFileName()), "../evil.txt", "x");
        assertThrows(IOException.class, () -> FfmpegInstaller.extract(evil, dir.resolve("out2").toFile()));
        assertFalse(Files.exists(dir.resolve("evil.txt")));
        assertEquals(64, FfmpegInstaller.sha256(ok).length());
    }

    @Test
    void onlyMissingFilesAreAddedAndUserFilesAreKept(@TempDir Path dir) throws Exception {
        File zip = zipOf(dir, "ffmpeg.exe", "OURS", "ffprobe.exe", "OURS", "avcodec-62.dll", "OURS");
        File mine = dir.resolve("mine").toFile();
        mine.mkdirs();
        Files.writeString(new File(mine, "ffmpeg.exe").toPath(), "USER");
        java.util.List<String> added = FfmpegInstaller.extractMissing(zip, mine);
        assertEquals(java.util.List.of("ffprobe.exe", "avcodec-62.dll"), added);
        assertEquals("USER", Files.readString(new File(mine, "ffmpeg.exe").toPath()), "файл пользователя не перезаписан");
    }

    @Test
    void checkReportsMissingFilesAndUnrunnableBuilds(@TempDir Path dir) throws Exception {
        FfmpegCheck.Report empty = FfmpegCheck.check(dir.toFile());
        assertEquals(java.util.List.of("ffmpeg", "ffprobe"), empty.missingFiles());
        assertFalse(empty.ok());
        Files.writeString(dir.resolve("ffmpeg.exe"), "not an exe");
        Files.writeString(dir.resolve("ffprobe.exe"), "not an exe");
        FfmpegCheck.Report fake = FfmpegCheck.check(dir.toFile());
        assertTrue(fake.missingFiles().isEmpty());
        assertFalse(fake.runs(), "битый ffmpeg не запускается");
        assertTrue(fake.describe().contains("не запускается"));
    }

    @Test
    void codecListingIsParsedLikeFfmpegPrintsIt() {
        String decoders = " VFS..D dxv                  Resolume DXV\n VFS..D hap                  Vidvox Hap\n"
                + " V....D h264_qsv             H264 video (codec h264)\n";
        assertTrue(FfmpegCheck.hasCodec(decoders, "dxv"));
        assertTrue(FfmpegCheck.hasCodec(decoders, "hap"));
        assertFalse(FfmpegCheck.hasCodec(decoders, "h264"), "h264_qsv — не h264");
        assertFalse(FfmpegCheck.hasCodec(decoders, "prores"));
    }

    @Test
    void realFfmpegFromPathPassesTheCheckWhenInstalled() {
        FfmpegTool t = FfmpegTool.locate();
        org.junit.jupiter.api.Assumptions.assumeTrue(t != null, "ffmpeg не найден — тест пропущен");
        FfmpegCheck.Report r = FfmpegCheck.check(t.ffmpegFile().getParentFile());
        assertTrue(r.missingFiles().isEmpty());
        assertTrue(r.runs(), r.describe());
        assertNotNull(r.version());
    }

    @Test
    void customFfmpegFolderFromModulesIsPreferred(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Modules.reload();
        File custom = dir.resolve("custom").toFile();
        custom.mkdirs();
        Files.writeString(new File(custom, "ffmpeg.exe").toPath(), "x");
        Files.writeString(new File(custom, "ffprobe.exe").toPath(), "x");
        Modules.save(Map.of(), custom.getPath());
        assertEquals(custom.getPath(), Modules.ffmpegDir());
        assertEquals(custom, FfmpegTool.locate().ffmpegFile().getParentFile(), "своя папка ищется первой");
    }

    @Test
    void moduleChoiceIsSavedAndReadBack(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Modules.reload();
        Modules.save(Map.of(Modules.SCENE_3D, false, Modules.PLANNER, true));
        assertFalse(Modules.isEnabled(Modules.SCENE_3D));
        assertTrue(Modules.isEnabled(Modules.PLANNER));
        assertTrue(new File(AppPaths.appDir(), "modules.properties").isFile());
    }
}
