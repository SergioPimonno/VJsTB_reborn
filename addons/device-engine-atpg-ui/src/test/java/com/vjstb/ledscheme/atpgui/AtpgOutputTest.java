package com.vjstb.ledscheme.atpgui;

import java.awt.*;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pixel-grid output must preserve device-pixel geometry rather than silently stretching on HiDPI. */
class AtpgOutputTest {
    @Test void nativePixelModeCentersWithoutResamplingAndClipsLargerImages() {
        assertEquals(new Rectangle(2,1,4,2),AtpgOutput.placement(8,4,4,2,false));
        assertEquals(new Rectangle(-3,-2,9,7),AtpgOutput.placement(4,4,9,7,false));
        assertEquals(new Rectangle(0,0,4,4),AtpgOutput.placement(4,4,4,4,false));
    }
    @Test void fitKeepsAspectAndLetterboxesWideOrTallImages() {
        assertEquals(new Rectangle(0,1,8,2),AtpgOutput.placement(8,4,16,4,true));
        assertEquals(new Rectangle(3,0,2,4),AtpgOutput.placement(8,4,4,8,true));
        assertEquals(new Rectangle(0,3,8,1),AtpgOutput.placement(8,8,10000,1,true));
    }
    @Test void highDpiOutputUsesOnePhysicalPixelPerSourcePixel() {
        var source=new BufferedImage(4,2,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<2;y++)for(int x=0;x<4;x++)source.setRGB(x,y,(x%2==0?0xffffff:0xff0000));
        var surface=new AtpgOutput.Surface(false,false);surface.setSize(4,3);surface.setFrame(source);
        var target=new BufferedImage(8,6,BufferedImage.TYPE_INT_RGB);var g=target.createGraphics();g.scale(2,2);surface.paint(g);g.dispose();
        for(int y=0;y<6;y++)for(int x=0;x<8;x++)
            assertEquals(x>=2&&x<6&&y>=2&&y<4?source.getRGB(x-2,y-2)&0xffffff:0,target.getRGB(x,y)&0xffffff);
    }
    @Test void previewAndFitUseNearestNeighbourAndBlackBorders() {
        var source=new BufferedImage(2,1,BufferedImage.TYPE_INT_RGB);source.setRGB(0,0,0xff0000);source.setRGB(1,0,0xffffff);
        var surface=new AtpgOutput.Surface(true,true);surface.setSize(4,4);surface.setFrame(source);
        var target=new BufferedImage(4,4,BufferedImage.TYPE_INT_RGB);var g=target.createGraphics();surface.paint(g);g.dispose();
        assertEquals(0,target.getRGB(0,0)&0xffffff);assertEquals(0xff0000,target.getRGB(1,1)&0xffffff);assertEquals(0xffffff,target.getRGB(2,2)&0xffffff);
        surface.setFrame(null);g=target.createGraphics();surface.paint(g);g.dispose();assertEquals(0,target.getRGB(2,2)&0xffffff);
    }
}
