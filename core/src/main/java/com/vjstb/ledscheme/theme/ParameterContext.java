package com.vjstb.ledscheme.theme;

import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.SceneStats;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The object a value is read from. An instrument either follows the shared selection (the application has one
 * current scene/screen for every panel) or is pinned to a scene/screen by id, which is how two desks can show
 * two different screens. Calculations are cached per refresh in {@link Cache}.
 */
public final class ParameterContext {
    /** One refresh's worth of calculations, shared by all instruments. */
    public static final class Cache {
        private final Map<Scene, SceneStats> scenes = new IdentityHashMap<>();
        private final Map<Screen, ScreenStats> screens = new IdentityHashMap<>();
    }

    private final AppModel model;
    private final SettingsManager settings;
    private final Scene scene;
    private final Screen screen;
    private final boolean missing;
    private final Cache cache;

    private ParameterContext(AppModel model, SettingsManager settings, Scene scene, Screen screen, boolean missing, Cache cache) {
        this.model = model; this.settings = settings; this.scene = scene; this.screen = screen;
        this.missing = missing; this.cache = cache;
    }

    public static ParameterContext of(AppModel model, SettingsManager settings, String context, Cache cache) {
        if (context == null || context.equals(VisualTheme.Instrument.SELECTION))
            return new ParameterContext(model, settings, model.getCurrentScene(), model.getCurrentScreen(), false, cache);
        String id = context.substring(context.indexOf(':') + 1);
        boolean screenPin = context.startsWith("screen:");
        for (var project : model.getWorkspace().getProjects())
            for (var scene : project.getScenes()) {
                if (!screenPin && scene.getId().equals(id)) return new ParameterContext(model, settings, scene, null, false, cache);
                if (screenPin) for (Screen s : scene.getScreens())
                    if (s.getId().equals(id)) return new ParameterContext(model, settings, scene, s, false, cache);
            }
        return new ParameterContext(model, settings, null, null, true, cache);
    }

    public AppModel model() { return model; }
    public SettingsManager settings() { return settings; }
    public Scene scene() { return scene; }
    public Screen screen() { return screen; }
    /** A pinned object was deleted. */
    public boolean missing() { return missing; }

    public SceneStats sceneStats() {
        return cache.scenes.computeIfAbsent(scene, s -> ScreenLogic.sceneStats(s, model.getWorkspace()));
    }

    public ScreenStats screenStats() {
        return cache.screens.computeIfAbsent(screen, s -> ScreenLogic.stats(s, model.typeOf(s), model.getWorkspace()));
    }

    /** Name of the followed object for the instrument's caption; empty when none. */
    public String objectName(ThemeParameter.Scope scope) {
        Object o = scope == ThemeParameter.Scope.SCENE ? scene : scope == ThemeParameter.Scope.SCREEN ? screen : null;
        String name = o instanceof Scene s ? s.getName() : o instanceof Screen s ? s.getName() : null;
        return name == null ? "" : name;
    }
}
