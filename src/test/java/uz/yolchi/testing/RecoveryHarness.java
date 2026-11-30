package uz.yolchi.testing;
import uz.yolchi.bot.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import java.time.*;
import java.sql.Timestamp;
import java.nio.file.*;
import java.util.*;
/** Deliberate JVM termination against a dedicated synthetic database; test artifact only. */
public class RecoveryHarness {
 public static void main(String[] args)throws Exception{
  if(!"true".equals(System.getenv("YOLCHI_LOCAL_RECOVERY")))throw new IllegalStateException("Local recovery switch required");
  String mode=System.getenv("YOLCHI_RECOVERY_MODE");var app=new SpringApplication(BotApplication.class,Adapters.class,NoTimers.class);app.setAdditionalProfiles("bot");app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
  try(var context=app.run()){
   Db db=context.getBean(Db.class);Ingress ingress=context.getBean(Ingress.class);ObjectMapper json=context.getBean(ObjectMapper.class);
   Instant start=Instant.parse("2026-01-01T00:00:00Z");
   if(mode.equals("admit")||mode.equals("broker")){
    db.update("insert into routes(a,b,destination,title,access) values(1,2,-9001,'Synthetic recovery','OK')");db.update("insert into sources(chat_id,title,account_id,route_id,enabled) values(-1001,'Synthetic',1,1,true)");db.update("insert into monitoring(chat_id,started_at) values(-1001,?)",Timestamp.from(start.minusSeconds(1)));
    for(int i=1;i<=100;i++)ingress.accept(event(i,start));
    if(mode.equals("broker")){
     long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(90);while(db.count("select count(*) from inbox where state='DONE'")<100&&System.nanoTime()<deadline)Thread.sleep(100);
     require(db.count("select count(*) from inbox where state='DONE' and published_at is not null")==100,"broker-only consumption");require(db.count("select count(*) from requests")==100,"broker requests");
     String broker=System.getenv("YOLCHI_BROKER");json.writerWithDefaultPrettyPrinter().writeValue(Path.of("reports/application-broker-"+broker+".json").toFile(),Map.of("pass",true,"broker",broker,"publishedAndProcessed",100,"requests",100,"databaseFallbackDisabledInTest",true,"payload","UUID references only"));System.out.println("BROKER_APPLICATION_PASS "+broker);return;
    }
    require(db.count("select count(*) from inbox where state='PENDING'")==100,"durable admission");System.out.println("CRASH_AFTER_DURABLE_ADMISSION");Runtime.getRuntime().halt(77);
   }
   if(mode.equals("send")){
    ingress.drain();for(int i=1;i<=100;i++)ingress.accept(event(i,start));ingress.drain();
    require(db.count("select count(*) from requests")==100,"replay idempotence");require(db.count("select count(*) from inbox where state='DONE'")==100,"inbox recovery");
    context.getBean(Publisher.class).send();throw new IllegalStateException("Crash hook did not execute");
   }
   if(mode.equals("retention-seed")){
    ingress.drain();ingress.accept(new Pipeline.Incoming(1,-1001,101,999L,null,start,"UNCERTAIN_SYNTHETIC_RETENTION_7391 boramizmi?",null,null,false,0));ingress.drain();require(db.count("select count(*) from reviews where state='PENDING'")==1,"pending review retained");
   }
   if(mode.equals("retention-reject")){
    var m=db.one("select id,revision from messages where message_id=101");context.getBean(Pipeline.class).review((UUID)m.get("id"),Db.num(m.get("revision")),false,null,null,context.getBean(Auth.class).actor(1001));
   }
   if(mode.equals("retention-verify")){
    var good=db.one("select payload,payload_key from messages where message_id=1");require(context.getBean(PayloadVault.class).open((UUID)good.get("payload_key"),(byte[])good.get("payload")).contains("mashina kerak"),"customer survives restore");
    var rejected=db.one("select payload,payload_key from messages where message_id=101");boolean erased=false;try{context.getBean(PayloadVault.class).open((UUID)rejected.get("payload_key"),(byte[])rejected.get("payload"));}catch(ApiError expected){erased=true;}require(erased,"pre-rejection backup cannot decrypt rejected text");
    json.writerWithDefaultPrettyPrinter().writeValue(Path.of("reports/application-restore-retention.json").toFile(),Map.of("pass",true,"restoredCustomers",db.count("select count(*) from requests"),"customerReadable",true,"rejectedCiphertextRestored",true,"rejectedTextUnreadable",true,"mechanism","Actual encrypted pg_dump and isolated pg_restore, current key volume, key deleted after backup","limitations","No physical SSD or TDLib live-cache erasure claim; key volume intentionally excluded from backups"));System.out.println("RESTORE_RETENTION_PASS");
   }
   if(mode.equals("verify")){
    require(db.count("select count(*) from deliveries where state='SENDING'")==1,"committed send claim survived crash");
    db.update("update deliveries set attempted_at=now()-interval '2 minutes' where state='SENDING'");
    context.getBean(Publisher.class).send();context.getBean(Publisher.class).send();
    require(db.count("select count(*) from deliveries where state='UNKNOWN'")==1,"unknown send preserved");require(db.count("select count(*) from deliveries where state='PENDING'")==99,"remaining queue preserved");require(db.count("select count(*) from deliveries where state='SENT'")==0,"no automatic replay of uncertain send");
    var payload=db.one("select payload,payload_key from messages limit 1");require(context.getBean(PayloadVault.class).open((UUID)payload.get("payload_key"),(byte[])payload.get("payload")).contains("mashina kerak"),"payload keys survive restart");
    json.writerWithDefaultPrettyPrinter().writeValue(Path.of("reports/application-crash.json").toFile(),Map.of("pass",true,"admitted",100,"requestsAfterReplay",100,"unknown",1,"pending",99,"crashMechanism","Runtime.halt after durable admission and after real publisher claim before result commit","clockNote","90-second stale threshold advanced by fixture timestamp; actual process termination and restart performed","network","No Telegram; local test transport only"));System.out.println("RECOVERY_PASS");
   }
  }
 }
 static Pipeline.Incoming event(int i,Instant time){return new Pipeline.Incoming(1,-1001,i,10000L+i,null,time,"Toshkentdan Samarqandga mashina kerak",null,null,false,0);}
 static void require(boolean condition,String what){if(!condition)throw new IllegalStateException(what);}
 @TestConfiguration(proxyBeanMethods=false) static class Adapters {
  @Bean @Primary BotApi localBot(ObjectMapper json){return new BotApi(json){@Override public boolean configured(){return true;}@Override public Response call(String method,Map<String,Object> body){if("send".equals(System.getenv("YOLCHI_RECOVERY_MODE"))){System.out.println("CRASH_DURING_SEND");Runtime.getRuntime().halt(78);}throw new IllegalStateException("Unexpected transport retry");}};}
 }
}
