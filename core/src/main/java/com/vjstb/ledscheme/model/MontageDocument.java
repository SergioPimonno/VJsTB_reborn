package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Editable installation document stored with its scene. Geometry is in millimetres;
 * font size is in points. Images are embedded so moving a project does not break the document. */
public class MontageDocument {
    public List<Page> pages = new ArrayList<>();
    public Paper defaultPaper = Paper.A3;
    public boolean defaultLandscape = true;
    /** Null in older projects, where a title block could be added to just one sheet. */
    public Boolean stampEnabled;

    public boolean stampsVisible() {
        return stampEnabled != null ? stampEnabled : pages.stream().anyMatch(p -> p.stamp() != null);
    }

    private Block stampExample(String sceneName) {
        for (Page p : pages) {
            Block stamp = p.stamp();
            if (stamp != null) return stamp;
            if (!p.hiddenStamps.isEmpty()) return p.hiddenStamps.getFirst();
        }
        Block example = new Block();
        example.kind = Kind.STAMP;
        example.text = "Проект=" + sceneName + "\nОбозначение=\nОрганизация=\nРазработал=\nПроверил=\nДата=";
        example.width = 185; example.height = 45; example.fontSize = 9;
        return example;
    }

    /** Work on the editor/export copy. Never discard an existing sheet's fields or placement. */
    public void showStamps(boolean enabled, String sceneName) {
        stampEnabled = enabled;
        Block example = enabled ? stampExample(sceneName) : null;
        for (Page page : pages) page.showStamp(example);
    }

    /** Defaults affect new sheets only; existing pages retain their individual format. */
    public Page newPage() { return newPage(""); }
    public Page newPage(String sceneName) {
        Page p = new Page(); p.paper = defaultPaper; p.landscape = defaultLandscape;
        if (stampsVisible()) p.showStamp(stampExample(sceneName));
        return p;
    }

    public enum Paper { A3, A4 }
    public enum Kind { TEXT, NOTE, IMAGE, OVERVIEW, SIGNAL, POWER, SCHEMA, ARROW, FRAME, STAMP,
        SCENE_PREVIEW, SCREEN_PREVIEW, PRERIG, JOINT_ANGLES, STRUCTURE_PREVIEW }

    public static class Margins {
        public double left = 10, right = 10, top = 24, bottom = 12;
        public boolean header = true, footer = true;
        public double contentTop() { return header ? Math.max(top, 16) : top; }
        public double contentBottom() { return footer ? Math.max(bottom, 8) : bottom; }
        public boolean fits(double width, double height) {
            return left >= 0 && right >= 0 && top >= 0 && bottom >= 0 &&
                    left + right <= width - 5 && contentTop() + contentBottom() <= height - 5;
        }
        public Margins copy() {
            Margins m = new Margins();
            m.left = left; m.right = right; m.top = top; m.bottom = bottom;
            m.header = header; m.footer = footer;
            return m;
        }
    }

    public static class Page {
        public String id = UUID.randomUUID().toString();
        public String title = "";
        public Paper paper = Paper.A3;
        public boolean landscape = true;
        public Margins margins = new Margins();
        public List<Block> blocks = new ArrayList<>();
        /** Also keep extra copies from old projects, with the topmost one taking precedence. */
        public List<Block> hiddenStamps = new ArrayList<>();
        public Block stamp() {
            for (int i = blocks.size() - 1; i >= 0; i--)
                if (blocks.get(i).kind == Kind.STAMP) return blocks.get(i);
            return null;
        }
        private void showStamp(Block example) {
            Block active = example == null ? null : stamp();
            boolean change = (stamp() == null) != (example == null);
            List<Block> fitted = change ? fittedImages() : List.of();
            for (int i = 0; i < blocks.size();) {
                Block b = blocks.get(i);
                if (b.kind == Kind.STAMP && b != active) hiddenStamps.addFirst(blocks.remove(i));
                else i++;
            }
            if (example != null && active == null) {
                if (!hiddenStamps.isEmpty()) blocks.add(hiddenStamps.removeFirst());
                else {
                    Block b = example.copy();
                    b.id = UUID.randomUUID().toString();
                    b.placeAtBottomRight(this);
                    blocks.add(b);
                }
            }
            fitted.forEach(this::fitImage);
        }
        private double imageBottom() {
            Block stamp = stamp();
            double bottom = heightMm() - margins.contentBottom();
            return stamp != null && stamp.y >= heightMm() / 2 && stamp.y >= margins.contentTop() + 8
                    ? Math.min(bottom, stamp.y - 3) : bottom;
        }
        public void fitImage(Block b) {
            b.x = margins.left; b.y = margins.contentTop();
            b.width = widthMm() - margins.left - margins.right;
            b.height = imageBottom() - b.y;
        }
        /** Reflow full-page sources only, including the 26/16 and 25/15 mm insets of old sheets. */
        private List<Block> fittedImages() {
            double bottom = imageBottom();
            return blocks.stream().filter(Block::image).filter(b ->
                    Math.abs(b.x - margins.left) < .01 && Math.abs(b.x + b.width + margins.right - widthMm()) < .01 &&
                    ((Math.abs(b.y - margins.contentTop()) < .01 && Math.abs(b.y + b.height - bottom) < .01)
                    || (b.y == 26 && b.y + b.height == heightMm() - 16)
                    || (b.y == 25 && b.y + b.height == heightMm() - 15))).toList();
        }
        public void applyMargins(Margins next) {
            if (!next.fits(widthMm(), heightMm())) throw new IllegalArgumentException("Invalid sheet margins");
            List<Block> fitted = fittedImages();
            margins = next.copy();
            for (Block b : blocks) if (b.kind != Kind.STAMP) b.constrain(this);
            fitted.forEach(this::fitImage);
        }
        public double widthMm() { return landscape ? longSide() : shortSide(); }
        public double heightMm() { return landscape ? shortSide() : longSide(); }
        private double longSide() { return paper == Paper.A4 ? 297 : 420; }
        private double shortSide() { return paper == Paper.A4 ? 210 : 297; }
        public Page copy() {
            Page p = new Page(); p.id = id; p.title = title; p.paper = paper; p.landscape = landscape;
            p.margins = margins.copy();
            for (Block b : blocks) p.blocks.add(b.copy());
            for (Block b : hiddenStamps) p.hiddenStamps.add(b.copy());
            return p;
        }
        /** Scale the composition with its type, but retain the title block's physical size and
         * nearest-edge margins: an engineering stamp must remain legible when A3 becomes A4. */
        public void resize(Paper nextPaper, boolean nextLandscape) {
            double oldW = widthMm(), oldH = heightMm();
            if (paper == nextPaper && landscape == nextLandscape) return;
            List<Block> fitted = fittedImages();
            paper = nextPaper; landscape = nextLandscape;
            double horizontal = margins.left + margins.right, vertical = margins.contentTop() + margins.contentBottom();
            double scale = Math.min((widthMm() - horizontal) / (oldW - horizontal), (heightMm() - vertical) / (oldH - vertical));
            List<Block> all = new ArrayList<>(blocks);
            all.addAll(hiddenStamps);
            for (Block b : all) {
                if (b.kind == Kind.STAMP) {
                    if (b.x + b.width / 2 > oldW / 2) b.x += widthMm() - oldW;
                    if (b.y + b.height / 2 > oldH / 2) b.y += heightMm() - oldH;
                    b.constrain(this);
                    continue;
                }
                b.x = margins.left + (b.x - margins.left) * scale;
                b.y = margins.contentTop() + (b.y - margins.contentTop()) * scale;
                b.width *= scale; b.height *= scale;
                b.fontSize *= scale;
                if (b.captionX != null) b.captionX *= scale;
                if (b.captionY != null) b.captionY *= scale;
                b.constrain(this);
            }
            fitted.forEach(this::fitImage);
        }
    }

    public static class Block {
        public String id = UUID.randomUUID().toString();
        public Kind kind = Kind.TEXT;
        public String text = "";
        public String screenId;
        public String sheetId;
        /** Stored 3D layout; never silently replaced by the current/first layout on refresh. */
        public String stageVizLayoutId;
        /** Explicit reference; null never means the first/current assembly. */
        public String freeStructureAssemblyId;
        /** Opt-in: old scene previews retain their original contents. */
        public boolean includeFrameStructure;
        public boolean showLegend = true, showWiring = true, printSchema;
        public boolean image() {
            return switch (kind) { case STAMP, TEXT, NOTE, FRAME, ARROW -> false; default -> true; };
        }
        public String imageData;
        public double x = 15, y = 30, width = 100, height = 35;
        public double fontSize = 12;
        public String color = "#172b4d";
        public boolean bold;
        public boolean reverse;
        public boolean rising;
        /** Caption offset from the image block in mm. Null preserves the original automatic position. */
        public Double captionX, captionY;
        public Block copy() {
            Block b = new Block(); b.id = id; b.kind = kind; b.text = text; b.screenId = screenId;
            b.freeStructureAssemblyId = freeStructureAssemblyId; b.includeFrameStructure = includeFrameStructure;
            b.showLegend = showLegend; b.showWiring = showWiring; b.printSchema = printSchema;
            b.sheetId = sheetId; b.stageVizLayoutId = stageVizLayoutId; b.imageData = imageData; b.x = x; b.y = y; b.width = width;
            b.height = height; b.fontSize = fontSize; b.color = color; b.bold = bold;
            b.reverse = reverse; b.rising = rising; b.captionX = captionX; b.captionY = captionY; return b;
        }
        public void constrain(Page p) {
            // A title block belongs to the sheet, not to the content area's header/footer margins.
            double left = kind == Kind.STAMP ? 0 : p.margins.left, top = kind == Kind.STAMP ? 0 : p.margins.contentTop();
            double right = kind == Kind.STAMP ? 0 : p.margins.right, bottom = kind == Kind.STAMP ? 0 : p.margins.contentBottom();
            width = finite(width, 5, p.widthMm() - left - right); height = finite(height, 5, p.heightMm() - top - bottom);
            x = finite(x, left, p.widthMm() - width - right); y = finite(y, top, p.heightMm() - height - bottom);
            fontSize = finite(fontSize, 6, 96);
        }
        /** Default engineering placement; users may subsequently move the table across the margins. */
        public void placeAtBottomRight(Page p) {
            constrain(p); x = Math.max(0, p.widthMm() - 5 - width); y = Math.max(0, p.heightMm() - 5 - height);
        }
        private static double finite(double n, double lo, double hi) {
            return Double.isFinite(n) ? Math.max(lo, Math.min(hi, n)) : lo;
        }
    }

    public MontageDocument copy() {
        MontageDocument d = new MontageDocument();
        d.defaultPaper = defaultPaper; d.defaultLandscape = defaultLandscape;
        d.stampEnabled = stampEnabled;
        for (Page p : pages) d.pages.add(p.copy());
        return d;
    }

    public static MontageDocument fromScene(Scene scene) {
        MontageDocument d = new MontageDocument();
        d.addSourcePage(scene.getName() + " — монтаж", Kind.OVERVIEW, null, null);
        for (Screen s : scene.getScreens()) {
            d.addSourcePage(s.getName() + " — питание", Kind.POWER, s.getId(), null);
            d.addSourcePage(s.getName() + " — сигнал", Kind.SIGNAL, s.getId(), null);
        }
        for (SchemaSheet s : scene.getSchemaSheets()) {
            if (scene.getSchemaNodes().stream().anyMatch(n -> s.getId().equals(n.getSheetId())))
                d.addSourcePage(s.getName(), Kind.SCHEMA, null, s.getId());
        }
        return d;
    }

    private void addSourcePage(String title, Kind kind, String screenId, String sheetId) {
        Page p = new Page(); p.title = title;
        Block b = new Block(); b.kind = kind; b.screenId = screenId; b.sheetId = sheetId;
        b.x = 10; b.y = 26; b.width = 400; b.height = 255;
        p.blocks.add(b); pages.add(p);
    }
}
