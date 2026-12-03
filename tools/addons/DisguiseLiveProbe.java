import com.vjstb.ledscheme.devicedisguise.DisguiseLiveState;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;

/** Wire-shaped events against compiled JAR only; no socket or test classes. */
public final class DisguiseLiveProbe {
    public static void main(String[] args) throws Exception {
        var json=new ObjectMapper();
        try(var state=new DisguiseLiveState()) {
            var first=state.retain(Preset.FPS);var second=state.retain(Preset.FPS);long gen=state.opened();
            if(state.drainCommands().size()!=1)throw new AssertionError("Duplicate subscription");
            state.accept(gen,json.writeValueAsBytes(Map.of("valuesChanged",List.of(Map.of("id",7,"value",0,"changeTimestamp",1,"messageTimestamp",1)))));
            state.accept(gen,json.writeValueAsBytes(Map.of("subscriptions",List.of(Map.of("id",7,"objectPath",Preset.FPS.objectPath(),"propertyPath",Preset.FPS.propertyPath())))));
            if(!BigDecimal.ZERO.equals(state.snapshot().get(Preset.FPS).value()))throw new AssertionError("Early zero lost");
            first.close();if(!state.drainCommands().isEmpty())throw new AssertionError("Foreign lease released");
            state.disconnected(gen);long next=state.opened();
            if(next==gen || state.snapshot().get(Preset.FPS).quality()!=Quality.STALE || state.accept(gen,new byte[]{1}))throw new AssertionError("Generation/cache");
            state.drainCommands();state.accept(next,json.writeValueAsBytes(Map.of("subscriptions",List.of(Map.of("id",1,"objectPath",Preset.FPS.objectPath(),"propertyPath",Preset.FPS.propertyPath())))));
            second.close();if(state.drainCommands().size()!=1)throw new AssertionError("Missing unsubscribe");
            state.close();if(!state.drainCommands().isEmpty())throw new AssertionError("Duplicate unsubscribe on close");
        }
        System.out.println("{\"packagedLiveStatePassed\":true,\"sharedSubscription\":true,\"earlyZeroPreserved\":true,\"generationGuard\":true,\"staleUntilInitialValue\":true,\"balancedUnsubscribe\":true,\"socketConnections\":0}");
    }
}
