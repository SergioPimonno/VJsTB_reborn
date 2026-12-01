package com.vjstb.ledscheme;

/**
 * Общие сведения о приложении (версия, автор, ссылка на репозиторий) — единый
 * источник, чтобы меню «Настройки» и «Справка → О программе» не расходились
 * (раньше версия была отдельно захардкожена в диалоге «О программе» и со временем
 * устарела). Обновляется вручную при выпуске новой версии, синхронно с git-тегом
 * релиза (см. README/GitHub Releases).
 */
public final class AppInfo {

    public static final String VERSION = "3.0.1";
    public static final String AUTHOR = "SergioPimonno";
    public static final String REPOSITORY_URL = "https://github.com/SergioPimonno/VJsTB_reborn";
    public static final String NEW_ISSUE_URL = REPOSITORY_URL + "/issues/new";
    /** Чат поддержки приложения в Telegram (запрос пользователя 2026-11-13). */
    public static final String SUPPORT_CHAT_URL = "https://t.me/+aQTlwRKsDmw5NjMy";

    private AppInfo() {
    }
}
