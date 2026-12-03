import com.vjstb.ledscheme.deviceresolume.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;

/** Packaged state-machine scenario; never opens a server or a network socket. */
public final class ResolumeSubscriptionsProbe {
    private static byte[] composition(long id,String raw){return bytes("{\"layers\":[],\"columns\":[],\"framerate\":{\"id\":"+id+",\"valuetype\":\"ParamRange\",\"value\":"+raw+"}}");}
    private static byte[] event(String type,long id,String raw){return bytes("{\"type\":\"parameter_"+type+"\",\"id\":"+id+",\"path\":\"/parameter/by-id/"+id+"\",\"valuetype\":\"ParamRange\",\"value\":"+raw+"}");}
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    public static void main(String[] args)throws Exception {
        if(!ResolumeSubscriptions.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        try(var state=new ResolumeSubscriptions()) {
            var first=state.retain(Field.TARGET_FPS);var second=state.retain(Field.TARGET_FPS);long g=state.opened();state.accept(g,composition(1,"60"));
            if(!state.drainCommands().equals(List.of(command(ReadAction.SUBSCRIBE,1))))throw new AssertionError("Shared subscription");
            state.accept(g,event("subscribed",1,"60"));state.accept(g,composition(1,"59.94"));if(!state.drainCommands().isEmpty())throw new AssertionError("Reordered subscription churn");
            first.close();if(!state.drainCommands().isEmpty())throw new AssertionError("First lease stopped collector");
            state.accept(g,composition(2,"30"));if(!state.drainCommands().equals(List.of(command(ReadAction.UNSUBSCRIBE,1),command(ReadAction.SUBSCRIBE,2))))throw new AssertionError("Structural binding change");
            state.accept(g,event("subscribed",2,"0"));state.accept(g,event("update",1,"99"));
            if(!BigDecimal.ZERO.equals(state.snapshot().get(Field.TARGET_FPS).reading().value()))throw new AssertionError("Old ID overwrote new source");
            state.accept(g,event("unsubscribed",1,"0"));state.disconnected(g);if(!state.snapshot().get(Field.TARGET_FPS).stale())throw new AssertionError("Stale on disconnect");
            long next=state.opened();if(state.accept(g,bytes("invalid-json")))throw new AssertionError("Old generation");
            state.accept(next,composition(3,"0"));state.drainCommands();state.accept(next,event("subscribed",3,"0"));second.close();
            if(!state.drainCommands().equals(List.of(command(ReadAction.UNSUBSCRIBE,3))))throw new AssertionError("Final release");state.accept(next,event("unsubscribed",3,"0"));
            if(!state.snapshot().isEmpty()||!state.pendingAcknowledgements().isEmpty())throw new AssertionError("Resources retained");
        }
        System.out.println("{\"packagedSubscriptionsPassed\":true,\"sharedConsumers\":2,\"sameIdWithoutChurn\":true,\"structuralRebind\":true,\"lateOldIdIgnored\":true,\"reconnectGeneration\":true,\"lastReleaseUnsubscribed\":true,\"networkRequests\":0}");
    }
}
