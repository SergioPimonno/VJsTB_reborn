package com.vjstb.ledscheme.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentFit;
import com.vjstb.ledscheme.model.ContentLayer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** «Маппинг» (v3.0): композиция слоёв контента в кадр экрана — порядок слоёв, альфа-канал контента (каша, рамка),
 *  непрозрачность слоя, вписывание в канвас и участок размещения, поворот/зеркало. Пиксели проверяются напрямую. */
class ContentCompositorTest {

    private static BufferedImage solid(int w, int h, int argb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Src);
        g.setColor(new Color(argb, true));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return img;
    }

    private static ContentCanvas canvas(String id, int w, int h, String screenId, int x, int y) {
        ContentCanvas c = new ContentCanvas();
        c.setId(id);
        c.setWidthPx(w);
        c.setHeightPx(h);
        c.getPlacements().add(new CanvasPlacement(screenId, x, y));
        return c;
    }

    private static ContentLayer layer(String path, String canvasId, ContentFit fit, int opacity) {
        ContentLayer l = new ContentLayer(path, path, canvasId);
        l.setFit(fit);
        l.setOpacity(opacity);
        return l;
    }

    private static ContentCompositor.SourceProvider sources(Map<String, BufferedImage> imgs) {
        return path -> imgs.containsKey(path) ? new ImageContentSource(imgs.get(path)) : null;
    }

    private static int px(BufferedImage img, int x, int y) {
        return img.getRGB(x, y);
    }

    private static BufferedImage render(List<ContentLayer> layers, ContentCanvas canvas, Map<String, BufferedImage> imgs,
                                        int dw, int dh) {
        return ContentCompositor.renderScreen(layers, id -> canvas.getId().equals(id) ? canvas : null, sources(imgs),
                "scr", dw, dh, 0, 1);
    }

    @Test
    void opaqueLayerFillsTheScreenRegion() {
        ContentCanvas c = canvas("c", 200, 100, "scr", 0, 0);
        BufferedImage out = render(List.of(layer("red", "c", ContentFit.STRETCH, 100)), c,
                Map.of("red", solid(10, 10, 0xFFFF0000)), 50, 50);
        assertNotNull(out);
        assertEquals(50, out.getWidth());
        assertEquals(0xFFFF0000, px(out, 25, 25));
    }

    @Test
    void topLayerWinsAndOpacityBlendsWithTheOneBelow() {
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        Map<String, BufferedImage> imgs = Map.of("blue", solid(4, 4, 0xFF0000FF), "red", solid(4, 4, 0xFFFF0000));
        BufferedImage opaque = render(List.of(layer("blue", "c", ContentFit.STRETCH, 100),
                layer("red", "c", ContentFit.STRETCH, 100)), c, imgs, 20, 20);
        assertEquals(0xFFFF0000, px(opaque, 10, 10), "верхний непрозрачный слой закрывает нижний");
        BufferedImage half = render(List.of(layer("blue", "c", ContentFit.STRETCH, 100),
                layer("red", "c", ContentFit.STRETCH, 50)), c, imgs, 20, 20);
        int p = px(half, 10, 10);
        assertEquals(0xFF, p >>> 24);
        assertTrue(Math.abs(((p >> 16) & 0xFF) - 127) <= 2 && Math.abs((p & 0xFF) - 128) <= 2, "красный 50% поверх синего");
    }

    @Test
    void alphaChannelOfContentLetsTheLayerBelowShowThrough() {
        // «Каша»: верхняя картинка — рамка с прозрачной серединой; через серединку видно нижний слой
        BufferedImage frame = solid(10, 10, 0xFFFFFFFF);
        Graphics2D g = frame.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Clear);
        g.fillRect(3, 3, 4, 4);
        g.dispose();
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        BufferedImage out = render(List.of(layer("bg", "c", ContentFit.STRETCH, 100),
                layer("frame", "c", ContentFit.STRETCH, 100)), c,
                Map.of("bg", solid(4, 4, 0xFF00AA00), "frame", frame), 100, 100);
        assertEquals(0xFF00AA00, px(out, 50, 50), "в прозрачном окне рамки виден нижний слой");
        assertEquals(0xFFFFFFFF, px(out, 5, 5), "сама рамка закрывает нижний слой");
    }

    @Test
    void alphaOnlyLayerLeavesTransparentPixelsWhereThereIsNoContent() {
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        BufferedImage hole = solid(4, 4, 0x00000000);
        BufferedImage out = render(List.of(layer("hole", "c", ContentFit.STRETCH, 100)), c, Map.of("hole", hole), 20, 20);
        assertNotNull(out);
        assertEquals(0, px(out, 10, 10) >>> 24);
    }

    @Test
    void screenOutsideTheLayerCanvasGetsNoContent() {
        ContentCanvas other = canvas("other", 100, 100, "someone-else", 0, 0);
        ContentLayer l = layer("red", "other", ContentFit.STRETCH, 100);
        assertNull(render(List.of(l), other, Map.of("red", solid(2, 2, 0xFFFF0000)), 20, 20));
        ContentLayer hidden = layer("red", "other", ContentFit.STRETCH, 100);
        hidden.setVisible(false);
        ContentCanvas mine = canvas("mine", 100, 100, "scr", 0, 0);
        assertNull(ContentCompositor.renderScreen(List.of(hidden), id -> mine, sources(Map.of("red", solid(2, 2, 0xFFFF0000))),
                "scr", 20, 20, 0, 1), "скрытый слой не рисуется");
    }

    @Test
    void screenSeesOnlyItsOwnRegionOfTheCanvas() {
        // контент: левая половина красная, правая синяя; канвас 100×50; экран 50×50 на x=50 видит синюю половину
        BufferedImage img = solid(100, 50, 0xFFFF0000);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(50, 0, 50, 50);
        g.dispose();
        ContentCanvas c = canvas("c", 100, 50, "scr", 50, 0);
        BufferedImage out = render(List.of(layer("img", "c", ContentFit.STRETCH, 100)), c, Map.of("img", img), 50, 50);
        assertEquals(0xFF0000FF, px(out, 5, 25));
        assertEquals(0xFF0000FF, px(out, 45, 25));
    }

    @Test
    void fitLeavesBordersAndFillCropsToTheCanvas() {
        // квадратный контент на канвасе 200×100, экран во весь канвас
        ContentCanvas c = canvas("c", 200, 100, "scr", 0, 0);
        Map<String, BufferedImage> imgs = Map.of("sq", solid(10, 10, 0xFFFFFF00));
        BufferedImage fit = render(List.of(layer("sq", "c", ContentFit.FIT, 100)), c, imgs, 200, 100);
        assertEquals(0, px(fit, 10, 50) >>> 24, "по бокам при «Вписать» контента нет");
        assertEquals(0xFFFFFF00, px(fit, 100, 50));
        BufferedImage fill = render(List.of(layer("sq", "c", ContentFit.FILL, 100)), c, imgs, 200, 100);
        assertEquals(0xFFFFFF00, px(fill, 10, 50), "«Заполнить» закрывает весь канвас");
    }

    @Test
    void rotationAndFlipTransformTheRegion() {
        // красный слева, синий справа; экран 100×100 во весь канвас
        BufferedImage img = solid(100, 100, 0xFFFF0000);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(50, 0, 50, 100);
        g.dispose();
        Map<String, BufferedImage> imgs = Map.of("img", img);
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        List<ContentLayer> layers = List.of(layer("img", "c", ContentFit.STRETCH, 100));

        CanvasPlacement pl = c.getPlacements().get(0);
        pl.setFlipX(true);
        BufferedImage flipped = render(layers, c, imgs, 100, 100);
        assertEquals(0xFF0000FF, px(flipped, 10, 50), "зеркало по X: слева теперь синий");
        assertEquals(0xFFFF0000, px(flipped, 90, 50));

        pl.setFlipX(false);
        pl.setRotation(90);
        BufferedImage rot = render(layers, c, imgs, 100, 100);
        assertEquals(0xFFFF0000, px(rot, 50, 10), "поворот по часовой: левая половина ушла наверх");
        assertEquals(0xFF0000FF, px(rot, 50, 90));

        pl.setRotation(180);
        BufferedImage r180 = render(layers, c, imgs, 100, 100);
        assertEquals(0xFF0000FF, px(r180, 10, 50));
        pl.setRotation(270);
        BufferedImage r270 = render(layers, c, imgs, 100, 100);
        assertEquals(0xFF0000FF, px(r270, 50, 10), "270°: правая половина наверху");
    }

    @Test
    void customSourceRegionScalesContentToTheScreen() {
        // экран 100×100, но «видит» участок 50×50 канваса: левый верхний красный квадрат растягивается на весь экран
        BufferedImage img = solid(100, 100, 0xFF0000FF);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 50, 50);
        g.dispose();
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        c.getPlacements().get(0).setSrcW(50);
        c.getPlacements().get(0).setSrcH(50);
        BufferedImage out = render(List.of(layer("img", "c", ContentFit.STRETCH, 100)), c, Map.of("img", img), 100, 100);
        assertEquals(0xFFFF0000, px(out, 95, 95));
    }

    @Test
    void previewScaleShrinksTheResultAndLayersStartAtTheirOwnTime() {
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        ContentLayer l = layer("red", "c", ContentFit.STRETCH, 100);
        l.setStartSec(2);
        Map<String, BufferedImage> imgs = Map.of("red", solid(2, 2, 0xFFFF0000));
        assertNull(ContentCompositor.renderScreen(List.of(l), id -> c, sources(imgs), "scr", 100, 100, 1, 1),
                "слой ещё не начал играть");
        BufferedImage out = ContentCompositor.renderScreen(List.of(l), id -> c, sources(imgs), "scr", 100, 100, 3, 0.25);
        assertNotNull(out);
        assertEquals(25, out.getWidth());
    }

    private static BufferedImage renderWithMapping(ContentLayer l, com.vjstb.ledscheme.model.ContentMapping m,
                                                   BufferedImage img, String screen, int dw, int dh) {
        return ContentCompositor.renderScreen(List.of(l), id -> null, id -> m != null && m.getId().equals(id) ? m : null,
                sources(Map.of("img", img)), screen, dw, dh, 0, 1);
    }

    /** Красный слева, синий справа, 100×100. */
    private static BufferedImage halves() {
        BufferedImage img = solid(100, 100, 0xFFFF0000);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(50, 0, 50, 100);
        g.dispose();
        return img;
    }

    @Test
    void maskProjectionPutsTheWholeFileOnEveryScreenWithoutAnyCanvas() {
        ContentLayer l = layer("img", null, ContentFit.STRETCH, 100);
        l.setProjection(com.vjstb.ledscheme.model.ContentProjection.MASK);
        for (String screen : new String[]{"a", "b"}) {
            BufferedImage out = ContentCompositor.renderScreen(List.of(l), id -> null, sources(Map.of("img", halves())),
                    screen, 40, 40, 0, 1);
            assertNotNull(out);
            assertEquals(0xFFFF0000, px(out, 5, 20));
            assertEquals(0xFF0000FF, px(out, 35, 20), "каждый экран показывает файл целиком");
        }
    }

    @Test
    void mappingShowsTheChosenRegionRotationAndMultipleEntriesOfOneScreen() {
        com.vjstb.ledscheme.model.ContentMapping m = new com.vjstb.ledscheme.model.ContentMapping("M");
        // экран «a» видит правую половину (синюю); «b» — левую, повёрнутую на 90°
        m.getRects().add(new com.vjstb.ledscheme.model.MappingRect("a", 0.5, 0, 0.5, 1));
        com.vjstb.ledscheme.model.MappingRect rb = new com.vjstb.ledscheme.model.MappingRect("b", 0, 0, 1, 1);
        rb.setRotation(90);
        m.getRects().add(rb);
        ContentLayer l = layer("img", null, ContentFit.STRETCH, 100);
        l.setProjection(com.vjstb.ledscheme.model.ContentProjection.MAPPING);
        l.setMappingId(m.getId());
        BufferedImage a = renderWithMapping(l, m, halves(), "a", 20, 20);
        assertEquals(0xFF0000FF, px(a, 3, 10));
        assertEquals(0xFF0000FF, px(a, 17, 10), "виден только участок 0,5…1");
        BufferedImage b = renderWithMapping(l, m, halves(), "b", 20, 20);
        assertEquals(0xFFFF0000, px(b, 10, 3), "поворот по часовой: левая половина наверху");
        assertEquals(0xFF0000FF, px(b, 10, 17));
        assertNull(renderWithMapping(l, m, halves(), "c", 20, 20), "экрана нет в маппинге — контента нет");
        // второе вхождение экрана «a» рисуется поверх первого
        m.getRects().add(new com.vjstb.ledscheme.model.MappingRect("a", 0, 0, 0.5, 1));
        BufferedImage twice = renderWithMapping(l, m, halves(), "a", 20, 20);
        assertEquals(0xFFFF0000, px(twice, 10, 10), "вхождения накладываются по порядку списка");
        l.setMappingId("missing");
        assertNull(renderWithMapping(l, m, halves(), "a", 20, 20), "маппинг не найден — слой ничего не показывает");
    }

    @Test
    void clipDurationEndsTheLayerAndTrimShiftsTheSourceTime() {
        ContentCanvas c = canvas("c", 100, 100, "scr", 0, 0);
        ContentLayer l = layer("clock", "c", ContentFit.STRETCH, 100);
        l.setStartSec(1);
        l.setDurationSec(2);
        l.setTrimInSec(5);
        double[] seen = {-1};
        ContentCompositor.SourceProvider src = path -> new ContentSource() {
            @Override
            public int width() {
                return 2;
            }

            @Override
            public int height() {
                return 2;
            }

            @Override
            public double durationSec() {
                return 60;
            }

            @Override
            public BufferedImage frame(double tSec, boolean loop) {
                seen[0] = tSec;
                return solid(2, 2, 0xFFFF0000);
            }
        };
        assertNull(ContentCompositor.renderScreen(List.of(l), id -> c, src, "scr", 10, 10, 0.5, 1), "до начала клипа");
        assertNotNull(ContentCompositor.renderScreen(List.of(l), id -> c, src, "scr", 10, 10, 1.5, 1));
        assertEquals(5.5, seen[0], 1e-9, "время источника = время клипа + обрезка начала");
        assertNull(ContentCompositor.renderScreen(List.of(l), id -> c, src, "scr", 10, 10, 3.0, 1), "клип закончился");
    }

    @Test
    void placementTransformFieldsRoundTripThroughJsonAndCopy() throws Exception {
        CanvasPlacement p = new CanvasPlacement("s", 1, 2);
        p.setSrcW(300);
        p.setRotation(450);
        p.setFlipY(true);
        assertEquals(90, p.getRotation());
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        CanvasPlacement back = om.readValue(om.writeValueAsString(p), CanvasPlacement.class);
        assertEquals(300, back.getSrcW());
        assertNull(back.getSrcH());
        assertTrue(back.isFlipY());
        assertEquals(90, p.copy().getRotation());
    }
}
