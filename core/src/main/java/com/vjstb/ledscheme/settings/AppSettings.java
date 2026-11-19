package com.vjstb.ledscheme.settings;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.ArrayList;
import java.util.List;

/** Корневой объект пользовательских настроек: список профилей + активный. */
public class AppSettings {

    private String activeProfileId;
    private String interfaceLanguage = "ru";
    private boolean englishExportNames;
    private String exportTextLanguage = "default";

    /** Язык содержимого экспортируемых документов. «default» сохраняет обычный язык каждого экспортёра. */
    public String getExportTextLanguage() {
        return exportTextLanguage;
    }

    public void setExportTextLanguage(String language) {
        exportTextLanguage = "ru".equals(language) || "en".equals(language) ? language : "default";
    }

    public boolean isEnglishExportNames() {
        return englishExportNames;
    }

    public void setEnglishExportNames(boolean enabled) {
        englishExportNames = enabled;
    }

    public String getInterfaceLanguage() {
        return interfaceLanguage;
    }

    public void setInterfaceLanguage(String language) {
        interfaceLanguage = "en".equals(language) ? "en" : "ru";
    }
    private List<UserProfile> profiles = new ArrayList<>();
    /** Показан ли уже приветственный тур при первом запуске (см. ui.OnboardingDialog) —
     *  false по умолчанию (в т.ч. для старых файлов настроек, сохранённых до появления
     *  этого поля — тур покажется один раз и им же). Доступен повторно из Настроек. */
    private boolean onboardingCompleted = false;
    /** Прошла ли одноразовая миграция библиотеки контроллеров (устаревший
     *  ControllerType) в EquipmentPreset (category == CONTROLLER, 2026-09-23) — см.
     *  ui.ControllerLibraryMigrationDialog/AppModel#migrateControllerLibraryToEquipmentPresets.
     *  false по умолчанию (в т.ч. для старых файлов настроек) — диалог миграции
     *  покажется при следующем запуске, если в workspace остались непустые
     *  controllerTypes/sharedControllerTypes; после успешного прогона (или если
     *  мигрировать оказалось нечего) ставится в true и диалог больше не появляется
     *  сам — доступен повторно из меню на случай ручного повторного запуска. */
    private boolean controllerLibraryMigrated = false;
    /** Курсор последней успешной синхронизации библиотеки с сервером (см.
     *  sync.LibrarySyncClient/AppModel.applyLibrarySyncItems) — 0 означает "ещё ни
     *  разу не синхронизировались", тогда сервер отдаёт всю библиотеку целиком. */
    private long librarySyncGlobalSeq = 0;
    /** Чьими глазами собрана локальная копия общей библиотеки ({@code anon}, {@code team:<id>}, {@code admin}) —
     *  см. {@link com.vjstb.ledscheme.sync.LibrarySync}; {@code null} — ещё не знаем (старые настройки). */
    private String librarySyncScope;
    /** Сессия входа на сервер (см. sync.AuthClient/ui.AccountDialog) — все null,
     *  если пользователь не входил в аккаунт; нужна только для отправки предложений
     *  в общую библиотеку, чтение библиотеки анонимно и токена не требует.
     *
     *  <p>С 2026-10-27 сессия переживает перезапуск (до этого, по запросу 2026-09-25, жила только в
     *  памяти): от того, кто вошёл, зависит, какие записи библиотеки видит клиент (см. sync.LibrarySync), и без
     *  входа при каждом запуске записи команды пропадали бы до ручного входа. Токен в файл попадает ТОЛЬКО
     *  зашифрованным ({@link #authTokenEnc}, ключ — {@link CredentialCipher}); открытый {@code authToken}
     *  — {@link JsonIgnore}, SettingsManager восстанавливает его при создании. Токен живёт 12 часов
     *  (см. sync.SessionKeeper — после истечения тихий повторный вход по запомненным учётным данным). */
    @JsonIgnore
    private String authToken;
    private String authTokenEnc;
    private String authUsername;
    private String authRole;
    /** Команда пользователя — только для отображения (см. AccountDialog), реальный
     *  контроль доступа к облачным проектам смотрит в БД на сервере при каждом
     *  запросе, не в это поле. {@code null} — команда не назначена администратором
     *  (в т.ч. у всех сессий, залогиненных ДО появления этого поля — обновится при
     *  следующем входе). */
    private String authTeamName;
    /** «Запомнить логин и пароль» в форме входа (ui.AccountDialog): логин открытым
     *  текстом, пароль — зашифрованным (см. {@link CredentialCipher}). Оба null — не
     *  запоминать. Запоминаются ТОЛЬКО учётные данные, не сама сессия. */
    private String rememberedUsername;
    private String rememberedPasswordEnc;
    /** Версия, для которой пользователь уже закрыл уведомление об обновлении (см.
     *  ui.UpdateNoticeDialog/App.checkForUpdatesInBackground) — не переспрашиваем
     *  снова про ЭТУ ЖЕ версию при следующих запусках, но уведомим про более новую,
     *  если она появится. null — ничего ещё не закрывали. */
    private String dismissedUpdateVersion;
    /** Ручной "мост синхронизации" (см. sync.LibrarySyncClient#resolveBaseUrl) -- если
     *  задан (непустая строка), все sync-клиенты ходят СЮДА вместо
     *  {@code LibrarySyncClient.DEFAULT_BASE_URL}. Нужен на сетях, где прямое
     *  подключение к серверу по IP:8443 блокируется (см. раздел "Мост синхронизации"
     *  на публичной веб-странице сервера) -- пользователь вписывает альтернативный
     *  адрес вручную в Настройках. {@code null}/пусто -- использовать адрес по
     *  умолчанию, как раньше. */
    private String syncServerUrlOverride;
    /** Папка локального архива проектов (см. ui.LocalArchiveDialog/store.LocalArchiveStore) —
     *  выбирается пользователем один раз; {@code null}/пусто — архив ещё ни разу не
     *  настраивался (диалог архива запросит папку при первом использовании). Один
     *  путь на всю программу (не на профиль) — архив не связан с персонализацией. */
    private String archiveFolder;

    public String getActiveProfileId() {
        return activeProfileId;
    }

    public void setActiveProfileId(String activeProfileId) {
        this.activeProfileId = activeProfileId;
    }

    public List<UserProfile> getProfiles() {
        return profiles;
    }

    public void setProfiles(List<UserProfile> profiles) {
        this.profiles = profiles;
    }

    public boolean isOnboardingCompleted() {
        return onboardingCompleted;
    }

    /** Версия приложения ({@code AppInfo.VERSION}), на которой пользователь в последний
     *  раз дошёл до конца приветственного тура или пропустил его. null — у файлов
     *  настроек, сохранённых до появления поля: для них тур покажется один раз после
     *  обновления (запрос 2026-10-01: приветствие снова после каждого обновления — там
     *  страница «Что нового» и переход к интерактивным сценариям). */
    private String onboardingSeenVersion;

    public String getOnboardingSeenVersion() {
        return onboardingSeenVersion;
    }

    public void setOnboardingSeenVersion(String onboardingSeenVersion) {
        this.onboardingSeenVersion = onboardingSeenVersion;
    }

    public void setOnboardingCompleted(boolean onboardingCompleted) {
        this.onboardingCompleted = onboardingCompleted;
    }

    public boolean isControllerLibraryMigrated() {
        return controllerLibraryMigrated;
    }

    public void setControllerLibraryMigrated(boolean controllerLibraryMigrated) {
        this.controllerLibraryMigrated = controllerLibraryMigrated;
    }

    public long getLibrarySyncGlobalSeq() {
        return librarySyncGlobalSeq;
    }

    public void setLibrarySyncGlobalSeq(long librarySyncGlobalSeq) {
        this.librarySyncGlobalSeq = librarySyncGlobalSeq;
    }

    public String getLibrarySyncScope() {
        return librarySyncScope;
    }

    public void setLibrarySyncScope(String librarySyncScope) {
        this.librarySyncScope = librarySyncScope;
    }

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken;
    }

    public String getAuthTokenEnc() {
        return authTokenEnc;
    }

    public void setAuthTokenEnc(String authTokenEnc) {
        this.authTokenEnc = authTokenEnc;
    }

    public String getAuthUsername() {
        return authUsername;
    }

    public void setAuthUsername(String authUsername) {
        this.authUsername = authUsername;
    }

    public String getAuthRole() {
        return authRole;
    }

    public void setAuthRole(String authRole) {
        this.authRole = authRole;
    }

    public String getAuthTeamName() {
        return authTeamName;
    }

    public void setAuthTeamName(String authTeamName) {
        this.authTeamName = authTeamName;
    }

    public String getDismissedUpdateVersion() {
        return dismissedUpdateVersion;
    }

    public void setDismissedUpdateVersion(String dismissedUpdateVersion) {
        this.dismissedUpdateVersion = dismissedUpdateVersion;
    }

    public String getSyncServerUrlOverride() {
        return syncServerUrlOverride;
    }

    public void setSyncServerUrlOverride(String syncServerUrlOverride) {
        this.syncServerUrlOverride = syncServerUrlOverride;
    }

    public String getArchiveFolder() {
        return archiveFolder;
    }

    public void setArchiveFolder(String archiveFolder) {
        this.archiveFolder = archiveFolder;
    }

    public String getRememberedUsername() {
        return rememberedUsername;
    }

    public void setRememberedUsername(String rememberedUsername) {
        this.rememberedUsername = rememberedUsername;
    }

    public String getRememberedPasswordEnc() {
        return rememberedPasswordEnc;
    }

    public void setRememberedPasswordEnc(String rememberedPasswordEnc) {
        this.rememberedPasswordEnc = rememberedPasswordEnc;
    }
}
