package uz.yolchi.bot;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class Publisher {
  static final String PRIOR_BLOCKS = """
      prior.chat_id=d.chat_id and prior.request_id=d.request_id and prior.id<>d.id and (
        (prior.kind=d.kind and prior.revision=d.revision
          and prior.part<d.part and prior.state<>'SENT')
        or (d.kind='UPDATE' and prior.kind='REQUEST' and prior.state not in ('SENT','CANCELLED'))
      )
      """;
  private final java.util.concurrent.ExecutorService workers =
      java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
  private final java.util.concurrent.Semaphore concurrent = new java.util.concurrent.Semaphore(24);

  @jakarta.annotation.PreDestroy
  public void shutdown() {
    workers.shutdown();
    try {
      if (!workers.awaitTermination(40, java.util.concurrent.TimeUnit.SECONDS))
        workers.shutdownNow();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      workers.shutdownNow();
    }
  }

  @Scheduled(fixedDelay = 20)
  public void dispatch() {
    if (api.configured() && concurrent.tryAcquire())
      workers.submit(
          () -> {
            try {
              send();
            } finally {
              concurrent.release();
            }
          });
  }

  private final Db db;
  private final TransactionTemplate tx;
  private final BotApi api;
  private final PayloadVault vault;
  private final Alerts alerts;
  private final Pipeline pipeline;
  private final Auth auth;

  public Publisher(
      Db db,
      TransactionTemplate tx,
      BotApi api,
      PayloadVault vault,
      Alerts alerts,
      Pipeline pipeline,
      Auth auth) {
    this.db = db;
    this.tx = tx;
    this.api = api;
    this.vault = vault;
    this.alerts = alerts;
    this.pipeline = pipeline;
    this.auth = auth;
  }

  public void send() {
    if (!api.configured()) return;
    try {
      Map<String, Object> row =
          tx.execute(
              s -> {
                if (!Boolean.TRUE.equals(
                    db.jdbc.queryForObject(
                        "select pg_try_advisory_xact_lock(91234561)", Boolean.class))) return null;
                // An interrupted customer send may already have arrived; duplicates are accepted.
                db.update("update deliveries set state='RETRY_WAIT',error='AUTO_RETRY_UNCONFIRMED',due_at=now()+interval '5 seconds',version=version+1 where state='SENDING' and kind='REQUEST' and attempted_at<now()-interval '45 seconds' and exists(select 1 from requests r where r.id=deliveries.request_id and r.status='ACTIVE')");
                int stale =
                    db.update(
                        "update deliveries set state='UNKNOWN',error='PROCESS_INTERRUPTED' where"
                            + " state='SENDING' and attempted_at<now()-interval '45 seconds'");
                if (stale > 0)
                  alerts.raise("unknown_delivery", "Yuborish natijasi noaniq. Qo‘lda tekshiring.");
                var pause = db.rows("select value from settings where key='global_pause_until'");
                if (!pause.isEmpty()
                    && Instant.parse((String) pause.getFirst().get("value")).isAfter(Instant.now()))
                  return null;
                int global = Integer.parseInt(db.setting("global_per_second")),
                    group = Integer.parseInt(db.setting("per_group_per_minute"));
                if (db.count(
                        "select count(*) from rate_reservations where reserved_at>now()-interval '1"
                            + " second'")
                    >= global) return null;
                var available =
                    db.rows(
                        "select d.* from deliveries d where state in ('PENDING','RETRY_WAIT') and"
                            + " due_at<=now() and not exists(select 1 from deliveries prior where "
                            + Publisher.PRIOR_BLOCKS + ")"
                            + " and not exists(select 1 from rate_reservations"
                            + " recent where recent.chat_id=d.chat_id and"
                            + " recent.reserved_at>now()-interval '1 second') and (select count(*) from rate_reservations"
                            + " r where r.chat_id=d.chat_id and reserved_at>now()-interval '60"
                            + " seconds')<? order by coalesce((select max(reserved_at) from"
                            + " rate_reservations r where"
                            + " r.chat_id=d.chat_id),'1970-01-01'::timestamptz),d.created_at,d.part"
                            + " for update skip locked limit 1",
                        group);
                if (available.isEmpty()) return null;
                var d = available.getFirst();
                db.update("insert into rate_reservations(chat_id) values (?)", d.get("chat_id"));
                db.update(
                    "update deliveries set state='SENDING',attempted_at=now(),attempts=attempts+1"
                        + " where id=?",
                    d.get("id"));
                return d;
              });
      if (row == null) return;
      var body = new HashMap<String, Object>();
      body.put("chat_id", row.get("chat_id"));
      String text=vault.open((UUID) row.get("payload_key"), (byte[]) row.get("body"));
      boolean contactHeader=row.get("request_id")!=null && Db.num(row.get("part"))==0
          && Set.of("REQUEST","UPDATE").contains(row.get("kind"));
      var rendered=contactHeader ? CustomerContact.render(text,(String)row.get("contact_url"))
          : new CustomerContact.Rendered(text,List.of());
      body.put("text",rendered.text());
      if(!rendered.entities().isEmpty()) body.put("entities",rendered.entities());
      if(contactHeader) {
        var sourceKeyboard=CustomerContact.sourceKeyboard((String)row.get("contact_fallback_url"));
        if(!sourceKeyboard.isEmpty()) body.put("reply_markup",sourceKeyboard);
      }
      body.put("link_preview_options", Map.of("is_disabled", true));
      if (row.get("reply_to") != null)
        body.put(
            "reply_parameters",
            Map.of("message_id", row.get("reply_to"), "allow_sending_without_reply", true));
      if (row.get("kind").equals("MENU"))
        body.put("reply_markup",MiniAppRecovery.keyboard(
            System.getenv().getOrDefault("YOLCHI_MINI_APP_URL",""),Db.num(row.get("chat_id"))==auth.owner()));
      for (var picker : TelegramPicker.values())
        if (picker.deliveryKind().equals(row.get("kind")))
          body.put("reply_markup", picker.keyboard());
      var result = api.call("sendMessage", body);
      boolean sourceContactApplied=false;
      if(result.ok() && result.result()!=null && result.result().path("message_id").asLong()>0
          && contactHeader && CustomerContact.isProfile((String)row.get("contact_url"))
          && !CustomerContact.linkPreserved(result.result(),(String)row.get("contact_url"))) {
        // Telegram may silently omit an inaccessible user mention even on a successful send.
        // Edit that same message; never resend a delivered customer request.
        var fallback=CustomerContact.render(text,(String)row.get("contact_fallback_url"));
        var correction=new HashMap<String,Object>(body);
        correction.remove("reply_parameters");correction.remove("entities");
        correction.put("message_id",result.result().path("message_id").asLong());
        correction.put("text",fallback.text());
        if(!fallback.entities().isEmpty()) correction.put("entities",fallback.entities());
        try {
          var corrected=api.call("editMessageText",correction);
          sourceContactApplied=corrected!=null && corrected.ok();
        } catch(RuntimeException ignored) { /* Existing source button remains available on the sent message. */ }
      }
      boolean persistSourceContact=sourceContactApplied;
      tx.executeWithoutResult(
          s -> {
            String state;
            String error = null;
            if (result.ok()
                && result.result() != null
                && result.result().path("message_id").asLong() > 0) {
              state = "SENT";
              alerts.resolve("publisher");
              if(persistSourceContact)
                db.update("update deliveries set contact_url=contact_fallback_url where id=?",row.get("id"));
              db.update(
                  "update deliveries set telegram_message_id=? where id=?",
                  result.result().path("message_id").asLong(),
                  row.get("id"));
              alerts.resolve("destination_" + row.get("chat_id"));
            } else if (result.code() == 429) {
              state = "RETRY_WAIT";
              int wait = Math.max(1, result.retryAfter());
              Instant due = Instant.now().plusSeconds(wait);
              db.update(
                  "update deliveries set due_at=? where id=?", Timestamp.from(due), row.get("id"));
              db.update(
                  "insert into settings values ('global_pause_until',?) on conflict(key) do update"
                      + " set value=excluded.value",
                  due.toString());
              error = "RATE_LIMIT";
            } else if (result.code() == 403) {
              state = "BLOCKED_PERMISSION";
              error = "TELEGRAM_" + result.code();
              alerts.raise(
                  "destination_" + row.get("chat_id"),
                  "Guruh yoki shaxsiy chatga yuborish rad etildi. Navbatni tekshiring.");
              db.update(
                  "update routes set access='BLOCKED' where destination=?", row.get("chat_id"));
            } else if (result.code()==400 && result.migrateToChatId()<0
                && result.migrateToChatId()!=Db.num(row.get("chat_id"))) {
              long oldChat=Db.num(row.get("chat_id"));
              long newChat=result.migrateToChatId();
              db.update("update settings set value=? where key='fallback' and value=?", Long.toString(newChat), Long.toString(oldChat));
              db.update("update routes set destination=? where destination=?", newChat, oldChat);
              db.update("update deliveries set chat_id=?,due_at=now() where id=?", newChat,row.get("id"));
              state="RETRY_WAIT";error="CHAT_MIGRATED";
            } else if(result.code()==400 && row.get("contact_fallback_url")!=null && contactHeader && !rendered.entities().isEmpty()
                && CustomerContact.isProfile((String)row.get("contact_url"))) {
              // An HTTP 400 is a definite rejection. Retry once without the profile link.
              // Unknown/timeout outcomes never take this path.
              state="RETRY_WAIT";error="PROFILE_LINK_UNAVAILABLE";
              db.update("update deliveries set contact_url=contact_fallback_url,due_at=now()+interval '1 second' where id=?",row.get("id"));
            } else if(result.code()>=400&&result.code()<500){
              org.slf4j.LoggerFactory.getLogger(Publisher.class).warn("Telegram rejected delivery: HTTP {}, profile link {}, source link {}",result.code(),CustomerContact.isProfile((String)row.get("contact_url")),row.get("contact_fallback_url")!=null);
              String reason = result.description() == null ? "" : result.description().toLowerCase(Locale.ROOT);
              String detail = reason.contains("chat not found") ? "CHAT_NOT_FOUND"
                  : reason.contains("message is too long") ? "MESSAGE_TOO_LONG"
                  : reason.contains("text must be non-empty") || reason.contains("message text is empty") ? "EMPTY_TEXT"
                  : reason.contains("can't parse entities") ? "INVALID_ENTITIES"
                  : reason.contains("button_url_invalid") || reason.contains("wrong http url") ? "INVALID_BUTTON_URL"
                  : reason.contains("reply message not found") ? "REPLY_NOT_FOUND"
                  : reason.contains("message thread not found") ? "THREAD_NOT_FOUND"
                  : (reason.contains("migrate") || reason.contains("upgraded to a supergroup")) ? "CHAT_MIGRATED" : "OTHER_BAD_REQUEST";
              state="FAILED";error="TELEGRAM_"+result.code()+"_"+detail;
              alerts.raise("delivery_invalid","Telegram yuborishni aniq rad etdi. Xabarni tekshirish kerak.");
            } else if ("REQUEST".equals(row.get("kind"))
                && db.count("select count(*) from requests where id=? and status='ACTIVE'",row.get("request_id"))>0) {
              state = "RETRY_WAIT"; error = "AUTO_RETRY_UNCONFIRMED";
              long attempts=Db.num(row.get("attempts"))+1;
              long delay=attempts<=2?5:attempts<=4?15:60;
              db.update("update deliveries set due_at=now()+(? * interval '1 second') where id=?",delay,row.get("id"));
              if(attempts>=3) alerts.raiseOnce("delivery_retry", "Mijoz xabarini yuborish tasdiqlanmadi. Bot qayta urinmoqda.");
            } else {
              state = "UNKNOWN";
              error = "UNCONFIRMED_RESPONSE";
              alerts.raise("unknown_delivery", "Yuborilgan bo‘lishi mumkin bo‘lgan xabar bor. Qo‘lda tekshiring.");
            }
            db.update(
                "update deliveries set state=?,error=? where id=? and state='SENDING'",
                state,
                error,
                row.get("id"));
            if(db.count("select count(*) from deliveries where state in ('RETRY_WAIT','SENDING') and error='AUTO_RETRY_UNCONFIRMED'")==0)
              alerts.resolve("delivery_retry");
          });
    } catch (Exception e) {
      org.slf4j.LoggerFactory.getLogger(Publisher.class).error("Publisher failed: {}",e.getClass().getSimpleName());
      alerts.raise(
          "publisher", "Yuborish moduli yoki matn ombori bilan muammo. Navbat saqlanmoqda.");
    }
  }

  static final int NOTIFICATION_LOCK = 91234562;

  @Scheduled(fixedDelay = 10000)
  public void notifications() {
    try {
      tx.executeWithoutResult(
          s -> {
            if (!Boolean.TRUE.equals(
                db.jdbc.queryForObject(
                    "select pg_try_advisory_xact_lock(?)", Boolean.class, NOTIFICATION_LOCK))) return;
            alerts.reconcileDeliveryReviews();
            List<Long> recipients =
                new ArrayList<>(
                    db.rows("select user_id from team where active and role='SUPERADMIN'").stream()
                        .map(r -> Db.num(r.get("user_id")))
                        .toList());
            if (auth.owner() > 0) recipients.add(auth.owner());
            for (var alert : db.rows("select * from alerts where (active or code not in"
                + " ('unknown_delivery','delivery_invalid'))"
                + " and (active or code not like 'source_%' or exists(select 1 from alert_receipts r"
                + " join deliveries d on d.id=r.delivery_id where r.alert_id=alerts.id"
                + " and d.state in ('SENT','UNKNOWN')))"
                + " order by updated_at desc limit 100"))
              for (long user : recipients) {
                if (db.count(
                        "select count(*) from alert_receipts where alert_id=? and user_id=? and"
                            + " updated_at>=?",
                        alert.get("id"),
                        user,
                        alert.get("updated_at"))
                    > 0) continue;
                pipeline.enqueue(
                    null,
                    null,
                    user,
                    "ALERT",
                    1,
                    "Yolchi Bot\n" + alert.get("summary"),
                    null,
                    null);
                var delivery =
                    db.one(
                        "select id from deliveries where chat_id=? and kind='ALERT' order by"
                            + " created_at desc limit 1",
                        user);
                db.update(
                    "insert into alert_receipts values (?,?,?,?) on conflict(alert_id,user_id) do"
                        + " update set"
                        + " updated_at=excluded.updated_at,delivery_id=excluded.delivery_id",
                    alert.get("id"),
                    user,
                    alert.get("updated_at"),
                    delivery.get("id"));
              }
          });
    } catch (Exception ignored) {
      /* Database outage: retry next tick; never log payloads. */
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void housekeeping() {
    vault.removeUnreferenced(db);
    db.update("delete from gemini_learning_examples where created_at<now()-interval '30 days'");
    db.update("delete from rate_reservations where reserved_at<now()-interval '2 minutes'");
    db.update("delete from sessions where expires_at<now()");
    db.update("delete from auth_replays where expires_at<now()");
  }

  @Scheduled(fixedDelay = 60000)
  public void permissions() {
    if (!api.configured()) return;
    for (var row :
        db.rows(
            "select distinct chat_id from deliveries where state='BLOCKED_PERMISSION' and chat_id<0"
                + " limit 20"))
      try {
        long chat = Db.num(row.get("chat_id"));
        api.verifyDestination(chat);
        db.update(
            "update deliveries set state='PENDING',due_at=now(),error=null where chat_id=? and"
                + " state='BLOCKED_PERMISSION'",
            chat);
        db.update("update routes set access='OK' where destination=?", chat);
        alerts.resolve("destination_" + chat);
      } catch (Exception ignored) {
      }
  }
}
