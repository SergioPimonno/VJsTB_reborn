package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.i18n.UiText;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Проверка уже имеющегося у пользователя ffmpeg (окно «Модули…»): есть ли {@code ffmpeg} и {@code ffprobe}, запускается ли
 * сборка и умеет ли она то, что нужно видео-слою — раскладывать кадры в JPEG (кодировщик {@code mjpeg}) и декодировать
 * форматы площадки (Resolume DXV, HAP, H.264, HEVC, ProRes). Недостающие ФАЙЛЫ можно докачать из нашего архива
 * ({@link FfmpegInstaller#completeMissing}); если сборка не умеет нужный кодек, помогает только наша сборка целиком.
 */
public final class FfmpegCheck {

    /** Кодеки, которые нужны видео-слою: {@code {имя, «декодер»|«кодировщик»}}. */
    static final String[][] REQUIRED = {
            {"mjpeg", "encoder"}, {"h264", "decoder"}, {"hevc", "decoder"}, {"prores", "decoder"}, {"dxv", "decoder"},
            {"hap", "decoder"}};

    /** Результат проверки. */
    public record Report(File dir, List<String> missingFiles, boolean runs, String version, List<String> missingCodecs) {
        public boolean ok() {
            return missingFiles.isEmpty() && runs && missingCodecs.isEmpty();
        }

        /** Текст для окна. */
        public String describe() {
            StringBuilder sb = new StringBuilder();
            if (!missingFiles.isEmpty()) {
                sb.append(UiText.get("sceneMedia", "ffmpegCheck.missing", String.join(", ", missingFiles)));
            }
            if (missingFiles.isEmpty() && !runs) {
                sb.append(UiText.get("sceneMedia", "ffmpegCheck.startup"));
            }
            if (runs) {
                sb.append(UiText.get("sceneMedia", "ffmpegCheck.version", version));
            }
            if (!missingCodecs.isEmpty()) {
                sb.append(UiText.get("sceneMedia", "ffmpegCheck.codecs", String.join(", ", missingCodecs)));
            }
            if (ok()) {
                sb.append(UiText.get("sceneMedia", "ffmpegCheck.ready"));
            }
            return sb.toString().trim();
        }
    }

    private FfmpegCheck() {
    }

    /** Проверяет папку со сборкой ffmpeg. */
    public static Report check(File dir) {
        List<String> missingFiles = new ArrayList<>();
        File ffmpeg = FfmpegTool.exe(dir, "ffmpeg");
        File ffprobe = FfmpegTool.exe(dir, "ffprobe");
        if (ffmpeg == null) {
            missingFiles.add("ffmpeg");
        }
        if (ffprobe == null) {
            missingFiles.add("ffprobe");
        }
        boolean runs = false;
        String version = null;
        List<String> missingCodecs = new ArrayList<>();
        if (ffmpeg != null) {
            String out = FfmpegTool.tryRun(ffmpeg, "-hide_banner", "-version");
            if (out != null && !out.isBlank()) {
                runs = true;
                version = out.strip().split("\\R")[0];
                String dec = FfmpegTool.tryRun(ffmpeg, "-hide_banner", "-decoders");
                String enc = FfmpegTool.tryRun(ffmpeg, "-hide_banner", "-encoders");
                for (String[] r : REQUIRED) {
                    String listing = "encoder".equals(r[1]) ? enc : dec;
                    if (listing == null || !hasCodec(listing, r[0])) {
                        missingCodecs.add(r[0] + ("encoder".equals(r[1]) ? UiText.get("sceneMedia", "ffmpegCheck.encoder") : UiText.get("sceneMedia", "ffmpegCheck.decoder")));
                    }
                }
            }
        }
        return new Report(dir, missingFiles, runs, version, missingCodecs);
    }

    /** Есть ли кодек в выводе {@code -decoders}/{@code -encoders}: строка вида « V....D dxv   Resolume DXV». */
    static boolean hasCodec(String listing, String name) {
        for (String line : listing.split("\\R")) {
            String[] p = line.trim().split("\\s+");
            if (p.length >= 2 && p[1].toLowerCase(Locale.ROOT).equals(name) && p[0].length() >= 6) {
                return true;
            }
        }
        return false;
    }
}
