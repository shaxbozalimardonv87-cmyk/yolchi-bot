package uz.yolchi.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Durable admission ledger. Broker carries UUID references only; the database remains the recovery
 * authority.
 */
@Service
public class Ingress {
  private final Db db;
  private final PayloadVault vault;
  private final Classifier classifier;
  private final TransactionTemplate tx;
  private final ObjectMapper json;
  private final Pipeline pipeline;
  private final Alerts alerts;
  private final ExecutorService workers;

  public Ingress(
      Db db,
      PayloadVault vault,
      Classifier classifier,
      TransactionTemplate tx,
      ObjectMapper json,
      Pipeline pipeline,
      Alerts alerts,
      @org.springframework.beans.factory.annotation.Value("${YOLCHI_INGRESS_WORKERS:4}") int concurrency) {
    this.db = db;
    this.vault = vault;
    this.classifier = classifier;
    this.tx = tx;
    this.json = json;
    this.pipeline = pipeline;
    this.alerts = alerts;
    if (concurrency < 1 || concurrency > 12) throw new IllegalArgumentException("Ingress workers must be 1..12");
    workers = Executors.newFixedThreadPool(concurrency, Thread.ofVirtual().name("ingress-", 0).factory());
  }

  public void accept(Pipeline.Incoming in) {
    if (in.text() == null || in.text().length() > 32768) return;
    tx.executeWithoutResult(
        s -> {
          var source =
              db.rows(
                  "select * from sources where chat_id=? and account_id=? and enabled for update",
                  in.chat(),
                  in.account());
          if (source.isEmpty()) return;
          if (db.count(
                  "select count(*) from monitoring where chat_id=? and started_at<=? and"
                      + " (stopped_at is null or stopped_at>?)",
                  in.chat(),
                  Timestamp.from(in.sent()),
                  Timestamp.from(in.sent()))
              == 0) return;
          String eventKey = Auth.hash(in.editedAt() + ":" + in.text());
          if (db.count(
                  "select count(*) from inbox where account_id=? and chat_id=? and message_id=? and"
                      + " event_key=?",
                  in.account(),
                  in.chat(),
                  in.message(),
                  eventKey)
              > 0) return;
          Object route = source.getFirst().get("route_id");
          var result =
              classifier.classify(in.text(), route == null ? null : Db.num(route), pipeline.replyContext(in), false);
          boolean keep = Set.of("CUSTOMER_REQUEST", "UNCERTAIN").contains(result.category());
          boolean sample = Set.of("DRIVER_OFFER", "ADVERTISEMENT").contains(result.category());
          UUID id = UUID.randomUUID();
          var metadata =
              new Pipeline.Incoming(
                  in.account(),
                  in.chat(),
                  in.message(),
                  keep ? in.sender() : null,
                  keep ? in.username() : null,
                  in.sent(),
                  "",
                  keep ? in.link() : null,
                  in.replyTo(),
                  in.edit(),
                  in.editedAt());
          try {
            db.update(
                "insert into"
                    + " inbox(id,account_id,chat_id,message_id,event_key,metadata,payload,category,classification_reason)"
                    + " values (?,?,?,?,?,?::jsonb,?,?,?)",
                id,
                in.account(),
                in.chat(),
                in.message(),
                eventKey,
                json.writeValueAsString(metadata),
                (keep || sample) ? vault.seal(id, in.text()) : null,
                result.category(),result.reason());
          } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Ingress encoding failed");
          }
        });
  }

  public void excludedMedia(long account,long chat,long message,Instant sent){
    tx.executeWithoutResult(s->{
      var sources=db.rows("select chat_id from sources where account_id=? and chat_id=? and enabled for update",account,chat);
      if(sources.isEmpty()||db.count("select count(*) from monitoring where chat_id=? and started_at<=? and (stopped_at is null or stopped_at>?)",chat,Timestamp.from(sent),Timestamp.from(sent))==0)return;
      if(db.update("insert into excluded_media(account_id,chat_id,message_id) values (?,?,?) on conflict do nothing",account,chat,message)>0)db.update("update sources set media_count=media_count+1,last_seen=now() where chat_id=?",chat);
    });
  }

  public void process(UUID id) {
    tx.executeWithoutResult(
        s -> {
          var rows =
              db.rows(
                  "select *,metadata::text as metadata_text from inbox where id=? and"
                      + " state='PENDING' and due_at<=now() for update skip locked",
                  id);
          if (rows.isEmpty()) return;
          var row = rows.getFirst();
          // A per-chat admission order prevents an older queued revision overtaking its edit.
          if (db.count(
                  "select count(*) from inbox where chat_id=? and state='PENDING' and"
                      + " received_at<?",
                  row.get("chat_id"),
                  row.get("received_at"))
              > 0) return;
          try {
            var meta = json.readValue((String) row.get("metadata_text"), Pipeline.Incoming.class);
            String text =
                row.get("payload") != null ? vault.open(id, (byte[]) row.get("payload")) : "";
            pipeline.acceptAdmitted(
                new Pipeline.Incoming(
                    meta.account(),
                    meta.chat(),
                    meta.message(),
                    meta.sender(),
                    meta.username(),
                    meta.sent(),
                    text,
                    meta.link(),
                    meta.replyTo(),
                    meta.edit(),
                    meta.editedAt()),
                (String) row.get("category"),
                (String) row.get("event_key"),(String) row.get("classification_reason"));
            db.update(
                "update inbox set state='DONE',payload=null,metadata='{}'::jsonb,completed_at=now()"
                    + " where id=?",
                id);
            vault.eraseAfterCommit(id);
          } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Ingress decoding failed");
          }
        });
  }

  @Scheduled(fixedDelay = 50)
  public void drain() {
    if (workers.isShutdown()) return;
    // Preserve per-chat admission order, while independent chats can use separate DB connections.
    Map<Long, List<UUID>> chats = new LinkedHashMap<>();
    for (var row : db.rows("select id,chat_id from inbox where state='PENDING' and due_at<=now() order by received_at limit 200"))
      chats.computeIfAbsent(Db.num(row.get("chat_id")), ignored -> new ArrayList<>()).add((UUID) row.get("id"));
    List<Callable<Void>> tasks = new ArrayList<>();
    for (var ids : chats.values()) tasks.add(() -> { for (UUID id : ids) processSafely(id); return null; });
    try {
      for (var task : workers.invokeAll(tasks)) task.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException e) {
      alerts.raise("ingress_worker", "Kiruvchi navbat ishlovchisi uzildi. Saqlangan xabarlar qayta tekshiriladi.");
    }
  }

  private void processSafely(UUID id) {
    try {
      process(id);
    } catch (Exception e) {
      db.update("update inbox set attempts=attempts+1,due_at=now()+interval '15 seconds' where id=? and state='PENDING'", id);
      alerts.raise("ingress_worker", "Kiruvchi xabar qayta ishlanmadi. Shifrlangan navbat saqlandi.");
    }
  }

  @jakarta.annotation.PreDestroy
  public void stop() {
    workers.shutdown();
    try { if (!workers.awaitTermination(30, TimeUnit.SECONDS)) workers.shutdownNow(); }
    catch (InterruptedException e) { workers.shutdownNow(); Thread.currentThread().interrupt(); }
  }
}
