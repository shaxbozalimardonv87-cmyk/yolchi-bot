package uz.yolchi.poc.storage;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import uz.yolchi.poc.core.MessageEvent;
import uz.yolchi.poc.core.PocRules;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class PocStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final PocRules rules = new PocRules();
    public PocStore(JdbcTemplate jdbc, TransactionTemplate tx) { this.jdbc = jdbc; this.tx = tx; }
    public void createRun(UUID run, String broker) {
        jdbc.update("INSERT INTO poc_runs(id,broker) VALUES (?,?) ON CONFLICT DO NOTHING", run, broker);
    }
    public void startMonitoring(UUID run, long chat, Instant time) {
        jdbc.update("INSERT INTO poc_monitoring_periods VALUES (?,?,?,NULL)", run, chat, Timestamp.from(time));
    }
    public void stopMonitoring(UUID run, long chat, Instant time) {
        jdbc.update("UPDATE poc_monitoring_periods SET ended_at=? WHERE run_id=? AND chat_id=? AND ended_at IS NULL", Timestamp.from(time), run, chat);
    }
    public boolean isMonitored(UUID run, long chat, Instant originalTime) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM poc_monitoring_periods WHERE run_id=? AND chat_id=?
              AND started_at<=? AND (ended_at IS NULL OR ended_at>?))
            """, Boolean.class, run, chat, Timestamp.from(originalTime), Timestamp.from(originalTime)));
    }
    /** Synthetic PoC: discard definitely rejected content before any durable SQL/WAL or broker write. */
    public void ingest(List<MessageEvent> events) {
        tx.executeWithoutResult(status -> jdbc.batchUpdate("""
            INSERT INTO poc_events(id,run_id,chat_id,observed_seq,message_id,revision,sender_id,sent_at,received_at,payload,category)
            VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (id) DO NOTHING
            """, events, 200, (ps,e) -> {
                var early=rules.classify(e.text(),"samarqand|toshkent").category();
                boolean discard=early!=PocRules.Category.CUSTOMER_REQUEST && early!=PocRules.Category.UNCERTAIN;
                ps.setObject(1,e.id()); ps.setObject(2,e.runId()); ps.setLong(3,e.chatId());
                ps.setLong(4,e.observedSeq()); ps.setLong(5,e.messageId()); ps.setInt(6,e.revision());
                ps.setObject(7,discard?null:e.senderId()); ps.setTimestamp(8,Timestamp.from(e.sentAt()));
                ps.setTimestamp(9,Timestamp.from(e.receivedAt())); ps.setString(10,discard?null:e.text());
                ps.setString(11,discard?early.name():null);
            }));
    }
    public void confirm(List<UUID> ids) {
        tx.executeWithoutResult(s -> jdbc.batchUpdate("UPDATE poc_events SET confirmed=true WHERE id=?",
            ids, 200, (ps,id) -> ps.setObject(1,id)));
    }
    public long checkpoint(UUID run, long chat) {
        Long value = jdbc.queryForObject("""
            SELECT COALESCE(MIN(observed_seq) FILTER (WHERE NOT confirmed)-1, MAX(observed_seq), 0)
            FROM poc_events WHERE run_id=? AND chat_id=?
            """,Long.class,run,chat);
        return value == null ? 0 : value;
    }
    public List<Ref> unconfirmed(UUID run, int limit) {
        return jdbc.query("SELECT id,chat_id FROM poc_events WHERE run_id=? AND NOT confirmed ORDER BY chat_id,observed_seq LIMIT ?",
            (r,n) -> new Ref(r.getObject(1,UUID.class),r.getLong(2)),run,limit);
    }
    public record Ref(UUID id, long chatId) {}
    public record Processed(boolean newOutcome, long latencyMillis) {}
    public Processed process(UUID id) {
        return tx.execute(status -> {
            var rows=jdbc.query("SELECT * FROM poc_events WHERE id=? FOR UPDATE", (r,n) -> new EventRow(
                r.getObject("run_id",UUID.class),r.getLong("chat_id"),r.getObject("sender_id",Long.class),
                r.getTimestamp("sent_at").toInstant(),r.getTimestamp("received_at").toInstant(),
                r.getString("payload"),r.getBoolean("processed"),r.getString("category")),id);
            if (rows.isEmpty()) throw new IllegalStateException("Broker references missing durable event");
            EventRow e=rows.getFirst();
            if(e.processed) return new Processed(false,0);
            PocRules.Result result;
            if(e.text==null){
                if(e.category==null)throw new IllegalStateException("Unprocessed payload missing");
                var c=PocRules.Category.valueOf(e.category);
                if(c==PocRules.Category.CUSTOMER_REQUEST||c==PocRules.Category.UNCERTAIN)
                    throw new IllegalStateException("Retained payload missing");
                result=new PocRules.Result(c,"","unknown",-9002);
            }else result=rules.classify(e.text,"samarqand|toshkent");
            UUID request=null;
            switch(result.category()) {
                case CUSTOMER_REQUEST -> {
                    // Serialize only one customer's candidate window across processes. Unknown sender never merges.
                    if(e.sender!=null) jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", (long)Objects.hash(e.run,e.sender));
                    var candidates=e.sender==null ? List.<UUID>of() : jdbc.query("""
                        SELECT r.id FROM poc_requests r WHERE run_id=? AND sender_id=? AND fingerprint=?
                        AND first_sent_at<CAST(? AS timestamptz) + INTERVAL '30 minutes' AND first_sent_at>CAST(? AS timestamptz) - INTERVAL '30 minutes'
                        AND NOT EXISTS(SELECT 1 FROM poc_events e WHERE e.request_id=r.id
                            AND e.sent_at>=LEAST(r.first_sent_at,CAST(? AS timestamptz))+INTERVAL '30 minutes')
                        ORDER BY first_sent_at LIMIT 1
                        """,(r,n)->r.getObject(1,UUID.class),e.run,e.sender,result.fingerprint(),Timestamp.from(e.sent),Timestamp.from(e.sent),Timestamp.from(e.sent));
                    request=candidates.isEmpty()?UUID.randomUUID():candidates.getFirst();
                    if(candidates.isEmpty()) {
                        jdbc.update("INSERT INTO poc_requests VALUES (?,?,?,?,?,?,?,?)",request,e.run,e.sender,
                            result.fingerprint(),Timestamp.from(e.sent),e.text,result.route(),result.destination());
                        jdbc.update("INSERT INTO poc_deliveries(id,request_id,destination_id) VALUES (?,?,?)",UUID.randomUUID(),request,result.destination());
                    } else jdbc.update("UPDATE poc_requests SET first_sent_at=LEAST(first_sent_at,?) WHERE id=?",Timestamp.from(e.sent),request);
                }
                case UNCERTAIN -> jdbc.update("INSERT INTO poc_reviews(event_id) VALUES (?) ON CONFLICT DO NOTHING",id);
                default -> { }
            }
            boolean retain=result.category()==PocRules.Category.CUSTOMER_REQUEST || result.category()==PocRules.Category.UNCERTAIN;
            jdbc.update("""
                UPDATE poc_events SET processed=true,category=?,request_id=?,terminal_at=now(),payload=? WHERE id=?
                """,result.category().name(),request,retain?e.text:null,id);
            return new Processed(true,Math.max(0,java.time.Duration.between(e.received,Instant.now()).toMillis()));
        });
    }
    private record EventRow(UUID run,long chat,Long sender,Instant sent,Instant received,String text,boolean processed,String category) {}
    public Map<String,Long> counts(UUID run) {
        Map<String,Long> c=new LinkedHashMap<>();
        jdbc.query("""
            SELECT COUNT(*),COUNT(*) FILTER(WHERE confirmed),COUNT(*) FILTER(WHERE processed),
              COUNT(*) FILTER(WHERE category='CUSTOMER_REQUEST'),COUNT(*) FILTER(WHERE category='UNCERTAIN'),
              COUNT(*) FILTER(WHERE processed AND category NOT IN ('CUSTOMER_REQUEST','UNCERTAIN')),
              COUNT(*) FILTER(WHERE processed AND category NOT IN ('CUSTOMER_REQUEST','UNCERTAIN') AND payload IS NOT NULL)
            FROM poc_events WHERE run_id=?
            """,r->{String[] k={"accepted","confirmed","processed","customerEvents","uncertain","rejected","rejectedPayloadsRemaining"};
                for(int i=0;i<k.length;i++)c.put(k[i],r.getLong(i+1));},run);
        c.put("requests",jdbc.queryForObject("SELECT COUNT(*) FROM poc_requests WHERE run_id=?",Long.class,run));
        c.put("deliveries",jdbc.queryForObject("SELECT COUNT(*) FROM poc_deliveries d JOIN poc_requests r ON r.id=d.request_id WHERE r.run_id=?",Long.class,run));
        c.put("pending",c.get("accepted")-c.get("processed"));
        return c;
    }
}
