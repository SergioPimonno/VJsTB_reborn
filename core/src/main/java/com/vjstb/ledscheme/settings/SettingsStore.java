package com.vjstb.ledscheme.settings;

import com.vjstb.ledscheme.i18n.UiText;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.File;
import java.io.IOException;

/**
 * Локальное хранение пользовательских настроек (персонализация, профили) —
 * отдельный файл рядом с workspace.json, т.к. это настройки рабочего места,
 * а не данные проекта.
 */
public class SettingsStore {

    private final ObjectMapper mapper;
    private final File file;

    public SettingsStore() {
        this(defaultSettingsFile());
    }

    public SettingsStore(File file) {
        this.file = file;
        this.mapper = new ObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /** Каталог, где лежит settings.json — рядом с ним хранится ключ {@link CredentialCipher}. */
    public File directory() {
        File dir = file.getAbsoluteFile().getParentFile();
        return dir != null ? dir : new File(".");
    }

    public static File defaultSettingsFile() {
        return new File(com.vjstb.ledscheme.AppPaths.dataDir(), "settings.json");
    }

    public AppSettings load() {
        if (!file.exists()) {
            AppSettings firstLaunch = new AppSettings();
            firstLaunch.setInterfaceLanguage(com.vjstb.ledscheme.service.Modules.installerLanguage());
            return withDefaultProfile(firstLaunch);
        }
        try {
            AppSettings s = mapper.readValue(file, AppSettings.class);
            if (s.getProfiles() == null || s.getProfiles().isEmpty()) {
                return withDefaultProfile(s);
            }
            return s;
        } catch (IOException e) {
            return withDefaultProfile(new AppSettings());
        }
    }

    private AppSettings withDefaultProfile(AppSettings s) {
        UserProfile p = new UserProfile();
        p.setName("en".equals(s.getInterfaceLanguage()) ? "Default" : "По умолчанию");
        if (s.getProfiles() == null) s.setProfiles(new java.util.ArrayList<>());
        s.getProfiles().add(p);
        s.setActiveProfileId(p.getId());
        return s;
    }

    public void save(AppSettings settings) {
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) {
                throw new IOException(UiText.get("clientErrors", "file.createDirectory", dir));
            }
            mapper.writeValue(file, settings);
        } catch (IOException e) {
            throw new RuntimeException(UiText.get("clientErrors", "settings.save", file, e.getMessage()), e);
        }
    }
}
