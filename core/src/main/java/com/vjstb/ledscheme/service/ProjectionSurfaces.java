package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenMountType;
import java.util.UUID;

/**
 * Операции с проекционными плоскостями сцены ({@link ProjectionSurface}) и адаптер «поверхность → экран из одной
 * ячейки» для кода масок, канвасов, экспортов и 3D, который работает с {@link Screen} и {@link CabinetType}.
 * Адаптер временный: экран и тип нигде не сохраняются и в библиотеку не попадают; id экрана равен id поверхности, поэтому
 * размещения на канвасах ({@code CanvasPlacement.screenId}) ссылаются на поверхность так же, как на экран.
 */
public final class ProjectionSurfaces {

    /** Префикс id служебного типа кабинета адаптера (такого типа в рабочей области нет). */
    public static final String TYPE_ID_PREFIX = "surface:";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ProjectionSurfaces() {
    }

    public static boolean isSurfaceTypeId(String typeId) {
        return typeId != null && typeId.startsWith(TYPE_ID_PREFIX);
    }

    /** Служебный «кабинет» размером с поверхность: из него маска берёт и физический размер, и разрешение. */
    public static CabinetType asType(ProjectionSurface s) {
        CabinetType t = new CabinetType();
        t.setId(TYPE_ID_PREFIX + s.getId());
        t.setName(s.getName());
        t.setWidthMm(Math.max(1, s.getWidthMm()));
        t.setHeightMm(Math.max(1, s.getHeightMm()));
        t.setDepthMm(Math.max(1, s.getDepthMm()));
        t.setResolutionWidth(Math.max(1, s.getResolutionWidth()));
        t.setResolutionHeight(Math.max(1, s.getResolutionHeight()));
        return t;
    }

    /** Экран из одной ячейки на месте поверхности; цвета и параметры маски — поверхности. */
    public static Screen asScreen(ProjectionSurface s) {
        Screen scr = new Screen();
        scr.setId(s.getId());
        scr.setName(s.getName());
        scr.setCabinetTypeId(TYPE_ID_PREFIX + s.getId());
        scr.setRows(1);
        scr.setCols(1);
        ScreenLogic.buildGrid(scr);
        scr.setPosXMm(s.getPosXMm());
        scr.setPosYMm(s.getPosYMm());
        scr.setBackground(s.getBackground());
        scr.setMaskColorA(s.getMaskColorA());
        scr.setMaskColorB(s.getMaskColorB());
        scr.setMaskMesh(s.isMaskMesh());
        scr.setMaskHeightMultiplier(s.getMaskHeightMultiplier());
        scr.setTagColor(s.getTagColor());
        scr.setMountType(ScreenMountType.RIGGED);
        return scr;
    }

    public static ProjectionSurface byId(Scene scene, String id) {
        if (scene == null || id == null) {
            return null;
        }
        for (ProjectionSurface s : scene.getProjectionSurfaces()) {
            if (id.equals(s.getId())) {
                return s;
            }
        }
        return null;
    }

    // ---- список поверхностей сцены ----

    /** Новая поверхность 1 м × 1 м правее остальных на плане; пустое название — «Поверхность N». */
    public static ProjectionSurface create(Scene scene, String name, double nextX) {
        ProjectionSurface s = new ProjectionSurface(
                uniqueName(scene, name, "Поверхность " + (scene.getProjectionSurfaces().size() + 1), null));
        s.setPosXMm(nextX);
        scene.getProjectionSurfaces().add(s);
        return s;
    }

    public static void rename(Scene scene, ProjectionSurface s, String name) {
        String t = name == null ? "" : name.trim();
        if (!t.isEmpty() && !t.equals(s.getName())) {
            s.setName(uniqueName(scene, t, t, s));
        }
    }

    public static ProjectionSurface duplicate(Scene scene, ProjectionSurface source) {
        try {
            ProjectionSurface copy = MAPPER.readValue(MAPPER.writeValueAsString(source), ProjectionSurface.class);
            copy.setId(UUID.randomUUID().toString());
            copy.setName(uniqueName(scene, source.getName() + " (копия)", source.getName() + " (копия)", null));
            copy.setPosXMm(source.getPosXMm() + source.getWidthMm() + 200);
            int at = Math.max(0, scene.getProjectionSurfaces().indexOf(source)) + 1;
            scene.getProjectionSurfaces().add(Math.min(at, scene.getProjectionSurfaces().size()), copy);
            return copy;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(modelMessage("surface.copyFailed"), e);
        }
    }

    /** X (мм) для новой поверхности — правее самой правой поверхности сцены. */
    public static double nextFreeX(Scene scene) {
        double right = 0;
        for (ProjectionSurface s : scene.getProjectionSurfaces()) {
            right = Math.max(right, s.getPosXMm() + s.getWidthMm() + 200);
        }
        return right;
    }

    private static String uniqueName(Scene scene, String requested, String fallback, ProjectionSurface except) {
        String base = requested == null || requested.isBlank() ? fallback : requested.trim();
        String name = base;
        int n = 2;
        while (taken(scene, name, except)) {
            name = base + " " + n++;
        }
        return name;
    }

    private static boolean taken(Scene scene, String name, ProjectionSurface except) {
        for (ProjectionSurface s : scene.getProjectionSurfaces()) {
            if (s != except && name.equalsIgnoreCase(s.getName())) {
                return true;
            }
        }
        for (Screen s : scene.getScreens()) {
            if (name.equalsIgnoreCase(s.getName())) {
                return true;
            }
        }
        return false;
    }
}
