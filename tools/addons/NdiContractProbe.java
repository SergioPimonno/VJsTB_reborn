import com.vjstb.ledscheme.deviceatpg.*;
import com.vjstb.ledscheme.devicendi.*;
import java.nio.*;
import java.nio.file.*;
import java.util.concurrent.atomic.*;

/** Real ATPG pixels through the shared contract and a simulated sink; never loads an NDI runtime. */
public final class NdiContractProbe {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception {
        Path run=Path.of(args[0]);Files.createDirectory(run);
        var format=new NdiFormat(128,64,60000,1001,NdiFormat.PixelFormat.RGBX);
        var spec=new PatternFrame.Spec(PatternFrame.Pattern.MOVING_BAR,128,64,1,7,3,17);
        var sequence=new PatternSequence(spec,PatternFrame.Budget.DEFAULT,new FrameRate(60000,1001),5);
        var opened=new AtomicInteger();var closed=new AtomicInteger();var released=new AtomicInteger();var sent=new AtomicInteger();
        var mailbox=new LatestVideoFrame();
        try(var sender=new NdiSenderSession(options->{
            opened.incrementAndGet();
            return new NdiSenderSession.Transport(){
                public void send(NdiVideoFrame frame){
                    ByteBuffer data=frame.data();int position=(int)(frame.frameId()*3%128);
                    for(int y=0;y<64;y++)for(int x=0;x<128;x++){
                        int expected=Math.floorMod(x-position,128)<7?255:0;
                        for(int channel=0;channel<3;channel++)require((data.get()&255)==expected,"Independent RGB motion mismatch");
                        require((data.get()&255)==255,"RGBX padding is not opaque");
                    }
                    require(!data.hasRemaining(),"Extra frame bytes");sent.incrementAndGet();
                }
                public void close(){closed.incrementAndGet();}
            };
        })){
            var options=new NdiSenderSession.Options("AVE ATPG fixture",format);sender.start(options);
            for(int index=0;index<5;index++){
                var image=sequence.frame(index).render(128*64,()->false);var data=ByteBuffer.allocate(128*64*4);
                for(int y=0;y<64;y++)for(int x=0;x<128;x++){int rgb=image.getRGB(x,y);data.put((byte)(rgb>>>16)).put((byte)(rgb>>>8)).put((byte)rgb).put((byte)255);}
                data.flip();
                mailbox.offer(new NdiVideoFrame(format,128*4,17+index,data,128*64*4,released::incrementAndGet));
                if(index==0||index==4)sender.send(mailbox.take()); // Simulate a slow consumer, not packet loss.
                sender.start(options);
            }
        } finally {mailbox.close();}
        require(opened.get()==1&&closed.get()==1&&sent.get()==2&&released.get()==5,"Resource ownership mismatch");
        require(mailbox.applicationSkipped()==3,"Mailbox skip count mismatch");
        var metrics=new NdiReceiveMetrics(1_000_000_000);
        metrics.select(new NdiReceiveMetrics.Source("fixture","simulation"),"fixture-1",0);
        metrics.video(format,1);metrics.applicationSkipped(mailbox.applicationSkipped());
        var snapshot=metrics.snapshot(1_000_000_001);
        require(snapshot.videoState()==NdiReceiveMetrics.VideoState.STALE&&snapshot.performance()==null,"Fabricated native performance");
        require(ProcessHandle.current().descendants().noneMatch(ProcessHandle::isAlive),"Unexpected subprocess");
        String report="{\"mode\":\"simulation\",\"realAtpgPixels\":true,\"independentPixels\":true,\"senderInstances\":1,\"framesSent\":2,\"framesReleased\":5,\"applicationSkipped\":3,\"receiverPerformance\":null,\"nativeRuntimeLoaded\":false,\"networkStarted\":false,\"helperProcesses\":0}";
        Files.writeString(run.resolve("verification.json"),report);System.out.println(report);
    }
}
