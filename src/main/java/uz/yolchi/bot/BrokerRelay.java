package uz.yolchi.bot;

import com.rabbitmq.client.*;
import jakarta.annotation.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.*;
import org.springframework.stereotype.Component;

@Component
public class BrokerRelay {
  private final Db db;
  private final Ingress ingress;
  private final Alerts alerts;
  private volatile boolean closed;
  private Thread thread;
  private final String mode = System.getenv().getOrDefault("YOLCHI_BROKER", "database");

  public BrokerRelay(Db db, Ingress ingress, Alerts alerts) {
    this.db = db;
    this.ingress = ingress;
    this.alerts = alerts;
  }

  @PostConstruct
  void start() {
    if (mode.equals("database")) return;
    if (!Set.of("kafka", "rabbit").contains(mode))
      throw new IllegalStateException("Unsupported broker");
    thread = Thread.ofPlatform().name("broker-relay").start(this::loop);
  }

  private void loop() {
    while (!closed) {
      try {
        if (mode.equals("kafka")) kafka();
        else rabbit();
      } catch (Exception e) {
        if (closed) return;
        alerts.raise("broker", "Broker ulanishi uzildi. DB navbati orqali ishlash davom etadi.");
        try {
          Thread.sleep(5000);
        } catch (InterruptedException ignored) {
          return;
        }
      }
    }
  }

  private Properties properties() {
    Properties p = new Properties();
    p.put("bootstrap.servers", System.getenv().getOrDefault("YOLCHI_KAFKA_SERVERS", "kafka:9092"));
    return p;
  }

  private void kafka() throws Exception {
    String topic = System.getenv().getOrDefault("YOLCHI_KAFKA_TOPIC", "yolchi-ingress");
    Properties p = properties();
    p.put("key.serializer", StringSerializer.class);
    p.put("value.serializer", StringSerializer.class);
    p.put("acks", "all");
    p.put("enable.idempotence", "true");
    p.put("delivery.timeout.ms", "30000");
    p.put("max.block.ms", "30000");
    Properties c = properties();
    c.put("key.deserializer", StringDeserializer.class);
    c.put("value.deserializer", StringDeserializer.class);
    c.put("group.id", "yolchi-ingress");
    c.put("enable.auto.commit", "false");
    c.put("auto.offset.reset", "earliest");
    c.put("max.poll.records", "200");
    try (var producer = new KafkaProducer<String, String>(p);
        var consumer = new KafkaConsumer<String, String>(c)) {
      consumer.subscribe(List.of(topic));
      while (!closed) {
        for (var row : pending()) {
          producer
              .send(
                  new ProducerRecord<>(
                      topic, row.get("chat_id").toString(), row.get("id").toString()))
              .get(35, TimeUnit.SECONDS);
          mark(row);
        }
        var batch = consumer.poll(Duration.ofMillis(200));
        for (var record : batch) ingress.process(UUID.fromString(record.value()));
        if (!batch.isEmpty()) consumer.commitSync();
        alerts.resolve("broker");
      }
    }
  }

  private void rabbit() throws Exception {
    ConnectionFactory f = new ConnectionFactory();
    f.setUri(System.getenv().getOrDefault("YOLCHI_RABBIT_URI", "amqp://localhost"));
    f.setAutomaticRecoveryEnabled(false);
    f.setConnectionTimeout(10000);
    try (var connection = f.newConnection("yolchi-relay");
        var channel = connection.createChannel()) {
      String queue = "yolchi-ingress";
      channel.queueDeclare(queue, true, false, false, Map.of("x-queue-type", "quorum"));
      channel.confirmSelect();
      channel.basicQos(200);
      while (!closed) {
        for (var row : pending()) {
          channel.basicPublish(
              "",
              queue,
              MessageProperties.PERSISTENT_TEXT_PLAIN,
              row.get("id").toString().getBytes(StandardCharsets.UTF_8));
          channel.waitForConfirmsOrDie(30000);
          mark(row);
        }
        GetResponse response = channel.basicGet(queue, false);
        if (response != null) {
          ingress.process(UUID.fromString(new String(response.getBody(), StandardCharsets.UTF_8)));
          channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
        } else Thread.sleep(100);
        alerts.resolve("broker");
      }
    }
  }

  private List<Map<String, Object>> pending() {
    return db.rows(
        "select id,chat_id from inbox where published_at is null and state='PENDING' order by"
            + " received_at limit 200");
  }

  private void mark(Map<String, Object> row) {
    db.update("update inbox set published_at=now() where id=?", row.get("id"));
  }

  @PreDestroy
  void stop() {
    closed = true;
    if (thread != null) {
      try {
        // Let Kafka close its coordinator with a clear interrupt flag.
        thread.join(40000);
        if (thread.isAlive()) thread.interrupt();
      } catch (InterruptedException e) {
        thread.interrupt();
        Thread.currentThread().interrupt();
      }
    }
  }
}
