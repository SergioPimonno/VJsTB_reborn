package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.model.TzBlock;
import com.vjstb.ledscheme.model.TzTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.tz.TzDataSource.Item;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

/**
 * Генератор ТЗ на контент: шаблон по образцу «ТЗ контент Экраны ХХС» должен давать те же разделы и таблицы, переменные
 * подставляться (в т.ч. вложенные), пустые таблицы не выводиться, а .docx — открываться и содержать таблицы и картинки.
 * Данные сцены подставлены заготовкой, без AppModel.
 */
class TzGeneratorTest {

    /** Сцена ХХС: 3 экрана, 2 канваса, 4 проекционные плоскости. */
    private static final TzDataSource DATA = new TzDataSource() {
        @Override
        public List<Item> items(TzBlock.Source source) {
            return switch (source) {
                case SCREENS -> List.of(new Item("1", "scr_left", "scr_left", 768, 1920, null),
                        new Item("2", "scr_center", "scr_center", 8064, 2496, null),
                        new Item("3", "scr_right", "scr_right", 768, 1920, null));
                case CANVASES -> List.of(new Item("c1", "Left+right", "scr_left-right", 1536, 1920, null),
                        new Item("c2", "center", "scr_center", 8064, 2496, null));
                case SURFACES -> List.of(new Item("p1", "left", "left", 960, 1920, null),
                        new Item("p2", "roof", "roof", 4000, 4000, null));
            };
        }

        @Override
        public BufferedImage mask(TzBlock.Source source, Item item, int maxSide) {
            return new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        }

        @Override
        public BufferedImage canvasPlan(int maxSide) {
            return new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        }

        @Override
        public Map<String, String> builtinVariables() {
            return Map.of("project", "ХХС", "scene", "Сцена 1", "date", "13.11.2026");
        }
    };

    @Test
    void variablesAreSubstitutedIncludingNestedOnesAndUnknownStay() {
        Map<String, String> v = Map.of("fps", "25", "container", "mov, {fps} fps");
        assertEquals("mov, 25 fps; {unknown}", TzDocumentBuilder.substitute("{container}; {unknown}", v));
    }

    @Test
    void defaultTemplateFollowsTheKhsSampleStructure() {
        TzDocument doc = TzDocumentBuilder.build(TzTemplate.defaultTemplate(), DATA);
        List<String> tables = doc.elements().stream().filter(e -> e instanceof TzDocument.Table)
                .map(e -> ((TzDocument.Table) e).caption()).toList();
        assertEquals(List.of("Экраны", "Канвасы", "Проекция"), tables);
        TzDocument.Table screens = (TzDocument.Table) doc.elements().stream()
                .filter(e -> e instanceof TzDocument.Table).findFirst().orElseThrow();
        assertEquals(List.of("№", "Название", "Surface name", "Разрешение(px)"), screens.header());
        assertEquals(List.of("2", "scr_center", "scr_center", "8064x2496"), screens.rows().get(1));
        TzDocument.KeyValue spec = (TzDocument.KeyValue) doc.elements().stream()
                .filter(e -> e instanceof TzDocument.KeyValue).findFirst().orElseThrow();
        assertTrue(spec.rows().stream().anyMatch(r -> r[0].equals("Контейнер") && r[1].contains("25 fps")),
                "переменная fps подставлена во вложенную container");
        List<String> captions = doc.elements().stream().filter(e -> e instanceof TzDocument.Picture)
                .map(e -> ((TzDocument.Picture) e).caption()).toList();
        assertEquals(7, captions.size(), "подписанные маски экранов, канвасов и плоскостей");
        assertEquals("Маска экрана: scr_center — 8064x2496", captions.get(1));
        assertTrue(captions.contains("Канвас: Left+right — 1536x1920"));
        assertTrue(doc.elements().stream().anyMatch(e -> e instanceof TzDocument.Bullets b
                && b.items().stream().anyMatch(s -> s.contains("24 часа"))), "сроки из переменных");
    }

    @Test
    void emptyTablesAndDisabledBlocksAreSkipped() {
        TzDataSource noSurfaces = new TzDataSource() {
            @Override
            public List<Item> items(TzBlock.Source s) {
                return s == TzBlock.Source.SURFACES ? List.of() : DATA.items(s);
            }

            @Override
            public BufferedImage mask(TzBlock.Source s, Item i, int m) {
                return null;
            }

            @Override
            public BufferedImage canvasPlan(int m) {
                return null;
            }

            @Override
            public Map<String, String> builtinVariables() {
                return Map.of();
            }
        };
        TzTemplate t = TzTemplate.defaultTemplate();
        t.getBlocks().stream().filter(b -> b.getType() == TzBlock.Type.FILE_NAMING).forEach(b -> b.setEnabled(false));
        TzDocument doc = TzDocumentBuilder.build(t, noSurfaces);
        assertEquals(2, doc.elements().stream().filter(e -> e instanceof TzDocument.Table).count(), "без плоскостей");
        assertFalse(doc.elements().stream().anyMatch(e -> e instanceof TzDocument.Paragraph p && p.monospace()));
        assertFalse(doc.elements().stream().anyMatch(e -> e instanceof TzDocument.Picture), "нет канвасов — нет плана");
    }

    @Test
    void maskImageBlockRepeatsPerObjectAndColumnsAreConfigurable() {
        TzTemplate t = new TzTemplate();
        TzBlock img = new TzBlock(TzBlock.Type.IMAGE);
        img.setImage(TzBlock.Image.MASK);
        img.setSource(TzBlock.Source.SCREENS);
        img.setTitle("Маска");
        TzBlock table = new TzBlock(TzBlock.Type.TABLE);
        table.setSource(TzBlock.Source.CANVASES);
        table.setColumns(List.of(TzBlock.Column.NAME, TzBlock.Column.WIDTH, TzBlock.Column.HEIGHT));
        t.setBlocks(List.of(img, table));
        TzDocument doc = TzDocumentBuilder.build(t, DATA);
        assertEquals(3, doc.elements().stream().filter(e -> e instanceof TzDocument.Picture).count());
        TzDocument.Table tb = (TzDocument.Table) doc.elements().get(3);
        assertEquals(List.of("center", "8064", "2496"), tb.rows().get(1));
    }

    @Test
    void docxIsWrittenAndHasTablesPicturesAndText() throws Exception {
        TzDocument doc = TzDocumentBuilder.build(TzTemplate.defaultTemplate(), DATA);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TzDocxWriter.write(doc, out);
        try (XWPFDocument d = new XWPFDocument(new ByteArrayInputStream(out.toByteArray()))) {
            assertEquals(4, d.getTables().size(), "три таблицы поверхностей и таблица видео/звука");
            assertEquals("Surface name", d.getTables().get(0).getRow(0).getCell(2).getText());
            assertEquals("8064x2496", d.getTables().get(0).getRow(2).getCell(3).getText());
            int shown = d.getParagraphs().stream().mapToInt(p -> p.getRuns().stream().mapToInt(r -> r.getEmbeddedPictures().size()).sum()).sum();
            assertEquals(7, shown, "маски 3 экранов, 2 канвасов и 2 плоскостей (одинаковые картинки хранятся один раз)");
            assertTrue(d.getParagraphs().stream().anyMatch(p -> p.getText().contains("Техническое задание")));
        }
    }

    @Test
    void preview3dBlockAsksTheDataSourceAndSkipsWhenUnavailable() {
        TzBlock shot = new TzBlock(TzBlock.Type.IMAGE);
        shot.setImage(TzBlock.Image.PREVIEW_3D);
        shot.setPreviewCamera("Из зала");
        shot.setPreviewContent(false);
        shot.setPreviewTimeSec(3);
        shot.setPreviewWidthPx(800);
        TzTemplate t = new TzTemplate();
        t.setBlocks(List.of(shot));
        List<Object> asked = new java.util.ArrayList<>();
        TzDataSource with = new TzDataSource() {
            public List<Item> items(TzBlock.Source s) {
                return List.of();
            }

            public BufferedImage mask(TzBlock.Source s, Item i, int m) {
                return null;
            }

            public BufferedImage canvasPlan(int m) {
                return null;
            }

            public Map<String, String> builtinVariables() {
                return Map.of();
            }

            @Override
            public BufferedImage preview3d(String cam, boolean content, double time, int w) {
                asked.addAll(List.of(cam, content, time, w));
                return new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
            }
        };
        assertEquals(1, TzDocumentBuilder.build(t, with).elements().size());
        assertEquals(List.of("Из зала", false, 3.0, 800), asked);
        assertTrue(TzDocumentBuilder.build(t, DATA).elements().isEmpty(), "3D недоступно — блока нет в документе");
        TzBlock back = shot.copy();
        assertEquals("Из зала", back.getPreviewCamera());
        assertEquals(800, back.getPreviewWidthPx());
    }

    @Test
    void pdfIsWrittenWithCyrillicTablesAndPictures() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(TzPdfWriter.fontAvailable("Arial"), "нужен системный TrueType-шрифт");
        TzDocument doc = TzDocumentBuilder.build(TzTemplate.defaultTemplate(), DATA);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TzPdfWriter.write(doc, out);
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            assertTrue(pdf.getNumberOfPages() >= 1);
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertTrue(text.contains("Техническое задание"), "кириллица читается");
            assertTrue(text.contains("Surface name"));
            assertTrue(text.contains("8064x2496"));
            assertTrue(text.contains("###_Name_Surface_V###.mov"), "шаблон имени файла одной строкой");
        }
    }

    @Test
    void pdfBreaksLongTablesAcrossPagesAndKeepsAllRows() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(TzPdfWriter.fontAvailable("Arial"), "нужен системный TrueType-шрифт");
        List<List<String>> rows = new java.util.ArrayList<>();
        for (int i = 1; i <= 120; i++) {
            rows.add(List.of(String.valueOf(i), "surface_" + i, "100x100"));
        }
        TzDocument doc = new TzDocument("Arial", "1F4E79", null, List.of(
                new TzDocument.Table("Много строк", List.of("№", "Название", "Разрешение"), rows)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TzPdfWriter.write(doc, out);
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            assertTrue(pdf.getNumberOfPages() >= 3, "120 строк не помещаются на двух страницах");
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertTrue(text.contains("surface_120"));
            assertTrue(text.split("Разрешение", -1).length - 1 >= pdf.getNumberOfPages(), "шапка повторяется на странице");
        }
    }

    @Test
    void templateSurvivesJsonRoundTripForTheServerLibrary() throws Exception {
        ObjectMapper om = new ObjectMapper();
        TzTemplate t = TzTemplate.defaultTemplate();
        TzTemplate back = om.readValue(om.writeValueAsString(t), TzTemplate.class);
        assertEquals(t.getBlocks().size(), back.getBlocks().size());
        assertEquals(t.getVariables(), back.getVariables());
        assertTrue(back.getBlocks().stream().anyMatch(b -> b.getType() == TzBlock.Type.KEY_VALUE));
        assertEquals(TzBlock.Image.PREVIEW_3D, back.getBlocks().get(1).getImage(), "превью 3D сразу после заголовка");
    }
}
