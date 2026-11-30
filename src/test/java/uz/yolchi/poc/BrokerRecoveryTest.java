package uz.yolchi.poc;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import uz.yolchi.poc.broker.*;
import uz.yolchi.poc.core.MessageEvent;
import uz.yolchi.poc.storage.PocStore;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="POC_INTEGRATION",matches="true")
class BrokerRecoveryTest {
    @Autowired PocStore store;
    ReferenceBroker open(String type,UUID run)throws Exception{return type.equals("kafka")?new KafkaReferenceBroker(run):new RabbitReferenceBroker(run);}
    @ParameterizedTest @ValueSource(strings={"kafka","rabbit"})
    void reconnectReplaysCommitBeforeAckWithoutDuplicate(String type)throws Exception{
        UUID run=UUID.randomUUID();store.createRun(run,type);
        var e=new MessageEvent(UUID.randomUUID(),run,-100,1,900000,0,42L,Instant.now(),Instant.now(),"Toshkentdan Samarqandga mashina kerak");
        store.ingest(List.of(e));var seen=new AtomicBoolean();
        try(var broker=open(type,run)){
            broker.publish(List.of(new PocStore.Ref(e.id(),e.chatId())));store.confirm(List.of(e.id()));
            long deadline=System.nanoTime()+30_000_000_000L;
            while(!seen.get() && System.nanoTime()<deadline){
                try{broker.consume(id->{store.process(id);seen.set(true);throw new IllegalStateException("Injected failure after DB commit before broker ack");});}
                catch(IllegalStateException expected){if(!seen.get())throw expected;}
            }
        }
        assertThat(seen).isTrue();var replayed=new AtomicBoolean();
        try(var broker=open(type,run)){
            long deadline=System.nanoTime()+30_000_000_000L;
            while(!replayed.get() && System.nanoTime()<deadline)broker.consume(id->{assertThat(store.process(id).newOutcome()).isFalse();replayed.set(true);});
        }
        assertThat(replayed).isTrue();assertThat(store.counts(run)).containsEntry("accepted",1L).containsEntry("requests",1L).containsEntry("deliveries",1L);
    }
}
