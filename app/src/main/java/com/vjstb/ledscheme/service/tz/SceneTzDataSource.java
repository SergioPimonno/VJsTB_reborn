package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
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
        if (canvases.isEmpty()) return null;
        int side = Math.max(1, maxSide), gap = 24, cellH = Math.max(120, side / 3);
        double totalW = gap;
        List<Double> widths = new ArrayList<>();
        for (ContentCanvas c : canvases) {
            double width = Math.max(1.0, (double)Math.max(1,c.getWidthPx()) * cellH / Math.max(1,c.getHeightPx()));
            widths.add(width); totalW += width + gap;
        }
        double totalH = cellH + 2.0 * gap + 18;
        double fit = Math.min(1.0, side / Math.max(totalW,totalH));
        // Allocate the final image directly: a panoramic canvas used to allocate an enormous intermediate row.
        BufferedImage sheet = new BufferedImage(Math.max(1,(int)Math.round(totalW*fit)),
                Math.max(1,(int)Math.round(totalH*fit)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x20,0x22,0x26));g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
            g.setFont(g.getFont().deriveFont((float)Math.max(1,g.getFont().getSize2D()*fit)));
            double x=gap;
            for(int i=0;i<canvases.size();i++) {
                ContentCanvas c=canvases.get(i);
                int w=Math.max(1,(int)Math.round(widths.get(i)*fit)),h=Math.max(1,(int)Math.round(cellH*fit));
                BufferedImage thumb=MaskImage.canvas(c,scene,model,settings).thumbnail(w,h);
                g.drawImage(thumb,(int)Math.round(x*fit),(int)Math.round(gap*fit),null);
                g.setColor(Color.WHITE);g.drawString(c.getName()+"  "+c.getWidthPx()+"x"+c.getHeightPx(),
                        (float)(x*fit),(float)((gap+cellH+16)*fit));
                x+=widths.get(i)+gap;
            }
        } finally {g.dispose();}
        return sheet;
    }

    private final List<String> warnings = new ArrayList<>();

    @Override
    public BufferedImage preview3d(String cameraName, boolean content, double timeSec, int widthPx) {
        TzShotProvider p = TzShotProvider.Registry.current();
        if (p == null) {
            addWarning(UiText.get("sceneMediaUi", "briefPreview.disabled"));
            return null;
        }
        try {
            return p.render(cameraName, content, timeSec, widthPx, Math.max(1, widthPx * 9 / 16));
        } catch (RuntimeException e) {
            addWarning(UiText.get("sceneMediaUi", "briefPreview.failed", e.getMessage()));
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
