package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Запуск без окна (CI, серверы, ИИ-агенты на той же машине):
 *
 * <pre>
 * AVE_ToolBox --headless [--workspace путь\workspace.json] [--port N] [--scopes read,write,export]
 * AVE_ToolBox --api-new-token "Имя" [--scopes read,write]
 * AVE_ToolBox --mcp [--url http://127.0.0.1:18765/api/v1/] [--token …]      (мост MCP stdio к окну, токен — AVE_API_TOKEN)
 * AVE_ToolBox --mcp --workspace путь\workspace.json [--scopes read,write]    (MCP stdio без окна)
 * </pre>
 * Подробности MCP — {@link McpStdio}.
 *
 * <p>{@code --headless} поднимает тот же API, что и окно, над файлом проекта ({@code workspace.json}; рядом —
 * {@code library.json}). Порт по умолчанию — любой свободный; первая строка stdout — JSON с адресом
 * ({@code {"url":…,"pid":…}}). Токен — сохранённые токены пользователя и/или временный из переменной окружения
 * {@code AVE_API_TOKEN} с правами {@code --scopes} (по умолчанию read). Отказывается работать с проектом по
 * умолчанию, пока открыто приложение с включённым API: два процесса писали бы один файл.
 *
 * <p>{@code --api-new-token} создаёт сохранённый токен, печатает его один раз и выходит.
 */
public final class ApiHeadless {

    private ApiHeadless() {
    }

    /** Аргументы — для этого класса (а не для обычного запуска окна). */
    public static boolean handles(String[] args) {
        for (String a : args) {
            if (a.equals("--headless") || a.equals("--api-new-token") || a.equals("--mcp")) {
                return true;
            }
        }
        return false;
    }

    /** Код выхода: 0 — сервер запущен (процесс живёт дальше) или токен создан; иначе — ошибка. */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, System.in, out, err);
    }

    static int run(String[] args, java.io.InputStream in, PrintStream out, PrintStream err) {
        if (!Modules.isEnabled(Modules.EXTERNAL_API)) {
            err.println("Модуль «Внешний API» выключен (Настройки → Модули или установщик)");
            return 2;
        }
        String workspace = value(args, "--workspace");
        String port = value(args, "--port");
        Set<ApiScope> scopes;
        try {
            scopes = ApiScope.parseList(value(args, "--scopes"));
        } catch (IllegalArgumentException e) {
            err.println("Неизвестное право в --scopes (допустимы read, write, export)");
            return 2;
        }
        ApiSettings settings = new ApiSettings();
        String exports = value(args, "--export-dir");
        if (exports != null) settings.setExportDirectory(java.nio.file.Path.of(exports));

        String tokenName = value(args, "--api-new-token");
        if (tokenName != null) {
            try {
                ApiSettings.NewToken t = settings.createToken(tokenName, scopes);
                out.println(t.token());
                err.println("Токен «" + tokenName + "» (" + String.join(",", t.record().scopes)
                        + ") сохранён; значение показано один раз");
                return 0;
            } catch (IOException | IllegalArgumentException e) {
                err.println("Не удалось создать токен: " + e.getMessage());
                return 1;
            }
        }

        if (contains(args, "--mcp") && workspace == null) {
            String token = value(args, "--token");
            if (token == null) {
                token = System.getenv("AVE_API_TOKEN");
            }
            try {
                return McpStdio.runProxy(value(args, "--url"), token, in, out, err);
            } catch (IOException e) {
                err.println("MCP: " + e.getMessage());
                return 1;
            }
        }

        File wsFile = workspace != null ? new File(workspace) : WorkspaceStore.defaultWorkspaceFile();
        if (isSameFile(wsFile, WorkspaceStore.defaultWorkspaceFile()) && ExternalApi.runningGuiPid() > 0) {
            err.println("Проект по умолчанию открыт в приложении (pid " + ExternalApi.runningGuiPid()
                    + ") — подключайтесь к его API или укажите другой --workspace");
            return 3;
        }
        if (contains(args, "--mcp")) {
            // MCP без окна над своим проектом: процесс запустил сам пользователь (конфиг клиента), права — --scopes
            AppModel model = new AppModel(new WorkspaceStore(wsFile));
            ExternalApi api = new ExternalApi(model, settings, true);
            try {
                return McpStdio.runLocal(api, new ApiCaller("mcp-stdio", null, scopes), in, out);
            } catch (IOException e) {
                err.println("MCP: " + e.getMessage());
                return 1;
            }
        }
        String envToken = System.getenv("AVE_API_TOKEN");
        if (envToken != null && !envToken.isBlank()) {
            settings.addEphemeral("headless", envToken.trim(), scopes);
        } else if (settings.tokens().isEmpty()) {
            err.println("Нет ни одного токена: задайте AVE_API_TOKEN или создайте токен (--api-new-token \"Имя\")");
            return 2;
        }

        AppModel model = new AppModel(new WorkspaceStore(wsFile));
        ExternalApi api = new ExternalApi(model, settings, true);
        int p;
        try {
            p = port == null ? 0 : Integer.parseInt(port);
        } catch (NumberFormatException e) {
            err.println("--port — число");
            return 2;
        }
        if (!api.start(p)) {
            err.println(api.lastError());
            return 1;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(api::stop, "external-api-stop"));
        ObjectNode hello = ApiJson.MAPPER.createObjectNode();
        hello.put("url", api.baseUrl());
        hello.put("pid", ProcessHandle.current().pid());
        hello.put("workspace", wsFile.getAbsolutePath());
        out.println(hello.toString());
        out.flush();
        return 0; // поток диспетчера HTTP-сервера не демон — процесс живёт до остановки
    }

    public static void main(String[] args) {
        // Здесь, а не в run(): в тестах run() вызывается в общей JVM, и флаг сделал бы «безголовыми» GUI-тесты после.
        System.setProperty("java.awt.headless", "true");
        PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true,
                StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true,
                StandardCharsets.UTF_8);
        if (contains(args, "--mcp")) {
            // stdout — только протокол MCP: случайный System.out.println где-то в модели сломал бы клиенту поток
            System.setOut(err);
        }
        int code = run(args, out, err);
        if (code != 0 || !contains(args, "--headless")) {
            System.exit(code);
        }
    }

    private static boolean contains(String[] args, String flag) {
        for (String a : args) {
            if (a.equals(flag)) {
                return true;
            }
        }
        return false;
    }

    static String value(String[] args, String flag) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(flag)) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static boolean isSameFile(File a, File b) {
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (IOException e) {
            return a.getAbsoluteFile().equals(b.getAbsoluteFile());
        }
    }
}
