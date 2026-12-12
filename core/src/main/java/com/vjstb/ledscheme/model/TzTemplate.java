package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.TzBlock.Column;
import com.vjstb.ledscheme.model.TzBlock.Source;
import com.vjstb.ledscheme.model.TzBlock.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Шаблон технического задания на контент: упорядоченный список блоков {@link TzBlock} и переменные ({@code {fps}},
 * {@code {codec}}…), подставляемые в текст. Инженер пишет только требования («как структурировать и называть контент»);
 * списка эпизодов и файлов у него нет — они не часть шаблона. Базовый шаблон повторяет ТЗ «Экраны ХХС»
 * ({@link #defaultTemplate()}); библиотека шаблонов — серверная (команда), см. {@code TZ_GENERATOR.md}.
 */
public class TzTemplate {

    private String id = UUID.randomUUID().toString();
    private String name = UiText.get("sceneMedia", "briefTemplate.new");
    private String fontName = "Arial";
    private String accentColor = "1F4E79";
    private String logoPath;
    private boolean pageNumbers;
    public boolean isPageNumbers() { return pageNumbers; }
    public void setPageNumbers(boolean value) { pageNumbers = value; }
    private TzLayout logoLayout;
    /** Insertion point among ordinary blocks; old templates retain the logo at the beginning. */
    private int logoIndex;
    public int getLogoIndex() { return Math.max(0, Math.min(blocks.size(), logoIndex)); }
    public void setLogoIndex(int value) { logoIndex = Math.max(0, value); }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean hasLogo() { return logoPath != null && !logoPath.isBlank(); }

    /** Move in the complete visible document order, including the legacy template logo. */
    public boolean moveSection(String id, int delta) {
        List<String> order = new ArrayList<>();
        for (TzBlock b : blocks) order.add(b.getId());
        if (hasLogo()) order.add(getLogoIndex(), "logo");
        int from = order.indexOf(id), to = from + delta;
        if (from < 0 || to < 0 || to >= order.size()) return false;
        java.util.Collections.swap(order, from, to);
        if (hasLogo()) logoIndex = order.indexOf("logo");
        Map<String, TzBlock> byId = new LinkedHashMap<>();
        for (TzBlock b : blocks) byId.put(b.getId(), b);
        blocks.clear();
        for (String key : order) if (byId.containsKey(key)) blocks.add(byId.get(key));
        return true;
    }

    public TzLayout getLogoLayout() {
        if (logoLayout == null) { logoLayout = new TzLayout(); logoLayout.setWidthPercent(25); }
        return logoLayout;
    }
    public void setLogoLayout(TzLayout value) { logoLayout = value; }

    /** Rendering and undo snapshots preserve selection identities; copying a template still creates new IDs. */
    public TzTemplate snapshot() {
        TzTemplate c = copy(); c.setId(id);
        for (int i = 0; i < blocks.size(); i++) c.blocks.get(i).setId(blocks.get(i).getId());
        return c;
    }
    private List<TzBlock> blocks = new ArrayList<>();
    private Map<String, String> variables = new LinkedHashMap<>();

    public TzTemplate() {
    }

    public TzTemplate copy() {
        TzTemplate c = new TzTemplate();
        c.name = name;
        c.fontName = fontName;
        c.accentColor = accentColor;
        c.logoPath = logoPath;
        c.pageNumbers = pageNumbers;
        c.logoLayout = getLogoLayout().copy();
        c.logoIndex = logoIndex;
        for (TzBlock b : blocks) {
            c.blocks.add(b.copy());
        }
        c.variables = new LinkedHashMap<>(variables);
        return c;
    }

    @Override
    public String toString() {
        return name;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null || name.isBlank() ? UiText.get("sceneMedia", "briefTemplate.unnamed") : name.trim();
    }

    public String getFontName() {
        return fontName;
    }

    public void setFontName(String fontName) {
        this.fontName = fontName == null || fontName.isBlank() ? "Arial" : fontName;
    }

    public String getAccentColor() {
        return accentColor;
    }

    public void setAccentColor(String accentColor) {
        this.accentColor = accentColor != null && accentColor.matches("(?i)[0-9a-f]{6}") ? accentColor : "1F4E79";
    }

    public String getLogoPath() {
        return logoPath;
    }

    public void setLogoPath(String logoPath) {
        this.logoPath = logoPath;
    }

    public List<TzBlock> getBlocks() {
        return blocks;
    }

    public void setBlocks(List<TzBlock> blocks) {
        this.blocks = blocks == null ? new ArrayList<>() : new ArrayList<>(blocks);
    }

    public Map<String, String> getVariables() {
        return variables;
    }

    public void setVariables(Map<String, String> variables) {
        this.variables = variables == null ? new LinkedHashMap<>() : new LinkedHashMap<>(variables);
    }

    // ---- базовый шаблон по образцу «ТЗ контент Экраны ХХС» ----

    private static TzBlock heading(String title, int level) {
        TzBlock b = new TzBlock(Type.HEADING);
        b.setTitle(title);
        b.setLevel(level);
        return b;
    }

    private static TzBlock table(String title, Source source) {
        TzBlock b = new TzBlock(Type.TABLE);
        b.setTitle(title);
        b.setSource(source);
        b.setColumns(List.of(Column.NUMBER, Column.NAME, Column.SURFACE_NAME, Column.RESOLUTION));
        return b;
    }

    private static TzBlock maskImages(String title, Source source) {
        TzBlock b = new TzBlock(Type.IMAGE);
        b.setImage(TzBlock.Image.MASK);
        b.setSource(source);
        b.setTitle(title);
        b.setImageWidthPercent(60);
        return b;
    }

    private static TzBlock text(String text, boolean bullets) {
        TzBlock b = new TzBlock(Type.TEXT);
        b.setText(text);
        b.setBullets(bullets);
        return b;
    }

    /** Базовый шаблон: структура и тексты ТЗ ХХС; всё, что у заказчиков отличается, вынесено в переменные. */
    public static TzTemplate defaultTemplate() {
        TzTemplate t = new TzTemplate();
        t.setName(UiText.get("sceneMedia", "briefTemplate.sample"));
        t.variables.put("codec", UiText.get("sceneMedia", "briefTemplate.codec"));
        t.variables.put("container", "QT .mov, normal quality, {fps} fps, square pixel (1,0), progressive scan");
        t.variables.put("fps", "25");
        t.variables.put("still", ".png; .jpeg, RGB, 72 dpi");
        t.variables.put("audio", UiText.get("sceneMedia", "briefTemplate.audio"));
        t.variables.put("deadlineFinal", UiText.get("sceneMedia", "briefTemplate.finalDeadline"));
        t.variables.put("deadlineFixes", UiText.get("sceneMedia", "briefTemplate.revisionDeadline"));

        TzBlock title = heading(UiText.get("sceneMedia", "briefTemplate.title"), 1);
        t.blocks.add(title);

        // превью 3D-сцены в начале (маски на экранах; режим и ракурс меняются в блоке)
        TzBlock shot = new TzBlock(Type.IMAGE);
        shot.setImage(TzBlock.Image.PREVIEW_3D);
        shot.setPreviewContent(false);
        shot.setTitle(UiText.get("sceneMedia", "briefTemplate.scene"));
        t.blocks.add(shot);

        t.blocks.add(heading(UiText.get("sceneMedia", "briefTemplate.surfaces"), 2));
        t.blocks.add(table(UiText.get("sceneMedia", "briefTemplate.screens"), Source.SCREENS));
        t.blocks.add(table(UiText.get("sceneMedia", "briefTemplate.canvases"), Source.CANVASES));
        t.blocks.add(table(UiText.get("sceneMedia", "briefTemplate.projection"), Source.SURFACES));
        t.blocks.add(text(UiText.get("sceneMedia", "briefTemplate.maskLocation"), false));

        // подписанные картинки каждого объекта; любой блок можно отключить («Включён в документ»)
        t.blocks.add(maskImages(UiText.get("sceneMedia", "briefTemplate.screenMask"), Source.SCREENS));
        t.blocks.add(maskImages(UiText.get("sceneMedia", "briefTemplate.canvas"), Source.CANVASES));
        t.blocks.add(maskImages(UiText.get("sceneMedia", "briefTemplate.surface"), Source.SURFACES));
        TzBlock plan = new TzBlock(Type.IMAGE);
        plan.setImage(TzBlock.Image.CANVAS_PLAN);
        plan.setTitle(UiText.get("sceneMedia", "briefTemplate.canvasPlan"));
        plan.setEnabled(false);
        t.blocks.add(plan);

        TzBlock spec = new TzBlock(Type.KEY_VALUE);
        spec.setTitle(UiText.get("sceneMedia", "briefTemplate.media"));
        spec.setText(UiText.get("sceneMedia", "briefTemplate.mediaSpecs"));
        t.blocks.add(spec);
        t.blocks.add(text(UiText.get("sceneMedia", "briefTemplate.contrast"), false));

        t.blocks.add(heading(UiText.get("sceneMedia", "briefTemplate.requirements"), 2));
        t.blocks.add(text(UiText.get("sceneMedia", "briefTemplate.delivery"), true));

        TzBlock naming = new TzBlock(Type.FILE_NAMING);
        naming.setTitle(UiText.get("sceneMedia", "briefTemplate.naming"));
        naming.setText("###_Name_Surface_V###.mov");
        naming.setNotes(new ArrayList<>(List.of(
                UiText.get("sceneMedia", "briefTemplate.numberRule"),
                UiText.get("sceneMedia", "briefTemplate.nameRule"),
                UiText.get("sceneMedia", "briefTemplate.surfaceRule"),
                UiText.get("sceneMedia", "briefTemplate.versionRule"))));
        t.blocks.add(naming);
        return t;
    }
}
