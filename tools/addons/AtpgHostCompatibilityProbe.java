import com.vjstb.ledscheme.addon.PackageDescriptor;
import java.nio.file.*;
import java.util.zip.ZipFile;

/** Capability rejection must occur before optional classes are loaded by an older host. */
public final class AtpgHostCompatibilityProbe {
    public static void main(String[] args)throws Exception{
        Path output=Path.of(args[1]);Files.createDirectory(output);Path descriptor=output.resolve("package.json");
        try(var zip=new ZipFile(args[0]);var in=zip.getInputStream(zip.getEntry("package.json"))){Files.copy(in,descriptor);}
        var parsed=PackageDescriptor.read(descriptor);if(!parsed.host().requiredCapabilities().contains("project-wiring-images.v1"))throw new AssertionError("Missing wiring image requirement");
        boolean rejected=false;try{parsed.checkHost();}catch(IllegalArgumentException ex){if(!ex.getMessage().equals("Missing host capability: atpg"))throw ex;rejected=true;}
        if(rejected!=Boolean.parseBoolean(args[2]))throw new AssertionError("Unexpected compatibility result");
        String report="{\"missingCapabilityRejected\":"+rejected+",\"expected\":true,\"installationChanged\":false}";Files.writeString(output.resolve("verification.json"),report);System.out.println(report);
    }
}
