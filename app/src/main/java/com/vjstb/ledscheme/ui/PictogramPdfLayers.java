package com.vjstb.ledscheme.ui;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.util.Matrix;

/** Flush raster spans around vector icons, preserving the canvas's exact drawing order. */
final class PictogramPdfLayers implements AutoCloseable {
    private static final ThreadLocal<PictogramPdfLayers> ACTIVE = new ThreadLocal<>();
    private final PDDocument document = new PDDocument();
    private final double dpiScale;
    private PDPageContentStream stream;
    private BufferedImage raster;
    private float scale;
    private PictogramPdfLayers(double dpiScale) { this.dpiScale=dpiScale; }
    static boolean active() { return ACTIVE.get()!=null; }

    static void write(File file,double dpiScale,java.util.function.Supplier<BufferedImage> render) throws IOException {
        if(active())throw new IllegalStateException("Nested diagram PDF export");
        try(var layers=new PictogramPdfLayers(dpiScale)) {
            ACTIVE.set(layers);
            try { render.get();layers.flush();layers.stream.close();layers.stream=null;layers.document.save(file); }
            catch(UncheckedIOException ex) {throw ex.getCause();}
            finally {ACTIVE.remove();}
        }
    }

    static void attach(BufferedImage image) {
        var layers=ACTIVE.get();if(layers==null)return;
        if(layers.raster!=null)throw new IllegalStateException("Unexpected nested diagram raster");
        try {
            layers.raster=image;
            layers.scale=(float)(Math.min(1,14400d/(Math.max(image.getWidth(),image.getHeight())/layers.dpiScale))/layers.dpiScale);
            PDPage page=new PDPage(new PDRectangle(image.getWidth()*layers.scale,image.getHeight()*layers.scale));
            layers.document.addPage(page);layers.stream=new PDPageContentStream(layers.document,page);
        } catch(IOException ex) {throw new UncheckedIOException(ex);}
    }

    static boolean capture(Graphics2D graphics,Shape ink) {
        var layers=ACTIVE.get();if(layers==null)return false;
        try {
            layers.flush();
            Area visible=new Area(ink);if(graphics.getClip()!=null)visible.intersect(new Area(graphics.getClip()));
            Shape pixels=graphics.getTransform().createTransformedShape(visible);
            var cs=layers.stream;cs.saveGraphicsState();
            cs.transform(new Matrix(layers.scale,0,0,-layers.scale,0,layers.raster.getHeight()*layers.scale));
            cs.setNonStrokingColor(graphics.getColor());
            path(cs,pixels);cs.fill();cs.restoreGraphicsState();
            return true;
        } catch(IOException ex) {throw new UncheckedIOException(ex);}
    }

    private void flush() throws IOException {
        stream.drawImage(LosslessFactory.createFromImage(document,raster),0,0,raster.getWidth()*scale,raster.getHeight()*scale);
        Graphics2D g=raster.createGraphics();
        try {g.setComposite(AlphaComposite.Clear);g.fillRect(0,0,raster.getWidth(),raster.getHeight());}
        finally {g.dispose();}
    }

    private static void path(PDPageContentStream cs,Shape shape) throws IOException {
        double[] p=new double[6];double x=0,y=0;
        for(var it=shape.getPathIterator(null);!it.isDone();it.next()) {
            switch(it.currentSegment(p)) {
                case PathIterator.SEG_MOVETO -> {cs.moveTo((float)p[0],(float)p[1]);x=p[0];y=p[1];}
                case PathIterator.SEG_LINETO -> {cs.lineTo((float)p[0],(float)p[1]);x=p[0];y=p[1];}
                case PathIterator.SEG_CUBICTO -> {cs.curveTo((float)p[0],(float)p[1],(float)p[2],(float)p[3],(float)p[4],(float)p[5]);x=p[4];y=p[5];}
                case PathIterator.SEG_QUADTO -> {cs.curveTo((float)(x+2*(p[0]-x)/3),(float)(y+2*(p[1]-y)/3),
                        (float)(p[2]+2*(p[0]-p[2])/3),(float)(p[3]+2*(p[1]-p[3])/3),(float)p[2],(float)p[3]);x=p[2];y=p[3];}
                case PathIterator.SEG_CLOSE -> cs.closePath();
                default -> throw new IllegalStateException("Unknown path segment");
            }
        }
    }
    public void close() throws IOException {try {if(stream!=null)stream.close();} finally {document.close();}}
}
