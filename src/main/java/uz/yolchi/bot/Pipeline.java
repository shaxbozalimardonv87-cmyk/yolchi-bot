package uz.yolchi.bot;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import uz.yolchi.poc.core.DeliveryPolicy;

@Service
public class Pipeline {
  public record Incoming(
      long account,
      long chat,
      long message,
      Long sender,
      String username,
      Instant sent,
      String text,
      String link,
      Long replyTo,
      boolean edit,
      long editedAt) {}

  private final com.fasterxml.jackson.databind.ObjectMapper json;
  private final Db db;
  private final PayloadVault vault;
  private final Classifier classifier;
  private final TransactionTemplate tx;
  private final Alerts alerts;
  private final ReviewLearning learning;
  private final ConversationContext conversation;
  private final GeminiClient gemini;
  private final ClassificationSamples samples;

  public Pipeline(
      Db db,
      PayloadVault vault,
      Classifier classifier,
      TransactionTemplate tx,
      Alerts alerts,
      ReviewLearning learning,
      ConversationContext conversation,
      GeminiClient gemini,
      ClassificationSamples samples,
      com.fasterxml.jackson.databind.ObjectMapper json) {
    this.json = json;
    this.db = db;
    this.vault = vault;
    this.classifier = classifier;
    this.tx = tx;
    this.alerts = alerts;
    this.learning = learning;
    this.conversation = conversation;
    this.gemini = gemini;
    this.samples = samples;
  }

  public void accept(Incoming in) {
    accept(in, false, null, null,null);
  }

  public void acceptAdmitted(Incoming in, String category, String eventKey,String reason) {
    accept(in, true, category, eventKey,reason);
  }

  private void accept(Incoming in, boolean admitted, String initialCategory, String suppliedHash,String initialReason) {
    if (in.text == null || in.text.length() > 32768) return;
    tx.executeWithoutResult(
        s -> {
          // Lock source for the whole transaction: manual OFF cannot race an admission.
          var sources =
              db.rows(
                  "select * from sources where chat_id=? and account_id=? for update",
                  in.chat,
                  in.account);
          if (sources.isEmpty()) return;
          var source = sources.getFirst();
          if (!admitted && !(boolean) source.get("enabled")) return;
          if (db.count(
                  "select count(*) from monitoring where chat_id=? and started_at<=? and"
                      + " (stopped_at is null or stopped_at>?)",
                  in.chat,
                  Timestamp.from(in.sent),
                  Timestamp.from(in.sent))
              == 0) return;
          var existing =
              db.rows(
                  "select * from messages where account_id=? and chat_id=? and message_id=? for"
                      + " update",
                  in.account,
                  in.chat,
                  in.message);
          String eventHash = suppliedHash == null ? Auth.hash(in.text) : suppliedHash;
          Map<String, Object> old = existing.isEmpty() ? null : existing.getFirst();
          if (old != null && (boolean) old.get("deleted")) return;
          if (old == null && db.count(
                  "select count(*) from inbox where account_id=? and chat_id=? and message_id=?"
                      + " and event_key='source-delete'",
                  in.account, in.chat, in.message) > 0) return;
          if (old != null && eventHash.equals(old.get("event_hash"))) return;
          // Replayed older new events never overwrite a known edit.
          if (old != null && !in.edit) return;
          if (old != null && in.edit && in.editedAt < Db.num(old.get("telegram_edit_at"))) return;
          UUID id = old == null ? UUID.randomUUID() : (UUID) old.get("id");
          if (old != null) samples.removeForMessage(id);
          long revision = old == null ? 1 : Db.num(old.get("revision")) + 1;
          Long route = source.get("route_id") == null ? null : Db.num(source.get("route_id"));
          String reply = replyContext(in);
          var result =
              initialCategory != null
                      && !Set.of("CUSTOMER_REQUEST", "UNCERTAIN").contains(initialCategory)
                  ? new Classifier.Result(initialCategory, 1, List.of(), initialReason==null?"Qabuldagi aniq rad etish":initialReason)
                  : classifier.classify(in.text, route, reply, false);
          boolean keep = Set.of("CUSTOMER_REQUEST", "UNCERTAIN").contains(result.category());
          UUID payloadKey = keep ? UUID.randomUUID() : null;
          byte[] payload = keep ? vault.seal(payloadKey, in.text) : null;
          if (old != null && old.get("payload") != null)
            db.update(
                "insert into revisions(id,message_id,revision,payload,payload_key,category) values"
                    + " (?,?,?,?,?,?) on conflict do nothing",
                UUID.randomUUID(),
                id,
                old.get("revision"),
                old.get("payload"),
                old.get("payload_key"),
                old.get("category"));
          db.update(
              "insert into"
                  + " messages(id,account_id,chat_id,message_id,sender_id,username,sent_at,revision,event_hash,category,payload,payload_key,source_link,rule_version)"
                  + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?) on"
                  + " conflict(account_id,chat_id,message_id) do update set"
                  + " revision=excluded.revision,event_hash=excluded.event_hash,category=excluded.category,payload=excluded.payload,payload_key=excluded.payload_key,sender_id=excluded.sender_id,username=excluded.username,rule_version=excluded.rule_version",
              id,
              in.account,
              in.chat,
              in.message,
              keep ? in.sender : null,
              keep ? in.username : null,
              Timestamp.from(in.sent),
              revision,
              eventHash,
              result.category(),
              payload,
              payloadKey,
              keep ? in.link : null,
              result.version());
          db.update("update messages set telegram_edit_at=?,classification_reason=? where id=?", in.editedAt,result.reason(), id);
          db.update("update sources set last_seen=now() where chat_id=?", in.chat);
          db.update(
              "update reviews set state='SUPERSEDED' where message_id=? and state='PENDING'", id);
          if (result.category().equals("UNCERTAIN")) {
            db.update("update deliveries set state='WAITING_REVIEW',version=version+1 where request_id in(select request_id from request_sources where message_id=?) and state in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED')",id);
            db.update(
                "insert into reviews(message_id,revision,predicted_category,predicted_reason) values (?,?,'UNCERTAIN',?) on conflict(message_id) do"
                    + " update set"
                    + " revision=excluded.revision,state='PENDING',decided_by=null,decided_at=null,created_at=now(),predicted_category=excluded.predicted_category,predicted_reason=excluded.predicted_reason",
                id,
                revision,result.reason());
            if(gemini.enabled()) db.update("insert into gemini_review_jobs(message_id,revision) values (?,?) on conflict do nothing",id,revision);
            return;
          }
          if (!keep) {
            samples.store(id, revision, result.category(), result.reason(), in.text);
            db.update(
                "update deliveries set state='CANCELLED',version=version+1 where request_id"
                    + " in(select request_id from request_sources where message_id=?) and state in"
                    + " ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",
                id);
            db.update("delete from edit_jobs where message_id=?", id);
            db.update(
                "update requests set status='CANCELLED' where id in(select request_id from"
                    + " request_sources where message_id=?)",
                id);
            // Previously accepted customer originals remain legitimate request history; rejected
            // review texts do not.
            purgeReviewHistory(id);
            return;
          }
          saveAnalysis(id, revision, result);
          conversation.attach(id,reply);
          // Retain every observed revision, but do not notify for whitespace/case-only edits.
          if (old != null && "CUSTOMER_REQUEST".equals(old.get("category"))
              && old.get("payload") != null
              && Classifier.normalize(in.text).equals(Classifier.normalize(
                  vault.open((UUID) old.get("payload_key"), (byte[]) old.get("payload"))))) return;
          if (old != null
              && db.count("select count(*) from request_sources where message_id=?", id) > 0) {
            db.update(
                "insert into edit_jobs(message_id,due_at,revision) values (?,now()+interval '60"
                    + " seconds',?) on conflict(message_id) do update set"
                    + " revision=excluded.revision",
                id,
                revision);
          } else createRequests(id, result);
        });
  }

  public String replyContext(Incoming incoming) {return conversation.resolve(incoming);}

  public void deleted(long account, long chat, long message) {
    tx.executeWithoutResult(s -> {
      if (db.rows("select chat_id from sources where account_id=? and chat_id=? for update",
          account, chat).isEmpty()) return;
      var deleted = db.rows(
          "update messages set deleted=true where account_id=? and chat_id=? and message_id=?"
              + " and not deleted returning id,sender_id",
          account, chat, message);
      if (deleted.isEmpty()) {
        // An admitted message can still be waiting for the classifier when Telegram deletes it.
        db.update(
            "insert into inbox(id,account_id,chat_id,message_id,event_key,metadata,category,state,completed_at)"
                + " select ?,account_id,chat_id,message_id,'source-delete','{}'::jsonb,'OTHER','DONE',now()"
                + " from inbox where account_id=? and chat_id=? and message_id=? and state='PENDING'"
                + " limit 1 on conflict do nothing",
            UUID.randomUUID(), account, chat, message);
        return;
      }
      var row = deleted.getFirst();
      UUID id = (UUID) row.get("id");
      samples.removeForMessage(id);
      if (row.get("sender_id") != null)
        db.jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, row.get("sender_id"));
      db.update("update reviews set state='SUPERSEDED' where message_id=? and state='PENDING'", id);
      var cancelled = db.rows(
          "update requests r set status='CANCELLED' where r.id in"
              + " (select request_id from request_sources where message_id=?) and not exists"
              + " (select 1 from request_sources rs join messages m on m.id=rs.message_id"
              + " where rs.request_id=r.id and not m.deleted) returning r.id",
          id);
      for (var request : cancelled)
        db.update(
            "update deliveries set state='CANCELLED',version=version+1 where request_id=? and state"
                + " in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",
            request.get("id"));
    });
  }

  public record ManualTrip(Long origin, Long destination, Integer passengers, String time) {}

  public void review(
      UUID id,
      long revision,
      boolean approve,
      Long routeOverride,
      List<ManualTrip> manual,
      Auth.Actor actor) {
    review(id, revision, approve, routeOverride, manual, actor, null);
  }

  public void review(UUID id, long revision, boolean approve, Long routeOverride,
      List<ManualTrip> manual, Auth.Actor actor, String category) {
    actor.require("review");
    String decision = category == null ? (approve ? "CUSTOMER_REQUEST" : "OTHER") : category;
    if (!Set.of("CUSTOMER_REQUEST", "DRIVER_OFFER", "ADVERTISEMENT", "OTHER").contains(decision)
        || approve != decision.equals("CUSTOMER_REQUEST"))
      throw new ApiError(400, "Qaror turini tekshiring");
    tx.executeWithoutResult(
        s -> {
          var message =
              db.one(
                  "select m.*,r.predicted_category as review_prediction,r.predicted_reason as review_reason from messages m join reviews r on r.message_id=m.id where m.id=? and"
                      + " r.state='PENDING' and r.revision=? for update of m,r",
                  id,
                  revision);
          if (Db.num(message.get("revision")) != revision)
            throw new ApiError(409, "Xabar tahrirlangan. Qayta oching");
          String text = vault.open((UUID) message.get("payload_key"), (byte[]) message.get("payload"));
          if (approve) {
            Long route = routeOverride;
            if (route == null) {
              Object value =
                  db.one("select route_id from sources where chat_id=?", message.get("chat_id"))
                      .get("route_id");
              if (value != null) route = Db.num(value);
            }
            var result = classifier.classify(text, route, null, true);
            if (manual != null && !manual.isEmpty()) {
              if (manual.size() > 10) throw new ApiError(400, "Ko‘pi bilan 10 ta safar kiriting");
              List<Classifier.Trip> trips = new ArrayList<>();
              for (var part : manual) {
                if (part.origin != null) db.one("select id from regions where id=?", part.origin);
                if (part.destination != null)
                  db.one("select id from regions where id=?", part.destination);
                if (part.origin != null && part.origin.equals(part.destination))
                  throw new ApiError(400, "Safar hududlari turli bo‘lsin");
                if (part.passengers != null && (part.passengers < 1 || part.passengers > 100))
                  throw new ApiError(400, "Yo‘lovchilar soni noto‘g‘ri");
                if (part.time != null && part.time.length() > 100)
                  throw new ApiError(400, "Vaqt maydoni uzun");
                trips.add(
                    new Classifier.Trip(
                        part.origin,
                        part.destination,
                        route,
                        part.origin != null && part.destination != null,
                        part.passengers,
                        part.time,
                        Auth.hash(
                            part.origin
                                + ":"
                                + part.destination
                                + ":"
                                + part.passengers
                                + ":"
                                + part.time
                                + ":"
                                + Classifier.normalize(text))));
              }
              result =
                  new Classifier.Result(
                      "CUSTOMER_REQUEST", result.version(), trips, "Admin aniqlashtirdi");
            }
            if (!result.category().equals("CUSTOMER_REQUEST"))
              throw new ApiError(
                  422, "Safarlarni aniqlashtiring; matndagi bir nechta yo‘nalish ajratilmadi");
            saveAnalysis(id, revision, result);
            db.update("update messages set category='CUSTOMER_REQUEST' where id=?", id);
            if (db.count("select count(*) from request_sources where message_id=?", id) > 0)
              db.update(
                  "insert into edit_jobs values (?,now(),?) on conflict(message_id) do update set"
                      + " revision=excluded.revision,due_at=now()",
                  id,
                  revision);
            else createRequests(id, result);
          } else {
            vault.eraseAfterCommit((UUID) message.get("payload_key"));
            db.update(
                "update messages set"
                    + " category=?,payload=null,payload_key=null,sender_id=null,username=null"
                    + " where id=?",
                decision, id);
            purgeReviewHistory(id);
            db.update("delete from edit_jobs where message_id=?", id);
            db.update(
                "update requests set status='CANCELLED' where id in(select request_id from"
                    + " request_sources where message_id=?)",
                id);
            db.update(
                "update deliveries set state='CANCELLED' where request_id in(select request_id from"
                    + " request_sources where message_id=?) and state in"
                    + " ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",
                id);
          }
          db.update("insert into filter_feedback(message_id,revision,predicted_category,predicted_reason,final_category,actor) values (?,?,?,?,?,?) on conflict(message_id,revision) do nothing",
              id,revision,message.get("review_prediction"),message.get("review_reason"),decision,actor.id());
          db.update("update messages set classification_reason=? where id=?","Admin qarori: "+decision,id);
          // Generic legacy 'not customer' decisions have no trustworthy subtype to learn.
          if (category != null || approve)
            learning.remember(id, revision, text, decision, actor.id());
          db.update(
              "update reviews set state=?,decided_by=?,decided_at=now() where message_id=?",
              approve ? "APPROVED" : "REJECTED",
              actor.id(),
              id);
          db.audit(actor.id(), approve ? "REVIEW_APPROVE" : "REVIEW_" + decision, id);
        });
  }

  public void correct(UUID id,long revision,String category,Auth.Actor actor) {
    actor.require("review");
    if(!Set.of("DRIVER_OFFER","ADVERTISEMENT","OTHER").contains(category)) throw new ApiError(400,"Tuzatish turini tanlang");
    tx.executeWithoutResult(status->{
      var message=db.one("select * from messages where id=? and revision=? and category='CUSTOMER_REQUEST' and payload is not null for update",id,revision);
      if(db.count("select count(*) from filter_feedback where message_id=? and revision=?",id,revision)>0)
        throw new ApiError(409,"Bu tahrirga qaror berilgan");
      db.update("insert into reviews(message_id,revision,predicted_category,predicted_reason) values (?,?,'CUSTOMER_REQUEST',?) on conflict(message_id) do update set revision=excluded.revision,state='PENDING',decided_by=null,decided_at=null,predicted_category=excluded.predicted_category,predicted_reason=excluded.predicted_reason",
          id,revision,message.get("classification_reason"));
      review(id,revision,false,null,null,actor,category);
    });
  }

  /** Apply only to the exact still-pending revision; never treat AI output as admin training. */
  boolean applyGemini(UUID id,long revision,GeminiClient.Decision decision) {
    if(decision==null || !decision.certain() || decision.category().equals("UNCERTAIN")) return false;
    return Boolean.TRUE.equals(tx.execute(status->{
      var rows=db.rows("select m.* from messages m join reviews r on r.message_id=m.id where m.id=? and m.revision=? and r.revision=? and r.state='PENDING' and not m.deleted and m.payload is not null for update of m,r",id,revision,revision);
      if(rows.isEmpty()) return false;
      var m=rows.getFirst();
      String original=vault.open((UUID)m.get("payload_key"),(byte[])m.get("payload"));
      // A relayed order may be genuine, but its sender is another bot. Without verified
      // original-customer identity, neither reject it nor forward it as the bot's customer.
      if(Classifier.relayedOrder(original)) return false;
      // A short reply about fitting into a car lacks the offer/request context.
      String normalizedReply=Classifier.normalize(original).replaceAll("[^\\p{L}]+"," ").strip();
      if(normalizedReply.matches("(?s).*(?:sigadi|sigmaydi|sigmayman|sigmadim).*")) return false;
      String category=switch(decision.category()) {case "CUSTOMER" -> "CUSTOMER_REQUEST";case "DRIVER" -> "DRIVER_OFFER";case "ADVERTISEMENT" -> "ADVERTISEMENT";case "OTHER" -> "OTHER";default -> "";};
      if(category.isEmpty())return false;
      if(category.equals("CUSTOMER_REQUEST")) {
        String text=vault.open((UUID)m.get("payload_key"),(byte[])m.get("payload"));
        Object value=db.one("select route_id from sources where chat_id=?",m.get("chat_id")).get("route_id");
        var result=classifier.classify(text,value==null?null:Db.num(value),null,true);
        if(!result.category().equals("CUSTOMER_REQUEST") || result.trips().size()!=1 || result.trips().getFirst().origin()==null || result.trips().getFirst().destination()==null) return false;
        saveAnalysis(id,revision,result);
        db.update("update messages set category='CUSTOMER_REQUEST',classification_reason='Gemini: mijoz' where id=?",id);
        if(db.count("select count(*) from request_sources where message_id=?",id)>0)
          db.update("insert into edit_jobs values (?,now(),?) on conflict(message_id) do update set revision=excluded.revision,due_at=now()",id,revision);
        else createRequests(id,result);
      } else {
        samples.store(id,revision,category,"Gemini: "+category,original);
        vault.eraseAfterCommit((UUID)m.get("payload_key"));
        db.update("update messages set category=?,classification_reason=?,payload=null,payload_key=null,sender_id=null,username=null where id=?",category,"Gemini: "+category,id);
        purgeReviewHistory(id);
        db.update("delete from edit_jobs where message_id=?",id);
        db.update("update requests set status='CANCELLED' where id in(select request_id from request_sources where message_id=?)",id);
        db.update("update deliveries set state='CANCELLED' where request_id in(select request_id from request_sources where message_id=?) and state in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",id);
      }
      learning.rememberGemini(id,revision,original,category,
          m.get("sender_id")==null?null:Db.num(m.get("sender_id")),Db.num(m.get("chat_id")));
      db.update("update reviews set state=?,decided_by=null,decided_at=now() where message_id=?",category.equals("CUSTOMER_REQUEST")?"APPROVED":"REJECTED",id);
      return true;
    }));
  }

  private void createRequests(UUID messageId, Classifier.Result result) {
    var m = db.one("select * from messages where id=?", messageId);
    Long sender = m.get("sender_id") == null ? null : Db.num(m.get("sender_id"));
    Instant sent = ((Timestamp) m.get("sent_at")).toInstant();
    if (sender != null)
      db.jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, sender);
    var parents=db.rows("select r.id from conversation_links c join request_sources rs on rs.message_id=c.parent_id join requests r on r.id=rs.request_id where c.message_id=? and c.same_author and r.sender_id=? and r.status='ACTIVE' for update of r",messageId,sender);
    if(parents.size()==1 && result.trips().size()==1) {
      UUID request=(UUID)parents.getFirst().get("id");var trip=result.trips().getFirst();
      db.update("insert into request_sources values (?,?) on conflict do nothing",request,messageId);
      var previous=db.one("select origin,destination,passengers,travel_time from requests where id=?",request);
      if(Objects.equals(previous.get("origin"),trip.origin()) && Objects.equals(previous.get("destination"),trip.destination())
          && Objects.equals(previous.get("passengers"),trip.passengers()) && Objects.equals(previous.get("travel_time"),trip.time())
          && !ConversationContext.contactReply(vault.open((UUID)m.get("payload_key"),(byte[])m.get("payload")))) return;
      db.update("update conversation_links set delivery_revision=(select coalesce(max(revision),0)+1 from deliveries where request_id=?) where message_id=? and delivery_revision is null",request,messageId);
      db.update("update requests set latest_message=?,origin=?,destination=?,context_route=?,direction_known=?,passengers=?,travel_time=?,fingerprint=? where id=?",
          messageId,trip.origin(),trip.destination(),trip.contextRoute(),trip.directionKnown(),trip.passengers(),trip.time(),trip.fingerprint(),request);
      db.update("insert into edit_jobs values (?,now(),?) on conflict(message_id) do update set revision=excluded.revision,due_at=now()",messageId,m.get("revision"));
      return;
    }
    int part = 0;
    for (var trip : result.trips()) {
      UUID request = null;
      if (sender != null) {
        var matches =
            db.rows(
                "select r.id from requests r where sender_id=? and fingerprint=? and"
                    + " status='ACTIVE' and first_sent_at>? and first_sent_at<? and not"
                    + " exists(select 1 from request_sources rs join messages mm on"
                    + " mm.id=rs.message_id where rs.request_id=r.id and mm.sent_at>=?) order by"
                    + " first_sent_at limit 1",
                sender,
                trip.fingerprint(),
                Timestamp.from(sent.minusSeconds(1800)),
                Timestamp.from(sent.plusSeconds(1800)),
                Timestamp.from(sent.plusSeconds(1800)));
        if (!matches.isEmpty()) request = (UUID) matches.getFirst().get("id");
        if (request == null) request = similarRequest(sender, sent, trip, m);
      }
      boolean fresh = request == null;
      if (fresh) {
        request = UUID.randomUUID();
        db.update(
            "insert into"
                + " requests(id,sender_id,origin,destination,context_route,direction_known,passengers,travel_time,fingerprint,first_sent_at,latest_message,part)"
                + " values (?,?,?,?,?,?,?,?,?,?,?,?)",
            request,
            sender,
            trip.origin(),
            trip.destination(),
            trip.contextRoute(),
            trip.directionKnown(),
            trip.passengers(),
            trip.time(),
            trip.fingerprint(),
            Timestamp.from(sent),
            messageId,
            part);
      }
      db.update(
          "insert into request_sources values (?,?) on conflict do nothing", request, messageId);
      db.update(
          "update requests set first_sent_at=least(first_sent_at,?) where id=?",
          Timestamp.from(sent),
          request);
      if (fresh) route(request, trip, m, "REQUEST", 1, null);
      part++;
    }
  }

  private UUID similarRequest(long sender, Instant sent, Classifier.Trip trip, Map<String, Object> message) {
    // Candidate matching is restricted to the same known author and precisely the same trip.
    // Incomplete or ambiguous destinations are kept separate rather than guessed.
    if (trip.origin() == null || trip.destination() == null || !trip.directionKnown()) return null;
    var candidates = db.rows(
        "select r.id,m.payload,m.payload_key from requests r join messages m on m.id=r.latest_message"
        + " where r.sender_id=? and r.status='ACTIVE' and r.origin=? and r.destination=?"
        + " and r.direction_known=? and r.passengers is not distinct from ? and r.travel_time is not distinct from ?"
        + " and r.first_sent_at>? and r.first_sent_at<? and m.payload is not null"
        + " and not exists(select 1 from request_sources rs join messages mm on mm.id=rs.message_id"
        + " where rs.request_id=r.id and mm.sent_at>=?) order by r.first_sent_at limit 51",
        sender, trip.origin(), trip.destination(), trip.directionKnown(), trip.passengers(), trip.time(),
        Timestamp.from(sent.minusSeconds(1800)), Timestamp.from(sent.plusSeconds(1800)), Timestamp.from(sent.plusSeconds(1800)));
    if (candidates.size() > 50) return null;
    String current = vault.open((UUID) message.get("payload_key"), (byte[]) message.get("payload"));
    UUID found = null;
    for (var candidate : candidates) {
      String previous = vault.open((UUID) candidate.get("payload_key"), (byte[]) candidate.get("payload"));
      if (SimilarRequest.matches(previous, current)) {
        if (found != null) return null;
        found = (UUID) candidate.get("id");
      }
    }
    return found;
  }

  private void route(
      UUID request,
      Classifier.Trip trip,
      Map<String, Object> message,
      String kind,
      long revision,
      Instant due) {
    var routes = classifier.destinations(trip);
    Set<Long> seen = new HashSet<>();
    if (routes.isEmpty()) {
      String fallback = db.setting("fallback");
      if (fallback.isBlank()) {
        db.update("update requests set status='WAITING_CONFIGURATION' where id=?", request);
        alerts.raise("fallback_missing", "Zaxira guruhi sozlanmagan. So‘rovlar saqlanmoqda.");
        return;
      }
      enqueue(
          request,
          null,
          Long.parseLong(fallback),
          kind,
          revision,
          format(trip, message),
          due,
          null);
    }
    for (var route : routes) {
      long chat = Db.num(route.get("destination"));
      if (seen.add(chat))
        enqueue(
            request,
            Db.num(route.get("id")),
            chat,
            kind,
            revision,
            format(trip, message),
            due,
            null);
      db.update(
          "insert into delivery_routes(delivery_id,route_id) select id,? from deliveries where"
              + " request_id=? and chat_id=? and kind=? and revision=? on conflict do nothing",
          route.get("id"),
          request,
          chat,
          kind,
          revision);
    }
  }

  public UUID enqueue(
      UUID request,
      Long route,
      long chat,
      String kind,
      long revision,
      String body,
      Instant due,
      Long reply) {
    CustomerContact.Target contact=null;
    if(request!=null && Set.of("REQUEST","UPDATE").contains(kind)) {
      var message=db.one("select m.sender_id,m.username,m.source_link from requests r join messages m on m.id=r.latest_message where r.id=?",request);
      contact=CustomerContact.target(message);
      body=CustomerContact.render(body,contact.url()).text();
    }
    List<String> parts = DeliveryPolicy.split(body, 4000);
    int part = 0;
    UUID first=null;
    for (String text : parts) {
      UUID id = UUID.randomUUID();
      byte[] encrypted = vault.seal(id, text);
      int added =
          db.update(
              "insert into"
                  + " deliveries(id,request_id,route_id,chat_id,kind,revision,part,body,payload_key,due_at,reply_to,contact_url,contact_fallback_url)"
                  + " values (?,?,?,?,?,?,?,?,?,?,?,?,?) on conflict do nothing",
              id,
              request,
              route,
              chat,
              kind,
              revision,
              part++,
              encrypted,
              id,
              Timestamp.from(due == null ? Instant.now() : due),
              reply,
              contact==null?null:contact.url(),
              contact==null?null:contact.fallback());
      if (added > 0 && first == null) first=id;
      if (added == 0) vault.eraseAfterCommit(id);
      else if (route != null)
        db.update("insert into delivery_routes values (?,?) on conflict do nothing", id, route);
    }
    return first;
  }

  private String name(Long id) {
    return id == null
        ? "Noma’lum"
        : String.valueOf(db.one("select name from regions where id=?", id).get("name"));
  }

  private String format(Classifier.Trip trip, Map<String, Object> m) {
    String direction =
        name(trip.origin()) + (trip.directionKnown() ? " → " : " ↔ ") + name(trip.destination());
    String text = vault.open((UUID) m.get("payload_key"), (byte[]) m.get("payload"));
    var previous=db.rows("select parent.payload,parent.payload_key from conversation_links c join messages parent on parent.id=c.parent_id where c.message_id=? and parent.payload is not null",m.get("id"));
    String previousText=previous.isEmpty()?"":"\n\nOldingi xabar:\n"+vault.open((UUID)previous.getFirst().get("payload_key"),(byte[])previous.getFirst().get("payload"));
    String contact=CustomerContact.label(CustomerContact.target(m).url());
    String source =
        (String) db.one("select title from sources where chat_id=?", m.get("chat_id")).get("title");
    return "Yangi mijoz\n"
        + direction
        + (trip.contextRoute() != null ? " (manba konteksti)" : "")
        + "\nMijoz: "
        + contact
        + (trip.passengers() != null ? "\nYo‘lovchi: " + trip.passengers() : "")
        + (trip.time() != null ? "\nVaqt: " + trip.time() : "")
        + "\n\nAsl xabar:\n"
        + text
        + previousText
        + "\n\nManba: "
        + source
        + (m.get("source_link") != null ? "\n" + m.get("source_link") : "");
  }

  @Scheduled(fixedDelay = 1000)
  public void edits() {
    try {
      tx.executeWithoutResult(
          s -> {
            var jobs =
                db.rows(
                    "select * from edit_jobs where due_at<=now() order by due_at for update skip"
                        + " locked limit 20");
            for (var job : jobs) {
              UUID id = (UUID) job.get("message_id");
              var m = db.one("select * from messages where id=? for update", id);
              if (!(boolean) m.get("deleted") && m.get("category").equals("CUSTOMER_REQUEST")) {
                var result = readAnalysis(id, Db.num(m.get("revision")));
                var requests =
                    db.rows(
                        "select r.* from requests r join request_sources rs on rs.request_id=r.id"
                            + " where rs.message_id=? order by r.part",
                        id);
                db.rows(
                    "select d.id from deliveries d where request_id in(select request_id from"
                        + " request_sources where message_id=?) for update",
                    id);
                // Wait until an in-flight or UNKNOWN send is resolved before changing its
                // generation.
                if (db.count(
                        "select count(*) from deliveries where request_id in(select request_id from"
                            + " request_sources where message_id=?) and state in"
                            + " ('SENDING','UNKNOWN')",
                        id)
                    > 0) {
                  db.update(
                      "update edit_jobs set due_at=now()+interval '15 seconds' where message_id=?",
                      id);
                  continue;
                }
                for (var r : requests) {
                  UUID request = (UUID) r.get("id");
                  if(!id.equals(r.get("latest_message")) && db.count("select count(*) from conversation_links where message_id=?",r.get("latest_message"))>0) continue;
                  int part = ((Number) r.get("part")).intValue();
                  if (part >= result.trips().size()) {
                    db.update(
                        "update deliveries set state='CANCELLED' where request_id=? and state in"
                            + " ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",
                        request);
                    db.update("update requests set status='CANCELLED' where id=?", request);
                    continue;
                  }
                  var trip = result.trips().get(part);
                  var deliveries =
                      db.rows(
                          "select * from deliveries where request_id=? order by created_at,part for"
                              + " update",
                          request);
                  Set<Long> sent = new HashSet<>();
                  for (var d : deliveries)
                    if (d.get("kind").equals("REQUEST") && d.get("state").equals("SENT"))
                      sent.add(Db.num(d.get("chat_id")));
                  long revision = Db.num(m.get("revision"));
                  var generation=db.rows("select delivery_revision from conversation_links where message_id=? and delivery_revision is not null",id);
                  if(!generation.isEmpty()) revision=Db.num(generation.getFirst().get("delivery_revision"))+revision-1;
                  // If some chunks already arrived, finish that original generation before its
                  // separate update.
                  for (var d : deliveries)
                    if (!sent.contains(Db.num(d.get("chat_id"))) || d.get("kind").equals("UPDATE"))
                      db.update(
                          "update deliveries set state='CANCELLED' where id=? and state in"
                              + " ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW')",
                          d.get("id"));
                  if (sent.isEmpty()) route(request, trip, m, "REQUEST", revision, null);
                  else {
                    for (long chat : sent) {
                      Long reply =
                          db.jdbc.queryForObject(
                              "select min(telegram_message_id) from deliveries where request_id=?"
                                  + " and chat_id=? and state='SENT' and kind='REQUEST'",
                              Long.class,
                              request,
                              chat);
                      enqueue(
                          request,
                          null,
                          chat,
                          "UPDATE",
                          revision,
                          "Yangilanish\n" + format(trip, m),
                          null,
                          reply);
                    }
                    Set<Long> planned = new HashSet<>(sent);
                    for (var d : deliveries) {
                      long chat = Db.num(d.get("chat_id"));
                      if (!planned.contains(chat)
                          && Set.of("PENDING", "RETRY_WAIT", "BLOCKED_PERMISSION", "FAILED", "WAITING_REVIEW")
                              .contains(d.get("state"))) {
                        enqueue(
                            request,
                            d.get("route_id") == null ? null : Db.num(d.get("route_id")),
                            chat,
                            "REQUEST",
                            revision,
                            format(trip, m),
                            null,
                            null);
                        planned.add(chat);
                      }
                    }
                  }
                  db.update(
                      "update requests set"
                          + " latest_message=?,origin=?,destination=?,direction_known=?,passengers=?,travel_time=?,fingerprint=?,status='ACTIVE'"
                          + " where id=?",
                      id,
                      trip.origin(),
                      trip.destination(),
                      trip.directionKnown(),
                      trip.passengers(),
                      trip.time(),
                      trip.fingerprint(),
                      request);
                }
                // Newly added independent trips in an edit are new requests, with their own dedup
                // and routing.
                if (result.trips().size() > requests.size())
                  createAdditionalRequests(id, result, requests.size());
              }
              db.update("delete from edit_jobs where message_id=?", id);
            }
          });
    } catch (Exception e) {
      alerts.raise("edit_worker", "Tahrirlarni qayta ishlashda muammo. Navbat saqlanmoqda.");
    }
  }

  private void saveAnalysis(UUID id, long revision, Classifier.Result result) {
    try {
      db.update(
          "insert into message_analysis values (?,?,?::jsonb) on conflict(message_id,revision) do"
              + " update set analysis=excluded.analysis",
          id,
          revision,
          json.writeValueAsString(result));
    } catch (Exception e) {
      throw new IllegalStateException("Analysis encoding failed");
    }
  }

  private Classifier.Result readAnalysis(UUID id, long revision) {
    try {
      return json.readValue(
          (String)
              db.one(
                      "select analysis::text as value from message_analysis where message_id=? and"
                          + " revision=?",
                      id,
                      revision)
                  .get("value"),
          Classifier.Result.class);
    } catch (Exception e) {
      throw new IllegalStateException("Analysis unavailable");
    }
  }

  private void createAdditionalRequests(UUID id, Classifier.Result result, int offset) {
    var m = db.one("select * from messages where id=?", id);
    // Preserve part indexes when an edit adds trips. Original destinations for existing parts are
    // untouched.
    for (int i = offset; i < result.trips().size(); i++) {
      var trip = result.trips().get(i);
      UUID request = UUID.randomUUID();
      db.update(
          "insert into"
              + " requests(id,sender_id,origin,destination,context_route,direction_known,passengers,travel_time,fingerprint,first_sent_at,latest_message,part)"
              + " values (?,?,?,?,?,?,?,?,?,?,?,?)",
          request,
          m.get("sender_id"),
          trip.origin(),
          trip.destination(),
          trip.contextRoute(),
          trip.directionKnown(),
          trip.passengers(),
          trip.time(),
          trip.fingerprint(),
          m.get("sent_at"),
          id,
          i);
      db.update("insert into request_sources values (?,?)", request, id);
      route(request, trip, m, "REQUEST", Db.num(m.get("revision")), null);
    }
  }

  public void replaceDestination(long routeId, long chat) {
    var rows =
        db.rows(
            "select d.* from deliveries d join delivery_routes b on b.delivery_id=d.id where"
                + " b.route_id=? and d.state in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION','FAILED','WAITING_REVIEW') for"
                + " update of d",
            routeId);
    for (var d : rows) {
      UUID oldId = (UUID) d.get("id");
      long oldChat = Db.num(d.get("chat_id"));
      if (oldChat == chat) continue;
      boolean shared =
          db.count(
                  "select count(*) from delivery_routes where delivery_id=? and route_id<>?",
                  oldId,
                  routeId)
              > 0;
      var existing =
          db.rows(
              "select id from deliveries where request_id=? and chat_id=? and kind=? and revision=?"
                  + " and part=?",
              d.get("request_id"),
              chat,
              d.get("kind"),
              d.get("revision"),
              d.get("part"));
      UUID target;
      if (!existing.isEmpty()) {
        target = (UUID) existing.getFirst().get("id");
        if (!shared)
          db.update("update deliveries set state='CANCELLED',version=version+1 where id=?", oldId);
      } else if (shared) {
        target = UUID.randomUUID();
        byte[] encrypted =
            vault.seal(target, vault.open((UUID) d.get("payload_key"), (byte[]) d.get("body")));
        db.update(
            "insert into"
                + " deliveries(id,request_id,route_id,chat_id,kind,revision,part,body,payload_key)"
                + " values (?,?,?,?,?,?,?,?,?)",
            target,
            d.get("request_id"),
            routeId,
            chat,
            d.get("kind"),
            d.get("revision"),
            d.get("part"),
            encrypted,
            target);
      } else {
        target = oldId;
        db.update(
            "update deliveries set"
                + " chat_id=?,route_id=?,state='PENDING',due_at=now(),error=null,version=version+1"
                + " where id=?",
            chat,
            routeId,
            oldId);
      }
      db.update("delete from delivery_routes where delivery_id=? and route_id=?", oldId, routeId);
      db.update("insert into delivery_routes values (?,?) on conflict do nothing", target, routeId);
      if (shared) db.update("update deliveries set route_id=(select min(route_id) from delivery_routes where delivery_id=?) where id=?", oldId, oldId);
    }
  }

  private void purgeReviewHistory(UUID messageId) {
    for (var row :
        db.rows(
            "select payload_key from revisions where message_id=? and category<>'CUSTOMER_REQUEST'",
            messageId)) vault.eraseAfterCommit((UUID) row.get("payload_key"));
    db.update(
        "delete from revisions where message_id=? and category<>'CUSTOMER_REQUEST'", messageId);
  }

  public void resumeUnconfigured() {
    tx.executeWithoutResult(
        s -> {
          String fallback = db.setting("fallback");
          if (fallback.isBlank()) return;
          for (var r :
              db.rows("select * from requests where status='WAITING_CONFIGURATION' for update")) {
            UUID id = (UUID) r.get("id");
            var m = db.one("select * from messages where id=?", r.get("latest_message"));
            var trip =
                new Classifier.Trip(
                    r.get("origin") == null ? null : Db.num(r.get("origin")),
                    r.get("destination") == null ? null : Db.num(r.get("destination")),
                    null,
                    (boolean) r.get("direction_known"),
                    (Integer) r.get("passengers"),
                    (String) r.get("travel_time"),
                    (String) r.get("fingerprint"));
            enqueue(id, null, Long.parseLong(fallback), "REQUEST", 1, format(trip, m), null, null);
            db.update("update requests set status='ACTIVE' where id=?", id);
          }
        });
  }
}
