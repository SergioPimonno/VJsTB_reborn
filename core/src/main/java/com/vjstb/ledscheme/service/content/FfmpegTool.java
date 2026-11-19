package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.i18n.UiText;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Внешний {@code ffmpeg}/{@code ffprobe} для видео-слоёв. Ищется по порядку: переменная окружения {@code AVE_FFMPEG_DIR},
 * папка {@code ffmpeg/} рядом с приложением, {@code ~/.led-scheme/ffmpeg/}, затем {@code PATH}. Ставит его установщик
 * при выборе модуля «Видео» (решение пользователя 2026-11-13); само приложение ffmpeg не скачивает.
 */
public final class FfmpegTool {

    private static final long TIMEOUT_SEC = 180;

    private final File ffmpeg;
    private final File ffprobe;

    private FfmpegTool(File ffmpeg, File ffprobe) {
        this.ffmpeg = ffmpeg;
        this.ffprobe = ffprobe;
    }

    /** Найденный ffmpeg или {@code null}. */
    public static FfmpegTool locate() {
        List<File> dirs = new ArrayList<>();
        String custom = com.vjstb.ledscheme.service.Modules.ffmpegDir(); // путь, указанный в «Модули…»
        if (custom != null) {
            dirs.add(new File(custom));
        }
        String env = System.getenv("AVE_FFMPEG_DIR");
        if (env != null && !env.isBlank()) {
            dirs.add(new File(env));
        }
        // установщик кладёт ffmpeg рядом с приложением (модуль «Контент превью») или в каталог данных пользователя
        dirs.add(new File(com.vjstb.ledscheme.AppPaths.appDir(), "ffmpeg"));
        dirs.add(new File(com.vjstb.ledscheme.AppPaths.dataDir(), "ffmpeg"));
        String path = System.getenv("PATH");
        if (path != null) {
            for (String p : path.split(File.pathSeparator)) {
                if (!p.isBlank()) {
                    dirs.add(new File(p.trim().replace("\"", "")));
                }
            }
        }
        for (File d : dirs) {
            File f = exe(d, "ffmpeg");
            File pr = exe(d, "ffprobe");
            if (f != null && pr != null) {
                return new FfmpegTool(f, pr);
            }
        }
        return null;
    }

    /** Исполняемый файл {@code name} (ffmpeg/ffprobe) в папке или {@code null}. */
    static File exe(File dir, String name) {
        for (String n : new String[]{name + ".exe", name}) {
            File f = new File(dir, n);
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }

    /** Запускает ffmpeg с аргументами и возвращает вывод (для проверки сборки); {@code null} — не запустился. */
    static String tryRun(File exe, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe.getPath());
        cmd.addAll(List.of(args));
        try {
            return run(cmd);
        } catch (IOException e) {
            return null;
        }
    }

    /** Путь к найденному ffmpeg (для окна «Модули…»). */
    public File ffmpegFile() {
        return ffmpeg;
    }

    /** Длительность файла, секунды. */
    public double durationSec(File video) throws IOException {
        String out = run(List.of(ffprobe.getPath(), "-v", "error", "-show_entries", "format=duration", "-of",
                "default=noprint_wrappers=1:nokey=1", video.getPath())).trim();
        try {
            return Double.parseDouble(out.split("\\R")[0].trim().toLowerCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IOException(UiText.get("sceneMedia", "ffmpeg.missingDuration", video.getName()));
        }
    }

    /**
     * Частота кадров файла в виде дроби {@code "числитель/знаменатель"} (например {@code "25/1"}, {@code "30000/1001"}):
     * средняя частота видеопотока, а если её нет — «базовая»; {@code null}, если определить не удалось.
     */
    public String frameRateFraction(File video) throws IOException {
        String out = run(List.of(ffprobe.getPath(), "-v", "error", "-select_streams", "v:0", "-show_entries",
                "stream=avg_frame_rate,r_frame_rate", "-of", "default=noprint_wrappers=1:nokey=1", video.getPath()));
        // avg_frame_rate и r_frame_rate: у файлов с переменной частотой средняя ниже номинальной — берём бо́льшую,
        // иначе кадры выбрасываются и воспроизведение дёргается
        String best = null;
        for (String line : out.split("\\R")) {
            String t = line.trim();
            if (isValidFraction(t) && (best == null || fractionValue(t) > fractionValue(best))) {
                best = t;
            }
        }
        return best;
    }

    /** Дробь «a/b» с положительным значением (0/0 и 0/1 — «неизвестно»). */
    static boolean isValidFraction(String s) {
        return fractionValue(s) > 0;
    }

    /** Значение дроби «a/b» (или числа) в к/с; 0 — не разобрать. */
    public static double fractionValue(String s) {
        if (s == null) {
            return 0;
        }
        try {
            String[] p = s.trim().split("/");
            double a = Double.parseDouble(p[0]);
            double b = p.length > 1 ? Double.parseDouble(p[1]) : 1;
            return b == 0 ? 0 : a / b;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Раскладывает видео в {@code dir/00001.jpg…} с исходной частотой кадров {@code fpsFraction} (дробью, без округления
     * — иначе время уплывает) и шириной/высотой не больше {@code maxSide}.
     */
    public void extractFrames(File video, File dir, String fpsFraction, int maxSide) throws IOException {
        String scale = "scale='if(gt(iw,ih),min(" + maxSide + ",iw),-2)':'if(gt(iw,ih),-2,min(" + maxSide + ",ih))'";
        String out = new File(dir, "%05d.jpg").getPath();
        // Resolume DXV HQ декодируется как yuv420p с матрицей YCgCo, которую swscale не умеет («Impossible to convert
        // between the formats»): сначала правильная конвертация через zscale (размер — чётный), затем запасные цепочки
        List<String> chains = new ArrayList<>();
        if ("ycgco".equalsIgnoreCase(colorSpace(video))) {
            chains.add("fps=" + fpsFraction + ",crop=iw-mod(iw\\,2):ih-mod(ih\\,2),"
                    + "zscale=matrixin=ycgco:matrix=709:rangein=full:range=full," + scale + ",format=yuvj420p");
            chains.add("fps=" + fpsFraction + ",setparams=colorspace=bt709," + scale); // цвета неточны, но кадры есть
        }
        chains.add("fps=" + fpsFraction + "," + scale);
        IOException last = null;
        for (String vf : chains) {
            try {
                run(List.of(ffmpeg.getPath(), "-v", "error", "-y", "-i", video.getPath(), "-vf", vf, "-q:v", "3", out));
                return;
            } catch (IOException e) {
                last = e;
                File[] old = dir.listFiles((d, n) -> n.endsWith(".jpg"));
                if (old != null) {
                    for (File f : old) {
                        f.delete();
                    }
                }
            }
        }
        throw last;
    }

    /** Матрица цвета первого видеопотока ({@code ycgco}, {@code bt709}…) или пустая строка. */
    String colorSpace(File video) {
        try {
            return run(List.of(ffprobe.getPath(), "-v", "error", "-select_streams", "v:0", "-show_entries",
                    "stream=color_space", "-of", "default=noprint_wrappers=1:nokey=1", video.getPath())).trim();
        } catch (IOException e) {
            return "";
        }
    }

    private static String run(List<String> cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                in.transferTo(buf);
            } catch (IOException ignored) {
                // процесс закрыт
            }
        });
        reader.setDaemon(true);
        reader.start();
        try {
            if (!p.waitFor(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException(UiText.get("sceneMedia", "ffmpeg.timeout", TIMEOUT_SEC));
            }
            reader.join(2000);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException(UiText.get("sceneMedia", "ffmpeg.interrupted"));
        }
        String out = buf.toString(StandardCharsets.UTF_8);
        if (p.exitValue() != 0) {
            throw new IOException(UiText.get("sceneMedia", "ffmpeg.failed", out.strip()));
        }
        return out;
    }
}
