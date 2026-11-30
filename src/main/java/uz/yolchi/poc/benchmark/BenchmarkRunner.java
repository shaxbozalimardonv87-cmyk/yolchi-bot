package uz.yolchi.poc.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import uz.yolchi.poc.broker.*;
import uz.yolchi.poc.core.MessageEvent;
import uz.yolchi.poc.storage.PocStore;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;

@Component
public class BenchmarkRunner {
    private final PocStore store;
    public BenchmarkRunner(PocStore store){this.store=store;}
    public void run(String[] args) throws Exception {
        Map<String,String> opts=new HashMap<>();
        for(String a:args){var kv=a.replaceFirst("^--","").split("=",2);if(kv.length==2)opts.put(kv[0],kv[1]);}
        String broker=opts.getOrDefault("broker","kafka");
        if(!Set.of("kafka","rabbit").contains(broker))throw new IllegalArgumentException("Unknown broker");
        int rate=Integer.parseInt(opts.getOrDefault("rate","200")),seconds=Integer.parseInt(opts.getOrDefault("duration","30"));
        if(rate<1||rate>5000||seconds<1||seconds>7200)throw new IllegalArgumentException("Invalid load bounds");
        boolean allCustomers=opts.getOrDefault("mix","mixed").equals("all-customers");
        var shape=new LoadShape(rate,seconds,opts.getOrDefault("profile","constant").equals("burst"));
        UUID run=opts.containsKey("run-id")?UUID.fromString(opts.get("run-id")):UUID.randomUUID();
        boolean recover=Boolean.parseBoolean(opts.getOrDefault("recover","false"));
        long target=shape.totalEvents();
        Path report=Path.of(opts.getOrDefault("report","reports/"+broker+"-"+run+".json"));
        Files.createDirectories(report.toAbsolutePath().getParent());
        store.createRun(run,broker);
        var latency=new LatencyStats(); var samples=new ArrayList<Map<String,Object>>();
        var failure=new AtomicReference<Throwable>(); var stop=new AtomicBoolean();
        long started=System.nanoTime();long submitted=0;long generationFinished=0;
        String error=null;String brokerDescription="";
        try(ReferenceBroker bus=broker.equals("kafka")?new KafkaReferenceBroker(run):new RabbitReferenceBroker(run)){
            brokerDescription=bus.description();
            Thread worker=Thread.ofPlatform().name("poc-consumer").start(()->{
                try{while(!stop.get())bus.consume(id->{var p=store.process(id);if(p.newOutcome())latency.record(p.latencyMillis());});}
                catch(Throwable ex){failure.set(ex);stop.set(true);}
            });
            try{
                if(recover){
                    while(true){var refs=store.unconfirmed(run,100);if(refs.isEmpty())break;bus.publish(refs);store.confirm(refs.stream().map(PocStore.Ref::id).toList());}
                    target=store.counts(run).get("accepted");submitted=target;
                }else{
                    var fixtures=new FixtureGenerator(run,allCustomers);
                    int batchSize=Math.max(1,rate/10);
                    long nextSample=0;
                    // Fix the pacing origin after broker initialization, not during startup.
                    started=System.nanoTime();
                    while(submitted<target){
                        if(failure.get()!=null)throw new IllegalStateException("Consumer failed",failure.get());
                        long due=started+shape.dueNanos(submitted);
                        while(System.nanoTime()<due)LockSupport.parkNanos(Math.min(10_000_000,due-System.nanoTime()));
                        List<MessageEvent> events=new ArrayList<>();
                        for(int j=0;j<batchSize && submitted+j<target;j++)events.add(fixtures.event(submitted+j,Instant.now()));
                        store.ingest(events);
                        var refs=events.stream().map(e->new PocStore.Ref(e.id(),e.chatId())).toList();
                        bus.publish(refs);store.confirm(refs.stream().map(PocStore.Ref::id).toList());
                        submitted+=events.size();
                        long elapsed=(System.nanoTime()-started)/1_000_000_000L;
                        if(elapsed>=nextSample){
                            var sample=new LinkedHashMap<String,Object>();sample.put("seconds",elapsed);sample.putAll(store.counts(run));samples.add(sample);
                            System.out.printf("POC broker=%s run=%s elapsed=%ds submitted=%d pending=%s%n",broker,run,elapsed,submitted,sample.get("pending"));
                            nextSample=elapsed+30;
                        }
                    }
                }
                generationFinished=System.nanoTime();
                long deadline=generationFinished+120_000_000_000L;
                while(store.counts(run).get("processed")<submitted && System.nanoTime()<deadline){
                    if(failure.get()!=null)throw new IllegalStateException("Consumer failed",failure.get());Thread.sleep(100);
                }
            }catch(Throwable ex){error=ex.getClass().getSimpleName(); /* no exception bodies: may contain payload/credentials */}
            finally{stop.set(true);worker.join(35000);if(worker.isAlive())throw new IllegalStateException("Consumer did not stop");
                if(failure.get()!=null)error=failure.get().getClass().getSimpleName();}
        }catch(Throwable ex){error=ex.getClass().getSimpleName();}
        var counts=store.counts(run);
        long expectedCustomer=allCustomers?target:target/10*2+Math.max(0,target%10-8);
        long expectedUncertain=allCustomers?0:target/10+(target%10>7?1:0);
        long expectedRequests=allCustomers?target:target/10+(target%10>8?1:0);
        long end=System.nanoTime();
        double generatedSeconds=(generationFinished==0?end:generationFinished)-started;generatedSeconds/=1e9;
        boolean integrity=error==null && counts.get("accepted")==target && counts.get("confirmed")==target && counts.get("processed")==target
            && counts.get("rejectedPayloadsRemaining")==0;
        boolean oracle=recover || (counts.get("customerEvents")==expectedCustomer && counts.get("uncertain")==expectedUncertain
            && counts.get("requests")==expectedRequests && counts.get("deliveries")==expectedRequests);
        boolean schedule=recover || generatedSeconds<=shape.totalSeconds()*1.05+1; // Declared 5% scheduling tolerance, never hide slow producer.
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("schemaVersion",1);out.put("runId",run.toString());out.put("mode",recover?"recovery":"synthetic");out.put("broker",broker);
        out.put("brokerConfiguration",brokerDescription);out.put("javaVersion",System.getProperty("java.version"));out.put("osArch",System.getProperty("os.arch"));
        out.put("requestedRate",rate);out.put("requestedDurationSeconds",shape.totalSeconds());out.put("profile",shape.burst()?"200x30s -> 300x60s -> 200x30s":"constant");out.put("logicalChats",100);
        out.put("mix",allCustomers?"all-customers":"70% rejected, 10% uncertain, 20% customer events including same-customer pairs");
        out.put("targetEvents",target);out.put("generatedSeconds",generatedSeconds);out.put("achievedSubmissionRate",submitted/Math.max(.001,generatedSeconds));
        out.put("totalSeconds",(end-started)/1e9);out.put("counts",counts);out.put("latency",latency.snapshot());out.put("samples",samples);
        out.put("integrityPassed",integrity);out.put("fixtureOraclePassed",oracle);out.put("loadSchedulePassed",schedule);out.put("errorType",error);
        out.put("limitations",List.of("Synthetic fixture classifier; not production precision/recall", "One broker node, not HA/power-loss proof",
            "Early non-request text is never persisted; later review rejection/backups/TDLib retention G04 remains open", "No real Telegram requests sent", "No real 100-group test"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(report.toFile(),out);
        System.out.printf("POC_RESULT report=%s integrity=%s oracle=%s submitted=%d%n",report,integrity,oracle,submitted);
        if(!integrity||!oracle||!schedule)throw new IllegalStateException("PoC failed; inspect sanitized report");
    }
}
