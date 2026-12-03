import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceengine.*;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.devicemonitor.MonitorSnapshot;
import com.vjstb.ledscheme.devicemanager.ManagerData;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;

/** Short, reproducible simulation workload; measures this JVM, never hardware or production throughput. */
public final class MonitorLoadProbe {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    static long engineThreads(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("AVE-DeviceEngine-")).count();}
    static long heap(){return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();}
    static Long cpu(){return ProcessHandle.current().info().totalCpuDuration().map(Duration::toNanos).orElse(null);}
    static DeviceAdapterFactory factory(String id,AtomicInteger opens,AtomicInteger closes,AtomicLong polls) {
        return new DeviceAdapterFactory(){
            public String id(){return "monitor-fixture";}
            public String sourceKind(){return "simulation";}
            public Set<String> capabilities(){return Set.of("ports","system.cpu");}
            public Profile profile(){return new Profile("monitor-fixture","1","fixture",Set.of("Simulation"),Set.of("1"));}
            public Adapter connect(Cancellation cancel){
                opens.incrementAndGet();
                return new Adapter(){
                    long tick;
                    public Sample poll(Cancellation cancel)throws Exception{
                        cancel.check();Thread.sleep(2);polls.incrementAndGet();tick++;
                        var fields=new LinkedHashMap<String,Field>();
                        for(int port=1;port<=16;port++){
                            fields.put("port."+port+".link",new Field("up",null,"observed",1000,null,null));
                            fields.put("port."+port+".ready",new Field(port==16,null,"observed",1000,null,null));
                            fields.put("port."+port+".active",new Field(false,null,"observed",1000,null,null));
                            fields.put("port."+port+".receivers",new Field(null,"count","unknown",1000,"fixture_no_receiver_data",null));
                        }
                        fields.put("system.cpu.percent",new Field(tick%100,"%","observed",1000,null,null));
                        return new Sample(id,"fixture",fields,new Identity("Simulation","1"));
                    }
                    public List<Port> ports(){
                        var ports=new ArrayList<Port>();
                        for(int p=1;p<=16;p++)ports.add(new Port("out"+p,"Port "+p,"LED_DATA",
                                Map.of("link","port."+p+".link","backupReady","port."+p+".ready","backupActive","port."+p+".active","receiverCount","port."+p+".receivers")));
                        return ports;
                    }
                    public void close(){closes.incrementAndGet();}
                };
            }
        };
    }
    @SuppressWarnings("unchecked")
    static Map<String,Object> scenario(int count)throws Exception {
        var opens=new AtomicInteger();var closes=new AtomicInteger();var polls=new AtomicLong();
        var first=new ArrayList<DeviceRegistry.Lease>();var second=new ArrayList<DeviceRegistry.Lease>();
        long baselineThreads=engineThreads(),heapStart=heap(),peakHeap=heapStart,peakThreads=baselineThreads;
        Long cpuStart=null,cpuEnd=null;long start=0,elapsed=0,sharedPolls=0;var durations=new ArrayList<Long>();
        try(var registry=new DeviceRegistry(64,4,250,2000)){
            for(int i=0;i<count;i++){
                String id="sim:monitor:"+i;var target=new DeviceRegistry.Target(id,"fixture:"+i,"anonymous");var factory=factory(id,opens,closes,polls);
                first.add(registry.acquire(target,factory));second.add(registry.acquire(target,factory));
            }
            long ready=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while(((List<?>)registry.snapshot().get("devices")).size()<count&&System.nanoTime()<ready)Thread.sleep(5);
            require(((List<?>)registry.snapshot().get("devices")).size()==count,"Devices did not populate");
            require(opens.get()==count,"Two consumers created duplicate collectors");
            require(((Number)registry.status().get("consumerCount")).intValue()==2*count,"Lease count mismatch");
            cpuStart=cpu();start=System.nanoTime();long pollsStart=polls.get();
            for(int sample=0;sample<40;sample++){
                long begin=System.nanoTime();var cache=registry.snapshot();var monitor=MonitorSnapshot.read(cache);var manager=ManagerData.devices(cache);
                durations.add(System.nanoTime()-begin);
                require(monitor.devices().size()==count&&manager.size()==count,"Consumer list mismatch");
                var ids=manager.stream().map(ManagerData.Device::id).collect(java.util.stream.Collectors.toSet());
                for(var device:monitor.devices()){
                    require(ids.contains(device.id()),"Consumers disagree on identity");
                    var port=device.ports().getLast();
                    require(Boolean.TRUE.equals(device.metric(port,"backupReady").value()),"Ready flag missing");
                    require(Boolean.FALSE.equals(device.metric(port,"backupActive").value()),"Invented backup active");
                    require(device.metric(port,"receiverCount").value()==null,"Invented receiver count");
                    require(device.coverage()==MonitorSnapshot.Coverage.PARTIAL,"Unknown data hidden");
                }
                peakHeap=Math.max(peakHeap,heap());peakThreads=Math.max(peakThreads,engineThreads());Thread.sleep(250);
            }
            elapsed=System.nanoTime()-start;cpuEnd=cpu();sharedPolls=polls.get()-pollsStart;
            for(var lease:first)lease.close();require(closes.get()==0,"First consumer stopped shared collectors");
            require(((Number)registry.status().get("consumerCount")).intValue()==count,"Remaining consumer count");
            for(var lease:second)lease.close();
            require(closes.get()==count,"Final leases did not close every collector");
            require(((List<?>)registry.snapshot().get("devices")).isEmpty(),"Closed devices remain cached");
        }
        long stopped=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(engineThreads()!=baselineThreads&&System.nanoTime()<stopped)Thread.sleep(5);
        require(engineThreads()==baselineThreads,"Engine workers leaked");
        durations.sort(Long::compare);var result=new LinkedHashMap<String,Object>();
        result.put("devices",count);result.put("consumersPerDevice",2);result.put("fieldsPerDevice",65);result.put("physicalPortsPerDevice",16);
        result.put("pollIntervalMs",250);result.put("simulatedReadDelayMs",2);result.put("samples",durations.size());result.put("elapsedMs",elapsed/1e6);
        result.put("sourcePolls",sharedPolls);result.put("connects",opens.get());result.put("closes",closes.get());
        result.put("snapshotAndBothProjectionsMs",Map.of("p50",durations.get(durations.size()/2)/1e6,"p95",durations.get((int)Math.ceil(durations.size()*.95)-1)/1e6,"max",durations.getLast()/1e6));
        result.put("processCpuMs",cpuStart!=null&&cpuEnd!=null?(cpuEnd-cpuStart)/1e6:null);
        result.put("processCpuPercentOfOneCore",cpuStart!=null&&cpuEnd!=null?100d*(cpuEnd-cpuStart)/elapsed:null);
        result.put("heapBeforeBytes",heapStart);result.put("peakSampledHeapBytes",peakHeap);result.put("peakEngineThreads",peakThreads);result.put("engineThreadsAfter",engineThreads());
        result.put("simulationOnly",true);result.put("networkStarted",false);result.put("screensControlled",false);return result;
    }
    public static void main(String[] args)throws Exception {
        Path run=Path.of(args[0]);Files.createDirectory(run);var results=new ArrayList<Map<String,Object>>();
        for(int count:new int[]{30,50}){var result=scenario(count);results.add(result);System.out.println(new ObjectMapper().writeValueAsString(result));}
        var report=Map.of("javaVersion",System.getProperty("java.version"),"logicalProcessors",Runtime.getRuntime().availableProcessors(),
                "kind","short-simulation-profile","hostAndDeviceAcceptance",false,"results",results);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);
    }
}
