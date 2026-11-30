package uz.yolchi.poc.broker;

import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import uz.yolchi.poc.storage.PocStore.Ref;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class KafkaReferenceBroker implements ReferenceBroker {
    private final KafkaProducer<String,String> producer;
    private final KafkaConsumer<String,String> consumer;
    private final String topic;
    public KafkaReferenceBroker(UUID run) throws Exception {
        String servers=System.getenv().getOrDefault("POC_KAFKA_SERVERS","localhost:59092");
        topic="yolchi-poc-"+run;
        Properties p=new Properties(); p.put("bootstrap.servers",servers);
        try(var admin=Admin.create(p)) {
            if(!admin.listTopics().names().get(15,TimeUnit.SECONDS).contains(topic))
                admin.createTopics(List.of(new NewTopic(topic,4,(short)1).configs(Map.of("min.insync.replicas","1"))))
                    .all().get(20,TimeUnit.SECONDS);
        }
        p.put("key.serializer",StringSerializer.class); p.put("value.serializer",StringSerializer.class);
        p.put("acks","all"); p.put("enable.idempotence","true"); p.put("delivery.timeout.ms","30000");
        p.put("max.block.ms","30000"); p.put("request.timeout.ms","10000"); p.put("linger.ms","5"); p.put("client.id","yolchi-poc-producer");
        producer=new KafkaProducer<>(p);
        Properties c=new Properties(); c.put("bootstrap.servers",servers);
        c.put("key.deserializer",StringDeserializer.class); c.put("value.deserializer",StringDeserializer.class);
        c.put("group.id",topic); c.put("enable.auto.commit","false"); c.put("auto.offset.reset","earliest");
        c.put("max.poll.records","100"); c.put("client.id","yolchi-poc-consumer");
        consumer=new KafkaConsumer<>(c); consumer.subscribe(List.of(topic));
    }
    @Override public void publish(List<Ref> refs) throws Exception {
        var futures=new ArrayList<java.util.concurrent.Future<RecordMetadata>>();
        for(var ref:refs) futures.add(producer.send(new ProducerRecord<>(topic,Long.toString(ref.chatId()),ref.id().toString())));
        for(var future:futures) future.get(35,TimeUnit.SECONDS);
    }
    @Override public void consume(Consumer<UUID> process) {
        var records=consumer.poll(Duration.ofMillis(100));
        for(var r:records) process.accept(UUID.fromString(r.value()));
        if(!records.isEmpty()) consumer.commitSync(); // DB outcomes committed before broker offset.
    }
    @Override public String description(){return "Kafka: acks=all, idempotent producer, manual commit, 4 partitions, 1 local replica";}
    @Override public void close(){consumer.close(Duration.ofSeconds(5));producer.close(Duration.ofSeconds(5));}
}
