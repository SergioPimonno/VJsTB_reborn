package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.model.TzBlock;

import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.MaskGeometry;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.MaskImage;
import com.vjstb.ledscheme.ui.PixelGridRenderer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Данные ТЗ из текущей сцены приложения: экраны (разрешение маски по {@link MaskGeometry}), проекционные плоскости и
 * канвасы; картинки — те же маски, что в экспорте («Генерация масок»), уменьшенные для документа.
 */
public final class SceneTzDataSource implements TzDataSource {

    private final AppModel model;
    private final Scene scene;
    private final SettingsManager settings;

    public SceneTzDataSource(AppModel model, Scene scene, SettingsManager settings) {
        this.model = model;
        this.scene = scene;
        this.settings = settings;
    }

    @Override
    public List<Item> items(TzBlock.Source source) {
        List<Item> out = new ArrayList<>();
        switch (source) {
            case SCREENS -> {
                for (Screen s : scene.getScreens()) {
                    MaskGeometry g = MaskGeometry.of(s, model.typeOf(s), model.getWorkspace());
                    out.add(new Item(s.getId(), s.getName(), s.getName(), g.width(), g.height(), s.getNotes()));
                }
            }
            case SURFACES -> {
                for (ProjectionSurface p : scene.getProjectionSurfaces()) {
                    out.add(new Item(p.getId(), p.getName(), p.getName(), p.getResolutionWidth(),
                            p.getResolutionHeight(), p.getNotes()));
                }
            }
            case CANVASES -> {
                for (ContentCanvas c : scene.getCanvases()) {
                    out.add(new Item(c.getId(), c.getName(), c.getName(), c.getWidthPx(), c.getHeightPx(), null));
                }
            }
        }
        return out;
    }

    @Override
    public BufferedImage mask(TzBlock.Source source, Item item, int maxSide) {
        MaskImage img = null;
        switch (source) {
            case SCREENS, SURFACES -> {
                Screen s = model.screenOrSurfaceById(scene, item.id());
                if (s != null) {
                    img = MaskImage.screen(s, model.typeOf(s), model.getWorkspace(),
                            PixelGridRenderer.GridRenderOptions.defaultForScreen(s));
                }
            }
            case CANVASES -> {
                for (ContentCanvas c : scene.getCanvases()) {
                    if (c.getId().equals(item.id())) {
                        img = MaskImage.canvas(c, scene, model, settings);
                    }
                }
            }
        }
        return img == null ? null : img.thumbnail(maxSide, maxSide);
    }

    @Override
    public BufferedImage canvasPlan(int maxSide) {
        List<ContentCanvas> canvases = scene.getCanvases();
        if (canvases.isEmpty()) {
            return null;
        }
        int gap = 24;
        int cellH = Math.max(120, maxSide / 3);
        List<BufferedImage> thumbs = new ArrayList<>();
        int totalW = gap;
        for (ContentCanvas c : canvases) {
            int h = Math.max(1, c.getHeightPx());
            int w = Math.max(1, c.getWidthPx());
            double k = (double) cellH / h;
            BufferedImage t = MaskImage.canvas(c, scene, model, settings).thumbnail((int) Math.max(1, w * k), cellH);
            thumbs.add(t);
            totalW += t.getWidth() + gap;
        }
        double fit = Math.min(1.0, (double) maxSide / totalW);
        BufferedImage sheet = new BufferedImage(totalW, cellH + 2 * gap + 18, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x20, 0x22, 0x26));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        int x = gap;
        for (int i = 0; i < thumbs.size(); i++) {
            BufferedImage t = thumbs.get(i);
            g.drawImage(t, x, gap, null);
            g.setColor(Color.WHITE);
            g.drawString(canvases.get(i).getName() + "  " + canvases.get(i).getWidthPx() + "x"
                    + canvases.get(i).getHeightPx(), x, gap + cellH + 16);
            x += t.getWidth() + gap;
        }
        g.dispose();
        if (fit >= 1.0) {
            return sheet;
        }
        BufferedImage scaled = new BufferedImage((int) (sheet.getWidth() * fit), (int) (sheet.getHeight() * fit),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = scaled.createGraphics();
        sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        sg.drawImage(sheet, 0, 0, scaled.getWidth(), scaled.getHeight(), null);
        sg.dispose();
        return scaled;
    }

    private final List<String> warnings = new ArrayList<>();

    @Override
    public BufferedImage preview3d(String cameraName, boolean content, double timeSec, int widthPx) {
        TzShotProvider p = TzShotProvider.Registry.current();
        if (p == null) {
            addWarning("Превью 3D-сцены недоступно: модуль «3D-сцена и маппинг» выключен.");
            return null;
        }
        try {
            return p.render(cameraName, content, timeSec, widthPx, Math.max(1, widthPx * 9 / 16));
        } catch (RuntimeException e) {
            addWarning("Превью 3D-сцены не построено: " + e.getMessage());
            return null;
        }
    }

    private void addWarning(String w) {
        if (!warnings.contains(w)) {
            warnings.add(w);
        }
    }

    @Override
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    @Override
    public Map<String, String> builtinVariables() {
        Map<String, String> v = new LinkedHashMap<>();
        var project = model.getCurrentProject();
        v.put("project", project != null ? project.getName() : "");
        v.put("scene", scene.getName());
        v.put("date", LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")));
        return v;
    }
}
