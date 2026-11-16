package com.vjstb.ledscheme.service.content;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Видео для превью («Маппинг», v3.0): не длиннее {@value #MAX_DURATION_SEC} секунд (решение пользователя — это
 * превью, а не плеер). Файл один раз раскладывается внешним {@code ffmpeg} в JPEG-кадры с ИСХОДНОЙ частотой файла
 * (определяется ffprobe: 25/50, 30/60, 29.97/59.94…, не больше {@value #MAX_FPS} к/с) и шириной не больше
 * {@value #MAX_SIDE_PX} px в каталог-кеш (по пути, дате и размеру файла); дальше {@link #frame}
 * просто читает нужный кадр с диска. Так в приложение не добавляется тяжёлая библиотека декодирования, а ffmpeg можно
 * поставить отдельным модулем установщика. Альфа-канал видео не поддерживается (кадры непрозрачные).
 */
public final class VideoContentSource implements ContentSource {

    public static final double MAX_DURATION_SEC = 60;
    /** Потолок частоты кадров превью: файлы выше 60 к/с раскладываются в 60. */
    public static final double MAX_FPS = 60;
    public static final int MAX_SIDE_PX = 960;
    public static final String[] EXTENSIONS = {"mp4", "mov", "m4v", "avi", "mkv", "webm", "mpg", "mpeg", "wmv"};

    private static final int CACHE_FRAMES = 48;

    private final File dir;
    private final int count;
    private final double fps;
    private final int width;
    private final int height;
    private final Map<Integer, BufferedImage> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, BufferedImage> eldest) {
            return size() > CACHE_FRAMES;
        }
    };

    VideoContentSource(File dir, int count, double fps, int width, int height) {
        this.dir = dir;
        this.count = count;
        this.fps = fps;
        this.width = width;
        this.height = height;
    }

    public static boolean isVideo(String ext) {
        for (String e : EXTENSIONS) {
            if (e.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    // ---- подготовка кадров ----

    /** Каталог кеша кадров для файла: хеш пути, даты и размера. */
    static File cacheDirFor(File cacheRoot, File video) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(("v2|" + video.getAbsolutePath() + "|" + video.lastModified() + "|" + video.length())
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return new File(cacheRoot, sb.toString());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * Раскладывает видео на кадры (или берёт готовый кеш) и открывает источник. Блокирует вызывающий поток на время
     * работы ffmpeg — вызывать из фонового потока.
     *
     * @throws IOException нет ffmpeg, видео длиннее лимита, ffmpeg завершился с ошибкой
     */
    public static VideoContentSource prepare(File video, File cacheRoot) throws IOException {
        File dir = cacheDirFor(cacheRoot, video);
        File done = new File(dir, "done.txt");
        if (!done.isFile()) {
            FfmpegTool tool = FfmpegTool.locate();
            if (tool == null) {
                throw new IOException("Для видео нужен ffmpeg: он ставится установщиком вместе с модулем «Контент превью». "
                        + "Вручную — положите ffmpeg и ffprobe в папку ~/.led-scheme/ffmpeg/ или добавьте их в PATH");
            }
            double duration = tool.durationSec(video);
            if (duration > MAX_DURATION_SEC + 0.5) {
                throw new IOException(String.format(Locale.ROOT, "Видео длиннее %d с (%.1f с) — это превью, обрежьте файл",
                        (int) MAX_DURATION_SEC, duration));
            }
            deleteTree(dir);
            if (!dir.mkdirs() && !dir.isDirectory()) {
                throw new IOException("Не удалось создать каталог кеша " + dir);
            }
            // частота — из файла (стандарт 25/50, бывает 30/60 и 29.97/59.94); неизвестна — 25
            String fraction = tool.frameRateFraction(video);
            double fps = FfmpegTool.fractionValue(fraction);
            if (fps <= 0) {
                fraction = "25/1";
                fps = 25;
            }
            if (fps > MAX_FPS) {
                fraction = "60/1"; // выше 60 к/с в превью не нужно
            }
            tool.extractFrames(video, dir, fraction, MAX_SIDE_PX);
            String[] names = dir.list((d, n) -> n.endsWith(".jpg"));
            int n = names != null ? names.length : 0;
            if (n == 0) {
                throw new IOException("ffmpeg не выдал ни одного кадра: " + video.getName());
            }
            Files.writeString(done.toPath(), n + " " + fraction, StandardCharsets.UTF_8);
        }
        String[] meta = Files.readString(done.toPath(), StandardCharsets.UTF_8).trim().split(" ");
        int n = Integer.parseInt(meta[0]);
        double fps = FfmpegTool.fractionValue(meta[1]);
        BufferedImage first = ImageIO.read(new File(dir, frameName(0)));
        if (first == null) {
            throw new IOException("Кеш кадров повреждён: " + dir);
        }
        return new VideoContentSource(dir, n, fps, first.getWidth(), first.getHeight());
    }

    static String frameName(int i) {
        return String.format("%05d.jpg", i + 1);
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteTree(k);
            }
        }
        f.delete();
    }

    // ---- ContentSource ----

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public double durationSec() {
        return count / fps;
    }

    /** Частота кадров исходного видео, к/с. */
    public double fps() {
        return fps;
    }

    @Override
    public synchronized BufferedImage frame(double tSec, boolean loop) {
        double dur = durationSec();
        double t = Math.max(0, tSec);
        if (loop && dur > 0) {
            t = t % dur;
        }
        int idx = Math.min(count - 1, (int) Math.floor(t * fps));
        BufferedImage img = cache.get(idx);
        if (img == null) {
            try {
                BufferedImage raw = ImageIO.read(new File(dir, frameName(idx)));
                img = raw != null ? ImageContentSource.toArgb(raw) : new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            } catch (IOException e) {
                img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            }
            cache.put(idx, img);
        }
        return img;
    }

    /** Нужен тестам: количество кадров в кеше. */
    int frameCount() {
        return count;
    }
}
