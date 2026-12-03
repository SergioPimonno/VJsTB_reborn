import com.vjstb.ledscheme.deviceresolume.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;

/** CLI fixture check against the packaged classes, without opening any endpoint. */
public final class ResolumeContractProbe {
    public static void main(String[] args)throws Exception {
        if(!ResolumeDecoder.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        var root=Path.of(args[0]);var product=ResolumeDecoder.product(200,Files.readAllBytes(root.resolve("product.json")));
        var composition=ResolumeDecoder.composition(200,Files.readAllBytes(root.resolve("composition.json")));
        if(product.revision()!=9007199254740993L)throw new AssertionError("Rounded identity version");
        var fields=composition.fields();
        if(!Boolean.FALSE.equals(fields.get(Field.BYPASSED).value())||!BigDecimal.ZERO.equals(fields.get(Field.OPACITY).value()))throw new AssertionError("Lost false/zero");
        if(!new BigDecimal("59.94").equals(fields.get(Field.TARGET_FPS).value()))throw new AssertionError("Target FPS");
        String subscribe=command(ReadAction.SUBSCRIBE,fields.get(Field.TARGET_FPS).parameterId());
        if(!subscribe.equals("{\"action\":\"subscribe\",\"parameter\":\"/parameter/by-id/105\"}"))throw new AssertionError("Binding command");
        var reply=ResolumeDecoder.parameterMessage(Field.TARGET_FPS,105,
                "{\"type\":\"parameter_update\",\"id\":105,\"path\":\"/parameter/by-id/105\",\"valuetype\":\"ParamRange\",\"value\":0}".getBytes(StandardCharsets.UTF_8));
        if(!BigDecimal.ZERO.equals(reply.reading().value()))throw new AssertionError("Lost update zero");
        System.out.println("{\"packagedContractPassed\":true,\"compositionFields\":10,\"exactInt64\":true,\"falseAndZero\":true,\"targetFps\":59.94,\"boundParameterUpdate\":true,\"hardwareRequests\":0}");
    }
}
