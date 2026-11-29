package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.AppPaths;
import com.vjstb.ledscheme.api.ops.CoreOps;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import java.io.File;
import java.io.IOException;

/**
 * Модуль «Внешний API» целиком: реестр операций, рантайм, HTTP-сервер и его жизненный цикл. Одна точка входа для
 * приложения ({@link #forGui}) и для headless-режима ({@code ApiHeadless}) — базовый код ссылается только сюда, так
 * модуль отключается флагом {@link Modules#EXTERNAL_API} (правило модулей v3.0, {@code docs/next-version/MODULES.md}).
 *
 * <p>Пока API работает в окне, в {@code <каталог данных>/api/endpoint.json} лежат порт и pid процесса (без токена) —
 * по нему MCP-мост и скрипты находят запущенное приложение, а headless-режим отказывается писать в тот же проект.
 */
public final class ExternalApi {

    private static ExternalApi gui;

    private final ApiSettings settings;
    private final ApiRuntime runtime;
    private final HttpApiServer server;
    private final boolean headless;
    private volatile String lastError;

    public ExternalApi(AppModel model, ApiSettings settings, boolean headless) {
        this.settings = settings;
        this.headless = headless;
        this.runtime = new ApiRuntime(model, defaultRegistry(model), settings);
        this.server = new HttpApiServer(runtime, settings, () -> ApiCapabilities.build(runtime.registry(), headless));
    }

    /** Все операции, известные этой версии (модульные видны, только когда модуль включён). */
    public static ApiRegistry defaultRegistry() {
        ApiRegistry r = new ApiRegistry();
        CoreOps.register(r);
        com.vjstb.ledscheme.api.ops.AgentOps.register(r);
        com.vjstb.ledscheme.api.ops.AgentActivityOps.register(r);
        com.vjstb.ledscheme.api.ops.PreferenceOps.register(r);
        com.vjstb.ledscheme.api.ops.ThemeOps.register(r);
        com.vjstb.ledscheme.api.ops.ProjectOps.register(r);
        com.vjstb.ledscheme.api.ops.ProjectLifecycleOps.register(r);
        com.vjstb.ledscheme.api.ops.ProjectFileOps.register(r);
        com.vjstb.ledscheme.api.ops.CalcOps.register(r);
        com.vjstb.ledscheme.api.ops.ScreenOps.register(r);
        com.vjstb.ledscheme.api.ops.ScreenEngineeringOps.register(r);
        com.vjstb.ledscheme.api.ops.ScreenDefaultsOps.register(r);
        com.vjstb.ledscheme.api.ops.MountOps.register(r);
        com.vjstb.ledscheme.api.ops.StructureOps.register(r);
        com.vjstb.ledscheme.api.ops.StructureManualOps.register(r);
        com.vjstb.ledscheme.api.ops.ScreenPathOps.register(r);
        com.vjstb.ledscheme.api.ops.ModuleOps.register(r);
        com.vjstb.ledscheme.api.ops.ChainOps.register(r);
        com.vjstb.ledscheme.api.ops.ControllerOps.register(r);
        com.vjstb.ledscheme.api.ops.SurfaceOps.register(r);
        com.vjstb.ledscheme.api.ops.StageVizOps.register(r);
        com.vjstb.ledscheme.api.ops.ContentEditOps.register(r);
        com.vjstb.ledscheme.api.ops.ContentPreviewOps.register(r);
        com.vjstb.ledscheme.api.ops.RoomOps.register(r);
        com.vjstb.ledscheme.api.ops.TransportOps.register(r);
        com.vjstb.ledscheme.api.ops.NetworkOps.register(r);
        com.vjstb.ledscheme.api.ops.ManualChainOps.register(r);
        com.vjstb.ledscheme.api.ops.CanvasOps.register(r);
        com.vjstb.ledscheme.api.ops.MaskEditOps.register(r);
        com.vjstb.ledscheme.api.ops.SchemaReadOps.register(r);
        com.vjstb.ledscheme.api.ops.SchemaEditOps.register(r);
        com.vjstb.ledscheme.api.ops.SchemaLibraryOps.register(r);
        com.vjstb.ledscheme.api.ops.LibraryWriteOps.register(r);
        com.vjstb.ledscheme.api.ops.LibraryFileOps.register(r);
        com.vjstb.ledscheme.api.ops.SchemaPortOps.register(r);
        java.util.ServiceLoader.load(ApiExtension.class).forEach(extension -> extension.register(r));
        return r;
    }

    /** Keep every built-in/app extension, then add operations from physically installed packages. */
    public static ApiRegistry defaultRegistry(AppModel model) {
        ApiRegistry registry = defaultRegistry();
        com.vjstb.ledscheme.api.ops.AddonOps.register(registry,
                com.vjstb.ledscheme.addon.AddonManager.forModel(model).operations());
        return registry;
    }

    /**
     * Экземпляр приложения с окном: создаётся при запуске, сервер поднимается, если модуль включён и пользователь
     * включил API в настройках. Ошибка запуска (порт занят) не мешает приложению — видна в окне «Внешний API».
     */
    public static synchronized ExternalApi forGui(AppModel model) {
        if (gui == null) {
            gui = new ExternalApi(model, new ApiSettings(), false);
            gui.applySettings();
            Modules.addChangeListener(gui::applySettings);
        }
        return gui;
    }

    /** Экземпляр приложения с окном, если уже создан ({@code null} — нет). */
    public static synchronized ExternalApi gui() {
        return gui;
    }

    public ApiSettings settings() {
        return settings;
    }

    public ApiRuntime runtime() {
        return runtime;
    }

    public boolean isRunning() {
        return server.isRunning();
    }

    public int port() {
        return server.port();
    }

    /** Последняя ошибка запуска ({@code null} — не было). */
    public String lastError() {
        return lastError;
    }

    /** Привести сервер в соответствие с модулем и настройками: включить, выключить или перезапустить на новом порту. */
    public synchronized void applySettings() {
        boolean want = Modules.isEnabled(Modules.EXTERNAL_API) && settings.isEnabled();
        if (!want) {
            stop();
            return;
        }
        if (server.isRunning() && server.port() == settings.port()) {
            return;
        }
        stop();
        start(settings.port());
    }

    /** Поднять сервер на порту ({@code 0} — любой свободный). */
    public synchronized boolean start(int port) {
        try {
            server.start(port);
            lastError = null;
            if (!headless) {
                writeEndpointFile();
            }
            return true;
        } catch (IOException e) {
            lastError = "Не удалось открыть порт " + port + ": " + e.getMessage();
            return false;
        }
    }

    public synchronized void stop() {
        if (server.isRunning()) {
            server.stop();
            if (!headless) {
                endpointFile().delete();
            }
        }
    }

    /**
     * Opens a new browser-designer session and returns the page address with its secret in the fragment, or {@code null}
     * when the API is not running. The previous session ends.
     */
    public String openDesigner() {
        if (!server.isRunning()) return null;
        return "http://127.0.0.1:" + port() + "/designer/#t=" + server.designer().open();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port() + "/api/v1/";
    }

    // ---- endpoint.json ----

    public static File endpointFile() {
        return new File(new File(AppPaths.dataDir(), "api"), "endpoint.json");
    }

    private void writeEndpointFile() {
        try {
            ObjectNode n = ApiJson.MAPPER.createObjectNode();
            n.put("url", baseUrl());
            n.put("port", port());
            n.put("pid", ProcessHandle.current().pid());
            n.put("appVersion", AppInfo.VERSION);
            n.put("apiVersion", HttpApiServer.API_VERSION);
            File f = endpointFile();
            f.getParentFile().mkdirs();
            ApiJson.MAPPER.copy().enable(SerializationFeature.INDENT_OUTPUT).writeValue(f, n);
            f.deleteOnExit();
        } catch (IOException ignored) {
            // без файла API работает; не найдут только MCP-мост и проверка headless
        }
    }

    /** pid приложения с окном, у которого сейчас работает API ({@code -1} — нет живого). */
    public static long runningGuiPid() {
        File f = endpointFile();
        if (!f.isFile()) {
            return -1;
        }
        try {
            long pid = ApiJson.MAPPER.readTree(f).path("pid").asLong(-1);
            return pid > 0 && ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false) ? pid : -1;
        } catch (IOException e) {
            return -1;
        }
    }
}
