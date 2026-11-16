package com.vjstb.ledscheme.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Видео в превью («Маппинг»): раскладка внешним ffmpeg на кадры, лимит 60 секунд, выбор кадра по времени с зацикливанием,
 *  фоновая подготовка в {@link ContentLibrary}. Тесты, которым нужен ffmpeg, пропускаются, если его нет на машине. */
class VideoContentSourceTest {

    private static File makeVideo(Path dir, String name, double seconds, int fps, String size) throws Exception {
        FfmpegTool tool = FfmpegTool.locate();
        Assumptions.assumeTrue(tool != null, "ffmpeg не найден — тест пропущен");
        File out = dir.resolve(name).toFile();
        Process p = new ProcessBuilder(findFfmpeg(), "-v", "error", "-y", "-f", "lavfi", "-i",
                "testsrc=duration=" + seconds + ":size=" + size + ":rate=" + fps, "-pix_fmt", "yuv420p", out.getPath())
                .redirectErrorStream(true).start();
        p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
        assertEquals(0, p.waitFor(), "не удалось сгенерировать тестовое видео");
        return out;
    }

    private static String findFfmpeg() {
        for (String d : System.getenv("PATH").split(File.pathSeparator)) {
            for (String n : new String[]{"ffmpeg.exe", "ffmpeg"}) {
                File f = new File(d.trim().replace("\"", ""), n);
                if (f.isFile()) {
                    return f.getPath();
                }
            }
        }
        return new File(new File(System.getProperty("user.home"), ".led-scheme/ffmpeg"), "ffmpeg").getPath();
    }

    @Test
    void shortVideoIsSplitIntoFramesAndPlaysByTimeWithLooping(@TempDir Path dir) throws Exception {
        File video = makeVideo(dir, "clip.mp4", 2, 25, "320x240");
        VideoContentSource src = VideoContentSource.prepare(video, dir.resolve("cache").toFile());
        assertEquals(2.0, src.durationSec(), 0.2);
        assertTrue(src.width() <= 960 && src.width() >= 100);
        assertNotNull(src.frame(0.5, true));
        assertEquals(src.frame(0.1, true).getWidth(), src.frame(2.1, true).getWidth(), "после конца — снова с начала");
        assertNotNull(src.frame(99, false), "без цикла остаётся последний кадр");
        // повторное открытие берёт готовый кеш и не зовёт ffmpeg заново
        assertEquals(src.frameCount(), VideoContentSource.prepare(video, dir.resolve("cache").toFile()).frameCount());
    }

    @Test
    void frameRateIsTakenFromTheFileNotAssumed(@TempDir Path dir) throws Exception {
        for (int fps : new int[]{25, 30, 50}) {
            File video = makeVideo(dir, "v" + fps + ".mp4", 2, fps, "160x120");
            VideoContentSource src = VideoContentSource.prepare(video, dir.resolve("cache").toFile());
            assertEquals(fps, src.fps(), 0.01, "частота " + fps + " к/с определяется по файлу");
            assertEquals(2.0 * fps, src.frameCount(), 2, "кадров столько, сколько в файле — ничего не пропущено");
            assertEquals(2.0, src.durationSec(), 0.1);
        }
    }

    @Test
    void fractionsAreParsedLikeFfprobePrintsThem() {
        assertEquals(25, FfmpegTool.fractionValue("25/1"), 1e-9);
        assertEquals(29.97, FfmpegTool.fractionValue("30000/1001"), 0.01);
        assertEquals(0, FfmpegTool.fractionValue("0/0"), 1e-9);
        assertEquals(0, FfmpegTool.fractionValue("n/a"), 1e-9);
    }

    @Test
    void videoLongerThanTheLimitIsRejectedWithAnExplanation(@TempDir Path dir) throws Exception {
        File video = makeVideo(dir, "long.mp4", 62, 1, "64x64");
        IOException e = assertThrows(IOException.class, () -> VideoContentSource.prepare(video, dir.resolve("cache").toFile()));
        assertTrue(e.getMessage().contains("60"), e.getMessage());
    }

    @Test
    void libraryPreparesVideoInTheBackgroundAndReportsWhenReady(@TempDir Path dir) throws Exception {
        File video = makeVideo(dir, "bg.mp4", 1, 15, "160x120");
        ContentLibrary lib = new ContentLibrary(dir.resolve("cache").toFile());
        int[] ready = {0};
        lib.setOnReady(() -> ready[0]++);
        assertNull(lib.get(video.getPath()), "сразу после запроса кадров ещё нет");
        assertTrue(lib.isPreparing(video.getPath()));
        long until = System.currentTimeMillis() + 60_000;
        while (lib.get(video.getPath()) == null && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertNotNull(lib.get(video.getPath()), lib.errorFor(video.getPath()));
        assertEquals(1, ready[0], "интерфейс уведомлён один раз");
    }

    @Test
    void imageExtensionsAndVideoExtensionsAreAllOfferedByTheFileChooser() {
        List<String> all = List.of(ContentLibrary.allExtensions());
        assertTrue(all.containsAll(List.of("png", "gif", "mp4", "mov")));
        assertTrue(VideoContentSource.isVideo("mp4"));
        assertTrue(!VideoContentSource.isVideo("png"));
    }
}
