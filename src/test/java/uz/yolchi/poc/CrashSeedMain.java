package uz.yolchi.poc;

import org.springframework.boot.SpringApplication;
import uz.yolchi.poc.broker.*;
import uz.yolchi.poc.core.MessageEvent;
import uz.yolchi.poc.storage.PocStore;
import java.time.Instant;
import java.util.*;

/** Test-only child process. The operator kills its dedicated Docker container after the ready marker. */
public final class CrashSeedMain {
    public static void main(String[] args)throws Exception {
        UUID run=UUID.fromString(args[0]);String broker=args[1];String point=args[2];
        if(!Set.of("after-db","after-broker").contains(point))throw new IllegalArgumentException("Unknown fault point");
        try(var context=SpringApplication.run(PocApplication.class)){
            var store=context.getBean(PocStore.class);store.createRun(run,broker);
            List<MessageEvent> events=new ArrayList<>();String[] texts={"mashina kerak","odam olaman","boramizmi?"};
            for(int i=0;i<3;i++)events.add(new MessageEvent(UUID.randomUUID(),run,-100, i+1,(i+1)*50000,0,42L,Instant.now(),Instant.now(),texts[i]));
            store.ingest(events);
            if(point.equals("after-broker")){
                try(ReferenceBroker bus=broker.equals("kafka")?new KafkaReferenceBroker(run):new RabbitReferenceBroker(run)){
                    bus.publish(events.stream().map(e->new PocStore.Ref(e.id(),e.chatId())).toList());
                    store.confirm(events.stream().map(MessageEvent::id).toList());
                }
            }
            System.out.println("POC_CRASH_SEED_READY "+run+" "+point);System.out.flush();
            Thread.sleep(600000); // bounded window; only synthetic test state, no Telegram.
        }
    }
}
