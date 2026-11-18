package com.vjstb.ledscheme.api;

import java.util.Set;

/**
 * Кто вызывает операцию: имя токена (видно в журнале и в подписи отмены), его id и права.
 *
 * @param name    имя токена, заданное пользователем («Claude», «n8n сборка»)
 * @param tokenId id записи токена ({@code null} — временный токен headless-режима)
 * @param scopes  права токена
 */
public record ApiCaller(String name, String tokenId, Set<ApiScope> scopes) {

    public boolean can(ApiScope scope) {
        return scopes.contains(scope);
    }
}
