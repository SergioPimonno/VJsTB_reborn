package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.vjstb.ledscheme.AppPaths;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Настройки внешнего API и токены доступа — файл {@code <каталог данных>/api/config.json}.
 *
 * <p>Отдельный файл, а не поле {@code UserProfile}: настройки API не зависят от профиля оформления, и так они не
 * пересекаются с переделкой окна «Настройки» (ветка {@code dev_settings}). Хранится только SHA-256 токена: сам токен
 * показывается один раз при создании (как у GitHub), утечка файла не даёт доступа.
 *
 * <p>По умолчанию API выключен (решение PLAN.md: включает пользователь). Порт — только на {@code 127.0.0.1}.
 */
public final class ApiSettings {

    public static final int DEFAULT_PORT = 18765;
    private static final String TOKEN_PREFIX = "ave_";

    /** Сохраняемая запись токена (без самого токена). */
    public static final class TokenRecord {
        public String id;
        public String name;
        public String sha256;
        public List<String> scopes = new ArrayList<>();
        public String createdAt;
        public String lastUsedAt;

        public Set<ApiScope> scopeSet() {
            EnumSet<ApiScope> s = EnumSet.noneOf(ApiScope.class);
            for (String id : scopes) {
                try {
                    s.add(ApiScope.parse(id));
                } catch (IllegalArgumentException ignored) {
                    // право из будущей версии — пропускаем, а не роняем чтение
                }
            }
            return s;
        }
    }

    /** Форма файла. */
    public static final class Data {
        public boolean enabled;
        public int port = DEFAULT_PORT;
        public String exportDirectory;
        public List<TokenRecord> tokens = new ArrayList<>();
    }

    /** Токен, только что созданный: значение показывается пользователю один раз. */
    public record NewToken(TokenRecord record, String token) {
    }

    private final File file;
    private Data data;
    /** Временные токены (headless {@code AVE_API_TOKEN}) — не пишутся в файл. */
    private final List<TokenRecord> ephemeral = new ArrayList<>();

    public ApiSettings() {
        this(new File(new File(AppPaths.dataDir(), "api"), "config.json"));
    }

    public ApiSettings(File file) {
        this.file = file;
        this.data = load(file);
    }

    public File file() {
        return file;
    }

    /** Chosen only by the local operator/configuration, never by an API request. */
    public synchronized java.nio.file.Path exportDirectory() {
        return (data.exportDirectory == null || data.exportDirectory.isBlank()
                ? file.toPath().toAbsolutePath().getParent().resolve("exports")
                : java.nio.file.Path.of(data.exportDirectory)).toAbsolutePath().normalize();
    }

    public synchronized void setExportDirectory(java.nio.file.Path directory) {
        data.exportDirectory = directory.toAbsolutePath().normalize().toString();
    }

    private static Data load(File f) {
        if (!f.isFile()) {
            return new Data();
        }
        try {
            Data d = ApiJson.MAPPER.readValue(f, Data.class);
            if (d.tokens == null) {
                d.tokens = new ArrayList<>();
            }
            return d;
        } catch (IOException e) {
            return new Data(); // испорченный файл — как будто API не настроен (выключен)
        }
    }

    public synchronized boolean isEnabled() {
        return data.enabled;
    }

    public synchronized void setEnabled(boolean enabled) {
        data.enabled = enabled;
    }

    public synchronized int port() {
        return data.port;
    }

    public synchronized void setPort(int port) {
        if (port < 1024 || port > 65535) {
            throw new IllegalArgumentException("Порт — от 1024 до 65535");
        }
        data.port = port;
    }

    public synchronized List<TokenRecord> tokens() {
        return new ArrayList<>(data.tokens);
    }

    /** Создать токен и сохранить файл. */
    public synchronized NewToken createToken(String name, Set<ApiScope> scopes) throws IOException {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Нужно имя токена");
        }
        String token = generateToken();
        TokenRecord r = record(name.trim(), token, scopes);
        r.id = UUID.randomUUID().toString();
        data.tokens.add(r);
        save();
        return new NewToken(r, token);
    }

    /** Временный токен, живущий до выхода процесса (headless-режим, CI). */
    public synchronized void addEphemeral(String name, String token, Set<ApiScope> scopes) {
        ephemeral.add(record(name, token, scopes));
    }

    private static TokenRecord record(String name, String token, Set<ApiScope> scopes) {
        TokenRecord r = new TokenRecord();
        r.name = name;
        r.sha256 = sha256(token);
        for (ApiScope s : scopes) {
            r.scopes.add(s.id());
        }
        r.createdAt = Instant.now().toString();
        return r;
    }

    public synchronized void revoke(String tokenId) throws IOException {
        data.tokens.removeIf(t -> tokenId.equals(t.id));
        save();
    }

    /** Кто стоит за токеном; неизвестный токен — пусто. Сравнение — по хэшу за постоянное время. */
    public synchronized Optional<ApiCaller> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        byte[] h = sha256(token.trim()).getBytes(StandardCharsets.US_ASCII);
        List<TokenRecord> all = new ArrayList<>(data.tokens);
        all.addAll(ephemeral);
        for (TokenRecord r : all) {
            if (r.sha256 != null && MessageDigest.isEqual(h, r.sha256.getBytes(StandardCharsets.US_ASCII))) {
                r.lastUsedAt = Instant.now().toString(); // в файл попадёт при следующем сохранении
                return Optional.of(new ApiCaller(r.name, r.id, r.scopeSet()));
            }
        }
        return Optional.empty();
    }

    /** Атомарная запись (временный файл + перенос): обрыв процесса не оставляет пустой файл. */
    public synchronized void save() throws IOException {
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Нет каталога " + dir);
        }
        File tmp = new File(dir, file.getName() + ".tmp");
        ApiJson.MAPPER.copy().enable(SerializationFeature.INDENT_OUTPUT).writeValue(tmp, data);
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static String generateToken() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
