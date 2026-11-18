package com.vjstb.ledscheme.api;

import com.vjstb.ledscheme.service.AppModel;

/**
 * Что видит тело операции. Создаётся рантаймом на каждый вызов; все обращения к {@link #model()} уже идут в потоке
 * модели (EDT), поэтому синхронизация в операциях не нужна.
 */
public final class ApiContext {

    private final ApiRuntime runtime;
    private final ApiCaller caller;

    ApiContext(ApiRuntime runtime, ApiCaller caller) {
        this.runtime = runtime;
        this.caller = caller;
    }

    public AppModel model() {
        return runtime.model();
    }

    public ApiRuntime runtime() {
        return runtime;
    }

    public ApiCaller caller() {
        return caller;
    }
}
