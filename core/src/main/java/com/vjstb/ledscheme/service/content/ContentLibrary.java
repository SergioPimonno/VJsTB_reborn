package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.i18n.UiText;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/**
 * Кеш открытых источников контента по пути файла. Источник перечитывается, если файл изменился (по дате и размеру);
 * ошибка чтения запоминается, чтобы не пытаться открыть битый файл на каждый кадр ({@link #errorFor}).
 * Видео подключается отдельным шагом (волна 4 плана «Маппинг»): пока формат не поддержан, источник не открывается и
 * {@link #errorFor} объясняет почему.
 */
public final class ContentLibrary implements ContentCompositor.SourceProvider {

    /** Расширения, которые умеем открывать сейчас. */
    public static final String[] IMAGE_EXTENSIONS = {"png", "jpg", "jpeg", "webp", "bmp", "gif"};

    /** Все расширения для выбора файла: картинки, GIF и видео (до минуты, через ffmpeg). */
    public static String[] allExtensions() {
        if (!com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_PREVIEW)) {
            return IMAGE_EXTENSIONS.clone(); // без модуля «Контент превью» видео не предлагается
        }
        String[] all = new String[IMAGE_EXTENSIONS.length + VideoContentSource.EXTENSIONS.length];
        System.arraycopy(IMAGE_EXTENSIONS, 0, all, 0, IMAGE_EXTENSIONS.length);
        System.arraycopy(VideoContentSource.EXTENSIONS, 0, all, IMAGE_EXTENSIONS.length, VideoContentSource.EXTENSIONS.length);
        return all;
    }

    private record Entry(long modified, long length, ContentSource source, String error, boolean preparing) {
        Entry(long modified, long length, ContentSource source, String error) {
            this(modified, length, source, error, false);
        }
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    /** Каталог кеша кадров видео; в тестах подменяется. */
    private final File videoCacheRoot;
    private volatile Runnable onReady = () -> { };
    private final java.util.concurrent.ExecutorService videoWorker = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "video-prepare");
        t.setDaemon(true);
        return t;
    });

    public ContentLibrary() {
        this(new File(com.vjstb.ledscheme.AppPaths.dataDir(), "cache/video"));
    }

    public ContentLibrary(File videoCacheRoot) {
        this.videoCacheRoot = videoCacheRoot;
    }

    /** Вызывается из фонового потока, когда видео подготовлено (или подготовка не удалась) — обновить интерфейс. */
    public void setOnReady(Runnable onReady) {
        this.onReady = onReady != null ? onReady : () -> { };
    }

    /** Видео ещё раскладывается на кадры (источник появится позже). */
    public boolean isPreparing(String path) {
        Entry e = cache.get(path);
        return e != null && e.preparing();
    }

    @Override
    public ContentSource get(String path) {
        return entry(path).source();
    }

    /** One consistent observation, including while a background video preparation finishes. */
    public record Status(ContentSource source, boolean preparing, String error) { }

    public Status inspect(String path) {
        Entry e = entry(path);
        return new Status(e.source(), e.preparing(), e.error());
    }

    /** Почему файл не открылся; {@code null} — открыт или ещё не запрашивался. */
    public String errorFor(String path) {
        return entry(path).error();
    }

    /** Сбросить кеш (например, после смены файлов на диске). */
    public void clear() {
        cache.clear();
    }

    private Entry entry(String path) {
        if (path == null || path.isBlank()) {
            return new Entry(0, 0, null, UiText.get("sceneMedia", "library.noFile"));
        }
        File f = new File(path);
        long mod = f.lastModified();
        long len = f.length();
        Entry cached = cache.get(path);
        if (cached != null && cached.modified() == mod && cached.length() == len) {
            return cached;
        }
        if (f.isFile() && VideoContentSource.isVideo(extension(f.getName()))) {
            if (!com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_PREVIEW)) {
                Entry off = new Entry(mod, len, null, UiText.get("sceneMedia", "library.moduleOff"));
                cache.put(path, off);
                return off;
            }
            Entry pending = new Entry(mod, len, null, UiText.get("sceneMedia", "library.preparing"), true);
            cache.put(path, pending);
            videoWorker.submit(() -> {
                Entry done;
                try {
                    done = new Entry(mod, len, VideoContentSource.prepare(f, videoCacheRoot), null);
                } catch (IOException | RuntimeException e) {
                    done = new Entry(mod, len, null, e.getMessage());
                }
                cache.put(path, done);
                onReady.run();
            });
            return pending;
        }
        Entry fresh = load(f, mod, len);
        cache.put(path, fresh);
        return fresh;
    }

    private static Entry load(File f, long mod, long len) {
        if (!f.isFile()) {
            return new Entry(mod, len, null, UiText.get("sceneMedia", "library.missing", f.getPath()));
        }
        String ext = extension(f.getName());
        try {
            ContentSource src;
            if ("gif".equals(ext)) {
                src = new GifContentSource(f);
            } else if (isImage(ext)) {
                java.awt.image.BufferedImage img = ImageIO.read(f);
                if (img == null) {
                    return new Entry(mod, len, null, UiText.get("sceneMedia", "library.imageFailed", f.getName()));
                }
                src = new ImageContentSource(img);
            } else {
                return new Entry(mod, len, null, UiText.get("sceneMedia", "library.unsupported", ext));
            }
            return new Entry(mod, len, src, null);
        } catch (IOException | RuntimeException e) {
            return new Entry(mod, len, null, UiText.get("sceneMedia", "library.openFailed", f.getName(), e.getMessage()));
        }
    }

    public static boolean isImage(String ext) {
        for (String e : IMAGE_EXTENSIONS) {
            if (e.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
