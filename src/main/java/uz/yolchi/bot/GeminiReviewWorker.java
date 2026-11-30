package uz.yolchi.bot;

import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** External inference is outside database transactions and independent of ingress workers. */
@Service
public class GeminiReviewWorker {
  private record Job(UUID id,long revision,String text,int attempts) {}
  private final Db db;private final PayloadVault vault;private final GeminiClient client;
  private final Pipeline pipeline;private final TransactionTemplate tx;private final int minimumInterval;
  private final ExecutorService executor=Executors.newSingleThreadExecutor(Thread.ofVirtual().name("gemini-review-",0).factory());
  private final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
  public GeminiReviewWorker(Db db,PayloadVault vault,GeminiClient client,Pipeline pipeline,TransactionTemplate tx,
      @Value("${GEMINI_MIN_INTERVAL_SECONDS:5}") int minimumInterval) {
    this.db=db;this.vault=vault;this.client=client;this.pipeline=pipeline;this.tx=tx;
    if(minimumInterval<0 || minimumInterval>3600)throw new IllegalArgumentException("Invalid Gemini request interval");
    this.minimumInterval=minimumInterval;
  }
  @Scheduled(fixedDelay=1000)
  void dispatch(){
    if(!client.enabled() || executor.isShutdown() || !busy.compareAndSet(false,true))return;
    executor.submit(()->{try{processOne();}finally{busy.set(false);}});
  }
  void processOne(){
    if(!client.enabled())return;
    Job job=tx.execute(status->{
      db.jdbc.queryForObject("select pg_advisory_xact_lock(91234567)",Object.class);
      if(db.count("select count(*) from settings where key='gemini_next_request_at' and value::timestamptz>now()")>0)return null;
      db.update("update gemini_review_jobs set state='PENDING',outcome='retry_interrupted',due_at=now() where state='PROCESSING' and attempts<3 and attempted_at<now()-interval '2 minutes'");
      db.update("update gemini_review_jobs set state='FALLBACK',outcome='interrupted',completed_at=now() where state='PROCESSING' and attempts>=3 and attempted_at<now()-interval '2 minutes'");
      var rows=db.rows("select j.message_id,j.revision,j.attempts,m.payload,m.payload_key,r.state as review_state,m.revision as current_revision,m.deleted from gemini_review_jobs j join messages m on m.id=j.message_id join reviews r on r.message_id=m.id where j.state='PENDING' and j.due_at<=now() order by j.due_at,j.created_at for update of j skip locked limit 1");
      if(rows.isEmpty())return null;
      var row=rows.getFirst();UUID id=(UUID)row.get("message_id");long revision=Db.num(row.get("revision"));
      if(!"PENDING".equals(row.get("review_state")) || Db.num(row.get("current_revision"))!=revision || (boolean)row.get("deleted") || row.get("payload")==null){
        db.update("update gemini_review_jobs set state='FALLBACK',outcome='not_eligible',completed_at=now() where message_id=? and revision=?",id,revision);return null;
      }
      String text=vault.open((UUID)row.get("payload_key"),(byte[])row.get("payload"));
      db.update("insert into settings(key,value) values ('gemini_next_request_at',(now()+(? * interval '1 second'))::text) on conflict(key) do update set value=excluded.value",minimumInterval);
      db.update("update gemini_review_jobs set state='PROCESSING',attempted_at=now(),attempts=attempts+1 where message_id=? and revision=?",id,revision);
      return new Job(id,revision,text,((Number)row.get("attempts")).intValue()+1);
    });
    if(job==null)return;
    GeminiClient.Decision decision;
    try {decision=client.classify(job.text());}
    catch(GeminiClient.Retryable error) {
      int base=error.rateLimited?(job.attempts()==1?30:60):(job.attempts()==1?2:4);
      int delay=(int)Math.min((long)Integer.MAX_VALUE,(long)Math.max(error.retryAfterSeconds,base)+ThreadLocalRandom.current().nextInt(2));
      tx.executeWithoutResult(status->{
        db.jdbc.queryForObject("select pg_advisory_xact_lock(91234567)",Object.class);
        if(error.rateLimited) db.update("insert into settings(key,value) values ('gemini_next_request_at',(now()+(? * interval '1 second'))::text) on conflict(key) do update set value=greatest(settings.value::timestamptz,excluded.value::timestamptz)::text",delay);
        if(job.attempts()<3) db.update("update gemini_review_jobs set state='PENDING',due_at=now()+(? * interval '1 second'),outcome='retry' where message_id=? and revision=? and state='PROCESSING'",delay,job.id(),job.revision());
        else db.update("update gemini_review_jobs set state='FALLBACK',outcome='retry_exhausted',completed_at=now() where message_id=? and revision=? and state='PROCESSING'",job.id(),job.revision());
      });
      return;
    }
    boolean applied=false;
    try{applied=pipeline.applyGemini(job.id(),job.revision(),decision);}catch(Exception ignored){/* Keep the admin review on failures. */}
    db.update("update gemini_review_jobs set state=?,outcome=?,completed_at=now() where message_id=? and revision=? and state='PROCESSING'",applied?"DONE":"FALLBACK",applied?decision.category():"manual_review",job.id(),job.revision());
  }
  @jakarta.annotation.PreDestroy void stop(){executor.shutdownNow();}
}
