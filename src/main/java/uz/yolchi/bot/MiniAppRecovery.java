package uz.yolchi.bot;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable owner-only request. The host recovery service performs the repair outside this JVM. */
@Service
public class MiniAppRecovery {
  public static final String CALLBACK = "mini_app_recover";
  private final Db db;
  private final Pipeline pipeline;
  private final TransactionTemplate tx;

  public MiniAppRecovery(Db db, Pipeline pipeline, TransactionTemplate tx) {
    this.db=db; this.pipeline=pipeline; this.tx=tx;
  }

  public String request(Auth.Actor actor, Long message) {
    actor.require("owner");
    return tx.execute(status -> {
      db.jdbc.queryForObject("select pg_advisory_xact_lock(91234564)",Object.class);
      if(db.count("select count(*) from mini_app_recovery_jobs where state in ('PENDING','RUNNING')")>0)
        return "Tiklash so‘rovi bor. Internet qaytgach avtomatik davom etadi.";
      if(db.count("select count(*) from mini_app_recovery_jobs where created_at>now()-interval '1 minute'")>0)
        return "Yaqinda tekshirildi. Mini App’ni yopib qayta oching yoki bir daqiqadan keyin urining.";
      UUID delivery=message==null ? pipeline.enqueue(null,null,actor.id(),"MENU",1,
          "Mini App’ni tiklash so‘rovi qabul qilindi. Internet qaytgach tekshiriladi; natija shu xabarda chiqadi.",null,null) : null;
      long id=Db.num(db.one("insert into mini_app_recovery_jobs(actor,status_message_id,status_delivery_id) values (?,?,?) returning id",
          actor.id(),message,delivery).get("id"));
      db.audit(actor.id(),"MINI_APP_RECOVERY",id);
      return "Mini App tekshirilmoqda. Natija shu xabarda chiqadi.";
    });
  }

  static Map<String,Object> keyboard(String url, boolean owner) {
    var rows=new ArrayList<List<Map<String,Object>>>();
    if(url.startsWith("https://")) rows.add(List.of(Map.of("text","Boshqaruvni ochish","web_app",Map.of("url",url))));
    if(owner) rows.add(List.of(Map.of("text","♻️ Mini App’ni tiklash","callback_data",CALLBACK)));
    return Map.of("inline_keyboard",rows);
  }
}
