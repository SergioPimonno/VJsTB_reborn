package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.PatternFrame;
import com.vjstb.ledscheme.deviceatpg.PatternFrame.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AtpgPreviewTest {
    @Test void largeFrameSamplesStayBoundedAndIncludeBothRampEndpoints() {
        var f=new PatternFrame(new Spec(Pattern.GAMMA_RAMP_H,1_000_000,100,1,1,1,0,2),Budget.DEFAULT);
        var image=AtpgPreview.render(f,()->false);assertEquals(960,image.getWidth());assertEquals(1,image.getHeight());
        assertEquals(0,image.getRGB(0,0)&0xffffff);assertEquals(0xffffff,image.getRGB(959,0)&0xffffff);
    }
    @Test void smallFrameIsSampledPixelForPixelAndTallAspectStaysBounded() {
        var f=new PatternFrame(new Spec(Pattern.PIXEL_GRID,17,13,3,1,1,0),Budget.DEFAULT);
        var image=AtpgPreview.render(f,()->false);for(int y=0;y<13;y++)for(int x=0;x<17;x++)assertEquals(f.rgbAt(x,y),image.getRGB(x,y)&0xffffff);
        var tall=new PatternFrame(new Spec(Pattern.GAMMA_RAMP_V,1,100_000,1,1,1,0),Budget.DEFAULT);
        var thumbnail=AtpgPreview.render(tall,()->false);assertEquals(1,thumbnail.getWidth());assertEquals(540,thumbnail.getHeight());assertEquals(0xffffff,thumbnail.getRGB(0,539)&0xffffff);
    }
    @Test void cancellationStopsBeforeAndDuringRendering() {
        var f=new PatternFrame(new Spec(Pattern.GEOMETRY,1920,1080,1,1,1,0),Budget.DEFAULT);
        assertThrows(CancellationException.class,()->AtpgPreview.render(f,()->true));
        var calls=new AtomicInteger();assertThrows(CancellationException.class,()->AtpgPreview.render(f,()->calls.incrementAndGet()>4));
    }
}
