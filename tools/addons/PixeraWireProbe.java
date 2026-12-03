import com.vjstb.ledscheme.devicepixera.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Execute the packaged framing + RPC contract with fixtures, no socket or PIXERA. */
public final class PixeraWireProbe {
    public static void main(String[] args)throws Exception {
        if(!PixeraRpc.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        byte[] response="{\"jsonrpc\":\"2.0\",\"id\":42,\"result\":[0,9007199254740991]}".getBytes(StandardCharsets.UTF_8);
        byte[] frame=PxrFrames.encode(response);var frames=new ArrayList<byte[]>();
        try(var parser=new PxrFrames()){for(byte value:frame)frames.addAll(parser.feed(new byte[]{value}));parser.end();}
        if(frames.size()!=1||!PixeraRpc.liveSystemHandles(PixeraRpc.decode(42,frames.getFirst())).equals(List.of(0L,PixeraRpc.MAX_HANDLE)))throw new AssertionError("Frame / handle precision");
        String request=new String(PixeraRpc.request(PixeraRpc.Read.PERFORMANCE,42,PixeraRpc.MAX_HANDLE,Set.of(PixeraRpc.Filter.SYSTEM,PixeraRpc.Filter.OUTPUTS_INDIVIDUAL)),StandardCharsets.UTF_8);
        if(!request.contains("\"filter\":\"system,outputsIndividual\""))throw new AssertionError("Fixed filters");
        boolean mismatch=false;try{PixeraRpc.decode(43,response);}catch(java.io.IOException expected){mismatch=true;}
        if(!mismatch)throw new AssertionError("Wrong response id accepted");
        System.out.println("{\"packagedWirePassed\":true,\"bytewiseFraming\":true,\"exact53BitHandle\":true,\"wrongIdRejected\":true,\"networkRequests\":0}");
    }
}
