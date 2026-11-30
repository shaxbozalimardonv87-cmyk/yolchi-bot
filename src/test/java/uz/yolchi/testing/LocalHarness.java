package uz.yolchi.testing;
import uz.yolchi.bot.*;
import com.fasterxml.jackson.databind.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
/** Test-classpath-only HTTP harness. Never included in the production artifact. No real Telegram calls. */
public class LocalHarness {
 public static void main(String[] args){
  if(!"true".equals(System.getenv("YOLCHI_LOCAL_TEST_SERVER")))throw new IllegalStateException("Local test switch required");
  var app=new SpringApplication(BotApplication.class,Adapters.class,NoTimers.class);app.setAdditionalProfiles("bot");app.setDefaultProperties(Map.of("yolchi.telegram.enabled","false","yolchi.scheduling.enabled","false"));var context=app.run(args);context.getBean(Fixtures.class).reset();System.out.println("YOLCHI_LOCAL_HARNESS_READY");
 }
 @TestConfiguration(proxyBeanMethods=false)
 public static class Adapters {
  @Bean @Primary BotApi localBotApi(ObjectMapper json){return new BotApi(json){
   long id=500;
   @Override public boolean configured(){return true;}
   @Override public String username(){return "YolchiLocalBot";}
   @Override public String verifyDestination(long chat){if(chat>=0)throw new ApiError(422,"Guruh ID kerak");return "Lokal haydovchilar guruhi";}
   @Override public Response call(String method,Map<String,Object> body){return new Response(true,200,method.equals("getUpdates")?json.createArrayNode():json.createObjectNode().put("message_id",id++),0);}
  };}
  @Bean UserbotGateway localUserbot() {
    return new UserbotGateway() {
      public List<Map<String,Object>> groups() {
        return List.of(Map.of("chatId",-1001,"title","Lokal manba guruhi"),
            Map.of("chatId",-1004,"title","Lokal yangi manba"),
            Map.of("chatId",-9003,"title","Lokal haydovchilar guruhi"));
      }
      public List<Map<String,Object>> searchGroups(String query) {
        return List.<Map<String,Object>>of(
            Map.of("chatId",-1001,"title","Lokal manba guruhi"),
            Map.of("chatId",-1004,"title","Lokal yangi manba"))
            .stream().filter(group -> group.get("title").toString().toLowerCase(Locale.ROOT)
                .contains(query.toLowerCase(Locale.ROOT))).toList();
      }
      public Map<String,Object> verify(long chat) {
        return Map.of("title",chat == -1004 ? "Lokal yangi manba" : "Lokal manba guruhi","chatId",chat);
      }
      public Map<String,Object> status() { return Map.of("state","LOCAL_TEST"); }
      public void reconnect() {}
    };
  }
  @Bean Fixtures fixtures(Db db,Ingress ingress,Classifier classifier,Pipeline pipeline){return new Fixtures(db,ingress,classifier,pipeline);}
 }
 @RestController @RequestMapping("/__test")
 public static class Fixtures {
  final Db db;final Ingress ingress;final Classifier classifier;final Pipeline pipeline;
  Fixtures(Db db,Ingress ingress,Classifier classifier,Pipeline pipeline){this.db=db;this.ingress=ingress;this.classifier=classifier;this.pipeline=pipeline;}
  public record Sample(String text,Long sender,Long replyTo) {}
  @PostMapping("/message") public Map<String,Object> message(@RequestBody Sample sample) {
   long id=db.count("select coalesce(max(message_id),1000)+1 from messages");
   ingress.accept(new Pipeline.Incoming(1,-1001,id,sample.sender()==null?777L:sample.sender(),null,Instant.now(),sample.text(),null,sample.replyTo(),false,0));
   ingress.drain();
   return Map.of("category",db.one("select category from messages where chat_id=-1001 and message_id=?",id).get("category"),
       "examples",db.count("select count(*) from review_examples"),
       "pending",db.count("select count(*) from reviews where state='PENDING'"),
       "requests",db.count("select count(*) from requests"));
  }
  @PostMapping("/reset") public Map<String,Object> reset(){
   db.update("truncate table filter_feedback,conversation_links,mini_app_recovery_jobs,excluded_media,delivery_routes,message_analysis,inbox,edit_jobs,alert_receipts,deliveries,request_sources,requests,reviews,review_labels,revisions,messages,monitoring,sources,routes,alerts,audit,sessions,auth_replays,team,telegram_picks,rate_reservations restart identity cascade");
   db.update("update settings set value='-9000' where key='fallback'");db.update("delete from settings where key='global_pause_until'");
   db.update("update rule_sets set active=false,validated=false");db.update("update rule_sets set active=true where id=1");db.update("delete from rule_sets where id<>1");
   db.update("delete from regions where name in ('Sinov shahri','Sinov viloyati')");
   db.update("insert into routes(a,b,destination,title,access) values(1,2,-9001,'Toshkent ↔ Samarqand','OK')");
   db.update("insert into sources(chat_id,title,account_id,route_id,enabled,access) values(-1001,'Toshkent–Samarqand mijozlari',1,1,true,'OK')");
   db.update("insert into monitoring(chat_id,started_at) values(-1001,now()-interval '1 day')");
   db.update("insert into team values(2001,'ADMIN',false,true,now()),(2002,'MODERATOR',false,true,now()),(2003,'SUPERADMIN',false,true,now())");
   db.update("insert into telegram_picks values(1001,'person',3001,'Sinov Admin','sinov_admin'),(1001,'destination',-9004,'Botga ulangan guruh',null)");
   db.update("insert into alerts(code,summary) values ('fallback_missing','Zaxira guruhi sozlanmagan')");
   db.update("insert into alerts(code,summary) values ('unknown_delivery','Yuborilgan bo‘lishi mumkin bo‘lgan xabar bor. Avtomatik takrorlanmaydi.')");
   pipeline.enqueue(null,null,1001L,"ALERT",1,"Tekshiriladigan sinov ogohlantirishi",null,null);
   db.update("update deliveries set state='UNKNOWN',error='UNCONFIRMED_RESPONSE',created_at=now()-interval '1 minute'");
   pipeline.enqueue(null,null,1001L,"ALERT",1,"Kutayotgan sinov ogohlantirishi",null,null);
   db.update("insert into audit(actor,action,target,created_at) values"
       + " (1001,'REGION_DELETE','Avvalgi kun yozuvi','2026-11-09 18:59:59+00'),"
       + " (1001,'REGION_DELETE','Tanlangan kun yozuvi','2026-11-09 19:00:00+00'),"
       + " (1001,'REGION_DELETE','Kunning oxirgi yozuvi','2026-11-10 18:59:59+00'),"
       + " (1001,'REGION_DELETE','Keyingi kun yozuvi','2026-11-10 19:00:00+00')");
   classifier.refresh();Instant t=Instant.now().minusSeconds(60);
   ingress.accept(new Pipeline.Incoming(1,-1001,101,555L,null,t,"Toshkentdan Samarqandga 2 kishi, mashina kerak",null,null,false,0));
   ingress.accept(new Pipeline.Incoming(1,-1001,102,556L,null,t,"Ertaga boradiganlar bormi?",null,null,false,0));ingress.drain();return Map.of("ok",true);
  }
 }
}
