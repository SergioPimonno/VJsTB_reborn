package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RigtechNotesPdfTest {
    @Test void allCommentTextAppearsExactlyOnceInOrderAcrossPages(@TempDir Path temp) throws Exception {
        UiText.initialize("ru");
        AppModel model=new AppModel(new WorkspaceStore(temp.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("PDF check"));model.selectScene(model.addScene("Ригтех проверка"));
        CabinetType type=new CabinetType();type.setName("500×500");type.setWidthMm(500);type.setHeightMm(500);type.setWeightKg(7.5);model.addCabinetType(type);
        Screen first=model.addScreen("Экран А",type.getId(),2,2,0,0);
        Screen second=model.addScreen("Экран Б",type.getId(),1,2,0,0);
        StringBuilder text=new StringBuilder("НАЧАЛО-А\r\nПервая строка.\r\n\r\n");
        for(int i=0;i<80;i++)text.append(String.format("А%03d — Монтаж: проверить кабель, фиксацию и доступ к оборудованию.\n",i));
        text.append("Сверхдлинноесловобезразрыва".repeat(45)).append("\nКОНЕЦ-А");
        first.setNotes(text.toString());second.setNotes("НАЧАЛО-Б\n\nКириллица: ёж, подъём, ЩИТ.\tОтдельный комментарий.\nКОНЕЦ-Б");
        Path out=Path.of(System.getProperty("ave31.artifacts",temp.toString()));Files.createDirectories(out);
        Path pdf=out.resolve("rigtech-notes-3.1.pdf");
        RigtechPdfWriter.write(pdf.toFile(),"Ригтех проверка",model,List.of(first,second),1.5,true,true,false,false);
        try(var doc=Loader.loadPDF(pdf.toFile())) {
            assertTrue(doc.getNumberOfPages()>=4,"Long comments must paginate");
            String actual=new PDFTextStripper().getText(doc);
            String expected="1. Экран А"+first.getNotes()+"2. Экран Б"+second.getNotes();
            assertEquals(compact(expected),compact(actual),"No missing, reordered or duplicated comment characters");
            Files.writeString(out.resolve("rigtech-extracted.txt"),actual);
            PDFRenderer renderer=new PDFRenderer(doc);
            for(int i=0;i<doc.getNumberOfPages();i++)ImageIO.write(renderer.renderImage(i,1.3f),"png",out.resolve("rigtech-page-"+(i+1)+".png").toFile());
        }
        assertEquals(text.toString(),first.getNotes(),"Export must not alter project");model.flushPendingSave();
    }
    private static String compact(String text) {return text.replaceAll("\\s+","");}
}
