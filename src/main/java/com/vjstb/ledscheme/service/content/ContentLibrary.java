package com.vjstb.ledscheme.service.content;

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

    private record Entry(long modified, long length, ContentSource source, String error) {
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    @Override
    public ContentSource get(String path) {
        return entry(path).source();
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
            return new Entry(0, 0, null, "Файл не выбран");
        }
        File f = new File(path);
        long mod = f.lastModified();
        long len = f.length();
        Entry cached = cache.get(path);
        if (cached != null && cached.modified() == mod && cached.length() == len) {
            return cached;
        }
        Entry fresh = load(f, mod, len);
        cache.put(path, fresh);
        return fresh;
    }

    private static Entry load(File f, long mod, long len) {
        if (!f.isFile()) {
            return new Entry(mod, len, null, "Файл не найден: " + f.getPath());
        }
        String ext = extension(f.getName());
        try {
            ContentSource src;
            if ("gif".equals(ext)) {
                src = new GifContentSource(f);
            } else if (isImage(ext)) {
                java.awt.image.BufferedImage img = ImageIO.read(f);
                if (img == null) {
                    return new Entry(mod, len, null, "Не удалось прочитать картинку: " + f.getName());
                }
                src = new ImageContentSource(img);
            } else {
                return new Entry(mod, len, null, "Формат «" + ext + "» пока не поддерживается");
            }
            return new Entry(mod, len, src, null);
        } catch (IOException | RuntimeException e) {
            return new Entry(mod, len, null, "Не удалось открыть " + f.getName() + ": " + e.getMessage());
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
