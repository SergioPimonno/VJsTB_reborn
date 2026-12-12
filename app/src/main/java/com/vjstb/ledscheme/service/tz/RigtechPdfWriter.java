package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.ui.SchemeRenderer;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

/** Existing Rigtech drawing plus searchable, paginated comments, printed exactly once. */
public final class RigtechPdfWriter {
    private static final float W=PDRectangle.A4.getHeight(), H=PDRectangle.A4.getWidth(), M=32, SIZE=11, STEP=16;
    private RigtechPdfWriter() { }

    public static void write(File target, String scene, AppModel model, List<Screen> screens, double dpiScale,
                             boolean legend, boolean stats, boolean trusses, boolean trussLegend) throws IOException {
        // Copies keep the live project and all its notes unchanged. Only the overview's comment cells
        // contain a cross-reference; the complete comment is emitted as PDF text on subsequent pages.
        List<Screen> summary=new ArrayList<>();
        for (Screen screen:screens) {
            Screen copy=screen.copy();
            if (screen.getNotes()!=null && !screen.getNotes().isBlank())
                copy.setNotes(UiText.get("diagramNotes","pdf.reference"));
            summary.add(copy);
        }
        BufferedImage overview=SchemeRenderer.renderScreensOverviewImage(scene,model,summary,dpiScale,legend,stats,trusses,trussLegend);
        try (PDDocument pdf=new PDDocument()) {
            File source=TzPdfWriter.findFont("Arial",false);
            if (source==null) throw new IOException("Не найден шрифт для PDF");
            PDType0Font font=PDType0Font.load(pdf,source);
            PDPage page=new PDPage(new PDRectangle(W,H)); pdf.addPage(page);
            try (PDPageContentStream c=new PDPageContentStream(pdf,page)) {
                float k=Math.min((W-2*M)/overview.getWidth(),(H-2*M)/overview.getHeight());
                c.drawImage(LosslessFactory.createFromImage(pdf,overview),M,H-M-overview.getHeight()*k,
                        overview.getWidth()*k,overview.getHeight()*k);
            }
            try (Comments comments=new Comments(pdf,font)) {
                for (int i=0;i<screens.size();i++) {
                    Screen screen=screens.get(i); String note=screen.getNotes();
                    if (note==null || note.isBlank()) continue;
                    List<String> heading=wrap((i+1)+". "+(screen.getName()==null ? "" : screen.getName()),font,SIZE,W-2*M);
                    List<String> lines=wrap(note,font,SIZE,W-2*M);
                    comments.reserve(heading.size()+lines.size()+1);
                    for (String line:heading) comments.line(line);
                    for (String line:lines) comments.line(line);
                    comments.line("");
                }
            }
            pdf.getDocumentInformation().setTitle((scene==null ? "" : scene)+" — Ригтех · AVE 3.1");
            pdf.save(target);
        }
    }

    /** Wrap against the embedded font; hard-split words by code point, keeping explicit empty lines. */
    static List<String> wrap(String value, PDType0Font font, float size, float width) throws IOException {
        List<String> result=new ArrayList<>();
        for (String paragraph:value.replace("\t","    ").split("\\R",-1)) {
            if (paragraph.isEmpty()) { result.add(""); continue; }
            int start=0;
            while(start<paragraph.length()) {
                int end=start,lastSpace=-1; float used=0;
                while(end<paragraph.length()) {
                    int cp=paragraph.codePointAt(end),next=end+Character.charCount(cp);
                    float advance=font.getStringWidth(paragraph.substring(end,next))*size/1000;
                    if (used+advance>width && end>start) break;
                    used+=advance; end=next;
                    if (Character.isWhitespace(cp)) lastSpace=end;
                }
                if (end<paragraph.length() && lastSpace>start) end=lastSpace;
                result.add(paragraph.substring(start,end)); start=end;
            }
        }
        return result;
    }
    private static final class Comments implements AutoCloseable {
        final PDDocument pdf; final PDType0Font font; PDPageContentStream stream; float y;
        Comments(PDDocument pdf,PDType0Font font) {this.pdf=pdf;this.font=font;}
        void page() throws IOException {
            if (stream!=null) stream.close();
            PDPage page=new PDPage(new PDRectangle(W,H));pdf.addPage(page);
            stream=new PDPageContentStream(pdf,page);y=H-M;
        }
        void reserve(int lines) throws IOException {
            float needed=lines*STEP;
            if(stream==null || y<M+3*STEP || needed<=H-2*M && y<M+needed) page();
        }
        void line(String line) throws IOException {
            if(stream==null || y<M+STEP) page();
            if(!line.isEmpty()) {stream.beginText();stream.setFont(font,SIZE);stream.newLineAtOffset(M,y);stream.showText(line);stream.endText();}
            y-=STEP;
        }
        @Override public void close() throws IOException {if(stream!=null)stream.close();}
    }
}
