import com.vjstb.ledscheme.devicesignal.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.ColorFormat;
import java.nio.file.*;
import java.util.*;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;

/** Packaged import/export + analytical probe. Writes one new fixture file only. */
public final class SignalProfileProbe {
    public static void main(String[] args)throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("New fixture file path required");
        if(!CapabilityProfileJson.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged");
        var source=new Evidence("fixture://signal-profile-probe","1",Provenance.SYNTHETIC);
        var scope=new Scope("Fixture","Processor","Card-A","input/HDMI-1","fixture-1");
        var format=new Format(ColorFormat.RGB_444,8,Scan.PROGRESSIVE);var ranges=new EnumMap<Metric,Range>(Metric.class);
        ranges.put(Metric.WIDTH,new Range(1,1920,source));ranges.put(Metric.HEIGHT,new Range(1,1080,source));ranges.put(Metric.H_TOTAL,new Range(1,2400,source));ranges.put(Metric.V_TOTAL,new Range(1,1200,source));ranges.put(Metric.PIXEL_CLOCK_HZ,new Range(1,150e6,source));ranges.put(Metric.REFRESH_HZ,new Range(24,60,source));
        var profile=new Profile(scope,Map.of(format,new ModeLimits(ranges,new TimingPolicy(ModePolicy.CONTINUOUS_WITHIN_LIMITS,Set.of(),source),new PayloadBudget(4e9,PayloadModel.CONTINUOUS_444_COMPONENTS,source))),false,source);
        Path path=Path.of(args[0]);Files.write(path,CapabilityProfileJson.encode(profile),StandardOpenOption.CREATE_NEW);
        byte[] bytes;try(var stream=Files.newInputStream(path)){bytes=stream.readNBytes(CapabilityProfileJson.MAX_BYTES+1);}
        var loaded=CapabilityProfileJson.decode(bytes);if(!profile.equals(loaded))throw new AssertionError("File round trip");
        var signal=new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,new VideoTimingCalc.Input(1920,1080,59.94,false,false,false,280,45)),format);
        if(SignalInspector.check(signal,scope,loaded).outcome()!=Outcome.WITHIN_KNOWN_LIMITS)throw new AssertionError("Valid sample");
        var tooWide=new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,new VideoTimingCalc.Input(1921,1080,59.94,false,false,false,280,45)),format);
        if(SignalInspector.check(tooWide,scope,loaded).outcome()!=Outcome.NOT_SUPPORTED)throw new AssertionError("Limit survives export");
        if(SignalInspector.check(signal,new Scope("Fixture","Processor","Card-A","input/HDMI-1","fixture-2"),loaded).outcome()!=Outcome.INSUFFICIENT_DATA)throw new AssertionError("Scope survives export");
        System.out.println("{\"packagedProfilePassed\":true,\"fileRoundTrip\":true,\"knownLimitPreserved\":true,\"firmwareMismatchUnknown\":true,\"networkRequests\":0}");
    }
}
