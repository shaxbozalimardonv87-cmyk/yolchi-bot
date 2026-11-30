package uz.yolchi.testing;
import uz.yolchi.bot.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import java.time.*;
import uz.yolchi.poc.benchmark.LoadShape;
import java.nio.file.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
/** Entire application admission/filter/dedup/outbox path, synthetic data only, no external API. */
public class ApplicationLoad {
 public static void main(String[] args)throws Exception{
  if(!"true".equals(System.getenv("YOLCHI_LOCAL_LOAD")))throw new IllegalStateException("Explicit local-load switch required");
  int rate=Integer.parseInt(System.getenv().getOrDefault("YOLCHI_LOAD_RATE","200")),duration=Integer.parseInt(System.getenv().getOrDefault("YOLCHI_LOAD_SECONDS","1800"));if(rate<1||rate>1000||duration<1||duration>3600)throw new IllegalArgumentException();
  boolean burst="true".equals(System.getenv("YOLCHI_LOAD_BURST")),allCustomers="customers".equals(System.getenv("YOLCHI_LOAD_MIX"));boolean skew=burst||"true".equals(System.getenv("YOLCHI_LOAD_SKEW"));var shape=new LoadShape(rate,duration,burst);duration=shape.totalSeconds();
  var app=new SpringApplication(BotApplication.class,LocalHarness.Adapters.class,NoTimers.class);app.setAdditionalProfiles("bot");app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);app.setDefaultProperties(Map.of("yolchi.scheduling.enabled","false","yolchi.telegram.enabled","false","spring.main.web-application-type","none"));
  try(var ctx=app.run()){
   var db=ctx.getBean(Db.class);var ingress=ctx.getBean(Ingress.class);var classifier=ctx.getBean(Classifier.class);var json=ctx.getBean(ObjectMapper.class);
   db.update("truncate excluded_media,delivery_routes,message_analysis,inbox,edit_jobs,alert_receipts,deliveries,request_sources,requests,reviews,review_labels,revisions,messages,monitoring,sources,routes,alerts,audit,rate_reservations restart identity cascade");
   db.update("update settings set value='-9000' where key='fallback'");db.update("insert into routes(a,b,destination,title,access) values(1,2,-9001,'Load','OK')");Instant start=Instant.now();
   for(long chat=-2000;chat>-2100;chat--){db.update("insert into sources(chat_id,title,account_id,route_id,enabled) values (?,'Synthetic',1,1,true)",chat);db.update("insert into monitoring(chat_id,started_at) values (?,?)",chat,Timestamp.from(start.minusSeconds(1)));}classifier.refresh();
   AtomicBoolean drain=new AtomicBoolean(true);AtomicReference<Throwable> failure=new AtomicReference<>();var worker=Thread.ofPlatform().name("load-process").start(()->{while(drain.get()){try{ingress.drain();Thread.sleep(5);}catch(Throwable e){failure.compareAndSet(null,e);}}});
   long accepted=0,expectedCustomers=0,expectedReviews=0,expectedRejected=0;long count=shape.totalEvents();long started=System.nanoTime();List<Map<String,Object>> samples=new ArrayList<>();long maxPending=0;
   try{
    for(long i=0;i<count;i++){
     long target=started+shape.dueNanos(i);long wait=target-System.nanoTime();if(wait>0)TimeUnit.NANOSECONDS.sleep(wait);
     int type=(int)(i%10);String text;Long user;
     if(allCustomers){text="Toshkentdan Samarqandga 2 kishi, mashina kerak";user=1_000_000+i;expectedCustomers++;}
     else if(type<2){text="Toshkentdan Samarqandga 2 kishi, mashina kerak";user=1_000_000+i/10;expectedCustomers++;}
     else if(type==2){text="boramizmi?";user=2_000_000+i;expectedReviews++;}
     else {text=switch(type%4){case 0->"odam kerak";case 1->"reklama aksiya";case 2->"https://example.invalid/synthetic";default->"mashina topdim";};user=3_000_000+i;expectedRejected++;}
     long bucket=(i*37)%1000;long chat=skew?(bucket<800?-2000-(bucket+i/1000)%10:-2010-(bucket+i/1000)%90):-2000-i%100;
     ingress.accept(new Pipeline.Incoming(1,chat,i+1,user,null,Instant.now(),text,null,null,false,0));accepted++;
     if(i>0&&i%(rate*30L)==0){long pending=db.count("select count(*) from inbox where state='PENDING'");maxPending=Math.max(maxPending,pending);double elapsed=(System.nanoTime()-started)/1e9;samples.add(Map.of("elapsedSeconds",elapsed,"accepted",accepted,"pending",pending));System.out.println("LOAD_PROGRESS accepted="+accepted+" pending="+pending+" elapsed="+Math.round(elapsed));}
    }
    double submissionSeconds=(System.nanoTime()-started)/1e9;long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(10);
    while(db.count("select count(*) from inbox where state='PENDING'")>0&&System.nanoTime()<deadline){Thread.sleep(1000);}
    drain.set(false);worker.join(30000);
    long terminal=db.count("select count(*) from inbox where state='DONE'"),pending=db.count("select count(*) from inbox where state='PENDING'"),requests=db.count("select count(*) from requests"),customerEvents=db.count("select count(*) from messages where category='CUSTOMER_REQUEST'"),reviews=db.count("select count(*) from reviews where state='PENDING'"),rejected=db.count("select count(*) from messages where category not in ('CUSTOMER_REQUEST','UNCERTAIN')"),deliveries=db.count("select count(*) from deliveries where kind='REQUEST'");
    long expectedRequests=allCustomers?expectedCustomers:(expectedCustomers+1)/2;
    boolean integrity=accepted==count&&terminal==count&&pending==0&&customerEvents==expectedCustomers&&reviews==expectedReviews&&rejected==expectedRejected&&requests==expectedRequests&&deliveries==requests&&failure.get()==null;
    boolean pace=submissionSeconds<=duration*1.05+1;
    var report=new LinkedHashMap<String,Object>();report.put("timestamp",Instant.now().toString());report.put("sourceGroups",100);report.put("trafficSkew",skew?"80% across 10 hot chats;20% across 90 other chats":"uniform across 100 chats");report.put("shape",burst?"200-300-200":"constant");report.put("mix",allCustomers?"100% customers":"70% rejected,10% uncertain,20% customer events");report.put("requestedRate",rate);report.put("requestedDurationSeconds",duration);report.put("submitted",accepted);report.put("terminal",terminal);report.put("pending",pending);report.put("customerEvents",customerEvents);report.put("reviews",reviews);report.put("rejected",rejected);report.put("requests",requests);report.put("deliveries",deliveries);report.put("expectedRequests",expectedRequests);report.put("submissionSeconds",submissionSeconds);report.put("actualIngressPerSecond",accepted/submissionSeconds);report.put("totalSeconds",(System.nanoTime()-started)/1e9);report.put("maxSampledPending",maxPending);report.put("integrityPass",integrity);report.put("pacePass",pace);report.put("pass",integrity&&pace);report.put("samples",samples);report.put("processingLatencySeconds",db.one("select percentile_cont(0.50) within group(order by extract(epoch from(completed_at-received_at))) as p50,percentile_cont(0.95) within group(order by extract(epoch from(completed_at-received_at))) as p95,percentile_cont(0.99) within group(order by extract(epoch from(completed_at-received_at))) as p99 from inbox where completed_at is not null"));report.put("perChat",db.rows("select chat_id,count(*) as processed,percentile_cont(0.95) within group(order by extract(epoch from(completed_at-received_at))) as p95 from inbox where completed_at is not null group by chat_id order by chat_id"));report.put("limitation","Synthetic full application pipeline; Telegram outbound intentionally not sent; no real Telegram capacity or NLP accuracy claim.");
    Path output=Path.of(System.getenv().getOrDefault("YOLCHI_LOAD_REPORT","reports/application-load.json"));Files.createDirectories(output.getParent());json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(),report);System.out.println("LOAD_COMPLETE pass="+(integrity&&pace)+" submitted="+accepted+" terminal="+terminal+" actualRate="+accepted/submissionSeconds);if(!integrity||!pace)throw new IllegalStateException("Application load acceptance failed; see report");
   }finally{drain.set(false);worker.interrupt();worker.join(30000);}
  }
 }
}
