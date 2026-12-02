package com.vjstb.ledscheme.api;

import com.vjstb.ledscheme.service.Modules;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Реестр операций внешнего API. Группы операций ({@code api.ops.*}) регистрируют себя сюда; транспорт (HTTP, MCP)
 * спрашивает только реестр. Операция выключенного модуля ({@link Modules#isEnabled}) не видна в списке и при вызове
 * отвечает 404 с пояснением — так ИИ-агент не пытается пользоваться тем, чего у пользователя нет.
 */
public final class ApiRegistry {

    private final Map<String, ApiOperation> ops = new LinkedHashMap<>();

    public synchronized void register(ApiOperation op) {
        if (ops.putIfAbsent(op.name(), op) != null) {
            throw new IllegalStateException("Операция уже зарегистрирована: " + op.name());
        }
    }

    /** Also sees disabled operations: installed packages must never shadow built-in names. */
    public synchronized boolean contains(String name) { return ops.containsKey(name); }

    /** A package lease may remove only the operation object it registered. */
    public synchronized void unregister(String name, ApiOperation expected) {
        if (ops.get(name) == expected) ops.remove(name);
    }

    /** Операции, доступные сейчас (с учётом включённых модулей), в порядке регистрации. */
    public synchronized List<ApiOperation> available() {
        List<ApiOperation> out = new ArrayList<>();
        for (ApiOperation op : ops.values()) {
            if (moduleEnabled(op)) {
                out.add(op);
            }
        }
        return out;
    }

    /** Операция по имени; нет или модуль выключен — {@link ApiException} 404. */
    public synchronized ApiOperation require(String name) {
        ApiOperation op = ops.get(name);
        if (op == null) {
            throw new ApiException(404, "unknown_operation", "Нет операции «" + name + "». Список — GET /api/v1/capabilities");
        }
        if (!moduleEnabled(op)) {
            throw new ApiException(404, "module_disabled",
                    "Операция «" + name + "» относится к модулю «" + op.module() + "», он выключен (Настройки → Модули)");
        }
        return op;
    }

    private static boolean moduleEnabled(ApiOperation op) {
        return op.module() == null || Modules.isEnabled(op.module());
    }
}
