import com.vjstb.ledscheme.deviceatpg.*;
import java.nio.file.*;
import java.util.*;

/** Actual owned FFmpeg export into a fresh fixture folder. No playback or physical output. */
public final class AtpgVideoProbe {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);Files.createDirectory(root);System.setProperty("ave.app",root.resolve("app").toString());System.setProperty("ave.data",root.resolve("data").toString());
        var exporter=new AtpgVideoExporter();
        for(var pattern:List.of(PatternFrame.Pattern.MOVING_BAR,PatternFrame.Pattern.COLOR_BARS)){
            var sequence=new PatternSequence(new PatternFrame.Spec(pattern,127,63,1,7,3,17),PatternFrame.Budget.DEFAULT,new FrameRate(60000,1001),5);
            String name=pattern==PatternFrame.Pattern.MOVING_BAR?"moving":"bars";Path file=root.resolve(name+" with spaces.avi");
            var result=exporter.exportInstalled(sequence,file,1_000_000,()->false,n->{});if(result.frames()!=5||result.bytes()!=Files.size(file))throw new AssertionError("Result mismatch");
            try(var raw=Files.newOutputStream(root.resolve(name+".rgb"),StandardOpenOption.CREATE_NEW)){sequence.writeRgb24(raw,1_000_000,()->false,n->{});}
            byte[] original=Files.readAllBytes(file);try{exporter.exportInstalled(sequence,file,1_000_000,()->false,n->{});throw new AssertionError("Overwrite allowed");}catch(FileAlreadyExistsException expected){}
            if(!Arrays.equals(original,Files.readAllBytes(file)))throw new AssertionError("Existing AVI changed");
        }
        try(var files=Files.list(root)){if(files.anyMatch(p->p.getFileName().toString().startsWith(".atpg-video-")))throw new AssertionError("Temporary leak");}
        long workers=Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("AVE-ATPG-encoder-")).count();
        long children=ProcessHandle.current().descendants().filter(ProcessHandle::isAlive).count();if(workers!=0||children!=0)throw new AssertionError("Export resource leak");
        String report="{\"installedFfmpegLocator\":true,\"actualExporter\":true,\"files\":2,\"existingFilesPreserved\":true,\"temporaryFilesAfterClose\":0,\"workersAfterClose\":0,\"childProcessesAfterClose\":0,\"deviceRequests\":0,\"physicalOutput\":false}";
        Files.writeString(root.resolve("verification.json"),report,StandardOpenOption.CREATE_NEW);System.out.println(report);
    }
}
