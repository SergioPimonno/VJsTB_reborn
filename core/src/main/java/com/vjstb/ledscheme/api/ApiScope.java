package com.vjstb.ledscheme.api;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Права токена внешнего API ({@code docs/external-api/PLAN.md}, решение 2026-11-16: по умолчанию токен только читает,
 * запись и экспорт включаются отдельно). Каждая операция требует ровно одно право; токен несёт набор.
 */
public enum ApiScope {
    /** Чтение проекта, библиотеки, расчётов. Ничего не меняет и не пишет файлов. */
    READ,
    /** Правка проекта (через {@code AppModel}, каждая операция — один шаг отмены «API: …»). */
    WRITE,
    /** Запись файлов экспорта (маски, спецификация, ТЗ…) в разрешённую папку. */
    EXPORT;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ApiScope parse(String s) {
        return ApiScope.valueOf(s.trim().toUpperCase(Locale.ROOT));
    }

    /** «read,write» → набор; пустая строка → только READ. Неизвестное имя — {@link IllegalArgumentException}. */
    public static Set<ApiScope> parseList(String csv) {
        EnumSet<ApiScope> out = EnumSet.noneOf(ApiScope.class);
        if (csv != null) {
            for (String part : csv.split(",")) {
                if (!part.isBlank()) {
                    out.add(parse(part));
                }
            }
        }
        if (out.isEmpty()) {
            out.add(READ);
        }
        return out;
    }
}
