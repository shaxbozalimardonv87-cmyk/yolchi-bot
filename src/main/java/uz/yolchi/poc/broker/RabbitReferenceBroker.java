package uz.yolchi.poc.broker;

import com.rabbitmq.client.*;
import uz.yolchi.poc.storage.PocStore.Ref;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

public final class RabbitReferenceBroker implements ReferenceBroker {
    private final Connection connection;
    private final Channel publisher,consumer;
    private final String queue;
    public RabbitReferenceBroker(UUID run) throws Exception {
        var f=new ConnectionFactory();
        f.setHost(System.getenv().getOrDefault("POC_RABBIT_HOST","localhost"));
        f.setPort(Integer.parseInt(System.getenv().getOrDefault("POC_RABBIT_PORT","55673")));
        f.setUsername(System.getenv().getOrDefault("POC_RABBIT_USER","yolchi_poc"));
        f.setPassword(System.getenv().getOrDefault("POC_RABBIT_PASSWORD","local_poc_only"));
        f.setConnectionTimeout(10000); f.setAutomaticRecoveryEnabled(false);
        connection=f.newConnection("yolchi-poc"); publisher=connection.createChannel(); consumer=connection.createChannel();
        queue="yolchi-poc-"+run;
        publisher.queueDeclare(queue,true,false,false,Map.of("x-queue-type","quorum"));
        publisher.confirmSelect(); consumer.basicQos(100);
    }
    @Override public void publish(List<Ref> refs) throws Exception {
        for(var ref:refs) publisher.basicPublish("",queue,MessageProperties.PERSISTENT_TEXT_PLAIN,
            ref.id().toString().getBytes(StandardCharsets.UTF_8));
        publisher.waitForConfirmsOrDie(30000);
    }
    @Override public void consume(Consumer<UUID> process) throws Exception {
        int count=0;
        while(count++<100){
            var response=consumer.basicGet(queue,false);
            if(response==null){if(count==1)Thread.sleep(10);break;}
            process.accept(UUID.fromString(new String(response.getBody(),StandardCharsets.UTF_8)));
            consumer.basicAck(response.getEnvelope().getDeliveryTag(),false);
        }
    }
    @Override public String description(){return "RabbitMQ: persistent references, quorum queue, publisher confirms, manual ack, 1 local member";}
    @Override public void close() throws Exception {consumer.close();publisher.close();connection.close();}
}
