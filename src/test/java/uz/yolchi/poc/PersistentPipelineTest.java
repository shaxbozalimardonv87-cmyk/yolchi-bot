package uz.yolchi.poc;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import uz.yolchi.poc.core.MessageEvent;
import uz.yolchi.poc.storage.PocStore;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="POC_INTEGRATION",matches="true")
class PersistentPipelineTest {
    @Autowired PocStore store;
    @Autowired JdbcTemplate jdbc;
    UUID run;Instant t=Instant.parse("2026-01-01T00:00:00Z");
    @BeforeEach void setup(){run=UUID.randomUUID();store.createRun(run,"test");}
    MessageEvent event(long chat,long seq,Long sender,Instant time,String text){return new MessageEvent(UUID.randomUUID(),run,chat,seq,seq*1024,0,sender,time,Instant.now(),text);}
    void process(MessageEvent... events){store.ingest(List.of(events));for(var e:events)store.process(e.id());}
    @Test void databaseCheckpointWaitsForOutOfOrderConfirm(){
        var a=event(1,1,1L,t,"salom");var b=event(1,2,1L,t,"salom");var c=event(1,3,1L,t,"salom");store.ingest(List.of(a,b,c));
        store.confirm(List.of(c.id()));assertThat(store.checkpoint(run,1)).isZero();
        store.confirm(List.of(a.id()));assertThat(store.checkpoint(run,1)).isEqualTo(1);
        store.confirm(List.of(b.id()));assertThat(store.checkpoint(run,1)).isEqualTo(3);
    }
    @Test void replayAfterCommittedOutcomeDoesNotDuplicate(){
        var e=event(1,1,1L,t,"Toshkentdan Samarqandga mashina kerak");process(e);store.ingest(List.of(e));store.process(e.id());
        assertThat(store.counts(run)).containsEntry("accepted",1L).containsEntry("requests",1L).containsEntry("deliveries",1L);
    }
    @Test void rejectedTextRemovedButUncertainAndCustomerRetained(){
        var reject=event(1,1,1L,t,"odam olaman");var uncertain=event(2,1,2L,t,"boramizmi?");var customer=event(3,1,3L,t,"mashina kerak");process(reject,uncertain,customer);
        assertThat(store.counts(run)).containsEntry("rejectedPayloadsRemaining",0L).containsEntry("uncertain",1L);
        assertThat(jdbc.queryForObject("SELECT payload FROM poc_events WHERE id=?",String.class,reject.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT payload FROM poc_events WHERE id=?",String.class,uncertain.id())).isEqualTo("boramizmi?");
        assertThat(jdbc.queryForObject("SELECT payload FROM poc_events WHERE id=?",String.class,customer.id())).isEqualTo("mashina kerak");
    }
    @Test void definitelyRejectedPayloadNeverReachesDurableDatabase(){
        var e=event(1,1,1L,t,"odam olaman, YOLCHI_EARLY_REJECT_NEVER_PERSISTED");store.ingest(List.of(e));
        assertThat(jdbc.queryForObject("SELECT payload FROM poc_events WHERE id=?",String.class,e.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT sender_id FROM poc_events WHERE id=?",Long.class,e.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT processed FROM poc_events WHERE id=?",Boolean.class,e.id())).isFalse();
        store.process(e.id());assertThat(store.counts(run)).containsEntry("processed",1L).containsEntry("rejected",1L);
    }
    @Test void thirtyMinuteBoundaryDoesNotSlide(){
        String msg="Toshkentdan Samarqandga mashina kerak";
        process(event(1,1,1L,t,msg),event(2,1,1L,t.plusSeconds(1799),msg),event(3,1,1L,t.plusSeconds(1800),msg));
        assertThat(store.counts(run)).containsEntry("requests",2L).containsEntry("deliveries",2L);
    }
    @Test void outOfOrderCustomerPairStillMerges(){
        process(event(2,1,1L,t.plusMillis(10),"mashina kerak"),event(1,1,1L,t,"mashina kerak"));
        assertThat(store.counts(run)).containsEntry("requests",1L);
    }
    @Test void earlierArrivalCannotBridgeAnExistingThirtyMinuteWindow(){
        process(event(1,1,1L,t.plusSeconds(1200),"mashina kerak"),event(2,1,1L,t.plusSeconds(2900),"mashina kerak"),event(3,1,1L,t,"mashina kerak"));
        assertThat(store.counts(run)).containsEntry("requests",2L);
    }
    @Test void differentAndUnknownSendersNeverMerge(){
        process(event(1,1,1L,t,"mashina kerak"),event(2,1,2L,t,"mashina kerak"),event(3,1,null,t,"mashina kerak"),event(4,1,null,t,"mashina kerak"));
        assertThat(store.counts(run)).containsEntry("requests",4L);
    }
    @Test void oppositeDirectionDoesNotMergeEvenThoughDestinationSame(){
        process(event(1,1,1L,t,"Toshkentdan Samarqandga mashina kerak"),event(2,1,1L,t,"Samarqanddan Toshkentga mashina kerak"));
        assertThat(store.counts(run)).containsEntry("requests",2L);
    }
    @Test void concurrentDuplicateConsumersCreateOneOutcome()throws Exception{
        var e=event(1,1,1L,t,"mashina kerak");store.ingest(List.of(e));
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
            var tasks=new ArrayList<Callable<PocStore.Processed>>();for(int i=0;i<8;i++)tasks.add(()->store.process(e.id()));
            for(var f:executor.invokeAll(tasks))f.get();
        }
        assertThat(store.counts(run)).containsEntry("processed",1L).containsEntry("deliveries",1L);
    }
    @Test void monitoringWindowsPersistOffIntervals(){
        store.startMonitoring(run,1,t);store.stopMonitoring(run,1,t.plusSeconds(60));store.startMonitoring(run,1,t.plusSeconds(120));
        assertThat(store.isMonitored(run,1,t.minusSeconds(1))).isFalse();assertThat(store.isMonitored(run,1,t.plusSeconds(60))).isFalse();
        assertThat(store.isMonitored(run,1,t.plusSeconds(120))).isTrue();
    }
    @Test void durableButUnconfirmedEventsRemainRecoverable(){
        var a=event(1,1,1L,t,"salom");var b=event(1,2,1L,t,"salom");store.ingest(List.of(a,b));store.confirm(List.of(b.id()));
        assertThat(store.unconfirmed(run,10)).extracting(PocStore.Ref::id).containsExactly(a.id());
    }
}
