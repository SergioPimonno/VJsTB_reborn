import com.vjstb.ledscheme.devicebarco.BarcoRead;
import java.nio.charset.StandardCharsets;

/** Execute the packaged read contract using synthetic Event Master replies. */
public final class BarcoReadProbe {
    public static void main(String[] args)throws Exception {
        if(!BarcoRead.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        byte[] response="{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"success\":0,\"response\":[{\"id\":8,\"Name\":\"Fixture input\",\"SyncStatus\":\"None\",\"VideoStatus\":\"No Sync\"}]}}".getBytes(StandardCharsets.UTF_8);
        var reply=BarcoRead.decode(BarcoRead.Toolset.NINE,BarcoRead.Read.INPUTS,7,response);
        var input=BarcoRead.ioConfigurations(reply).getFirst();
        if(input.configurationId()!=8||!"No Sync".equals(input.fields().get("VideoStatus").value())||input.fields().get("Format").value()!=null)throw new AssertionError("Config projection");
        if(BarcoRead.powerState(0L)!=BarcoRead.PowerState.NOT_PRESENT||BarcoRead.powerState(3L)!=BarcoRead.PowerState.OK||BarcoRead.powerState(4L)!=BarcoRead.PowerState.UNKNOWN)throw new AssertionError("Power codes");
        System.out.println("{\"packagedReadPassed\":true,\"configurationId\":8,\"rawVideoStatusPreserved\":true,\"missingIsUnknown\":true,\"powerCodeMappingPassed\":true,\"networkRequests\":0}");
    }
}
