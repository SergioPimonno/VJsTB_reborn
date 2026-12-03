import com.vjstb.ledscheme.deviceatpg.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicLong;

/** Small raw-video fixture for independent encoder/decoder verification, without launching a backend. */
public final class AtpgSequenceProbe {
    public static void main(String[] args)throws Exception{
        Path directory=Path.of(args[0]);Files.createDirectory(directory);
        var spec=new PatternFrame.Spec(PatternFrame.Pattern.MOVING_BAR,127,63,1,7,3,17);
        var sequence=new PatternSequence(spec,PatternFrame.Budget.DEFAULT,new FrameRate(60000,1001),5);var progress=new AtomicLong();
        try(var output=Files.newOutputStream(directory.resolve("frames.rgb"),StandardOpenOption.CREATE_NEW)){sequence.writeRgb24(output,1_000_000,()->false,progress::set);}
        if(progress.get()!=5||Files.size(directory.resolve("frames.rgb"))!=sequence.rawBytes().longValueExact())throw new AssertionError("Sequence size/progress mismatch");
        var frameFile=directory.resolve("frame-17.png");sequence.frame(0).writePng(frameFile,()->false);
        var bars=new PatternFrame(new PatternFrame.Spec(PatternFrame.Pattern.COLOR_BARS,127,63,1,1,1,0),PatternFrame.Budget.DEFAULT);
        try(var output=Files.newOutputStream(directory.resolve("bars.rgb"),StandardOpenOption.CREATE_NEW)){bars.writeRgb24(output,()->false);}
        String report="{\"width\":127,\"height\":63,\"frames\":5,\"fps\":\"60000/1001\",\"firstFrameId\":17,\"barWidth\":7,\"step\":3,\"bytes\":"+sequence.rawBytes()+",\"backendStarted\":false,\"windowsCreated\":0}";
        Files.writeString(directory.resolve("verification.json"),report,StandardOpenOption.CREATE_NEW);System.out.println(report);
    }
}
