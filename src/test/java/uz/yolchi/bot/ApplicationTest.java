package uz.yolchi.bot;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(classes=BotApplication.class,properties={"yolchi.scheduling.enabled=false","yolchi.telegram.enabled=false","GEMINI_MIN_INTERVAL_SECONDS=0"})
@org.springframework.context.annotation.Import(NoTimers.class)
@ActiveProfiles("bot") @AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="YOLCHI_APP_TEST",matches="true")
class ApplicationTest {
 @Autowired ClassificationSamples samples;
 @Autowired SourceAccess sourceAccess;@Autowired AdminBot adminBot;@Autowired Db db;@Autowired Ingress ingress;@Autowired Pipeline pipeline;@Autowired Classifier classifier;@Autowired Publisher publisher;@Autowired Auth auth;@Autowired PayloadVault vault;@Autowired ObjectMapper json;@Autowired MockMvc mvc;
 @MockitoBean BotApi bot;
 @MockitoBean UserbotGateway gateway;
 @MockitoBean GeminiClient gemini;
 @Autowired GeminiReviewWorker geminiWorker;
 Instant t=Instant.parse("2026-01-01T00:00:00Z");long route;long next=1;
 @BeforeEach void setup(){
  db.update("truncate table filter_feedback,conversation_links,mini_app_recovery_jobs,excluded_media,delivery_routes,message_analysis,inbox,edit_jobs,alert_receipts,deliveries,request_sources,requests,reviews,review_labels,revisions,messages,monitoring,sources,routes,alerts,audit,sessions,auth_replays,team,telegram_picks,rate_reservations restart identity cascade");
  db.update("update rule_sets set active=false,validated=false");db.update("update rule_sets set active=true where id=1");db.update("delete from rule_sets where id<>1");db.update("delete from regions where name like 'Test %'");
  db.update("update settings set value='0' where key='bot_update_offset'");db.update("update settings set value='-9000' where key='fallback'");db.update("delete from settings where key like 'global_pause%' or key like 'recovery_%' or key='gemini_next_request_at'");
  route=Db.num(db.one("insert into routes(a,b,destination,title,access) values(1,2,-9001,'Toshkent ↔ Samarqand','OK') returning id").get("id"));
  for(long chat:new long[]{-1001,-1002,-1003}){db.update("insert into sources(chat_id,title,account_id,route_id,enabled,access) values (?,?,1,?,true,'OK')",chat,"Manba "+chat,route);db.update("insert into monitoring(chat_id,started_at) values (?,?)",chat,Timestamp.from(t.minusSeconds(10)));}
  db.update("insert into team values (2001,'ADMIN',false,true,now()),(2002,'MODERATOR',false,true,now()),(2003,'SUPERADMIN',false,true,now())");
  reset(bot,gateway,gemini);when(bot.configured()).thenReturn(true);when(bot.verifyDestination(anyLong())).thenReturn("Tekshirilgan guruh");when(gateway.verify(anyLong())).thenAnswer(a->Map.of("title","Tekshirilgan manba","chatId",a.getArgument(0)));
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(true,200,json.createObjectNode().put("message_id",77),0));db.update("update sources set media_count=0");classifier.refresh();next=1;
 }
 Pipeline.Incoming event(long chat,long message,Long sender,Instant sent,String text,boolean edit,long edited){return new Pipeline.Incoming(1,chat,message,sender,null,sent,text,null,null,edit,edited);}
 UUID receive(long chat,Long sender,Instant sent,String text){long message=next++;ingress.accept(event(chat,message,sender,sent,text,false,0));ingress.drain();return (UUID)db.one("select id from messages where chat_id=? and message_id=?",chat,message).get("id");}
 UUID customer(){return receive(-1001,10L,t,"Toshkentdan Samarqandga 2 kishi, mashina kerak");}
 long count(String table){return db.count("select count(*) from "+table);}
 String token(long id){String token="local-session-"+id;db.update("insert into sessions values (?,?,now()+interval '10 minutes') on conflict do nothing",Auth.hash(token),id);return "Bearer "+token;}
 void edit(UUID id,String text,long editTime){var m=db.one("select * from messages where id=?",id);ingress.accept(event(Db.num(m.get("chat_id")),Db.num(m.get("message_id")),10L,((Timestamp)m.get("sent_at")).toInstant(),text,true,editTime));ingress.drain();}
 void runEdits(){db.update("update edit_jobs set due_at=now()-interval '1 second'");pipeline.edits();}
 @Test void explicitRouteOverridesSourceAndFallbackIsOnlyUnmatched(){receive(-1001,1L,t,"Buxorodan Toshkentga mashina kerak");assertThat(db.one("select chat_id from deliveries").get("chat_id")).isEqualTo(-9000L);}
 @Test void reverseRouteIsUnique()throws Exception{mvc.perform(post("/api/routes").header("Authorization",token(1001)).contentType("application/json").content("{\"a\":2,\"b\":1,\"destination\":-9999}")).andExpect(status().isConflict());assertThat(count("routes")).isEqualTo(1);}
 @Test void oppositeTripsAreSeparateInSameDestination(){receive(-1001,1L,t,"Toshkentdan Samarqandga mashina kerak");receive(-1002,1L,t,"Samarqanddan Toshkentga mashina kerak");assertThat(count("requests")).isEqualTo(2);assertThat(db.rows("select distinct chat_id from deliveries")).hasSize(1);}
 @Test void contextDoesNotInventDeparture(){receive(-1001,1L,t,"2 kishi bor, mashina kerak");assertThat(db.one("select direction_known from requests").get("direction_known")).isEqualTo(false);assertThat(db.one("select chat_id from deliveries").get("chat_id")).isEqualTo(-9001L);}
 @Test void missingOriginIsInferredFromDestinationAndContext(){receive(-1001,1L,t,"Samarqandga mashina kerak");assertThat(db.one("select origin,destination,direction_known from requests")).containsEntry("origin",1L).containsEntry("destination",2L).containsEntry("direction_known",true);}
 @Test void districtMatchesParentAndSpecificRoutesOncePerGroup(){long urgut=Db.num(db.one("select id from regions where name='Urgut'").get("id"));db.update("insert into routes(a,b,destination,title) values(?,?,?,'Urgut')",1,urgut,-9002);receive(-1001,1L,t,"Urgutdan Toshkentga mashina kerak");assertThat(db.rows("select chat_id from deliveries")).extracting(r->r.get("chat_id")).containsExactlyInAnyOrder(-9001L,-9002L);}
 @Test void sharedDestinationOnlyGetsOneAnnouncement(){long urgut=Db.num(db.one("select id from regions where name='Urgut'").get("id"));db.update("insert into routes(a,b,destination,title) values(?,?,?,'Urgut')",1,urgut,-9001);receive(-1001,1L,t,"Urgutdan Toshkentga mashina kerak");assertThat(count("deliveries")).isEqualTo(1);assertThat(count("delivery_routes")).isEqualTo(2);}
 @Test void independentTripsSplitWithCounts(){receive(-1001,1L,t,"Toshkentdan Samarqandga 2 kishi, Buxoroga 1 kishi, mashina kerak");assertThat(count("requests")).isEqualTo(2);assertThat(db.rows("select destination,passengers from requests order by part")).satisfiesExactly(r->assertThat(r).containsEntry("destination",2L).containsEntry("passengers",2),r->assertThat(r).containsEntry("destination",3L).containsEntry("passengers",1));}
 @Test void duplicateWindowIsAnchoredAtFirstMessage(){String text="Toshkentdan Samarqandga mashina kerak";receive(-1001,1L,t,text);receive(-1002,1L,t.plusSeconds(1799),text);receive(-1003,1L,t.plusSeconds(1800),text);assertThat(count("requests")).isEqualTo(2);assertThat(count("request_sources")).isEqualTo(3);}
 @Test void differentOrHiddenAuthorsNeverMerge(){String text="mashina kerak";receive(-1001,1L,t,text);receive(-1002,2L,t,text);receive(-1001,null,t,text);receive(-1003,null,t,text);assertThat(count("requests")).isEqualTo(4);}
 @Test void transportReplayDoesNotCreateNewRequest(){var e=event(-1001,77,1L,t,"mashina kerak",false,0);ingress.accept(e);ingress.drain();ingress.accept(e);ingress.drain();assertThat(count("requests")).isEqualTo(1);assertThat(count("inbox")).isEqualTo(1);}
 @Test void olderEventsCannotBridgeThirtyMinuteWindows(){String text="mashina kerak";receive(-1001,1L,t.plusSeconds(1200),text);receive(-1002,1L,t.plusSeconds(2900),text);receive(-1003,1L,t,text);assertThat(count("requests")).isEqualTo(2);}
 @Test void previouslyRejectedOriginalCanBecomeCustomerOnEdit(){UUID id=receive(-1001,10L,t,"odam kerak");assertThat(count("requests")).isZero();edit(id,"mashina kerak",1);assertThat(count("requests")).isEqualTo(1);}
 @Test void rejectedTextNeverEntersDurablePayload(){String text="odam kerak PRIVATE_REJECT_47391";ingress.accept(event(-1001,88,10L,t,text,false,0));assertThat((byte[])db.one("select payload from inbox").get("payload")).isNotNull();assertThat((String)db.one("select metadata::text as metadata from inbox").get("metadata")).doesNotContain(text,"PRIVATE_REJECT");ingress.drain();assertThat(db.one("select payload,sender_id from messages")).containsEntry("payload",null).containsEntry("sender_id",null);}

 @Test void parcelOffersWithRouteAndHeadcountAreNotSentAsCustomerRequests() {
  for (String text : List.of(
      "Toshkent dan urgutga yuramiz 4 odam poshta bilsa olamiz moshina jintira",
      "Toshkentdan Urgutga 4 odam, pochta bo‘lsa ham olib ketamiz",
      "Тошкентдан Ургутга 4 одам, юк бўлса оламиз")) {
   UUID id = receive(-1001, 10L, t, text);
   assertThat(db.one("select category,payload from messages where id=?", id))
       .containsEntry("category", "DRIVER_OFFER").containsEntry("payload", null);
  }
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
  assertThat(classifier.classify("Toshkentdan Urgutga 4 odam", route, null, false).category())
      .isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("Toshkentdan Urgutga pochta yuborish uchun taksi kerak", route, null, false).category())
      .isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Toshkentdan Urgutga taksi kerak, pochta ham olamiz", route, null, false).category())
      .isEqualTo("UNCERTAIN");
 }

 @Test void taxiAssistantContextSeparatesOffersFromRequests() {
  for (String offer : List.of(
      "Urgutdan Toshkentga salon bor",
      "Urgutdan Toshkentga 3ta odam bor mashinamda",
      "Тошкентдан Ургутга машинада 3таодам бор",
      "Urgutdan Toshkentga 2 kishi olaman, mashinam tayyor",
      "Urgutdan Toshkentga pochta bor olaman")) {
   UUID id = receive(-1001, 10L, t, offer);
   assertThat(db.one("select category from messages where id=?", id))
       .containsEntry("category", "DRIVER_OFFER");
  }
  assertThat(count("deliveries")).isZero();

  for (String request : List.of(
      "Urgutdan Toshkentga salon bormi?",
      "Тошкентдан Ургутга жой борми?",
      "Urgutdan Toshkentga joy bor?",
      "Urgutdan Toshkentga moshina kk",
      "Urgutdan Toshkentga taksi krk")) {
   UUID id = receive(-1001, next + 100, t, request);
   assertThat(db.one("select category from messages where id=?", id))
       .containsEntry("category", "CUSTOMER_REQUEST");
  }
  assertThat(count("deliveries")).isEqualTo(5);

  assertThat(classifier.classify("4 odam, pochta olaman degan taksi bormi?", route, null, false).category())
      .isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("mashinam tayyor, lekin taksi kerak", route, null, false).category())
      .isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("taksi kk emas", route, null, false).category())
      .isEqualTo("UNCERTAIN");
 }

 @Test void noisyDriverOffersAreRejectedAndParcelCustomersArePreserved() {
  for (String offer : List.of(
      "✔️ TOSHKENT SHAXARDAN URGUT JARTEPA TAYLOQ SAMARQAND SHAHARGA YURAMAN 👑AVTO COBALT🚘 1 ODAM POCHTA 🫶 OLAMAN✅",
      "TOSHKENT SHAXARDAN URGUT SAMARQAND SHAHARGA YURAMAN AVTO COBALT 2 ODAM POCHTA 🫶 OLAMAN",
      "ТОШКЕНТ ШАХАРДАН САМАРКАНД ЖУМАГАЧА КЛЕНТ ВАКТИГА КАРАБ ОДАМ ПОЧТА БУСА ОЛАМИЗ МАНЗИЛДАН МАНЗИЛГАЧА АВТО: МАЛИБУ! Заказга хам юрамиз 24/7",
      "АССАЛАМ АЛЕЙКУМ ТОШКЕНТДАН САМАРКАНДГА ЮРАМИЗ МАШИНА ЖЕНТРА ПОЧТА ХИЗМАТИ ХАМ БОР. ТОМДА БАГАЖ БОР. МАНЗИЛДАН МАНЗИЛГАЧА.",
      "СРОЧНО САМАРКАНД ШАХАРДАН ЖУМАДАН ТОШКЕНТГА ЮРАМИЗ ОДАМ ПОЧТА БУСА ОЛАМИЗ АВТО: МАЛИБУ!",
      "Toshkent dan urgutga yuramiz 2 odam pushti olamiz moshina jintira",
      "Toshkent dan urgutga yuramiz 4 odam poshta bilsa olamiz moshina jintira")) {
   assertThat(classifier.classify(offer, route, null, false).category())
       .as(offer).isEqualTo("DRIVER_OFFER");
   UUID id = receive(-1001, 10L, t, offer);
   assertThat(db.one("select category,payload,payload_key from messages where id=?", id))
       .containsEntry("category", "DRIVER_OFFER")
       .containsEntry("payload", null)
       .containsEntry("payload_key", null);
  }
  assertThat(count("reviews")).isZero();
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();

  for (String request : List.of(
      "Toshkentdan Urgutga pochta yuborish uchun mashina kerak",
      "Toshkentdan Urgutga 2 odam, pushti rangli sumkam bor, mashina kerak",
      "Toshkentdan Urgutga pochta xizmati ham bormi? Taksi kerak",
      "Toshkentdan Urgutga mashina 🚕 kerak")) {
   UUID id = receive(-1001, next + 100, t, request);
   assertThat(db.one("select category from messages where id=?", id))
       .containsEntry("category", "CUSTOMER_REQUEST");
  }
  assertThat(count("deliveries")).isEqualTo(4);
  for (String question : List.of(
      "Pochta 🫶 olaman degan taksi bormi?",
      "Odam pochta busa olamiz degan haydovchi bormi?",
      "Toshkentdan Urgutga pochta xizmati ham bor?",
      "Toshkentdan Urgutga pochta olaman 🫶 emas",
      "Toshkentdan Urgutga taksi kerak, pochta 🫶 olamiz")) {
   assertThat(classifier.classify(question, route, null, false).category())
       .as(question).isEqualTo("UNCERTAIN");
  }
 }

 @Test void availabilitySpellingsWithPeopleOrParcelsAreDriverOffers() {
  for (String condition : List.of("bo‘lsa", "bo'lsa", "bolsa", "bulsa", "bosa", "busa", "bilsa", "бўлса", "булса")) {
   for (String offer : List.of(
       "Urgutdan Toshkentga 2 odam pochta " + condition + " olaman",
       "Urgutdan Toshkentga 2 odam " + condition + " ham olib ketamiz")) {
    UUID id = receive(-1001, 10L, t, offer);
    assertThat(db.one("select category,payload from messages where id=?", id))
        .as(offer).containsEntry("category", "DRIVER_OFFER").containsEntry("payload", null);
   }
  }
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
  assertThat(count("reviews")).isZero();
 }

 @Test void vehicleOccupancyAndTheReportedUrgutOfferAreNotCustomerRequests() {
  for (String offer : List.of(
      "SROCHNI Urgut jartepa tayloqdan Toshkentga 2 odam pochta bulsa olaman moshina Kobalt salonda ayol kishi bor",
      "Urgutdan Toshkentga 2 odam, salonda ayol kishi bor",
      "Urgutdan Toshkentga 2 odam, salonda erkak kishi bor",
      "Urgutdan Toshkentga 2 odam, salonimda ayol bor",
      "Urgutdan Toshkentga 2 odam, ayol kishi bor salonda",
      "СРОЧНИ Ургутдан Тошкентга 2 одам, салонда аёл киши бор",
      "Urgutdan Toshkentga 2 odam, pochta 🫶 bulsa olaman✅",
      "Urgutdan Toshkentga 2 odam, pochtani emas odam bulsa olaman")) {
   UUID id = receive(-1001, 10L, t, offer);
   assertThat(db.one("select category,payload from messages where id=?", id))
       .as(offer).containsEntry("category", "DRIVER_OFFER").containsEntry("payload", null);
  }
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
  assertThat(count("reviews")).isZero();
 }

 @Test void headcountAndRouteAloneWaitForAnAdminDecision() {
  UUID first = null;
  for (String text : List.of("2 odam", "Urgutdan Toshkentga 4 odam", "Toshkentga ertaga 2 kishi", "Urgutdan Toshkentga 2 odam moshina Kobalt")) {
   UUID id = receive(-1001, next + 100, t, text);
   if (first == null) first = id;
   assertThat(db.one("select m.category,r.state from messages m left join reviews r on r.message_id=m.id where m.id=?", id))
       .as(text).containsEntry("category", "UNCERTAIN").containsEntry("state", "PENDING");
  }
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
  pipeline.review(first, 1, true, route, null, auth.actor(2001));
  publisher.send();
  assertThat(count("requests")).isEqualTo(1);
  assertThat(db.one("select state from deliveries")).containsEntry("state", "SENT");
 }

 @Test void explicitCustomerRequestsStillReachTheirDriverGroup() {
  for (String request : List.of(
      "Urgutdan Toshkentga 2 odammiz, mashina kerak",
      "Тошкентдан Самарқандга 2 киши, машина керак",
      "Urgutdan Toshkentga pochta yuborish uchun moshina kk",
      "Urgutdan Toshkentga Kobalt bulsa yaxshi, taksi kerak",
      "Urgutdan Toshkentga salonda ayol kishi bormi? Mashina kerak",
      "Urgutdan Toshkentga mashina 🚕 kerak",
      "Urgutdan Toshkentga joy bor❓",
      "Urgutdan Toshkentga joy bor⁉")) {
   UUID id = receive(-1001, next + 100, t, request);
   assertThat(db.one("select category from messages where id=?", id))
       .as(request).containsEntry("category", "CUSTOMER_REQUEST");
  }
  assertThat(count("requests")).isEqualTo(8);
  assertThat(count("reviews")).isZero();
  for (int attempt = 0; attempt < 8; attempt++) {
   db.update("delete from rate_reservations");
   publisher.send();
  }
  assertThat(db.count("select count(*) from deliveries where state='SENT' and chat_id=-9001")).isEqualTo(8);
 }

 @Test void reportedOffersQuestionsAndConflictingIntentWaitForReview() {
  for (String text : List.of(
      "2 odam, pochta bulsa olaman degan haydovchi bormi?",
      "\"Odam olaman\" degan haydovchi bormi?",
      "«Pochta bo‘lsa olib ketaman» degan taksi bormi?",
      "«Salonda ayol kishi bor» degan haydovchi bormi?",
      "Odam kerak degan haydovchi bormi?",
      "Urgutdan Toshkentga 2 odam, salonda ayol kishi bor❓",
      "Urgutdan Toshkentga 2 odam, pochta bulsa olamanmi?",
      "Urgutdan Toshkentga 2 odam, pochta bulsa olaman emas",
      "Urgutdan Toshkentga 2 odam, taksi kerak, pochta bulsa olaman")) {
   UUID id = receive(-1001, next + 100, t, text);
   assertThat(db.one("select m.category,r.state from messages m left join reviews r on r.message_id=m.id where m.id=?", id))
       .as(text).containsEntry("category", "UNCERTAIN").containsEntry("state", "PENDING");
  }
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
 }

 @Test void bareHeadcountReplyRequiresConfirmedCustomerContext() {
  customer();
  ingress.accept(new Pipeline.Incoming(1, -1001, 99, 30L, null, t.plusSeconds(1), "2 odam", null, 1L, false, 0));
  ingress.drain();
  assertThat(db.one("select category from messages where message_id=99")).containsEntry("category", "CUSTOMER_REQUEST");
  receive(-1001, 40L, t, "2 odam");
  ingress.accept(new Pipeline.Incoming(1, -1001, 100, 50L, null, t.plusSeconds(1), "2 odam", null, 2L, false, 0));
  ingress.drain();
  assertThat(db.one("select category from messages where message_id=100")).containsEntry("category", "UNCERTAIN");
  assertThat(count("requests")).isEqualTo(2);
 }

 @Test void driverAdsCommercialAdsAndPhoneOnlyMessagesStayOutOfReview() {
  var examples = Map.of(
      "DRIVER_OFFER", List.of(
          "Toshkentdan Urgutga 2 odam pochtalar bo‘lsa olib ketaman",
          "TOSHKENTDAN SAMARQAND SHAXAR TAYLOQ URGUTGA POCHTALAR BÒLSA OLAMIZ.",
          "Самарқанд шаҳардан, Тошкентга юрамиз! Одам, почта бӯлса оламиз!",
          "Toshkentdan Urgutga yuramiz! 🔹 Bo‘sh joy: 4 ta 🔹 Vaqt: Mijoz vaqti bilan 🔹 Avto: Jentra",
          "Toshkentdan Urgutga 🔹 Pochta: Qabul qilinadi 🔹 Xizmat: Manzildan manzilgacha",
          "Samarqand Urgut Tayloqdan Toshkentga 2 odam pochta olib yuramiz"),
      "ADVERTISEMENT", List.of(
          "Уй Жой куриш учун Шахсий томорка Сотилади 31,5 Соток, Кадастри бор",
          "Barcha turdagi zamonaviy antiradarlarni proshivka va bazasini yangilaymiz."),
      "OTHER", List.of("901234567", "+998 (90) 123-45-67", "☎️ +998 90 123 45 67 / 91 234 56 78"));
  for (var example : examples.entrySet()) {
   for (String message : example.getValue()) {
    UUID id = receive(-1001, 10L, t, message);
    assertThat(db.one("select category,payload from messages where id=?", id))
        .as(message).containsEntry("category", example.getKey()).containsEntry("payload", null);
   }
  }
  assertThat(count("reviews")).isZero();
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();

  for (String text : List.of(
      "Toshkentdan Urgutga bo‘sh joy: 2 ta bormi? Taksi kerak",
      "Toshkentdan Urgutga pochtalar yuborish uchun taksi kerak",
      "Samarqanddan Toshkentga 2 kishi, moshina kk. +998 90 123 45 67",
      "Тошкентдан Самарқандга машина керак, 2 киши")) {
   UUID id = receive(-1001, next + 100, t, text);
   assertThat(db.one("select category from messages where id=?", id))
       .as(text).containsEntry("category", "CUSTOMER_REQUEST");
   db.update("delete from rate_reservations");
   publisher.send();
  }
  assertThat(db.count("select count(*) from deliveries where state='SENT' and chat_id=-9001")).isEqualTo(4);
  for (String text : List.of(
      "Toshkentdan Urgutga pochtalar bòlsa olib ketamizmi?",
      "Toshkentdan Urgutga «pochtalar bo‘lsa olib yuramiz» degan haydovchi bormi?",
      "Toshkentdan Urgutga 2 odam, tel 901234567")) {
   assertThat(classifier.classify(text, route, null, false).category()).as(text).isEqualTo("UNCERTAIN");
  }
 }

 @Test void pickupRoutesAndPromotionsStayOutOfReviewWhileCustomerRequestsAreSent() {
  var examples = Map.of(
      "DRIVER_OFFER", List.of(
          "Assalomu alaykum\n\nUrgutdan yuramiz\nJartepadan yuramiz\nTayloqdan yuramiz\nToshkentga yuramiz\nTOSHKENTGA YURAMIZ\n\nPOCHTA UCHUN TOM BAGAJ BOR\n\n901234567",
          "Samarqand \nUrgut \nChumchuqli \nMumunobod \nTerakdan \nJartepa dan Toshkentga yuramiz 90 123 4567",
          "Urgutdan yuramiz, Jartepadan yuramiz, Toshkentga yuramiz. Tel: 901234567",
          "Pochta uchun tom bagaj bor"),
      "SPAM", List.of(
          "\uFEFFПогоню одну темку где ты реально будешь лутать бабки от 15000 день",
          "Kuniga 15 ming topasiz, batafsil yozing"),
      "ADVERTISEMENT", List.of(
          "Assalomu alaykum 🤖\nBizning bot orqali tez va oson taxi toping ✅\n\nPastdagi ➕ tugmasini bosing va foydalanishni boshlang 🎛"));
  for (var example : examples.entrySet()) {
   for (String text : example.getValue()) {
    UUID id = receive(-1001, 10L, t, text);
    assertThat(db.one("select category,payload from messages where id=?", id))
        .as(text).containsEntry("category", example.getKey()).containsEntry("payload", null);
   }
  }
  assertThat(count("reviews")).isZero();
  assertThat(count("deliveries")).isZero();

  for (String text : List.of(
      "Urgutdan Toshkentga pochta uchun tom bagaj bor? Taksi kerak. 901234567",
      "Urgutdan Toshkentga bugun 2 kishi yuramiz, mashina kerak. 901234567",
      "Samarqanddan Toshkentga taksi kerak, 15 mingga boraman",
      "Urgutdan Toshkentga taksi kerak. Bot orqali topsam bo‘ladimi?")) {
   UUID id = receive(-1001, next + 100, t, text);
   assertThat(db.one("select category from messages where id=?", id))
       .as(text).containsEntry("category", "CUSTOMER_REQUEST");
   db.update("delete from rate_reservations");
   publisher.send();
  }
  assertThat(db.count("select count(*) from deliveries where state='SENT' and chat_id=-9001")).isEqualTo(4);
  for (String text : List.of(
      "Urgutdan Toshkentga yuramiz. 901234567",
      "Samarqand\nUrgut\nJartepa dan Toshkentga yuramiz❓ 901234567",
      "Urgutdan yuramiz, Urgutdan yuramiz, Toshkentga yuramiz. 901234567")) {
   assertThat(classifier.classify(text, route, null, false).category()).as(text).isEqualTo("UNCERTAIN");
  }
 }

 @Test void wholeMessageSeparatesShortPassengerRequestsFromDriverOffers() {
  for (String text : List.of(
      "Toshkentdan Urgutga bir kishi soat 17 ga 901234567",
      "Toshkentdan Urgutga, 1 kishi, soat 17 ga",
      "Тошкентдан Ургутга бир киши соат 17 га")) {
   var result = classifier.classify(text, route, null, false);
   assertThat(result.category()).as(text).isEqualTo("CUSTOMER_REQUEST");
   assertThat(result.trips()).singleElement().satisfies(trip -> {
    assertThat(trip.passengers()).isEqualTo(1);
    assertThat(trip.time()).isEqualTo("soat 17 ga");
    assertThat(trip.directionKnown()).isTrue();
   });
  }
  var clockTime = classifier.classify("Toshkentdan Urgutga 2 ta odam, soat 17:30 da", route, null, false);
  assertThat(clockTime.category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(clockTime.trips()).singleElement().satisfies(trip -> {
   assertThat(trip.passengers()).isEqualTo(2);
   assertThat(trip.time()).isEqualTo("soat 17:30 da");
  });
  for (String text : List.of(
      "📝\nJuma\n\nPAST DARGʻOM\n\nSAMARQANDDAN\n\nTOSHKENTGA YURAMIZ\n\nkilent vaqtiga qarab\nzakazgaxam yuramiz 24/7\n901234567",
      "🏰 PAST DARGʻOM\n\n🏫 JUMA\n\n🕌 SAMARQAND SHAHARDAN\n\n🏬 TOSHKENTGA YURAMIZ\n\n🛣 KILINT VAQTIGA QARAB\n🚨 Zakazgaxam yuramiz\n💵 Kelishilgan xolda 🤝\n📞 901234567",
      "Toshkentdan Urgutga soat 17 da yuramiz, ikki kishilik joy bor",
      "Toshkentdan Urgutga 1 kishi soat 17 ga pochta olamiz")) {
   assertThat(classifier.classify(text, route, null, false).category())
       .as(text).isEqualTo("DRIVER_OFFER");
  }
  for (String text : List.of(
      "Тошкентдан тайлокка почта бор срочнирок єкан 901234567",
      "Toshkentdan Urgutga 2 kishi",
      "Toshkentdan Urgutga soat 17 da yuramiz, bir kishi",
      "Toshkentdan Urgutga soat 17 ga 1 kishi 2 kishi",
      "Toshkentdan Urgutga bir kishi soat 25 ga",
      "Toshkentdan Urgutga bir kishi soat 17 ga joy bor, taksi kerak")) {
   assertThat(classifier.classify(text, route, null, false).category())
       .as(text).isEqualTo("UNCERTAIN");
  }

  UUID id = receive(-1001, 10L, t, "Toshkentdan Urgutga bir kishi soat 17 ga 901234567");
  assertThat(db.one("select category from messages where id=?", id))
      .containsEntry("category", "CUSTOMER_REQUEST");
  publisher.send();
  assertThat(db.count("select count(*) from deliveries where state='SENT'")).isEqualTo(1);
 }

 @Test void carCapacityAndSpacedPickupOffersStayOutOfReview() {
  for (String text : List.of(
      "🚕🚕Тошкентдан Самарканд, Тайлок Ургут Жартепга 6 кишилик Ларгус бор томда багаж бор клент вактига караб юрамиз\n+998901234567\n+998911234567",
      "▶️ T O SH K E N D A N\n◀️ S A M A R Q A N D G A\n👮 O D A M. X A M D A\n📨 P O CH T A , O L A M I Z\n🚗 M O SH I N A. K O B O L T\n🚓 T O M. BAGAJ BOR\nMANZILDAN MANZILGACHA\n+998901234567",
      "Urgutdan yuramiz, Jartepadan yuramiz, Toshkentga yuramiz. 901234567")) {
   UUID id = receive(-1001, 10L, t, text);
   assertThat(db.one("select category,payload from messages where id=?", id))
       .as(text).containsEntry("category", "DRIVER_OFFER").containsEntry("payload", null);
  }
  assertThat(count("reviews")).isZero();
  assertThat(count("deliveries")).isZero();

  for (String text : List.of(
      "Urgutdan Toshkentga 6 kishilik Largus bormi? Mashina kerak.",
      "Urgutdan Toshkentga 6 kishilik Largus bor? Taksi kerak.",
      "Toshkentdan Samarqandga P O CH T A yuborish uchun taksi kerak.")) {
   UUID id = receive(-1001, next + 100, t, text);
   assertThat(db.one("select category from messages where id=?", id))
       .as(text).containsEntry("category", "CUSTOMER_REQUEST");
   db.update("delete from rate_reservations");
   publisher.send();
  }
  assertThat(db.count("select count(*) from deliveries where state='SENT' and chat_id=-9001")).isEqualTo(3);
 }

 @Test void groupBotAcknowledgementsAreIgnoredWithoutDroppingCustomerRequests() {
  for (String notification : List.of(
      """
      Assalomu alaykum #☻️
      Sizning zakazingiz shafyorlar 🚖 guruhiga tushdi ✅
      Lichkada ishonchli shafyorlarimiz kutmoqda❗️
      Agar oson buyurtma bermoqchi bo'lsangiz shunchaki telefon raqmingizni yozib qoldiring ✍️
      Guruh sizga maqul bo'lsa do'stlaringizga ulashing
      @test_taxi_group
      """,
      "Сизнинг заказингиз шафёрлар 🚖 гуруҳига тушди ✅",
      "Buyurtmangiz haydovchilar guruhiga yuborildi. Mashina kerak deb yozishingiz mumkin.",
      "Sizning buyurtmangiz 🚕 haydovchilar guruhiga uzatildi")) {
   UUID id = receive(-1001, 10L, t, notification);
   assertThat(db.one("select category,payload,payload_key from messages where id=?", id))
       .containsEntry("category", "OTHER")
       .containsEntry("payload", null)
       .containsEntry("payload_key", null);
  }
  assertThat(count("reviews")).isZero();
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
  assertThat(db.count("select count(*) from inbox where payload is not null")).isZero();

  for (String request : List.of(
      "Toshkentdan Urgutga mashina kerak, telefon raqamimni yozib qoldiraman",
      "Toshkentdan Urgutga 2 kishi, haydovchilar guruhiga yuboring, mashina kerak")) {
   UUID id = receive(-1001, next + 100, t, request);
   assertThat(db.one("select category from messages where id=?", id))
       .containsEntry("category", "CUSTOMER_REQUEST");
  }
  assertThat(count("deliveries")).isEqualTo(2);
 }

 @Test void uncertainStaysUntilDecisionAndRejectErasesKey(){UUID id=receive(-1001,10L,t,"boramizmi?");var row=db.one("select * from messages where id=?",id);UUID key=(UUID)row.get("payload_key");byte[] ciphertext=(byte[])row.get("payload");assertThat(vault.open(key,ciphertext)).isEqualTo("boramizmi?");pipeline.review(id,1,false,null,null,auth.actor(2001));assertThat(db.one("select payload from messages where id=?",id).get("payload")).isNull();assertThatThrownBy(()->vault.open(key,ciphertext)).isInstanceOf(ApiError.class);}
 @Test void rejectingEditedReviewErasesAllUncertainRevisionKeys(){UUID id=receive(-1001,10L,t,"boramizmi?");var first=db.one("select payload_key,payload from messages where id=?",id);edit(id,"qachon ekan?",1);pipeline.review(id,2,false,null,null,auth.actor(2001));assertThat(count("revisions")).isZero();assertThatThrownBy(()->vault.open((UUID)first.get("payload_key"),(byte[])first.get("payload"))).isInstanceOf(ApiError.class);}
 @Test void approvingUncertainUsesRoutingPipeline(){UUID id=receive(-1001,10L,t,"biz ham boramiz");pipeline.review(id,1,true,route,null,auth.actor(2001));assertThat(count("requests")).isEqualTo(1);assertThat(count("deliveries")).isEqualTo(1);assertThat(db.one("select state from reviews").get("state")).isEqualTo("APPROVED");}
 @Test void staleReviewCannotApproveNewerRevision(){UUID id=receive(-1001,10L,t,"boramizmi?");edit(id,"qachon ekan?",1);assertThatThrownBy(()->pipeline.review(id,1,true,route,null,auth.actor(2001))).isInstanceOf(ApiError.class);assertThat(count("deliveries")).isZero();}
 @Test void moderatorCannotDecideButMayLabel()throws Exception{UUID id=receive(-1001,10L,t,"boramizmi?");mvc.perform(post("/api/reviews/"+id+"/label").header("Authorization",token(2002)).contentType("application/json").content("{\"label\":\"CUSTOMER\"}")).andExpect(status().isOk());mvc.perform(post("/api/reviews/"+id+"/decision").header("Authorization",token(2002)).contentType("application/json").content("{\"revision\":1,\"approve\":true}")).andExpect(status().isForbidden());assertThat(count("review_labels")).isEqualTo(1);}
 @Test void simultaneousAdminApprovalsProduceOneAnnouncement()throws Exception{UUID id=receive(-1001,10L,t,"boramizmi?");try(var pool=Executors.newVirtualThreadPerTaskExecutor()){var jobs=new ArrayList<Callable<Boolean>>();for(int i=0;i<8;i++)jobs.add(()->{try{pipeline.review(id,1,true,route,null,auth.actor(2001));return true;}catch(ApiError e){return false;}});long successes=0;for(var f:pool.invokeAll(jobs))if(f.get())successes++;assertThat(successes).isEqualTo(1);}assertThat(count("deliveries")).isEqualTo(1);}
 @Test void manualMultipleTripsPersist(){UUID id=receive(-1001,10L,t,"bir nechta safar bor");pipeline.review(id,1,true,null,List.of(new Pipeline.ManualTrip(1L,2L,2,"ertaga"),new Pipeline.ManualTrip(1L,3L,1,null)),auth.actor(2001));assertThat(count("requests")).isEqualTo(2);assertThat(count("message_analysis")).isEqualTo(1);}
 @Test void noMessagesBeforeMonitoringOrDuringOff(){ingress.accept(event(-1001,100,1L,t.minusSeconds(20),"mashina kerak",false,0));db.update("update monitoring set stopped_at=? where chat_id=-1001",Timestamp.from(t.plusSeconds(10)));db.update("insert into monitoring(chat_id,started_at) values(-1001,?)",Timestamp.from(t.plusSeconds(20)));ingress.accept(event(-1001,101,1L,t.plusSeconds(15),"mashina kerak",false,0));ingress.accept(event(-1001,102,1L,t.plusSeconds(25),"mashina kerak",false,0));ingress.drain();assertThat(count("requests")).isEqualTo(1);}
 @Test void admittedWorkContinuesAfterManualOff(){ingress.accept(event(-1001,100,1L,t,"mashina kerak",false,0));db.update("update sources set enabled=false where chat_id=-1001");ingress.drain();assertThat(count("requests")).isEqualTo(1);publisher.send();assertThat(db.one("select state from deliveries").get("state")).isEqualTo("SENT");}
 @Test void independentFoundTaxiMessageDoesNotCancelEarlierRequest(){customer();receive(-1001,10L,t.plusSeconds(2),"mashina topdim");assertThat(db.one("select state from deliveries").get("state")).isEqualTo("PENDING");}
 @Test void cancellationEditCancelsOnlyUnsentCopies(){UUID id=customer();db.update("insert into routes(a,b,destination,title) values(1,3,-9002,'Buxoro')");publisher.send();edit(id,"mashina topdim",1);assertThat(db.one("select state from deliveries").get("state")).isEqualTo("SENT");assertThat(db.count("select count(*) from deliveries where kind='UPDATE'")).isZero();}
 @Test void cancellationEditCancelsUnsentRequest(){UUID id=customer();edit(id,"kerak emas",1);assertThat(db.one("select state from deliveries").get("state")).isEqualTo("CANCELLED");}
 @Test void sourceDeletionPreservesConfirmedAnnouncement() {
  customer();
  publisher.send();
  pipeline.deleted(1, -1001, 1);
  assertThat(db.one("select state,telegram_message_id from deliveries"))
      .containsEntry("state", "SENT").containsEntry("telegram_message_id", 77L);
  assertThat(db.one("select deleted from messages").get("deleted")).isEqualTo(true);
 }

 @Test void sourceDeletionCancelsUnsentDeliveryAndDoesNotReplayAnEdit() {
  UUID id = customer();
  edit(id, "Toshkentdan Samarqandga 3 kishi, mashina kerak", 1);
  pipeline.deleted(1, -1001, 1);
  edit(id, "Toshkentdan Samarqandga 4 kishi, mashina kerak", 2);
  runEdits();
  publisher.send();
  assertThat(db.one("select state from deliveries").get("state")).isEqualTo("CANCELLED");
  verify(bot, never()).call(eq("sendMessage"), anyMap());
 }

 @Test void sourceDeletionKeepsRequestWhileAnotherCopyExists() {
  customer();
  receive(-1002, 10L, t.plusSeconds(1), "Toshkentdan Samarqandga 2 kishi, mashina kerak");
  pipeline.deleted(1, -1001, 1);
  assertThat(db.one("select state from deliveries").get("state")).isEqualTo("PENDING");
  pipeline.deleted(1, -1002, 2);
  assertThat(db.one("select state from deliveries").get("state")).isEqualTo("CANCELLED");
 }

 @Test void sourceDeletionBeforeClassificationPreventsPublishing() {
  ingress.accept(event(-1001, 100, 10L, t, "Toshkentdan Samarqandga mashina kerak", false, 0));
  pipeline.deleted(1, -1001, 100);
  ingress.drain();
  assertThat(count("requests")).isZero();
  assertThat(count("deliveries")).isZero();
 }
 @Test void rapidEditsCoalesceAndOnlyNotifyOriginalDestination(){UUID id=customer();publisher.send();edit(id,"Toshkentdan Buxoroga 2 kishi, mashina kerak",1);edit(id,"Toshkentdan Buxoroga 3 kishi, mashina kerak",2);assertThat(count("edit_jobs")).isEqualTo(1);assertThat(count("revisions")).isEqualTo(2);runEdits();assertThat(db.rows("select chat_id from deliveries where kind='UPDATE'")).extracting(r->r.get("chat_id")).containsExactly(-9001L);}
 @Test void pendingEditUsesLatestRoute(){UUID id=customer();edit(id,"Buxorodan Toshkentga mashina kerak",1);runEdits();assertThat(db.one("select chat_id from deliveries where state='PENDING'").get("chat_id")).isEqualTo(-9000L);}
 @Test void addingRouteDoesNotReplayOldFallback(){receive(-1001,1L,t,"Toshkentdan Buxoroga mashina kerak");db.update("insert into routes(a,b,destination,title) values(1,3,-9003,'Buxoro')");receive(-1001,2L,t,"Toshkentdan Buxoroga mashina kerak");assertThat(db.rows("select chat_id from deliveries order by created_at")).extracting(r->r.get("chat_id")).containsExactly(-9000L,-9003L);}
 @Test void permissionFailureBlocksOnlyOneGroup(){customer();receive(-1002,22L,t,"Buxorodan Toshkentga mashina kerak");when(bot.call(eq("sendMessage"),anyMap())).thenAnswer(a->{Map<String,Object> body=a.getArgument(1);return ((Number)body.get("chat_id")).longValue()==-9001?new BotApi.Response(false,403,null,0):new BotApi.Response(true,200,json.createObjectNode().put("message_id",88),0);});publisher.send();publisher.send();assertThat(db.one("select state from deliveries where chat_id=-9001").get("state")).isEqualTo("BLOCKED_PERMISSION");assertThat(db.one("select state from deliveries where chat_id=-9000").get("state")).isEqualTo("SENT");}
 @Test void timeoutIsUnknownAndNeverBlindlyRetried(){customer();when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,0,null,0));publisher.send();publisher.send();verify(bot,times(1)).call(eq("sendMessage"),anyMap());assertThat(db.one("select state from deliveries").get("state")).isEqualTo("RETRY_WAIT");}
 @Test void rateLimitPreservesRetryAfter(){customer();when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,429,null,31));Instant before=Instant.now();publisher.send();var d=db.one("select state,due_at from deliveries");assertThat(d.get("state")).isEqualTo("RETRY_WAIT");assertThat(((Timestamp)d.get("due_at")).toInstant()).isAfterOrEqualTo(before.plusSeconds(31));publisher.send();verify(bot,times(1)).call(eq("sendMessage"),anyMap());}
 @Test void staleSendingBecomesUnknownAfterRestart(){customer();db.update("update deliveries set state='SENDING',attempted_at=now()-interval '2 minutes'");publisher.send();assertThat(db.one("select state from deliveries").get("state")).isEqualTo("RETRY_WAIT");verify(bot,never()).call(eq("sendMessage"),anyMap());}

 @Test void independentAlertsAndMenuSendWhileAnEarlierAlertAwaitsResolution() {
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "First alert", null, null);
  db.update("update deliveries set state='UNKNOWN',created_at=now()-interval '1 minute'");
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "Second alert", null, null);
  pipeline.enqueue(null, null, 1001L, "MENU", 1, "Management menu", null, null);

  publisher.send();
  db.update("delete from rate_reservations");
  publisher.send();

  assertThat(db.one("select state from deliveries where kind='MENU'").get("state")).isEqualTo("SENT");
  assertThat(db.rows("select state from deliveries where kind='ALERT' order by created_at"))
      .extracting(row -> row.get("state")).containsExactly("UNKNOWN", "SENT");
  verify(bot, times(2)).call(eq("sendMessage"), anyMap());
 }

 @Test void independentRequestsContinuePastUnresolvedDeliveriesInTheSameGroup() {
  customer();
  UUID original = (UUID) db.one("select id from deliveries").get("id");
  long sender = 20;
  for (String state : List.of("UNKNOWN", "BLOCKED_PERMISSION", "FAILED", "WAITING_REVIEW", "RETRY_WAIT")) {
   db.update("update deliveries set state=?,due_at=now()+interval '1 hour' where id=?", state, original);
   UUID message = receive(-1001, sender++, t, "Toshkentdan Samarqandga 3 kishi, mashina kerak");
   db.update("delete from rate_reservations");
   publisher.send();
   assertThat(db.one("select d.state from deliveries d join request_sources rs on rs.request_id=d.request_id where rs.message_id=?", message))
       .containsEntry("state", "SENT");
   assertThat(db.one("select state from deliveries where id=?", original)).containsEntry("state", state);
  }
  verify(bot, times(5)).call(eq("sendMessage"), anyMap());
 }

 @Test void independentInFlightDeliveryDoesNotHoldAnOlderReadyRequest() {
  customer();
  UUID message = receive(-1001, 20L, t, "Toshkentdan Samarqandga 3 kishi, mashina kerak");
  db.update("update deliveries set state='SENDING',attempted_at=now() where request_id in(select request_id from request_sources where message_id=?)", message);
  db.update("insert into rate_reservations(chat_id) values(-9001)");
  publisher.send();
  verify(bot, never()).call(eq("sendMessage"), anyMap());
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(1);
  db.update("delete from rate_reservations");
  publisher.send();
  assertThat(db.count("select count(*) from deliveries where state='SENT'")).isEqualTo(1);
  assertThat(db.count("select count(*) from deliveries where state='SENDING'")).isEqualTo(1);
  verify(bot, times(1)).call(eq("sendMessage"), anyMap());
 }

 @Test void unresolvedMultipartDeliveryHoldsOnlyItsOwnPartsAndUpdates() throws Exception {
  UUID message = receive(-1001, 10L, t, "mashina kerak " + "😀 salom ".repeat(900));
  UUID request = (UUID) db.one("select request_id from request_sources where message_id=?", message).get("request_id");
  UUID first = (UUID) db.one("select id from deliveries where request_id=? and part=0", request).get("id");
  db.update("update deliveries set state='UNKNOWN' where id=?", first);
  pipeline.enqueue(request, route, -9001, "UPDATE", 2, "Safar yangilandi", null, null);
  UUID independent = receive(-1001, 20L, t, "Toshkentdan Samarqandga 3 kishi, mashina kerak");
  publisher.send();
  assertThat(db.one("select d.state from deliveries d join request_sources rs on rs.request_id=d.request_id where rs.message_id=?", independent))
      .containsEntry("state", "SENT");
  assertThat(db.count("select count(*) from deliveries where request_id=? and state='SENT'", request)).isZero();
  var response = mvc.perform(get("/api/deliveries").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andReturn();
  for (var row : json.readTree(response.getResponse().getContentAsString()).path("items")) {
   if (row.path("request_id").asText().equals(request.toString()) && row.path("state").asText().equals("PENDING"))
    assertThat(row.path("blocked_by").asText()).isEqualTo(first.toString());
  }
  db.update("update deliveries set state='SENT' where id=?", first);
  long parts = count("deliveries");
  for (int attempt = 0; attempt < parts; attempt++) {
   db.update("delete from rate_reservations");
   publisher.send();
  }
  assertThat(db.count("select count(*) from deliveries where request_id=? and state<>'SENT'", request)).isZero();
 }
 @Test void splittingPreservesFullUnicodeText(){String original="Toshkentdan Samarqandga mashina kerak " + "😀 Salom ".repeat(900);receive(-1001,1L,t,original);StringBuilder combined=new StringBuilder();for(var row:db.rows("select * from deliveries order by part")){String chunk=vault.open((UUID)row.get("payload_key"),(byte[])row.get("body"));assertThat(chunk.length()).isLessThanOrEqualTo(4000);combined.append(chunk);}assertThat(combined.toString()).contains(original);assertThat(count("deliveries")).isGreaterThan(1);}
 @Test void ownerOnlyMayManageSuperAdmins()throws Exception{String body="{\"userId\":3003,\"role\":\"SUPERADMIN\",\"active\":true}";mvc.perform(post("/api/team").header("Authorization",token(2003)).contentType("application/json").content(body)).andExpect(status().isForbidden());mvc.perform(post("/api/team").header("Authorization",token(1001)).contentType("application/json").content(body)).andExpect(status().isOk());}
 @Test void revocationAffectsExistingSession()throws Exception{String h=token(2001);db.update("update team set active=false where user_id=2001");mvc.perform(get("/api/sources").header("Authorization",h)).andExpect(status().isForbidden());}
 @Test void adminDestinationGrantEnforced()throws Exception{String body="{\"a\":1,\"b\":3,\"destination\":-9900}";mvc.perform(post("/api/routes").header("Authorization",token(2001)).contentType("application/json").content(body)).andExpect(status().isForbidden());db.update("update team set manage_destinations=true where user_id=2001");mvc.perform(post("/api/routes").header("Authorization",token(2001)).contentType("application/json").content(body)).andExpect(status().isOk());}
 @Test void allProtectedCollectionsRejectMissingSession()throws Exception{for(String name:List.of("sources","requests","reviews","team","settings","routes","dashboard"))mvc.perform(get("/api/"+name)).andExpect(status().isUnauthorized());}
 @Test void telegramInitDataSignatureExpiryAndReplay()throws Exception{String data=initData(1001,Instant.now().getEpochSecond());var login=auth.login(data);assertThat(login.get("token")).isNotNull();assertThatThrownBy(()->auth.login(data)).isInstanceOf(ApiError.class);assertThatThrownBy(()->auth.login(initData(1001,Instant.now().minusSeconds(600).getEpochSecond()))).isInstanceOf(ApiError.class);assertThatThrownBy(()->auth.login(data.replace("1001","1002"))).isInstanceOf(ApiError.class);}
 String initData(long id,long date)throws Exception{String user="{\"id\":"+id+",\"first_name\":\"Local\"}";String check="auth_date="+date+"\nuser="+user;String secret=System.getenv("TELEGRAM_BOT_TOKEN");String hash=HexFormat.of().formatHex(Auth.hmac(Auth.hmac("WebAppData".getBytes(StandardCharsets.UTF_8),secret),check));return "auth_date="+date+"&user="+URLEncoder.encode(user,StandardCharsets.UTF_8)+"&hash="+hash;}
 @Test void loginStoresTheCanonicalVerifiedSignature() throws Exception {
  String signed = initData(1001, Instant.now().getEpochSecond());
  int hashStart = signed.indexOf("&hash=") + "&hash=".length();
  String canonical = signed.substring(hashStart);
  auth.login(signed.substring(0, hashStart) + canonical.toUpperCase(Locale.ROOT));
  assertThat(db.one("select hash from auth_replays").get("hash")).isEqualTo(canonical);
 }

 @Test void dashboardRestrictsActiveAlertDetailsByRole() throws Exception {
  db.update("insert into alerts(code,summary) values('local','Synthetic issue')");
  for (long user : List.of(1001L, 2003L)) {
   mvc.perform(get("/api/dashboard").header("Authorization",token(user))).andExpect(status().isOk())
      .andExpect(jsonPath("$.alerts[0].summary").value("Synthetic issue"))
      .andExpect(jsonPath("$.alerts[0].code").doesNotExist());
  }
  mvc.perform(get("/api/dashboard").header("Authorization",token(2001))).andExpect(status().isOk())
     .andExpect(jsonPath("$.sources").isNumber()).andExpect(jsonPath("$.alerts").doesNotExist());
  mvc.perform(get("/api/alerts").header("Authorization",token(2001))).andExpect(status().isForbidden());
  mvc.perform(get("/api/dashboard").header("Authorization",token(2002))).andExpect(status().isForbidden());
 }

 @Test void alertsGoOnlyToOwnerAndActiveSuperAdmin(){db.update("insert into alerts(code,summary) values('local','Synthetic issue')");publisher.notifications();assertThat(db.rows("select chat_id from deliveries where kind='ALERT'")).extracting(r->r.get("chat_id")).containsExactlyInAnyOrder(1001L,2003L);}
 @Test void encryptedPayloadDoesNotContainPlaintext(){UUID id=customer();var m=db.one("select payload,payload_key from messages where id=?",id);assertThat(new String((byte[])m.get("payload"),StandardCharsets.UTF_8)).doesNotContain("mashina kerak");assertThat(vault.open((UUID)m.get("payload_key"),(byte[])m.get("payload"))).contains("mashina kerak");}
 @Test void manualDestinationReplacementPreservesSentAndMovesPending()throws Exception{customer();publisher.send();receive(-1002,33L,t,"mashina kerak");mvc.perform(put("/api/routes/"+route+"/destination").header("Authorization",token(1001)).contentType("application/json").content("{\"chatId\":-9998,\"version\":1}")).andExpect(status().isOk());assertThat(db.one("select chat_id from deliveries where state='SENT'").get("chat_id")).isEqualTo(-9001L);assertThat(db.one("select chat_id from deliveries where state='PENDING'").get("chat_id")).isEqualTo(-9998L);}
 @Test void invalidRequestIsDefiniteFailureNotPermissionRetry(){customer();when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,400,null,0));publisher.send();publisher.permissions();publisher.send();assertThat(db.one("select state from deliveries").get("state")).isEqualTo("FAILED");verify(bot,times(1)).call(eq("sendMessage"),anyMap());}
 @Test void cancellationAlsoCancelsDefinitivelyFailedSend(){UUID id=customer();db.update("update deliveries set state='FAILED'");edit(id,"kerak emas",1);assertThat(db.one("select state from deliveries").get("state")).isEqualTo("CANCELLED");}
 @Test void ambiguousPlaceNameGoesToReview(){db.update("insert into regions(name,aliases) values ('Test duplicate place','samarqand')");classifier.refresh();receive(-1001,10L,t,"Toshkentdan Samarqandga mashina kerak");assertThat(count("requests")).isZero();assertThat(count("reviews")).isEqualTo(1);}
 @Test void concurrentPublisherClaimsOnlyOneCopy()throws Exception{customer();try(var pool=Executors.newVirtualThreadPerTaskExecutor()){List<Callable<Void>> tasks=new ArrayList<>();for(int i=0;i<12;i++)tasks.add(()->{publisher.send();return null;});for(var result:pool.invokeAll(tasks))result.get();}verify(bot,times(1)).call(eq("sendMessage"),anyMap());assertThat(db.one("select state from deliveries").get("state")).isEqualTo("SENT");}
 @Test void uncertaintyEditHoldsPendingUntilAdminDecides(){UUID id=customer();edit(id,"qachon ekan?",1);publisher.send();verify(bot,never()).call(eq("sendMessage"),anyMap());assertThat(db.one("select state from deliveries").get("state")).isEqualTo("WAITING_REVIEW");pipeline.review(id,2,true,route,null,auth.actor(2001));runEdits();assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(1);}
 @Test void sharedDestinationReplacementSplitsOnlyPendingBinding()throws Exception{long urgut=Db.num(db.one("select id from regions where name='Urgut'").get("id"));long specific=Db.num(db.one("insert into routes(a,b,destination,title) values(?,?,?,'Urgut') returning id",1,urgut,-9001).get("id"));receive(-1001,1L,t,"Urgutdan Toshkentga mashina kerak");mvc.perform(put("/api/routes/"+specific+"/destination").header("Authorization",token(1001)).contentType("application/json").content("{\"chatId\":-9998,\"version\":1}")).andExpect(status().isOk());assertThat(db.rows("select chat_id from deliveries where state='PENDING'")).extracting(r->r.get("chat_id")).containsExactlyInAnyOrder(-9001L,-9998L);}
 @Test void unknownResolutionRequiresVersionAndConfirmedTelegramId()throws Exception{customer();db.update("update deliveries set state='UNKNOWN'");UUID id=(UUID)db.one("select id from deliveries").get("id");mvc.perform(post("/api/deliveries/"+id+"/resolve").header("Authorization",token(1001)).contentType("application/json").content("{\"action\":\"confirmed_sent\",\"messageId\":7788,\"version\":1}")).andExpect(status().isOk());mvc.perform(post("/api/deliveries/"+id+"/resolve").header("Authorization",token(1001)).contentType("application/json").content("{\"action\":\"retry_confirmed_unsent\",\"version\":1}")).andExpect(status().isConflict());assertThat(db.one("select state,telegram_message_id from deliveries")).containsEntry("state","SENT").containsEntry("telegram_message_id",7788L);}
 @Test void partialDeliveryDoesNotSkipOrRepeatConfirmedChunks()throws Exception{receive(-1001,1L,t,"mashina kerak "+"😀 salom ".repeat(900));publisher.send();db.update("delete from rate_reservations");when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,0,null,0));publisher.send();db.update("update deliveries set due_at=now()-interval '1 second' where state='RETRY_WAIT'");db.update("delete from rate_reservations");publisher.send();assertThat(db.count("select count(*) from deliveries where state='SENT'")).isEqualTo(1);db.update("update deliveries set state='UNKNOWN' where state='RETRY_WAIT'");assertThat(db.count("select count(*) from deliveries where state='UNKNOWN'")).isEqualTo(1);UUID id=(UUID)db.one("select id from deliveries where state='UNKNOWN'").get("id");mvc.perform(post("/api/deliveries/"+id+"/resolve").header("Authorization",token(1001)).contentType("application/json").content("{\"action\":\"retry_confirmed_unsent\",\"version\":1}")).andExpect(status().isOk());when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(true,200,json.createObjectNode().put("message_id",99),0));while(db.count("select count(*) from deliveries where state='PENDING'")>0){db.update("delete from rate_reservations");publisher.send();}assertThat(db.one("select attempts from deliveries where part=0").get("attempts")).isEqualTo(1);assertThat(db.count("select count(*) from deliveries where state='SENT'")).isEqualTo(count("deliveries"));}

 @Test void shortReplyUsesOnlyStoredCustomerContext(){receive(-1001,11L,t,"Buxorodan Toshkentga ertaga mashina kerak");ingress.accept(new Pipeline.Incoming(1,-1001,99,22L,null,t.plusSeconds(1),"+",null,1L,false,0));ingress.drain();assertThat(count("requests")).isEqualTo(2);assertThat(db.one("select r.origin,r.destination,r.travel_time from requests r join messages m on m.id=r.latest_message where m.message_id=99")).containsEntry("origin",3L).containsEntry("destination",1L).containsEntry("travel_time","ertaga");}
 @Test void missingReplyContextGoesToReviewWithoutHistoryFetch(){ingress.accept(new Pipeline.Incoming(1,-1001,99,22L,null,t,"+",null,8877L,false,0));ingress.drain();assertThat(count("reviews")).isEqualTo(1);assertThat(count("requests")).isZero();verifyNoInteractions(gateway);}
 @Test void queuedReplyWaitsForEarlierAdmittedCustomer(){ingress.accept(event(-1001,1,10L,t,"mashina kerak",false,0));ingress.accept(new Pipeline.Incoming(1,-1001,99,22L,null,t.plusSeconds(1),"men ham",null,1L,false,0));ingress.drain();assertThat(count("requests")).isEqualTo(2);}
 @Test void excludedMediaHasOnlyIdempotentMetadataAndNoCaptionPayload(){ingress.excludedMedia(1,-1001,881,t);ingress.excludedMedia(1,-1001,881,t);ingress.excludedMedia(1,-1001,882,t.minusSeconds(30));assertThat(count("excluded_media")).isEqualTo(1);assertThat(db.one("select media_count from sources where chat_id=-1001").get("media_count")).isEqualTo(1L);assertThat(count("messages")).isZero();assertThat(count("inbox")).isZero();}

 @Test void cosmeticEditIsRetainedWithoutNewAnnouncement(){UUID id=customer();publisher.send();edit(id,"TOSHKENTDAN  SAMARQANDGA 2 kishi, mashina kerak",1);runEdits();assertThat(count("revisions")).isEqualTo(1);assertThat(count("deliveries")).isEqualTo(1);}
 @Test void ruleValidationUsesActualClassifier()throws Exception{String rules=(String)db.one("select rules::text as value from rule_sets where id=1").get("value");long id=Db.num(db.one("insert into rule_sets(name,rules) values ('Test rules',?::jsonb) returning id",rules).get("id"));List<Map<String,String>> examples=new ArrayList<>();for(var e:Map.of("mashina kerak","CUSTOMER_REQUEST","odam kerak","DRIVER_OFFER","mashina topdim","OTHER","reklama","ADVERTISEMENT","https://example.invalid","SPAM","boramizmi?","UNCERTAIN").entrySet()){examples.add(Map.of("text",e.getKey(),"expected",e.getValue()));examples.add(Map.of("text",e.getKey(),"expected",e.getValue()));}var result=mvc.perform(post("/api/rules/"+id+"/validate").header("Authorization",token(1001)).contentType("application/json").content(json.writeValueAsString(Map.of("examples",examples)))).andReturn();if(result.getResolvedException()!=null)throw result.getResolvedException();assertThat(result.getResponse().getStatus()).isEqualTo(200);assertThat(json.readTree(result.getResponse().getContentAsString()).path("validated").asBoolean()).isTrue();}

 @Test void missingEndpointsAre404AndInvalidIdsAre400()throws Exception{mvc.perform(post("/__test/reset").contentType("application/json").content("{}")).andExpect(status().isNotFound());mvc.perform(get("/api/requests/not-a-uuid").header("Authorization",token(1001))).andExpect(status().isBadRequest());}

 @Test void adminBotStartMenuIsPrivateAuthorizedAndOffsetIdempotent()throws Exception{var updates=json.readTree("[{\"update_id\":1,\"message\":{\"from\":{\"id\":1001},\"chat\":{\"type\":\"private\"},\"text\":\"/start\"}},{\"update_id\":2,\"message\":{\"from\":{\"id\":4444},\"chat\":{\"type\":\"private\"},\"text\":\"/start\"}},{\"update_id\":3,\"message\":{\"from\":{\"id\":2001},\"chat\":{\"type\":\"group\"},\"text\":\"/start\"}}]");when(bot.call(eq("getUpdates"),anyMap())).thenAnswer(a->new BotApi.Response(true,200,((Number)((Map<?,?>)a.getArgument(1)).get("offset")).longValue()==0?updates:json.createArrayNode(),0));adminBot.poll();adminBot.poll();assertThat(count("deliveries")).isEqualTo(1);assertThat(db.one("select chat_id,kind from deliveries")).containsEntry("chat_id",1001L).containsEntry("kind","MENU");assertThat(db.setting("bot_update_offset")).isEqualTo("4");}
 @Test void adminBotConnectionFailureAndRecoveryAreVisible(){when(bot.call(eq("getUpdates"),anyMap())).thenReturn(new BotApi.Response(false,401,null,0));adminBot.poll();assertThat(db.one("select active from alerts where code='admin_bot'").get("active")).isEqualTo(true);when(bot.call(eq("getUpdates"),anyMap())).thenReturn(new BotApi.Response(true,200,json.createArrayNode(),0));adminBot.poll();assertThat(db.one("select active from alerts where code='admin_bot'").get("active")).isEqualTo(false);}

 @Test void telegramPickerIsScopedToRequesterAndStoresNamesWithoutGrantingAccess() throws Exception {
  var updates = json.readTree("""
      [{"update_id":1,"message":{"from":{"id":1001},"chat":{"type":"private","id":1001},"text":"/start pick_person"}},
       {"update_id":2,"message":{"from":{"id":1001},"chat":{"type":"private","id":1001},"users_shared":{"request_id":1,"users":[{"user_id":3001,"first_name":"Sinov","last_name":"Admin","username":"sinov_admin"}]}}},
       {"update_id":3,"message":{"from":{"id":2002},"chat":{"type":"private","id":2002},"users_shared":{"request_id":1,"users":[{"user_id":3002,"first_name":"Unauthorized"}]}}},
       {"update_id":4,"message":{"from":{"id":1001},"chat":{"type":"private","id":1001},"chat_shared":{"request_id":2,"chat_id":-9004,"title":"Guruh"}}}]
      """);
  when(bot.username()).thenReturn("YolchiLocalBot");
  when(bot.call(eq("getUpdates"), anyMap())).thenReturn(new BotApi.Response(true, 200, updates, 0));
  adminBot.poll();
  assertThat(count("telegram_picks")).isEqualTo(2);
  assertThat(db.count("select count(*) from team where user_id=3001")).isZero();
  db.update("update deliveries set due_at=now()+interval '1 minute' where kind='MENU'");
  publisher.send();
  verify(bot).call(eq("sendMessage"), argThat(body ->
      json.valueToTree(body).path("reply_markup").path("keyboard").path(0).path(0)
          .path("request_users").path("request_id").asInt() == 1));
  mvc.perform(get("/api/telegram/picks/person").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].title").value("Sinov Admin"));
  mvc.perform(get("/api/telegram/picks/person").header("Authorization", token(2003)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
  mvc.perform(get("/api/telegram/picks/destination").header("Authorization", token(2002)))
      .andExpect(status().isForbidden());
  mvc.perform(post("/api/team").header("Authorization", token(1001)).contentType("application/json")
      .content("{\"userId\":3001,\"role\":\"ADMIN\",\"active\":true}"))
      .andExpect(status().isOk());
  assertThat(db.one("select display_name,username from team where user_id=3001"))
      .containsEntry("display_name", "Sinov Admin").containsEntry("username", "sinov_admin");
 }

 @Test void bulkDeliveryReviewClosesAllPagesAndAuditsWithoutChangingOtherStates() throws Exception {
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "Tekshiruv", null, null);
  db.update("update deliveries set state='UNKNOWN'");
  db.update("""
      insert into deliveries(id,chat_id,kind,part,body,payload_key,state)
      select gen_random_uuid(),d.chat_id,d.kind,d.part,d.body,d.payload_key,
        case when n % 2 = 0 then 'FAILED' else 'BLOCKED_PERMISSION' end
      from deliveries d cross join generate_series(1,129) n
      """);
  db.update("""
      insert into deliveries(id,chat_id,kind,part,body,payload_key,state)
      select gen_random_uuid(),d.chat_id,d.kind,d.part,d.body,d.payload_key,s.state
      from (select * from deliveries limit 1) d
      cross join (values ('SENT'),('PENDING'),('RETRY_WAIT'),('SENDING'),('CANCELLED'),('WAITING_REVIEW')) s(state)
      """);
  db.update("insert into alerts(code,summary) values ('unknown_delivery','Sinov'),('delivery_invalid','Sinov')");
  mvc.perform(post("/api/deliveries/resolve-all").header("Authorization",token(2001)))
      .andExpect(status().isForbidden());
  assertThat(db.count("select count(*) from deliveries where state in ('UNKNOWN','FAILED','BLOCKED_PERMISSION')")).isEqualTo(130);
  mvc.perform(post("/api/deliveries/resolve-all").header("Authorization",token(2003)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.resolved").value(130));
  assertThat(db.count("select count(*) from deliveries where state='CANCELLED' and error='OPERATOR_REVIEWED' and version=2")).isEqualTo(130);
  assertThat(db.count("select count(*) from deliveries where version=1")).isEqualTo(6);
  assertThat(db.count("select count(*) from audit where action='DELIVERY_reviewed' and actor=2003")).isEqualTo(130);
  assertThat(db.count("select count(*) from alerts where active")).isZero();
  mvc.perform(post("/api/deliveries/resolve-all").header("Authorization",token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.resolved").value(0));
  assertThat(db.count("select count(*) from audit where action='DELIVERY_reviewed'")).isEqualTo(130);
  verify(bot, never()).call(eq("sendMessage"),anyMap());
 }

 @Test void briefSourceTimeoutIsSavedWithoutNotificationAndKeepsLastReasonAfterRecovery() throws Exception {
  var failure = new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY,"TIMEOUT","Telegram javobi kechikdi",30);
  Instant before = Instant.now();
  sourceAccess.failed(-1001,failure);
  var source = db.one("select * from sources where chat_id=-1001");
  assertThat(source).containsEntry("access","TEMPORARY").containsEntry("access_error_code","TIMEOUT")
      .containsEntry("access_error_kind","TEMPORARY").containsEntry("access_error_detail","Telegram javobi kechikdi");
  assertThat(((Timestamp)source.get("access_retry_at")).toInstant()).isAfterOrEqualTo(before.plusSeconds(30));
  publisher.notifications();
  assertThat(count("alerts")).isZero();
  assertThat(count("deliveries")).isZero();
  assertThat(sourceAccess.verified(-1001,false)).isTrue();
  assertThat(db.one("select access,access_failures,access_error_code from sources where chat_id=-1001"))
      .containsEntry("access","OK").containsEntry("access_failures",0).containsEntry("access_error_code","TIMEOUT");
  mvc.perform(get("/api/sources").header("Authorization",token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.items[0].access_error_detail").value("Telegram javobi kechikdi"));
 }

 @Test void confirmedMembershipLossNotifiesOnlyOnceAndTemporaryErrorsCannotEraseIt() {
  var missing = SourceAccess.telegramFailure(400,"USER_NOT_PARTICIPANT");
  sourceAccess.failed(-1001,missing);
  sourceAccess.failed(-1001,missing);
  assertThat(db.one("select access from sources where chat_id=-1001").get("access")).isEqualTo("NOT_MEMBER");
  assertThat(db.one("select active,occurrences from alerts where code='source_-1001'"))
      .containsEntry("active",true).containsEntry("occurrences",1L);
  publisher.notifications();
  assertThat(count("deliveries")).isEqualTo(2);
  sourceAccess.failed(-1001,new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY,"TIMEOUT","Tekshiruv kechikdi",30));
  assertThat(db.one("select access,access_failures from sources where chat_id=-1001"))
      .containsEntry("access","NOT_MEMBER").containsEntry("access_failures",1);
  sourceAccess.verified(-1001,true);
  publisher.notifications();
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isZero();
  assertThat(db.one("select active from alerts where code='source_-1001'").get("active")).isEqualTo(false);
 }

 @Test void prolongedSourceOutagesShareOneAlertAndRecoverOnlyAfterAllAffectedSources() {
  var failure = new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY,"TIMEOUT","Kechikdi",30);
  for(long chat : new long[]{-1001,-1002}) {
   sourceAccess.failed(chat,failure);
   db.update("update sources set access_failure_since=now()-interval '4 minutes' where chat_id=?",chat);
   sourceAccess.failed(chat,failure);
   sourceAccess.failed(chat,failure);
  }
  assertThat(count("alerts")).isEqualTo(1);
  assertThat(db.one("select active,occurrences from alerts where code='source_connection'"))
      .containsEntry("active",true).containsEntry("occurrences",1L);
  sourceAccess.failed(-1001,failure);
  publisher.notifications();
  publisher.notifications();
  assertThat(count("deliveries")).isEqualTo(2);
  sourceAccess.verified(-1001,true);
  assertThat(db.one("select active from alerts").get("active")).isEqualTo(true);
  sourceAccess.verified(-1002,true);
  publisher.notifications();
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isZero();
  assertThat(db.one("select active from alerts").get("active")).isEqualTo(false);
 }

 @Test void recoveryNoticeIsSentOnlyWhenTheFailureNoticeCouldHaveBeenDelivered() {
  var missing = SourceAccess.telegramFailure(400,"USER_NOT_PARTICIPANT");
  sourceAccess.failed(-1001,missing);
  publisher.notifications();
  db.update("update deliveries set state='SENT',telegram_message_id=100");
  sourceAccess.verified(-1001,true);
  publisher.notifications();
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(2);
  publisher.notifications();
  assertThat(count("deliveries")).isEqualTo(4);
 }

 @Test void floodWaitUsesTelegramDelayAndHealthProbeDoesNotClearRecoveryFailure() {
  sourceAccess.failed(-1001,SourceAccess.telegramFailure(429,"Too Many Requests: retry after 900"));
  assertThat(((Timestamp)db.one("select access_retry_at from sources where chat_id=-1001").get("access_retry_at"))
      .toInstant()).isAfter(Instant.now().plusSeconds(890));
  sourceAccess.failed(-1002,new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY,"RECOVERY_TIMEOUT","Tiklash kechikdi",30));
  assertThat(sourceAccess.verified(-1002,false)).isTrue();
  assertThat(db.one("select access from sources where chat_id=-1002").get("access")).isEqualTo("TEMPORARY");
  sourceAccess.verified(-1002,true);
  assertThat(db.one("select access from sources where chat_id=-1002").get("access")).isEqualTo("OK");
  sourceAccess.connectionUnavailable("ConnectionStateConnecting");
  assertThat(db.one("select access_error_code from sources where chat_id=-1001").get("access_error_code"))
      .isEqualTo("TELEGRAM_429_Too_Many_Requests_retry_after_900");
 }

 @Test void telegramErrorsOnlyProveMembershipLossWhenTelegramSaysSo() {
  assertThat(SourceAccess.telegramFailure(400,"USER_BANNED_IN_CHANNEL").kind).isEqualTo(SourceAccess.Kind.NOT_MEMBER);
  assertThat(SourceAccess.telegramFailure(400,"CHANNEL_PRIVATE").kind).isEqualTo(SourceAccess.Kind.FORBIDDEN);
  assertThat(SourceAccess.telegramFailure(403,"CHAT_FORBIDDEN").kind).isEqualTo(SourceAccess.Kind.FORBIDDEN);
  assertThat(SourceAccess.telegramFailure(404,"CHAT_NOT_FOUND").kind).isEqualTo(SourceAccess.Kind.TEMPORARY);
  assertThat(SourceAccess.telegramFailure(500,"Internal Server Error").kind).isEqualTo(SourceAccess.Kind.TEMPORARY);
  assertThat(SourceAccess.telegramFailure(429,"FLOOD_WAIT_600").retrySeconds).isEqualTo(600);
  assertThat(SourceAccess.telegramFailure(429,"FLOOD_WAIT_99999999999999999999").retrySeconds).isEqualTo(3600);
 }

 @Test void ownerCanConfirmSeenWithoutTelegramMessageNumber() throws Exception {
  customer();
  db.update("update deliveries set state='UNKNOWN'");
  var id = db.one("select id from deliveries").get("id");
  mvc.perform(post("/api/deliveries/" + id + "/resolve").header("Authorization", token(1001))
      .contentType("application/json").content("{\"action\":\"confirmed_seen\",\"version\":1}"))
      .andExpect(status().isOk());
  assertThat(db.one("select state,telegram_message_id from deliveries"))
      .containsEntry("state", "SENT").containsEntry("telegram_message_id", null);
 }

 @Test void independentQueueRowsExposeTextAndHaveNoUnrelatedBlocker() throws Exception {
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "Tekshiriladigan xabar", null, null);
  db.update("update deliveries set state='UNKNOWN',created_at=now()-interval '1 minute'");
  var old = db.one("select id from deliveries").get("id");
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "Kutayotgan xabar", null, null);
  db.update("insert into alerts(code,summary) values ('unknown_delivery','Tasdiqlanmagan yuborish')");

  mvc.perform(get("/api/deliveries").header("Authorization", token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.items[0].id").value(old.toString()))
      .andExpect(jsonPath("$.items[1].blocker_state").isEmpty())
      .andExpect(jsonPath("$.items[1].blocked_by").isEmpty())
      .andExpect(jsonPath("$.items[1].text").value("Kutayotgan xabar"))
      .andExpect(jsonPath("$.items[1].payload").doesNotExist())
      .andExpect(jsonPath("$.items[1].payload_key").doesNotExist());
  mvc.perform(get("/api/deliveries").param("deliveryState", "UNKNOWN").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
      .andExpect(jsonPath("$.items[0].id").value(old.toString()));
  mvc.perform(get("/api/deliveries/" + old).header("Authorization", token(2002))).andExpect(status().isForbidden());
  mvc.perform(get("/api/deliveries/" + old).header("Authorization", token(2001))).andExpect(status().isOk());
  mvc.perform(get("/api/deliveries/" + old).header("Authorization", token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.text").value("Tekshiriladigan xabar"))
      .andExpect(jsonPath("$.recipient_label").value("Egasi"))
      .andExpect(jsonPath("$.payload_key").doesNotExist());
  mvc.perform(post("/api/deliveries/" + old + "/resolve").header("Authorization", token(1001))
      .contentType("application/json").content("{\"action\":\"confirmed_seen\",\"version\":1}"))
      .andExpect(status().isOk());
  assertThat(db.one("select active from alerts where code='unknown_delivery'").get("active")).isEqualTo(false);
  publisher.send();
  assertThat(db.count("select count(*) from deliveries where state='SENT'")).isEqualTo(2);
 }

 @Test void deliveryReviewFilterFindsAllActionableStatesAheadOfNewerHistory() throws Exception {
  pipeline.enqueue(null, null, 1001L, "ALERT", 1, "Old review", null, null);
  db.update("update deliveries set state='UNKNOWN',created_at=now()-interval '2 days'");
  db.update("""
      insert into deliveries(id,chat_id,kind,part,body,payload_key,state,created_at)
      select gen_random_uuid(),d.chat_id,d.kind,d.part,d.body,d.payload_key,states.state,
        now()-interval '1 day' + states.position*interval '1 second'
      from deliveries d cross join (values ('FAILED', 1), ('BLOCKED_PERMISSION', 2)) states(state,position)
      """);
  db.update("""
      insert into deliveries(id,chat_id,kind,part,body,payload_key,state)
      select gen_random_uuid(),d.chat_id,d.kind,d.part,d.body,d.payload_key,'SENT'
      from deliveries d cross join generate_series(1,101) where d.state='UNKNOWN'
      """);
  mvc.perform(get("/api/deliveries").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true))
      .andExpect(jsonPath("$.items[0].state").value("BLOCKED_PERMISSION"))
      .andExpect(jsonPath("$.items[1].state").value("FAILED"))
      .andExpect(jsonPath("$.items[2].state").value("UNKNOWN"))
      .andExpect(jsonPath("$.items[3].state").value("SENT"));
  mvc.perform(get("/api/deliveries").param("deliveryState", "REVIEW").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(3))
      .andExpect(jsonPath("$.hasMore").value(false));
 }

 @Test void everyDeliveryStateExposesOutgoingTextAndPreservedSourceToAdmins() throws Exception {
  customer();
  UUID delivery = (UUID) db.one("select id from deliveries").get("id");
  mvc.perform(get("/api/deliveries").header("Authorization", token(2001)))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.items[0].text").value("Toshkentdan Samarqandga 2 kishi, mashina kerak"))
      .andExpect(jsonPath("$.items[0].payload_key").doesNotExist());
  for (String state : List.of("PENDING", "SENDING", "RETRY_WAIT", "UNKNOWN", "BLOCKED_PERMISSION", "FAILED", "WAITING_REVIEW", "SENT", "CANCELLED")) {
   db.update("update deliveries set state=? where id=?", state, delivery);
   mvc.perform(get("/api/deliveries/" + delivery).header("Authorization", token(2001)))
       .andExpect(status().isOk())
       .andExpect(jsonPath("$.state").value(state))
       .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString("Toshkentdan Samarqandga 2 kishi, mashina kerak")))
       .andExpect(jsonPath("$.sources[0].text").value("Toshkentdan Samarqandga 2 kishi, mashina kerak"))
       .andExpect(jsonPath("$.body").doesNotExist())
       .andExpect(jsonPath("$.payload_key").doesNotExist())
       .andExpect(jsonPath("$.sources[0].payload_key").doesNotExist());
  }
  mvc.perform(post("/api/deliveries/" + delivery + "/resolve").header("Authorization", token(2001))
      .contentType("application/json").content("{\"action\":\"cancel\",\"version\":1}"))
      .andExpect(status().isForbidden());
 }

 @Test void notificationScanClosesStaleReviewAlertWithoutSendingAnotherNotice() {
  db.update("insert into alerts(code,summary) values ('unknown_delivery','Eski ogohlantirish')");
  publisher.notifications();
  assertThat(db.one("select active from alerts where code='unknown_delivery'").get("active")).isEqualTo(false);
  assertThat(count("deliveries")).isZero();
 }

 @Test void auditUsesTashkentCalendarDayAndMinuteBoundaries() throws Exception {
  db.update("insert into audit(actor,action,target,created_at) values"
      + " (1001,'REGION_DELETE','Oldingi kun','2026-11-09 18:59:59+00'),"
      + " (1001,'REGION_DELETE','Tanlangan daqiqa','2026-11-09 19:00:59+00'),"
      + " (1001,'REGION_DELETE','O‘sha kun','2026-11-09 19:01:00+00')");
  mvc.perform(get("/api/audit").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(3));
  mvc.perform(get("/api/audit").param("date", "2026-11-10").header("Authorization", token(1001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
  mvc.perform(get("/api/audit").param("date", "2026-11-10").param("fromTime", "00:00").param("toTime", "00:00")
      .header("Authorization", token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.items.length()").value(1))
      .andExpect(jsonPath("$.items[0].target_label").value("Tanlangan daqiqa"));
  mvc.perform(get("/api/audit").param("from", "2026-11-09T23:59").param("to", "2026-11-10T00:01")
      .header("Authorization", token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.items.length()").value(2))
      .andExpect(jsonPath("$.items[0].target_label").value("Tanlangan daqiqa"));
 }

 @Test void auditQuickRangeEndsAtServerTime() throws Exception {
  db.update("insert into audit(actor,action,target,created_at) values"
      + " (1001,'REGION_DELETE','Hozirgacha',now()-interval '1 second'),"
      + " (1001,'REGION_DELETE','Kelajakdagi yozuv',now()+interval '1 hour')");
  var yesterday = LocalDate.now(ZoneId.of("Asia/Tashkent")).minusDays(1);
  mvc.perform(get("/api/audit").param("from", yesterday + "T00:00").param("to", "now")
      .header("Authorization", token(1001))).andExpect(status().isOk())
      .andExpect(jsonPath("$.items.length()").value(1))
      .andExpect(jsonPath("$.items[0].target_label").value("Hozirgacha"));
 }

 @Test void adminCanAddOneFilterWithoutReplacingExistingPhrases() throws Exception {
  String newRule = "{\"rules\":{\"customer\":[\"menga ulov lozim\",\"TAKSI KERAK\"]}}";
  mvc.perform(post("/api/rules/add").header("Authorization", token(2002))
      .contentType("application/json").content(newRule)).andExpect(status().isForbidden());
  mvc.perform(post("/api/rules/add").header("Authorization", token(2001))
      .contentType("application/json").content(newRule)).andExpect(status().isOk())
      .andExpect(jsonPath("$.added").value(1)).andExpect(jsonPath("$.duplicates").value(1));
  assertThat(classifier.classify("menga ulov lozim", null, null, false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("mashina kerak", null, null, false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("joy bor", null, null, false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("reklama", null, null, false).category()).isEqualTo("ADVERTISEMENT");
  mvc.perform(post("/api/rules/add").header("Authorization", token(2001))
      .contentType("application/json").content("{\"rules\":{\"driver\":[\"taksi kerak\"]}}"))
      .andExpect(status().isConflict());
  assertThat(db.count("select count(*) from rule_sets where active")).isEqualTo(1);
 }

 @Test void regionChangesRejectDuplicatesAndProtectReferencedRegions() throws Exception {
  mvc.perform(post("/api/regions").header("Authorization", token(2001)).contentType("application/json")
      .content("{\"name\":\"Тошкент\"}")).andExpect(status().isConflict());
  mvc.perform(post("/api/regions").header("Authorization", token(2001)).contentType("application/json")
      .content("{\"name\":\"Test qishloq\",\"parentId\":1}")).andExpect(status().isOk());
  long id = Db.num(db.one("select id from regions where name='Test qishloq'").get("id"));
  mvc.perform(put("/api/regions/" + id).header("Authorization", token(2001)).contentType("application/json")
      .content("{\"name\":\"Test tuman\",\"parentId\":1}")).andExpect(status().isOk());
  mvc.perform(delete("/api/regions/" + id).header("Authorization", token(2001))).andExpect(status().isForbidden());
  mvc.perform(delete("/api/regions/1").header("Authorization", token(2003))).andExpect(status().isConflict());
  mvc.perform(delete("/api/regions/" + id).header("Authorization", token(2003))).andExpect(status().isOk());
  assertThat(db.count("select count(*) from regions where id=?", id)).isZero();
 }

 @Test void orphanSweepErasesAbandonedKeysAndPreservesCustomerAndReview()throws Exception{UUID customer=customer();UUID review=receive(-1002,20L,t,"qachon ekan?");UUID orphan=UUID.randomUUID();byte[] ciphertext=vault.seal(orphan,"synthetic orphan");Files.setLastModifiedTime(Path.of(System.getenv("YOLCHI_KEY_DIR"),orphan.toString()),java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(240)));vault.removeUnreferenced(db);assertThatThrownBy(()->vault.open(orphan,ciphertext)).isInstanceOf(ApiError.class);for(UUID id:List.of(customer,review)){var m=db.one("select payload,payload_key from messages where id=?",id);assertThat(vault.open((UUID)m.get("payload_key"),(byte[])m.get("payload"))).isNotBlank();}}

 @Test void independentChatWorkersDeduplicateSameCustomerAtomically(){for(int i=0;i<60;i++)ingress.accept(event(-1001-i%3,i+1,123L,t,"Toshkentdan Samarqandga mashina kerak",false,0));ingress.drain();assertThat(count("requests")).isEqualTo(1);assertThat(count("request_sources")).isEqualTo(60);assertThat(count("deliveries")).isEqualTo(1);}
 @Test void failedEarlierEventBlocksOnlyItsOwnChat()throws Exception{ingress.accept(event(-1001,1,11L,t,"mashina kerak",false,0));var first=db.one("select id from inbox where message_id=1");Files.delete(Path.of(System.getenv("YOLCHI_KEY_DIR"),first.get("id").toString()));ingress.accept(event(-1001,2,12L,t.plusSeconds(1),"mashina kerak",false,0));ingress.accept(event(-1002,3,13L,t.plusSeconds(2),"mashina kerak",false,0));ingress.drain();assertThat(db.count("select count(*) from inbox where chat_id=-1001 and state='PENDING'")).isEqualTo(2);assertThat(db.count("select count(*) from inbox where chat_id=-1002 and state='DONE'")).isEqualTo(1);assertThat(count("requests")).isEqualTo(1);assertThat(db.count("select count(*) from alerts where code='ingress_worker' and active")).isEqualTo(1);}

 @Test void similarSameAuthorSameTripWithinWindowMerges(){receive(-1001,10L,t,"Toshkentdan Samarqandga 2 kishi mashina kerak");receive(-1002,10L,t.plusSeconds(60),"Toshkentdan Samarqandga 2 kishi, mashina kerak!");assertThat(count("requests")).isEqualTo(1);assertThat(count("request_sources")).isEqualTo(2);}
 @Test void similarTextNeverMergesDifferentAuthorOrPassengerOrTime(){receive(-1001,10L,t,"Toshkentdan Samarqandga 2 kishi bugun mashina kerak");receive(-1002,11L,t.plusSeconds(60),"Toshkentdan Samarqandga 2 kishi bugun mashina kerak!");receive(-1003,10L,t.plusSeconds(60),"Toshkentdan Samarqandga 3 kishi bugun mashina kerak");receive(-1002,10L,t.plusSeconds(60),"Toshkentdan Samarqandga 2 kishi ertaga mashina kerak");assertThat(count("requests")).isEqualTo(4);}
 @Test void groupsEndpointRequiresAdminAndReturnsGatewayData()throws Exception{when(gateway.groups()).thenReturn(List.of(Map.of("chatId",-1001,"title","Test group")));mvc.perform(get("/api/telegram/groups").header("Authorization",token(2002))).andExpect(status().isForbidden());mvc.perform(get("/api/telegram/groups").header("Authorization",token(2001))).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].title").value("Test group"));}

 @Test void sourceSearchReturnsOnlyGroupsNotAlreadyRegistered() throws Exception {
  when(gateway.searchGroups("manba")).thenReturn(List.of(
      Map.of("chatId", -1001L, "title", "Avvalgi manba"),
      Map.of("chatId", -2001L, "title", "Yangi manba")));
  mvc.perform(get("/api/telegram/source-groups").param("q", "manba").header("Authorization", token(2002)))
      .andExpect(status().isForbidden());
  mvc.perform(get("/api/telegram/source-groups").param("q", " manba ").header("Authorization", token(2001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
      .andExpect(jsonPath("$.items[0].title").value("Yangi manba"));
 }

 @Test void sourceListLoadsWithoutTypingAndExcludesRegisteredInactiveSources() throws Exception {
  db.update("update sources set enabled=false where chat_id=-1001");
  when(gateway.groups()).thenReturn(List.of(
      Map.of("chatId", -1001L, "title", "Avvalgi manba"),
      Map.of("chatId", -2001L, "title", "Yangi manba"),
      Map.of("chatId", -9001L, "title", "Haydovchilar guruhi")));
  mvc.perform(get("/api/telegram/source-groups").header("Authorization", token(2002)))
      .andExpect(status().isForbidden());
  for (String query : List.of("", "   ")) {
   mvc.perform(get("/api/telegram/source-groups").param("q", query).header("Authorization", token(2001)))
       .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
       .andExpect(jsonPath("$.items[0].title").value("Yangi manba"))
       .andExpect(jsonPath("$.items[1].title").value("Haydovchilar guruhi"));
  }
  mvc.perform(get("/api/telegram/source-groups").header("Authorization", token(2001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
  verify(gateway, never()).searchGroups(anyString());
 }

 @Test void optionalSourceSearchAcceptsOneCharacterAndRejectsOversizedInput() throws Exception {
  when(gateway.searchGroups("m")).thenReturn(List.of(Map.of("chatId", -2001L, "title", "Manba")));
  mvc.perform(get("/api/telegram/source-groups").param("q", "m").header("Authorization", token(2001)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].title").value("Manba"));
  mvc.perform(get("/api/telegram/source-groups").param("q", "m".repeat(129)).header("Authorization", token(2001)))
      .andExpect(status().isBadRequest());
 }

 @Test void sameUserSpellingVariantMergesButDifferentTimeWordingRemainsSeparate(){receive(-1001,10L,t,"Toshkentdan Samarqandga 2 kishi mashina kerak");receive(-1002,10L,t.plusSeconds(60),"Toshkentdan Samarqandga 2 kishi moshina kerak");assertThat(count("requests")).isEqualTo(1);receive(-1003,10L,t.plusSeconds(90),"Toshkentdan Samarqandga 2 kishi ertalab mashina kerak");assertThat(count("requests")).isEqualTo(2);}


 @Test void adminCustomerDecisionLearnsItineraryVariantsAndCreatesDelivery() {
  UUID id=receive(-1001,11L,t,"Assalomu alaykum Toshkentdan Samarqandga 1 kishi bor iltimos boglaning 901234567");
  assertThat(db.one("select category from messages where id=?",id).get("category")).isEqualTo("UNCERTAIN");
  pipeline.review(id,1,true,null,null,auth.actor(2001),"CUSTOMER_REQUEST");
  UUID next=receive(-1002,12L,t.plusSeconds(1),"Salom Buxorodan Toshkentga 3 kishi bor iltimos boglaning 998881234567");
  assertThat(db.one("select category from messages where id=?",next).get("category")).isEqualTo("CUSTOMER_REQUEST");
  assertThat(db.count("select count(*) from reviews where state='PENDING'")).isZero();
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(2);
  assertThat(db.one("select origin,destination,passengers from requests where latest_message=?",next))
    .containsEntry("origin",3L).containsEntry("destination",1L).containsEntry("passengers",3);
 }

 @Test void adminDriverDecisionLearnsWithoutRetainingRejectedOriginal() {
  String text="Toshkentdan Samarqandga qatnov boshladik murojaat 901234567 @birinchi";
  UUID id=receive(-1001,11L,t,text);
  pipeline.review(id,1,false,null,null,auth.actor(2001),"DRIVER_OFFER");
  UUID next=receive(-1002,12L,t.plusSeconds(1),"Buxorodan Toshkentga qatnov boshladik murojaat 998881234567 @ikkinchi");
  assertThat(db.one("select category,payload,payload_key from messages where id=?",next))
    .containsEntry("category","DRIVER_OFFER").containsEntry("payload",null).containsEntry("payload_key",null);
  assertThat(db.one("select category,payload from messages where id=?",id))
    .containsEntry("category","DRIVER_OFFER").containsEntry("payload",null);
  assertThat(count("requests")).isZero();
  assertThat(db.count("select count(*) from reviews where state='PENDING'")).isZero();
  assertThat(db.one("select features,signature,anchors from review_examples").toString())
    .doesNotContain("901234567","qatnov","birinchi");
  classifier.refresh();
  assertThat(classifier.classify("Buxorodan Toshkentga qatnov boshladik murojaat 998991112233 @uchinchi",route,null,false).category())
    .isEqualTo("DRIVER_OFFER");
 }

 @Test void adminAdvertisingDecisionLearnsPersonalizedGroupBotNotifications() {
  UUID id=receive(-1001,11L,t,"⚠️ Jasurbek Guruhda yozish uchun 10 ta dost qo'shishingiz kerak\n👉 /guruh dost qo'shishni o'chirish");
  pipeline.review(id,1,false,null,null,auth.actor(2003),"ADVERTISEMENT");
  UUID next=receive(-1002,12L,t.plusSeconds(1),"⚠️ Alisher Guruhda yozish uchun 5 ta dost qo'shishingiz kerak\n👉 /guruh dost qo'shishni o'chirish");
  assertThat(db.one("select category from messages where id=?",next).get("category")).isEqualTo("ADVERTISEMENT");
  assertThat(db.count("select count(*) from reviews where state='PENDING'")).isZero();
 }

 @Test void adminOtherDecisionLearnsOnlyWholeSimilarMessages() {
  UUID id=receive(-1001,11L,t,"Toshkentda ertaga yo'llar ta'mirlanishi haqida bildirishnoma");
  pipeline.review(id,1,false,null,null,auth.actor(2001),"OTHER");
  assertThat(classifier.classify("Samarqandda ertaga yo'llar ta'mirlanishi haqida bildirishnoma",route,null,false).category()).isEqualTo("OTHER");
  assertThat(classifier.classify("Toshkentdan Samarqandga mashina kerak",route,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Toshkentda ertaga boshqa masala haqida savol",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Test void conflictingAdminExamplesStayInReview() {
  String text="Toshkentdan Samarqandga 1 kishi bor iltimos boglaning 901234567";
  UUID a=receive(-1001,11L,t,text), b=receive(-1002,12L,t,text);
  pipeline.review(a,1,true,null,null,auth.actor(2001),"CUSTOMER_REQUEST");
  pipeline.review(b,1,false,null,null,auth.actor(2003),"DRIVER_OFFER");
  assertThat(classifier.classify("Buxorodan Toshkentga 2 kishi bor iltimos boglaning 998881234567",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Test void learnedCustomersCannotOverrideDriverOrNegationSignals() {
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga 1 kishi bor iltimos boglaning 901234567");
  pipeline.review(id,1,true,null,null,auth.actor(2001),"CUSTOMER_REQUEST");
  for(String text:List.of("Toshkentdan Samarqandga 1 kishi bor emas 901234567",
      "Toshkentdan Samarqandga 1 kishi bor? 901234567",
      "Toshkentdan Samarqandga 1 kishi bor, pochta olaman 901234567"))
    assertThat(classifier.classify(text,route,null,false).category()).isNotEqualTo("CUSTOMER_REQUEST");
 }

 @Test void fuzzyLearningAcceptsSmallFormattingVariationButNotChangedIntent() {
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga muntazam ertalab xizmat ko'rsatamiz qulay safar uchun bizga murojaat qilishingiz mumkin");
  pipeline.review(id,1,false,null,null,auth.actor(2001),"DRIVER_OFFER");
  assertThat(classifier.classify("Toshkentdan Samarqandga muntazam ertalab xizmat ko'rsatamiz, qulay safar uchun bizga murojaat qilishingiz mumkin!",route,null,false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("Toshkentdan Samarqandga muntazam ertalab xizmat ko'rsatamiz qulay safar uchun bizga murojaat qilishingiz mumkin emas",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Test void learningRejectsShortGenericExamplesAndLegacyNotCustomerDecisions() {
  UUID shortText=receive(-1001,11L,t,"boramizmi?");
  pipeline.review(shortText,1,false,null,null,auth.actor(2001),"OTHER");
  UUID legacy=receive(-1001,11L,t,"Toshkentdan Samarqandga 1 kishi bor iltimos boglaning 901234567");
  pipeline.review(legacy,1,false,null,null,auth.actor(2001));
  assertThat(count("review_examples")).isZero();
 }

 @Test void learningApiRequiresAdminAndValidExplicitCategories() throws Exception {
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga qatnov boshladik murojaat 901234567");
  for(String category:List.of("WRONG","CUSTOMER_REQUEST"))
    mvc.perform(post("/api/reviews/"+id+"/decision").header("Authorization",token(2001))
      .contentType("application/json").content(json.writeValueAsString(Map.of("revision",1,"approve",false,"category",category))))
      .andExpect(status().isBadRequest());
  mvc.perform(post("/api/reviews/"+id+"/decision").header("Authorization",token(2002))
    .contentType("application/json").content("{\"revision\":1,\"approve\":false,\"category\":\"DRIVER_OFFER\"}"))
    .andExpect(status().isForbidden());
  assertThat(count("review_examples")).isZero();
  mvc.perform(post("/api/reviews/"+id+"/decision").header("Authorization",token(2003))
    .contentType("application/json").content("{\"revision\":1,\"approve\":false,\"category\":\"DRIVER_OFFER\"}"))
    .andExpect(status().isOk());
  assertThat(db.one("select category from review_examples").get("category")).isEqualTo("DRIVER_OFFER");
 }

 @Test void failedOrStaleReviewCannotTrainTheFilter() {
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga qatnov boshladik murojaat 901234567");
  assertThatThrownBy(()->pipeline.review(id,2,false,null,null,auth.actor(2001),"DRIVER_OFFER")).isInstanceOf(ApiError.class);
  assertThat(count("review_examples")).isZero();
 }

 @Test void fuzzyLearningAcceptsMinorWordChangesInLongMatchingTemplates() {
  String text="Toshkentdan Samarqandga muntazam ertalab xizmat ko'rsatamiz qulay safar uchun bizga murojaat qilishingiz mumkin haftaning barcha kunlari birgalikda safar qilish uchun aloqaga chiqishingiz mumkin hozir ham doimiy ravishda safar tashkil qilish uchun biz bilan bog'lanishingiz mumkin barcha kerakli ma'lumotlarni shaxsiy yozishmada bilib olishingiz mumkin";
  UUID id=receive(-1001,11L,t,text);
  pipeline.review(id,1,false,null,null,auth.actor(2001),"DRIVER_OFFER");
  assertThat(classifier.classify(text.replace("ertalab","kechqurun"),route,null,false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify(text.replace("ertalab","kechqurun")+" emas",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Autowired MiniAppRecovery miniAppRecovery;

 @Test void ownerRecoveryCommandPersistsOneJobAndOneStatusDelivery() throws Exception {
  var updates=json.readTree("[{\"update_id\":1,\"message\":{\"from\":{\"id\":1001},\"chat\":{\"type\":\"private\",\"id\":1001},\"text\":\"/recover\"}},{\"update_id\":2,\"message\":{\"from\":{\"id\":1001},\"chat\":{\"type\":\"private\",\"id\":1001},\"text\":\"/recover\"}}]");
  when(bot.call(eq("getUpdates"),anyMap())).thenReturn(new BotApi.Response(true,200,updates,0));
  adminBot.poll();
  assertThat(count("mini_app_recovery_jobs")).isEqualTo(1);
  assertThat(count("deliveries")).isEqualTo(1);
  assertThat(db.one("select actor,state,status_delivery_id from mini_app_recovery_jobs"))
    .containsEntry("actor",1001L).containsEntry("state","PENDING").doesNotContainValue(null);
 }

 @Test void recoveryButtonAcceptsOnlyOwnerInPrivateChat() throws Exception {
  var updates=json.readTree("""
    [{"update_id":1,"callback_query":{"id":"admin","from":{"id":2003},"data":"mini_app_recover","message":{"message_id":70,"chat":{"id":2003,"type":"private"}}}},
    {"update_id":2,"callback_query":{"id":"group","from":{"id":1001},"data":"mini_app_recover","message":{"message_id":70,"chat":{"id":-1001,"type":"supergroup"}}}},
    {"update_id":3,"callback_query":{"id":"owner","from":{"id":1001},"data":"mini_app_recover","message":{"message_id":77,"chat":{"id":1001,"type":"private"}}}}]
    """);
  when(bot.call(eq("getUpdates"),anyMap())).thenReturn(new BotApi.Response(true,200,updates,0));
  adminBot.poll();
  assertThat(count("mini_app_recovery_jobs")).isEqualTo(1);
  assertThat(db.one("select actor,status_message_id,state from mini_app_recovery_jobs"))
    .containsEntry("actor",1001L).containsEntry("status_message_id",77L).containsEntry("state","PENDING");
  assertThat(count("deliveries")).isZero();
  verify(bot,times(3)).call(eq("answerCallbackQuery"),anyMap());
 }

 @Test void adminCannotQueueRecoveryEvenWithDirectCommand() {
  assertThatThrownBy(()->miniAppRecovery.request(auth.actor(2001),77L)).isInstanceOf(ApiError.class);
  assertThatThrownBy(()->miniAppRecovery.request(auth.actor(2003),77L)).isInstanceOf(ApiError.class);
  assertThat(count("mini_app_recovery_jobs")).isZero();
 }

 @Test void simultaneousRecoveryRequestsCoalesceAndCooldownPreventsRestartLoops() throws Exception {
  try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
   List<Callable<String>> jobs=new ArrayList<>();
   for(int i=0;i<8;i++) jobs.add(()->miniAppRecovery.request(auth.actor(1001),77L));
   for(var result:pool.invokeAll(jobs)) assertThat(result.get()).isNotBlank();
  }
  assertThat(count("mini_app_recovery_jobs")).isEqualTo(1);
  db.update("update mini_app_recovery_jobs set state='DONE',completed_at=now()");
  miniAppRecovery.request(auth.actor(1001),77L);
  assertThat(count("mini_app_recovery_jobs")).isEqualTo(1);
  db.update("update mini_app_recovery_jobs set created_at=now()-interval '2 minutes'");
  miniAppRecovery.request(auth.actor(1001),78L);
  assertThat(count("mini_app_recovery_jobs")).isEqualTo(2);
 }

 @Test void recoveryKeyboardExposesRepairOnlyToOwnerAndWorksWithoutPublicUrl() {
  assertThat(MiniAppRecovery.keyboard("https://example.test",true).toString()).contains("mini_app_recover","Boshqaruvni ochish");
  assertThat(MiniAppRecovery.keyboard("https://example.test",false).toString()).doesNotContain("mini_app_recover");
  assertThat(MiniAppRecovery.keyboard("",true).toString()).contains("mini_app_recover").doesNotContain("web_app");
 }

 @Test void customerProfileIsClickableWithoutDisplayingAnIdAndOriginalIsVerbatim() {
  String original="Toshkentdan Samarqandga mashina kerak 😀 <b>salom</b> [matn](https://example.test)";
  receive(-1001,1486836838L,t,original);
  var delivery=db.one("select * from deliveries");
  assertThat(vault.open((UUID)delivery.get("payload_key"),(byte[])delivery.get("body")))
    .contains("Mijoz: Mijoz profilini ochish",original).doesNotContain("tg://user?id=","1486836838");
  publisher.send();
  verify(bot).call(eq("sendMessage"),argThat(body->{
   var entities=(List<?>)body.get("entities");
   var entity=(Map<?,?>)entities.getFirst();
   String text=(String)body.get("text");
   int offset=((Number)entity.get("offset")).intValue(), length=((Number)entity.get("length")).intValue();
   return entity.get("type").equals("text_link") && entity.get("url").equals("tg://user?id=1486836838")
       && text.substring(offset,offset+length).equals(CustomerContact.PROFILE_LABEL)
       && text.contains(original) && !text.contains("1486836838") && !body.containsKey("parse_mode");
  }));
 }

 @Test void usernameContactIsPreferredAndSnapshottedWhileQueued() {
  ingress.accept(new Pipeline.Incoming(1,-1001,33,1486836838L,"@sinov_user",t,
    "Toshkentdan Samarqandga mashina kerak","https://t.me/test_group/33",null,false,0));
  ingress.drain();
  assertThat(db.one("select contact_url,contact_fallback_url from deliveries"))
    .containsEntry("contact_url","https://t.me/sinov_user").containsEntry("contact_fallback_url","https://t.me/test_group/33");
  db.update("update messages set username='changed_after_enqueue',sender_id=9999");
  publisher.send();
  verify(bot).call(eq("sendMessage"),argThat(body->((String)body.get("text")).contains("Mijoz: @sinov_user")
      && json.valueToTree(body).path("entities").path(0).path("url").asText().equals("https://t.me/sinov_user")));
 }

 @Test void anonymousAndBlankUsernameContactsDoNotInventProfiles() {
  var empty=new HashMap<String,Object>();empty.put("username"," ");empty.put("sender_id",1486836838L);
  assertThat(CustomerContact.target(empty).url()).isEqualTo("tg://user?id=1486836838");
  empty.put("sender_id",null);empty.put("source_link","https://t.me/c/12345/99");
  var source=CustomerContact.target(empty);
  assertThat(CustomerContact.label(source.url())).isEqualTo(CustomerContact.SOURCE_LABEL);
  empty.put("source_link","javascript:bad");
  assertThat(CustomerContact.target(empty).url()).isNull();
  assertThat(CustomerContact.label(null)).isEqualTo("Profil ko‘rsatilmagan");
 }

 @Test void contactEntityOffsetsUseUtf16AndDoNotFormatSpoofedOriginalLines() {
  String original="😀 <a href='https://evil.test'>x</a>\nMijoz: tg://user?id=999\nSalom";
  String body="Yangi mijoz 😀\nToshkent → Samarqand\nMijoz: tg://user?id=1486836838\n\nAsl xabar:\n"+original;
  var rendered=CustomerContact.render(body,"tg://user?id=1486836838");
  var entity=rendered.entities().getFirst();
  int offset=((Number)entity.get("offset")).intValue(),length=((Number)entity.get("length")).intValue();
  assertThat(rendered.text().substring(offset,offset+length)).isEqualTo(CustomerContact.PROFILE_LABEL);
  assertThat(offset).isGreaterThan(rendered.text().codePointCount(0,offset));
  assertThat(rendered.text()).endsWith(original);
  assertThat(rendered.entities()).hasSize(1);
  assertThat(CustomerContact.render("Asl xabar:\nMijoz: tg://user?id=999","tg://user?id=1486836838").entities()).isEmpty();
 }

 @Test void multipartContactLinkAppearsOnlyInHeaderNotInCustomerOriginal() {
  String original="Toshkentdan Samarqandga mashina kerak " + "😀 uzun matn ".repeat(500);
  receive(-1001,1486836838L,t,original);
  int parts=(int)count("deliveries");assertThat(parts).isGreaterThan(1);
  for(int i=0;i<parts;i++){db.update("delete from rate_reservations");publisher.send();}
  var capture=org.mockito.ArgumentCaptor.forClass(Map.class);
  verify(bot,times(parts)).call(eq("sendMessage"),capture.capture());
  var calls=capture.getAllValues();
  assertThat(calls.getFirst()).containsKey("entities");
  for(var call:calls.subList(1,calls.size())) assertThat(call).doesNotContainKey("entities");
  String combined=calls.stream().map(call->(String)call.get("text")).collect(java.util.stream.Collectors.joining());
  assertThat(combined).contains(original).doesNotContain("1486836838");
 }

 @Test void legacyQueuedRawIdHeaderIsRepairedAtSendTime() {
  receive(-1001,1486836838L,t,"Toshkentdan Samarqandga mashina kerak");
  var delivery=db.one("select * from deliveries");UUID key=(UUID)delivery.get("payload_key");
  String raw=vault.open(key,(byte[])delivery.get("body")).replace(CustomerContact.PROFILE_LABEL,"tg://user?id=1486836838");
  db.update("update deliveries set body=? where id=?",vault.seal(key,raw),delivery.get("id"));
  publisher.send();
  verify(bot).call(eq("sendMessage"),argThat(body->((String)body.get("text")).contains("Mijoz: Mijoz profilini ochish")
      && !((String)body.get("text")).contains("tg://user?id=")));
 }

 @Test void explicitlyRejectedProfileLinkRetriesOnceWithSourceLink() {
  ingress.accept(new Pipeline.Incoming(1,-1001,33,1486836838L,null,t,
    "Toshkentdan Samarqandga mashina kerak","https://t.me/test_group/33",null,false,0));ingress.drain();
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,400,null,0,"Bad Request: can't parse entities: user not found"),
    new BotApi.Response(true,200,json.createObjectNode().put("message_id",99),0));
  publisher.send();
  assertThat(db.one("select state,error,contact_url from deliveries"))
    .containsEntry("state","RETRY_WAIT").containsEntry("error","PROFILE_LINK_UNAVAILABLE")
    .containsEntry("contact_url","https://t.me/test_group/33");
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");
  publisher.send();
  assertThat(db.one("select state,attempts from deliveries")).containsEntry("state","SENT").containsEntry("attempts",2);
  verify(bot).call(eq("sendMessage"),argThat(body->((String)body.get("text")).contains("Mijoz: Manba xabarini ochish")
      && json.valueToTree(body).path("entities").path(0).path("url").asText().equals("https://t.me/test_group/33")));
 }

 @Test void migratedGroupUsesTelegramProvidedDestination() {
  customer();
  db.update("update settings set value='-9001' where key='fallback'");
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(
    new BotApi.Response(false,400,null,0,"Bad Request: group upgraded",-100987654321L),
    new BotApi.Response(true,200,json.createObjectNode().put("message_id",99),0));
  publisher.send();
  assertThat(db.one("select state,error,chat_id from deliveries"))
    .containsEntry("state","RETRY_WAIT").containsEntry("error","CHAT_MIGRATED").containsEntry("chat_id",-100987654321L);
  assertThat(db.setting("fallback")).isEqualTo("-100987654321");
  db.update("delete from rate_reservations");publisher.send();
  assertThat(db.one("select state,attempts from deliveries")).containsEntry("state","SENT").containsEntry("attempts",2);
 }

 @Test void unrecognizedProfileRejectionRetriesOnlyOnceWithSourceLink() {
  ingress.accept(new Pipeline.Incoming(1,-1001,33,1486836838L,null,t,
    "Toshkentdan Samarqandga mashina kerak","https://t.me/test_group/33",null,false,0));ingress.drain();
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,400,null,0,"Bad Request: unsupported link"),
    new BotApi.Response(false,400,null,0,"Bad Request: another issue"));
  publisher.send();
  assertThat(db.one("select state,error,contact_url from deliveries"))
    .containsEntry("state","RETRY_WAIT").containsEntry("error","PROFILE_LINK_UNAVAILABLE")
    .containsEntry("contact_url","https://t.me/test_group/33");
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");
  publisher.send();
  assertThat(db.one("select state,attempts from deliveries")).containsEntry("state","FAILED").containsEntry("attempts",2);
  publisher.send();
  verify(bot,times(2)).call(eq("sendMessage"),anyMap());
 }

 @Test void unknownProfileSendRetriesWithoutDowngradingContact() {
  receive(-1001,1486836838L,t,"Toshkentdan Samarqandga mashina kerak");
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,0,null,0));
  publisher.send();
  assertThat(db.one("select state,contact_url from deliveries"))
    .containsEntry("state","RETRY_WAIT").containsEntry("contact_url","tg://user?id=1486836838");
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");
  publisher.send();
  assertThat(db.one("select state,contact_url from deliveries"))
    .containsEntry("state","RETRY_WAIT").containsEntry("contact_url","tg://user?id=1486836838");
  verify(bot,times(2)).call(eq("sendMessage"),anyMap());
 }

 @Test void silentlyDroppedProfileMentionEditsSameMessageToTheSourceContact() {
  ingress.accept(new Pipeline.Incoming(1,-1001,33,1486836838L,null,t,
    "Toshkentdan Samarqandga mashina kerak","https://t.me/test_group/33",null,false,0));ingress.drain();
  when(bot.call(eq("editMessageText"),anyMap())).thenReturn(new BotApi.Response(true,200,json.createObjectNode().put("message_id",77),0));
  publisher.send();
  assertThat(db.one("select state,contact_url,attempts from deliveries"))
    .containsEntry("state","SENT").containsEntry("contact_url","https://t.me/test_group/33").containsEntry("attempts",1);
  verify(bot,times(1)).call(eq("sendMessage"),argThat(body->json.valueToTree(body).path("reply_markup")
    .path("inline_keyboard").path(0).path(0).path("url").asText().equals("https://t.me/test_group/33")));
  verify(bot).call(eq("editMessageText"),argThat(body->((Number)body.get("message_id")).longValue()==77
    && ((String)body.get("text")).contains("Mijoz: Manba xabarini ochish")
    && json.valueToTree(body).path("entities").path(0).path("url").asText().equals("https://t.me/test_group/33")));
 }

 @Test void preservedProfileMentionDoesNotTriggerContactCorrection() {
  receive(-1001,1486836838L,t,"Toshkentdan Samarqandga mashina kerak");
  var response=json.createObjectNode().put("message_id",77);
  response.putArray("entities").addObject().put("type","text_mention").putObject("user").put("id",1486836838L);
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(true,200,response,0));
  publisher.send();
  verify(bot,never()).call(eq("editMessageText"),anyMap());
  assertThat(db.one("select state,contact_url from deliveries"))
    .containsEntry("state","SENT").containsEntry("contact_url","tg://user?id=1486836838");
 }

 @Test void multiSignalDriverAdvertisementsDoNotNeedOneExactPhrase() {
  List<String> offers=List.of(
   "🚖 TOSHKENTDAN SAMARQAND URGUTGA 🚖 AVTO JENTRA. TOMDA BAGAJ. 901234567",
   "Самарканддан Тошкентга 🚘 АВТО КОБАЛТ, томда багаж, 90 123 4567",
   "Samarqand Urgut Jartepadan Toshkentga chiqamiz, eshikdan eshikkacha, 901234567",
   "🚗 Toshkentdan Urgutga AVTO MALIBU. Qulay salon. Xizmatingizdamiz. 901234567",
   "TOSHKENT → SAMARQAND → URGUT. 6 KISHILIK LARGUS. ESHIKDAN ESHIKKACHA. 901234567",
   "🚕 Toshkentdan Samarqand Urgutga AVTO JENTRA. TOMDA BAGAJ. Qulay va ravon sayohat, barcha manzillarga olib boramiz. Doimiy qatnov, manzildan manzilgacha, bog'lanish uchun 901234567",
   "Toshkentdan Urgutga yo'lga chiqamiz. Mashina Cobalt. Tom bagaj, xizmatdamiz. 901234567");
  for(String text:offers) {
   var result=classifier.classify(text,route,null,false);
   assertThat(result.category()).as(text).isEqualTo("DRIVER_OFFER");
   UUID id=receive(-1001,next+100,t,text);
   assertThat(db.one("select payload,classification_reason from messages where id=?",id))
     .containsEntry("payload",null);
   assertThat(db.one("select classification_reason from messages where id=?",id).get("classification_reason")).isNotNull();
  }
  assertThat(count("reviews")).isZero();assertThat(count("requests")).isZero();
 }

 @Test void promotionalAndAutomatedGroupMessagesAreFilteredAsAWhole() {
  for(String text:List.of(
   "⚠️ Jasurbek Guruhda yozish uchun 10 ta odam qo'shishingiz kerak 👉 /guruh odam qo'shishni o'chirish",
   "Kredit rasmiylashtiramiz. Istalgan miqdorda, bizga murojaat qiling. https://example.test",
   "Zamonaviy mebel sotamiz. Buyurtma bering, yetkazib berish bor. 901234567",
   "Onlayn pul ishlash. Har kuni daromad. Registratsiya qilib, vazifa bajaring. Kanalga obuna boling",
   "Sertifikat kurslar qabul boshlandi. Havola orqali ro'yxatdan o'ting. Bizga murojaat qiling")) {
   UUID id=receive(-1001,next+100,t,text);
   assertThat(db.one("select category,payload from messages where id=?",id)).as(text)
      .containsEntry("category","ADVERTISEMENT").containsEntry("payload",null);
  }
  assertThat(count("reviews")).isZero();assertThat(count("deliveries")).isZero();
 }

 @Test void concisePassengerAndParcelRequestsRecognizeSpellingAndSingleDestination() {
  for(String text:List.of(
   "Toshkentdan Urgutga 2 odam bor",
   "Urgutga odam bor",
   "Urgutga bitta kishi bor hozir",
   "Toshkendan Samarqanga pochta bor",
   "Assalomu alaykum Jartepadan Toshkentga 1 kishi bor 901234567",
   "Chilonzordan Urgutga 2 odam bor hozir",
   "Urgutga 1 kishi bor shoshilinch",
   "Toshkentdan Urgutga 2 kishi hozir",
   "Тошкентдан Ургутга 2 киши бор",
   "Toshkentdan Urgutga bittto odam bor surochni",
   "Toshkentdan Urgutga 3 kishi bor ertaga soat 17 ga",
   "Toshkendan urgutga 2 kishi bor srroshni qaytadigan moshin kerak 901234567",
   "Samarqandan Toshkentga moshin bormi srochniga")) {
   var result=classifier.classify(text,route,null,false);
   assertThat(result.category()).as(text).isEqualTo("CUSTOMER_REQUEST");
   UUID id=receive(-1001,next+100,t,text);
   assertThat(db.one("select category from messages where id=?",id)).containsEntry("category","CUSTOMER_REQUEST");
  }
  assertThat(db.count("select count(*) from reviews where state='PENDING'")).isZero();
 }

 @Test void shortCustomerParsingKeepsFreshDirectionHeadcountAndTime() {
  var result=classifier.classify("Toshkendan Samarqanga 3 odam bor ertaga soat 17 ga",route,null,false);
  assertThat(result.category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(result.trips()).singleElement().satisfies(trip->{
   assertThat(trip.origin()).isEqualTo(1L);assertThat(trip.destination()).isEqualTo(2L);
   assertThat(trip.passengers()).isEqualTo(3);assertThat(trip.time()).contains("ertaga","soat 17 ga");
  });
  var one=classifier.classify("Samarqandga 2 odam bor",route,null,false);
  assertThat(one.trips()).singleElement().satisfies(trip->{assertThat(trip.origin()).isEqualTo(1L);assertThat(trip.destination()).isEqualTo(2L);});
 }

 @Test void lengthEmojiAndManyPlacesAloneNeverProveADriver() {
  for(String text:List.of(
   "🚕😀⚡ Toshkentdan Samarqandga mashina kerak. Oilamiz bilan shu manzilga boramiz, manzilni tushuntiraman. "+"Bolalarimiz va katta sumkalarimiz ham bor. ".repeat(12),
   "Urgutdan Toshkentga 6 kishilik Largus kerak, tom bagaj bormi? 901234567",
   "Urgutdan Toshkentga mashina Jentra kerak, eshikdan eshikkacha olib bora olasizmi?"))
    assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("CUSTOMER_REQUEST");
  for(String text:List.of(
   "Toshkent Samarqand Urgut Jartepa haqida ma'lumot. "+"😀 muhim eslatma ".repeat(30),
   "Toshkentdan Urgutga soat 17 da yuramiz bir kishi",
   "Urgutga odam bor?", "Urgutga 2 kishi bor emas", "Urgutga 2 kishi bor pochta olamanmi?"))
    assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("UNCERTAIN");
 }

 @Test void independentStrongCustomerAndDriverSignalsStillNeedReview() {
  for(String text:List.of(
   "Toshkentdan Urgutga taksi kerak. AVTO JENTRA. TOMDA BAGAJ. 901234567",
   "Toshkentdan Urgutga 2 kishi bor, pochta olamiz, taksi kerak",
   "«Avto Jentra tomda bagaj» degan haydovchi bormi? Toshkentdan Urgutga"))
    assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("UNCERTAIN");
 }

 @Test void explicitAdminNonCustomerSubtypeDoesNotCreateAnotherReviewOnRuleDisagreement() {
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga ertalab safar tashkil qilinadi 901234567");
  pipeline.review(id,1,false,null,null,auth.actor(2001),"ADVERTISEMENT");
  db.update("update rule_sets set rules=jsonb_set(rules,'{driver}',rules->'driver' || '[\"safar tashkil qilinadi\"]'::jsonb) where id=1");
  try {
   classifier.refresh();
   var result=classifier.classify("Buxorodan Toshkentga ertalab safar tashkil qilinadi 998881234567",route,null,false);
   assertThat(result.category()).isEqualTo("ADVERTISEMENT");
  } finally {
   db.update("update rule_sets set rules=jsonb_set(rules,'{driver}',(rules->'driver')-'safar tashkil qilinadi') where id=1");classifier.refresh();
  }
 }

 @Test void mixedWholeMessageCorpusReportsCustomerMissesAndWrongForwarding() throws Exception {
  var examples=json.readTree(getClass().getResourceAsStream("/intent-regression.json"));
  var report=new ArrayList<Map<String,Object>>();
  var softly=new org.assertj.core.api.SoftAssertions();
  for(var example:examples) {
   var result=classifier.classify(example.path("text").asText(),route,null,false);
   report.add(Map.of("text",example.path("text").asText(),"expected",example.path("expected").asText(),
      "actual",result.category(),"reason",result.reason()));
   softly.assertThat(result.category()).as(example.path("text").asText()).isEqualTo(example.path("expected").asText());
  }
  long missed=report.stream().filter(r->r.get("expected").equals("CUSTOMER_REQUEST")&&!r.get("actual").equals("CUSTOMER_REQUEST")).count();
  long falseCustomers=report.stream().filter(r->!r.get("expected").equals("CUSTOMER_REQUEST")&&r.get("actual").equals("CUSTOMER_REQUEST")).count();
  Files.createDirectories(Path.of("reports"));
  Files.writeString(Path.of("reports/filter-intent-regression.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(
    Map.of("examples",report.size(),"missedCustomers",missed,"falseCustomerForwards",falseCustomers,"results",report)));
  softly.assertAll();
 }

 @Test void learnedDetailedNonCustomerTemplatesAllowSmallAdjectiveChangesWithoutLosingNegation() {
  String text="Toshkentdan Samarqandga ertalab safar tashkil qilinadi ushbu qulay taklif haqida batafsil bilish uchun biz bilan boglaning doimiy qatnov haqida barcha kerakli malumotlarni shaxsiy suhbatda bilib olishingiz mumkin barcha savollaringizga javob berishga tayyormiz sizni yoqimli safarga taklif qilamiz";
  UUID id=receive(-1001,11L,t,text);
  pipeline.review(id,1,false,null,null,auth.actor(2001),"DRIVER_OFFER");
  String variant=text.replace("ertalab","kechqurun").replace("qulay","ajoyib");
  assertThat(classifier.classify(variant,route,null,false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify(variant+" emas",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Test void shortRequestWithoutContextNeverInventsOriginAndLongMultiPlaceClientNeedsRouteReview() {
  var single=classifier.classify("Urgutga 2 odam bor",null,null,false);
  assertThat(single.category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(single.trips()).singleElement().satisfies(trip->{assertThat(trip.origin()).isNull();assertThat(trip.destination()).isNotNull();});
  var multi=classifier.classify("Toshkentdan Samarqandga Urgutga mashina kerak. "+"😀 Oilamiz bilan boramiz. ".repeat(20),route,null,false);
  assertThat(multi.category()).isEqualTo("UNCERTAIN");assertThat(multi.reason()).contains("Bir nechta safar");
 }

 @Test void rejectionReasonsAreDurableWithoutPreservingOriginalsAndReviewReasonIsVisible() throws Exception {
  UUID driver=receive(-1001,11L,t,"Toshkentdan Samarqand Urgutga AVTO JENTRA TOMDA BAGAJ 901234567");
  assertThat(db.one("select classification_reason,payload from messages where id=?",driver))
    .containsEntry("payload",null);
  assertThat(db.one("select classification_reason from messages where id=?",driver).get("classification_reason"))
    .asString().contains("Haydovchi belgilari");
  UUID unclear=receive(-1001,12L,t,"Urgutga odam bor?");
  mvc.perform(get("/api/reviews").header("Authorization",token(2001)))
    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].classification_reason").value("Admin tekshiruvi kerak"));
 }

 @Autowired FilterStatistics filterStatistics;

 @Test void feedbackSeparatesUncertaintyFromActualWrongCustomerClassification() throws Exception {
  UUID unclear=receive(-1001,11L,Instant.now(),"Toshkentdan Samarqandga iltimos boglaning bir kishi bor");
  pipeline.review(unclear,1,true,null,null,auth.actor(2001),"CUSTOMER_REQUEST");
  var totals=(Map<?,?>)filterStatistics.summary().get("totals");
  assertThat(totals.get("reviewed")).isEqualTo(1L);
  assertThat(totals.get("confirmed_uncertain_customers")).isEqualTo(1L);
  assertThat(totals.get("false_customers")).isEqualTo(0L);
  UUID automatic=receive(-1001,12L,Instant.now(),"Toshkentdan Samarqandga mashina kerak");
  pipeline.correct(automatic,1,"DRIVER_OFFER",auth.actor(2001));
  totals=(Map<?,?>)filterStatistics.summary().get("totals");
  assertThat(totals.get("reviewed")).isEqualTo(2L);assertThat(totals.get("false_customers")).isEqualTo(1L);
  assertThat(db.one("select predicted_category,final_category from filter_feedback where message_id=?",automatic))
    .containsEntry("predicted_category","CUSTOMER_REQUEST").containsEntry("final_category","DRIVER_OFFER");
  assertThat(db.one("select payload from messages where id=?",automatic)).containsEntry("payload",null);
  assertThatThrownBy(()->pipeline.correct(automatic,1,"OTHER",auth.actor(2001))).isInstanceOf(ApiError.class);
  assertThat(db.count("select count(*) from filter_feedback where message_id=?",automatic)).isEqualTo(1);
 }

 @Test void feedbackCapturesOriginalReasonBeforeAdminOverwritesItAndProtectsCorrection() throws Exception {
  UUID id=receive(-1001,11L,Instant.now(),"Toshkentdan Samarqandga mashina kerak");
  mvc.perform(post("/api/messages/"+id+"/classification").header("Authorization",token(2002)).contentType("application/json")
      .content("{\"revision\":1,\"category\":\"ADVERTISEMENT\"}")).andExpect(status().isForbidden());
  mvc.perform(post("/api/messages/"+id+"/classification").header("Authorization",token(2001)).contentType("application/json")
      .content("{\"revision\":2,\"category\":\"ADVERTISEMENT\"}")).andExpect(status().isNotFound());
  assertThat(count("filter_feedback")).isZero();
  mvc.perform(post("/api/messages/"+id+"/classification").header("Authorization",token(2001)).contentType("application/json")
      .content("{\"revision\":1,\"category\":\"ADVERTISEMENT\"}")).andExpect(status().isOk());
  assertThat(db.one("select predicted_reason,final_category from filter_feedback"))
      .containsEntry("predicted_reason","Matn va manba konteksti").containsEntry("final_category","ADVERTISEMENT");
  mvc.perform(get("/api/dashboard").header("Authorization",token(2001))).andExpect(status().isOk())
    .andExpect(jsonPath("$.filterStats.totals.false_customers").value(1));
 }

 @Test void feedbackThirtyDayWindowDoesNotPresentHistoricalUnknownAsCorrectPrediction() {
  UUID id=receive(-1001,11L,t,"qachon ekan?");pipeline.review(id,1,false,null,null,auth.actor(2001),"OTHER");
  db.update("update filter_feedback set predicted_category=null,predicted_reason=null");
  var totals=(Map<?,?>)filterStatistics.summary().get("totals");
  assertThat(totals.get("historical_unknown")).isEqualTo(1L);assertThat(totals.get("false_customers")).isEqualTo(0L);
  db.update("update filter_feedback set decided_at=now()-interval '31 days'");
  assertThat(((Map<?,?>)filterStatistics.summary().get("totals")).get("reviewed")).isEqualTo(0L);
 }

 @Test void districtAliasesMapToCorrectParentsAndKeepDetailedDirection() {
  long chilonzor=Db.num(db.one("select id from regions where name='Chilonzor'").get("id"));
  long jartepa=Db.num(db.one("select id from regions where name='Jartepa'").get("id"));
  long urgut=Db.num(db.one("select id from regions where name='Urgut'").get("id"));
  assertThat(classifier.ancestor(jartepa,urgut)).isTrue();assertThat(classifier.ancestor(chilonzor,1L)).isTrue();
  for(String text:List.of("Chilonzordan Jartepaga 2 odam bor", "Чиланзардан Жартепага машина керак", "Toshkent Chilonzoridan Urgutga 1 kishi bor")) {
   var result=classifier.classify(text,route,null,false);
   assertThat(result.category()).as(text).isEqualTo("CUSTOMER_REQUEST");
   assertThat(result.trips()).singleElement().satisfies(trip->{assertThat(trip.origin()).isEqualTo(chilonzor);assertThat(classifier.ancestor(trip.destination(),urgut)).isTrue();});
  }
  var quyliq=classifier.classify("Quyliqdan tayloqqa mashina kerak",route,null,false);
  assertThat(quyliq.category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(quyliq.trips()).singleElement().satisfies(trip->{assertThat(classifier.ancestor(trip.origin(),1L)).isTrue();assertThat(classifier.ancestor(trip.destination(),2L)).isTrue();});
 }

 @Test void specificDistrictAndParentRoutesReceiveOnlyOneAnnouncementPerDestination() {
  long jartepa=Db.num(db.one("select id from regions where name='Jartepa'").get("id"));
  db.update("insert into routes(a,b,destination,title,access) values(1,?,-9001,'Jartepa sinov','OK')",jartepa);
  receive(-1001,11L,t,"Chilonzordan Jartipaga mashina kerak");
  assertThat(count("requests")).isEqualTo(1);assertThat(count("deliveries")).isEqualTo(1);assertThat(count("delivery_routes")).isEqualTo(2);
 }

 @Test void ambiguousDistrictNamesAndSeparateExplicitDestinationsStayInReview() {
  db.update("insert into regions(name,parent_id,aliases) values('Test other Chilonzor',2,'chilonzor')");classifier.refresh();
  assertThat(classifier.classify("Chilonzordan Urgutga mashina kerak",route,null,false).category()).isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("Toshkentdan Samarqandga va Urgutga mashina kerak",route,null,false).category()).isEqualTo("UNCERTAIN");
 }

 @Test void sameAuthorShortRepliesUpdateOnePendingCustomerWithoutDuplicateRequests() {
  UUID original=receive(-1001,11L,t,"Chilonzordan Jartepaga mashina kerak");
  UUID count=receive(-1001,11L,t.plusSeconds(10),"2 kishimiz");
  assertThat(count("requests")).isEqualTo(1);assertThat(count("conversation_links")).isEqualTo(1);
  assertThat(db.one("select passengers from requests").get("passengers")).isEqualTo(2);
  UUID time=receive(-1001,11L,t.plusSeconds(20),"hozir");runEdits();
  assertThat(count("requests")).isEqualTo(1);
  assertThat(db.one("select passengers,travel_time,latest_message from requests"))
    .containsEntry("passengers",2).containsEntry("travel_time","hozir").containsEntry("latest_message",time);
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(1);
  assertThat(db.count("select count(*) from reviews where state='PENDING'")).isZero();
  assertThat(db.count("select count(*) from request_sources")).isEqualTo(3);
 }

 @Test void replyingAfterOriginalWasSentCreatesOneThreadedUpdateNotAnotherCustomer() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga 1 kishi bor");publisher.send();
  UUID reply=receive(-1001,11L,t.plusSeconds(10),"3 kishimiz hozir");runEdits();
  assertThat(count("requests")).isEqualTo(1);
  assertThat(db.count("select count(*) from deliveries where kind='REQUEST'")).isEqualTo(1);
  var update=db.one("select * from deliveries where kind='UPDATE'");
  assertThat(update).containsEntry("state","PENDING").containsEntry("reply_to",77L);
  String body=vault.open((UUID)update.get("payload_key"),(byte[])update.get("body"));
  assertThat(body).contains("Yo‘lovchi: 3","Vaqt: hozir","Oldingi xabar:","Toshkentdan Samarqandga 1 kishi bor");
  runEdits();assertThat(db.count("select count(*) from deliveries where kind='UPDATE'")).isEqualTo(1);
 }

 @Test void confirmationDoesNotSendAnUnchangedDuplicateUpdate() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga 2 kishi bor");publisher.send();
  receive(-1001,11L,t.plusSeconds(10),"ha, kerak");runEdits();
  assertThat(count("requests")).isEqualTo(1);assertThat(count("deliveries")).isEqualTo(1);assertThat(count("request_sources")).isEqualTo(2);
 }

 @Test void anotherPersonsReplyNeedsExplicitReferenceAndDoesNotCopyTheirHeadcount() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga 4 kishi bor");
  UUID unrelated=receive(-1001,22L,t.plusSeconds(10),"2 kishimiz");
  assertThat(db.one("select category from messages where id=?",unrelated).get("category")).isEqualTo("UNCERTAIN");
  ingress.accept(new Pipeline.Incoming(1,-1001,99,22L,null,t.plusSeconds(20),"ha kerak",null,1L,false,0));ingress.drain();
  assertThat(count("requests")).isEqualTo(2);
  assertThat(db.one("select r.passengers from requests r join messages m on m.id=r.latest_message where m.message_id=99").get("passengers")).isNull();
 }

 @Test void staleCrossChatDeletedAndMultiTripContextsNeverAutoConfirmAnswers() {
  UUID old=receive(-1001,11L,t,"Toshkentdan Samarqandga mashina kerak");
  for(var input:List.of(event(-1001,100,11L,t.plusSeconds(901),"hozir",false,0),
       new Pipeline.Incoming(1,-1002,101,11L,null,t.plusSeconds(10),"2 kishimiz",null,1L,false,0),
       new Pipeline.Incoming(1,-1001,102,11L,null,t.plusSeconds(7201),"2 kishimiz",null,1L,false,0))) {
   ingress.accept(input);ingress.drain();
   assertThat(db.one("select category from messages where chat_id=? and message_id=?",input.chat(),input.message()).get("category")).isEqualTo("UNCERTAIN");
  }
  pipeline.deleted(1,-1001,1);
  UUID deletedReply=receive(-1001,11L,t.plusSeconds(10),"hozir");
  assertThat(db.one("select category from messages where id=?",deletedReply).get("category")).isEqualTo("UNCERTAIN");
 }

 @Test void twoRecentTripsAndAnUnconfirmedParentDoNotSupplyGuessedContext() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga mashina kerak");
  receive(-1001,11L,t.plusSeconds(1),"Toshkentdan Buxoroga mashina kerak");
  UUID unclear=receive(-1001,11L,t.plusSeconds(2),"2 kishimiz");
  assertThat(db.one("select category from messages where id=?",unclear).get("category")).isEqualTo("UNCERTAIN");
  UUID unconfirmed=receive(-1002,22L,t,"Toshkentdan Samarqandga yana bir masala bor");
  var parent=db.one("select message_id from messages where id=?",unconfirmed);
  ingress.accept(new Pipeline.Incoming(1,-1002,999,22L,null,t.plusSeconds(3),"ha kerak",null,Db.num(parent.get("message_id")),false,0));ingress.drain();
  assertThat(db.one("select category from messages where chat_id=-1002 and message_id=999").get("category")).isEqualTo("UNCERTAIN");
 }

 @Test void driverSpamAndPhoneOnlyRepliesCannotBecomeCustomerConversationUpdates() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga mashina kerak");
  for(String text:List.of("odam olamiz", "901234567", "kerak emas", "reklama https://example.test")) {
   UUID id=receive(-1001,11L,t.plusSeconds(10),text);
   assertThat(db.one("select category from messages where id=?",id).get("category")).isNotEqualTo("CUSTOMER_REQUEST");
  }
  assertThat(count("requests")).isEqualTo(1);assertThat(count("conversation_links")).isZero();
 }

 @Test void consecutiveAnswersBeforeWorkerRunsKeepOnlyLatestFacts() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga mashina kerak");
  receive(-1001,11L,t.plusSeconds(1),"2 kishimiz");
  receive(-1001,11L,t.plusSeconds(2),"3 kishimiz");
  receive(-1001,11L,t.plusSeconds(3),"hozir");
  runEdits();
  assertThat(count("requests")).isEqualTo(1);
  assertThat(db.one("select passengers,travel_time from requests")).containsEntry("passengers",3).containsEntry("travel_time","hozir");
  assertThat(db.count("select count(*) from deliveries where state='PENDING'")).isEqualTo(1);
  assertThat(db.count("select count(*) from edit_jobs")).isZero();
 }

 @Test void anotherAuthorsTimeOnlyReplyDoesNotInventANewCustomer() {
  receive(-1001,11L,t,"Toshkentdan Samarqandga mashina kerak");
  ingress.accept(new Pipeline.Incoming(1,-1001,99,22L,null,t.plusSeconds(1),"hozir",null,1L,false,0));ingress.drain();
  assertThat(db.one("select category from messages where chat_id=-1001 and message_id=99").get("category")).isEqualTo("UNCERTAIN");
  assertThat(count("requests")).isEqualTo(1);
 }

 @Test void sevenReportedReviewsNowSeparateDriverOffersFromContactAndStatusReplies() {
  List<String> offers=List.of(
      "Ertaga saxar urgutdan samarqandan toshkentga chiqamiz zarur bochtalar bolsa olamiz 901234567",
      "Jartepa tamojnidan toshkenga yuramiz 901234567",
      "Jartepa tamojnidan toshkenga yuramiz 902345678",
      "Urgut jartepa tayloqdan Toshkentga yuramiz faqat pochta 901234567",
      "Urgut jartepa tayloqdan Toshkentga yuramiz faqat pochta 902345678");
  for(String text:offers) {
   var result=classifier.classify(text,route,null,false);
   assertThat(result.category()).as(text).isEqualTo("DRIVER_OFFER");
   UUID id=receive(-1001,11L,t,text);
   assertThat(db.one("select category,payload,classification_reason from messages where id=?",id))
     .containsEntry("category","DRIVER_OFFER").containsEntry("payload",null);
  }
  for(String text:List.of("Olindi.","Tel qiling 901234567")) {
   UUID id=receive(-1001,22L,t,text);
   assertThat(db.one("select category,payload from messages where id=?",id))
     .containsEntry("category","OTHER").containsEntry("payload",null);
  }
  assertThat(count("reviews")).isZero();assertThat(count("requests")).isZero();assertThat(count("deliveries")).isZero();
 }

 @Test void similarRealCustomersAndQuotedOrQuestionedOffersAreNotRejectedAsDrivers() {
  for(String text:List.of(
      "Urgutdan Toshkentga 2 kishi bor 901234567",
      "Jartepadan Toshkentga 2 kishi soat 17 ga 901234567",
      "Ertaga Urgutdan Toshkentga mashina kerak 901234567",
      "Jartepa tamojnidan Toshkentga taksi kerak 901234567",
      "Urgutdan Toshkentga faqat pochta bor 901234567",
      "Urgutdan Toshkentga bochta bor mashina kerak 901234567",
      "Toshkentga jartepadan 12 1 larga ketadigan taksi kerak")) {
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("CUSTOMER_REQUEST");
  }
  for(String text:List.of(
      "Jartepa tamojnidan Toshkentga yuramiz degan haydovchi bormi 901234567",
      "Urgutdan Toshkentga yuramiz faqat pochta? 901234567",
      "Jartepa tamojnidan Toshkentga 2 kishi yuramiz 901234567",
      "Urgutdan Toshkentga faqat pochta yuramiz emas 901234567")) {
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isNotEqualTo("DRIVER_OFFER");
  }
 }

 @Test void ownPhoneReplyUpdatesPendingRequestWithoutCreatingANewCustomer() {
  receive(-1001,11L,t,"Urgutdan Toshkentga 2 kishi bor");
  UUID reply=receive(-1001,11L,t.plusSeconds(10),"Tel qiling 901234567");runEdits();
  assertThat(count("requests")).isEqualTo(1);assertThat(count("reviews")).isZero();
  assertThat(db.one("select latest_message,passengers,status from requests"))
    .containsEntry("latest_message",reply).containsEntry("passengers",2).containsEntry("status","ACTIVE");
  var delivery=db.one("select * from deliveries where state='PENDING'");
  assertThat(vault.open((UUID)delivery.get("payload_key"),(byte[])delivery.get("body")))
    .contains("Tel qiling 901234567","Urgutdan Toshkentga 2 kishi bor");
 }

 @Test void ownExplicitPhoneReplyAfterDeliveryCreatesOnlyAThreadedContactUpdate() {
  receive(-1001,11L,t,"Urgutdan Toshkentga 2 kishi bor");publisher.send();
  ingress.accept(new Pipeline.Incoming(1,-1001,99,11L,null,t.plusSeconds(10),"Tel qiling 901234567",null,1L,false,0));ingress.drain();runEdits();
  assertThat(count("requests")).isEqualTo(1);assertThat(count("reviews")).isZero();
  var update=db.one("select * from deliveries where kind='UPDATE'");
  assertThat(update).containsEntry("state","PENDING").containsEntry("reply_to",77L);
  assertThat(vault.open((UUID)update.get("payload_key"),(byte[])update.get("body")))
    .contains("Tel qiling 901234567","Urgutdan Toshkentga 2 kishi bor");
 }

 @Test void strangersContactAndTakenStatusRepliesNeverChangeOrCancelOriginalCustomer() {
  UUID parent=receive(-1001,11L,t,"Urgutdan Toshkentga 2 kishi bor");
  for(String text:List.of("Tel qiling 901234567","Olindi.")) {
   long message=next++;
   ingress.accept(new Pipeline.Incoming(1,-1001,message,22L,null,t.plusSeconds(10),text,null,1L,false,0));ingress.drain();
   assertThat(db.one("select category from messages where message_id=?",message).get("category")).isEqualTo("OTHER");
  }
  assertThat(db.one("select latest_message,status from requests")).containsEntry("latest_message",parent).containsEntry("status","ACTIVE");
  assertThat(count("requests")).isEqualTo(1);assertThat(count("reviews")).isZero();assertThat(count("conversation_links")).isZero();
 }

 @Test void staleUnknownAndClosedRequestsCannotSupplyContactReplyContext() {
  receive(-1001,11L,t,"Urgutdan Toshkentga mashina kerak");
  ingress.accept(new Pipeline.Incoming(1,-1001,90,11L,null,t.plusSeconds(7201),"Tel qiling 901234567",null,1L,false,0));ingress.drain();
  ingress.accept(new Pipeline.Incoming(1,-1001,91,11L,null,t.plusSeconds(10),"Tel qiling 901234567",null,8877L,false,0));ingress.drain();
  db.update("update requests set status='CANCELLED'");
  ingress.accept(new Pipeline.Incoming(1,-1001,92,11L,null,t.plusSeconds(11),"Tel qiling 901234567",null,1L,false,0));ingress.drain();
  assertThat(db.count("select count(*) from messages where message_id in (90,91,92) and category='OTHER'")).isEqualTo(3);
  assertThat(count("requests")).isEqualTo(1);assertThat(count("reviews")).isZero();assertThat(count("conversation_links")).isZero();
 }


 @Test void currentReviewSamplesSeparateJobAdsDriversAndPassengerRequests() {
  for(String text:List.of(
   "В мастерскую по изготовлению деревянных пазлов требуется помощник. 8700 за день. С 10:00–18:00. Проверять готовые наборы, сортировать детали по изображениям, подбирать коробки и защитные вкладыши, подготавливать изделия к упаковке. Подробности в личке",
   "В мастерскую по созданию декоративных рамок ищут человека. 5900 за выход. С 09:00–15:00. Сортировать деревянные и пластиковые заготовки, подбирать декоративные элементы, проверять готовые изделия и готовить их к упаковке. Пиши +",
   "В мастерскую по изготовлению авторской керамики требуется помощник. 10500 за выход. С 11:00–19:00. Проверять чашки, тарелки и декоративные изделия, сортировать продукцию по коллекциям, подбирать защитную упаковку. Подробности в личные сообщения",
   "Нужен помощник для подготовки наборов с товарами для каллиграфии. 5900 за день. С 09:00–15:00. Подбирать перья, чернила, бумагу, кисти и блокноты по спискам, проверять наличие всех материалов и аккуратно оформлять коробки. Пиши +",
   "Для магазина необычных аксессуаров для ванной ищут сотрудника. 7400 за день. С 10:00–18:00. Сортировать дозаторы, органайзеры, полотенца, подставки и небольшие ёмкости, проверять состояние упаковок. Пиши +",
   "В студию создания фотокниг требуется помощник. 8400 за выход. С 09:00–17:00. Сортировать фотографии по проектам, проверять обложки, раскладывать вкладыши и подготавливать готовые изделия к упаковке. Подробности в лс",
   "Для магазина товаров для домашних вечеринок ищут помощника. 7300 за выход. С 15:00–21:00. Комплектовать наборы с бумажными стаканами, гирляндами, салфетками и декоративными элементами, сверять количество по спискам. Подробности в личке",
   "AAssalomu alaykum hurmatli adminlar guruhizga arzon narxda sifatli aktiiv ayollarni filterda qushib beraman kimga kerak bulsa lichkamga yozishi mumkin adminlarga bons bor")) {
    assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("ADVERTISEMENT");
    UUID id=receive(-1001,10L,t,text);assertThat(db.one("select category,payload from messages where id=?",id)).containsEntry("category","ADVERTISEMENT").containsEntry("payload",null);
  }
  for(String text:List.of("Самарканд шахардан Тошкентга 2кши керак Соат 10 11 00га чикаман Авто Малибу 2 901234567", "САМАРКАНД ШАХАРДАН ТОШКЕНТГА 2КШИ КЕРАК ХОЗИРГА АВТО МАЛИБУ 2 901234567"))
    assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("Alhamdulillah Habarida Yol qoilmagan sozlar Qatnashgani Uchun 5 soatga MUTE Qilindi",route,null,false).category()).isEqualTo("OTHER");
  for(String text:List.of("Toshkentdan Urgutga 2 kishi bor 901234567", "Urgutdan Toshkentga taksi kerak", "Toshkentdan Samarqandga pochta bor")) {
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("CUSTOMER_REQUEST");
  }
  for(String text:List.of("Bor", "toptzmi?", "Toyloqdan qoplonbekka bir kishi", "BUYURTMA 10 DAQIQADA OLINMADI Yo‘nalish: Samarqanddan Toshkentga Buyurtma: 2 ta odam Telefon: 901234567"))
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("UNCERTAIN");
 }


 @Test void recognizesServicePromotionsAndJobAdsWithoutSuppressingCustomers() {
  String promotion="🚕 Urgut ↔ Toshkent — safaringizni shu yerdan boshlang\n\nTaksi kerak bo‘lsa, quyidagi tugmani bosing. Buyurtmangizni guruhimiz haydovchilariga yetkazamiz — qulay vaqt va narxni ular bilan o‘zingiz kelishasiz.";
  String job="работа в Казане, оплачиваем авиаперелет и все рассходы, высокий заработок, кому интересно отпишите";
  assertThat(classifier.classify(promotion,null,null,false).category()).isEqualTo("ADVERTISEMENT");
  assertThat(classifier.classify(job,null,null,false).category()).isEqualTo("ADVERTISEMENT");
  assertThat(classifier.classify("Jartipadan toshkentga 1 kishi bor",null,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Toshkentdan Urgutga taksi kerak",null,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Ishga borish uchun Toshkentdan Urgutga taksi kerak",null,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
 }
 @Test void realMessagePhrasesAndTyposAreClassifiedWithoutDiscardingPassengers() {
  for(String ad:List.of(
    "Раздача листовок 2-4 часа в день. От 8к смена",
    "Всем привет, набор на склады, смены 8 часов, почасовая, 2000р - час",
    "Подписка на 3 канала — оплата 900₽",
    "Помочь с проверкой интернет-каталога и получить 4500р на карту",
    "работа в Казане, оплачиваем авиаперелет и все рассходы, высокий заработок"))
   assertThat(classifier.classify(ad,route,null,false).category()).as(ad).isEqualTo("ADVERTISEMENT");
  for(String customer:List.of("Toshkintdan Samarqandga 3 odam bor tel 901234567",
    "Toshketdan Urgutga birikishi bor", "Urgutdan Toshkentga pochta bor",
    "Toshkentdan Urgutga mashina kerak, 2 kishi bor"))
   assertThat(classifier.classify(customer,route,null,false).category()).as(customer).isEqualTo("CUSTOMER_REQUEST");
  for(String driver:List.of("Toshkent dan urgutga yuramiz 4 odam poshta bilsa olamiz moshina jintira",
    "Тошкентдан Самаркандга 6 кишилик Ларгус бор томда багаж бор клент вактига караб юрамиз"))
   assertThat(classifier.classify(driver,route,null,false).category()).as(driver).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("Samarqand Urgut Jartepadan Toshkentga yuramiz 880046003",route,null,false).category()).isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("Toshkentdan Urgutga pochta olaman degan taksi bormi?",route,null,false).category()).isEqualTo("UNCERTAIN");
 }
 @Test void clearParcelRequestsAndDriverSeatsKeepQuestionsAndNegationsSafe() {
  for(String customer:List.of("Toshkentdan Urgutga pochta yuboraman", "Urgutdan Toshkentga poshta jo‘nataman",
      "Toshkentdan Urgutga 2 kishi bor mashina kerak"))
   assertThat(classifier.classify(customer,route,null,false).category()).as(customer).isEqualTo("CUSTOMER_REQUEST");
  for(String driver:List.of("Urgutdan Toshkentga joyimiz bor", "Toshkentdan Urgutga joylarimiz mavjud",
      "Toshkent dan urgutga yuramiz 4 odam poshta bilsa olamiz moshina jintira"))
   assertThat(classifier.classify(driver,route,null,false).category()).as(driver).isEqualTo("DRIVER_OFFER");
  for(String uncertain:List.of("Toshkentdan Urgutga pochta yuboraman emas", "Urgutdan Toshkentga joyimiz bor?",
      "Toshkentdan Urgutga pochta olaman degan taksi bormi?"))
   assertThat(classifier.classify(uncertain,route,null,false).category()).as(uncertain).isEqualTo("UNCERTAIN");
  assertThat(classifier.classify("Раздача листовок 2-4 часа в день. От 8к смена",route,null,false).category()).isEqualTo("ADVERTISEMENT");
 }
 @Test void learningKeepsParcelSendAndPickupIntentDistinct() {
  var regions=db.rows("select name,aliases from regions");
  assertThat(ReviewLearning.shape("Toshkentdan Urgutga pochta yuboraman",regions).anchors())
      .isNotEqualTo(ReviewLearning.shape("Toshkentdan Urgutga pochta olaman",regions).anchors());
  assertThat(ReviewLearning.shape("Toshkentdan Urgutga joyimiz bor",regions).anchors())
      .isNotEqualTo(ReviewLearning.shape("Toshkentdan Urgutga joyimiz bor?",regions).anchors());
 }
 @Test void rulePrecheckFindsExistingCrossCategoryAndInternalWithoutSaving() throws Exception {
  long before=count("rule_sets");
  var payload=Map.of("rules",Map.of("customer",List.of("mashina kerak","joyimiz bor","maxsus ibora"),"driver",List.of("maxsus ibora")));
  var response=mvc.perform(post("/api/rules/check").header("Authorization",token(2001)).contentType("application/json").content(json.writeValueAsString(payload)))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  var items=json.readTree(response).path("items");
  var statuses=new HashMap<String,JsonNode>();for(var item:items) statuses.put(item.path("category").asText()+":"+item.path("phrase").asText(),item);
  assertThat(statuses.get("customer:mashina kerak").path("status").asText()).isEqualTo("EXISTS");
  assertThat(statuses.get("customer:joyimiz bor").path("internalCategory").asText()).isEqualTo("DRIVER_OFFER");
  assertThat(statuses.get("customer:maxsus ibora").path("status").asText()).isEqualTo("OTHER_CATEGORY");
  assertThat(count("rule_sets")).isEqualTo(before);
  mvc.perform(post("/api/rules/check").header("Authorization",token(2002)).contentType("application/json").content(json.writeValueAsString(payload))).andExpect(status().isForbidden());
 }
 @Test void temporaryClassificationSamplesCanBeReviewedAndExpire() throws Exception {
  String text="Toshkentdan Urgutga odam kerak pochta olamiz 901234567";
  UUID id=receive(-1001,10L,t,text);
  var sample=db.one("select payload,payload_key,predicted_category from classification_samples where message_id=?",id);
  assertThat(sample.get("predicted_category")).isEqualTo("DRIVER_OFFER");
  assertThat(vault.open((UUID)sample.get("payload_key"),(byte[])sample.get("payload"))).isEqualTo(text);
  mvc.perform(get("/api/filterchecks").header("Authorization",token(2001))).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].text").value(text));
  mvc.perform(get("/api/filterchecks").header("Authorization",token(2002))).andExpect(status().isForbidden());
  mvc.perform(post("/api/filterchecks/"+id+"/decision").header("Authorization",token(2001)).contentType("application/json").content("{\"revision\":1,\"category\":\"CUSTOMER_REQUEST\"}")).andExpect(status().isOk());
  assertThat(db.count("select count(*) from classification_samples where message_id=?",id)).isZero();
  assertThatThrownBy(()->vault.open((UUID)sample.get("payload_key"),(byte[])sample.get("payload"))).isInstanceOf(ApiError.class);
  assertThat(db.one("select predicted_category,final_category from filter_feedback where message_id=?",id)).containsEntry("predicted_category","DRIVER_OFFER").containsEntry("final_category","CUSTOMER_REQUEST");
  assertThat(count("deliveries")).isZero();
  UUID second=receive(-1001,11L,t,"Urgutdan Toshkentga odam kerak 901234567");
  var old=db.one("select payload,payload_key from classification_samples where message_id=?",second);
  db.update("update classification_samples set expires_at=now()-interval '1 second' where message_id=?",second);samples.expire();
  assertThat(db.count("select count(*) from classification_samples where message_id=?",second)).isZero();
  assertThatThrownBy(()->vault.open((UUID)old.get("payload_key"),(byte[])old.get("payload"))).isInstanceOf(ApiError.class);
 }
 @Test void geminiAdvertisementsAlsoCreateTemporarySamples() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("ADVERTISEMENT",true));
  UUID id=receive(-1001,10L,t,"Qandaydir noaniq misol");geminiWorker.processOne();
  assertThat(db.one("select predicted_category from classification_samples where message_id=?",id)).containsEntry("predicted_category","ADVERTISEMENT");
 }
 @Test void moderationWarningsAndAmbiguousCarFitRepliesRemainSafe() {
  for(String text:List.of("❗️ Ismoil reklama tarqatmang!", "Urgut guruhda reklama yuborish taqiqlangan", "Ismoil habarida yol qoilmagan sozlar qatnashgani uchun 5 soatga MUTE qilindi"))
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("OTHER");
  assertThat(classifier.classify("Toshkentdan Urgutga 2 kishi bor mashina kerak",route,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Urgutdan Toshkentga odam va pochta olamiz",route,null,false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("Kredit rasmiylashtiramiz",route,null,false).category()).isEqualTo("ADVERTISEMENT");
  when(gemini.enabled()).thenReturn(true);when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("DRIVER",true));
  UUID id=receive(-1001,10L,t,"Sig‘adi katta moshin olgan");geminiWorker.processOne();
  assertThat(db.one("select state from reviews where message_id=?",id)).containsEntry("state","PENDING");
  assertThat(db.one("select category from messages where id=?",id)).containsEntry("category","UNCERTAIN");
 }
 @Test void uncertainCustomerSendKeepsRetryingThenSucceeds() {
  customer();
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(false,0,null,0));
  publisher.send();
  assertThat(db.one("select state,error from deliveries")).containsEntry("state","RETRY_WAIT").containsEntry("error","AUTO_RETRY_UNCONFIRMED");
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");
  publisher.send();
  assertThat(db.one("select state,error,attempts from deliveries")).containsEntry("state","RETRY_WAIT").containsEntry("error","AUTO_RETRY_UNCONFIRMED").containsEntry("attempts",2);
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");publisher.send();
  assertThat(db.one("select state,attempts from deliveries")).containsEntry("state","RETRY_WAIT").containsEntry("attempts",3);
  assertThat(db.count("select count(*) from alerts where code='delivery_retry' and active")).isEqualTo(1);
  when(bot.call(eq("sendMessage"),anyMap())).thenReturn(new BotApi.Response(true,200,json.createObjectNode().put("message_id",99),0));
  db.update("update deliveries set due_at=now()-interval '1 second'");db.update("delete from rate_reservations");publisher.send();
  assertThat(db.one("select state,attempts from deliveries")).containsEntry("state","SENT").containsEntry("attempts",4);
  assertThat(db.count("select count(*) from alerts where code='delivery_retry' and active")).isZero();
 }
 @Test void passengerWantedIsDriverOfferButPassengerTravellingIsCustomer() {
  assertThat(classifier.classify("Bir kishi kk oldi joy Pastdargom jumadan Samarqand shahardan Toshkentga ketamiz Telefon 901234567",route,null,false).category()).isEqualTo("DRIVER_OFFER");
  assertThat(classifier.classify("Toshkentdan Samarqandga bir kishi bor mashina kerak",route,null,false).category()).isEqualTo("CUSTOMER_REQUEST");
  assertThat(classifier.classify("Toshkentdan Samarqandga bir kishi kk, mashina kerak",route,null,false).category()).isEqualTo("UNCERTAIN");
 }
 @Test void geminiLearnsOnlyRepeatedConsistentIndependentMessages() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("DRIVER",true));
  for(int i=0;i<3;i++) {
    receive(i==1?-1002:-1001,100L+i,t.plusSeconds(i),"Toshkentdan Samarqandga ertalab qatnov boshladik murojaat telefon orqali qiling 901234567");
    geminiWorker.processOne();
  }
  assertThat(count("gemini_learning_examples")).isEqualTo(3);
  var learned=classifier.classify("Buxorodan Toshkentga ertalab qatnov boshladik murojaat telefon orqali qiling 998881234567",route,null,false);
  assertThat(learned.category()).isEqualTo("DRIVER_OFFER");
  assertThat(learned.reason()).isEqualTo("Gemini tasdiqlagan o‘xshash namunalardan");
  assertThat(classifier.classify("Buxorodan Toshkentga ertalab qatnov boshladik murojaat telefon orqali qiling emas",route,null,false).category()).isNotEqualTo("DRIVER_OFFER");
  db.update("update gemini_learning_examples set category='OTHER' where message_id=(select message_id from gemini_learning_examples limit 1)");
  assertThat(classifier.classify("Buxorodan Toshkentga ertalab qatnov boshladik murojaat telefon orqali qiling 998881234567",route,null,false).category()).isEqualTo("UNCERTAIN");
 }
 @Test void geminiRepeatedSameSenderDoesNotBecomeRule() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("DRIVER",true));
  for(int i=0;i<3;i++) {
    receive(i==1?-1002:-1001,100L,t.plusSeconds(i),"Toshkentdan Samarqandga ertalab qatnov boshladik murojaat telefon orqali qiling 901234567");
    geminiWorker.processOne();
  }
  assertThat(count("gemini_learning_examples")).isEqualTo(3);
  assertThat(classifier.classify("Buxorodan Toshkentga ertalab qatnov boshladik murojaat telefon orqali qiling 998881234567",route,null,false).category()).isEqualTo("UNCERTAIN");
 }
 @Test void geminiHandlesOnlyUncertainWithoutLearningFromItsOwnDecisions() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("DRIVER",true));
  UUID unclear=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  assertThat(db.one("select category from messages where id=?",unclear).get("category")).isEqualTo("UNCERTAIN");
  assertThat(count("gemini_review_jobs")).isEqualTo(1);
  geminiWorker.processOne();
  assertThat(db.one("select category,payload,classification_reason from messages where id=?",unclear))
    .containsEntry("category","DRIVER_OFFER").containsEntry("payload",null).containsEntry("classification_reason","Gemini: DRIVER_OFFER");
  assertThat(db.one("select state from gemini_review_jobs where message_id=?",unclear).get("state")).isEqualTo("DONE");
  assertThat(count("review_examples")).isZero();assertThat(count("filter_feedback")).isZero();
  UUID clear=receive(-1001,22L,t.plusSeconds(1),"Toshkentdan Samarqandga taksi kerak");
  assertThat(db.count("select count(*) from gemini_review_jobs where message_id=?",clear)).isZero();
  verify(gemini,times(1)).classify(anyString());
 }

 @Test void geminiRetriesInterruptedJobWithoutLosingReview() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("DRIVER",true));
  UUID id=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  db.update("update gemini_review_jobs set state='PROCESSING',attempts=1,attempted_at=now()-interval '3 minutes' where message_id=?",id);
  geminiWorker.processOne();
  assertThat(db.one("select state,attempts from gemini_review_jobs where message_id=?",id)).containsEntry("state","DONE").containsEntry("attempts",2);
  assertThat(db.one("select category from messages where id=?",id)).containsEntry("category","DRIVER_OFFER");
 }

 @Test void geminiCustomerRequiresIdentifiableRouteAndIsDelivered() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("CUSTOMER",true));
  UUID id=receive(-1001,11L,t,"Toshkentdan Samarqandga 2 kishi");
  geminiWorker.processOne();
  assertThat(db.one("select category from messages where id=?",id).get("category")).isEqualTo("CUSTOMER_REQUEST");
  assertThat(count("requests")).isEqualTo(1);assertThat(count("deliveries")).isEqualTo(1);
 }

 @Test void geminiFailureAndUncertaintyStayForAdminAndDoNotBlockNextJob() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(null,new GeminiClient.Decision("ADVERTISEMENT",true));
  UUID first=receive(-1001,11L,t,"Bor ekan shekilli");
  UUID second=receive(-1002,22L,t.plusSeconds(1),"Batafsil yozaman keyin");
  geminiWorker.processOne();geminiWorker.processOne();
  assertThat(db.one("select state from reviews where message_id=?",first).get("state")).isEqualTo("PENDING");
  assertThat(db.one("select state from gemini_review_jobs where message_id=?",first).get("state")).isEqualTo("FALLBACK");
  assertThat(db.one("select category from messages where id=?",second).get("category")).isEqualTo("ADVERTISEMENT");
 }

 @Test void geminiDoesNotOverrideAnAdminDecisionOrAnEditedRevision() {
  when(gemini.enabled()).thenReturn(true);
  UUID id=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  pipeline.review(id,1,false,null,null,auth.actor(1001),"OTHER");
  geminiWorker.processOne();
  assertThat(db.one("select category from messages where id=?",id).get("category")).isEqualTo("OTHER");
  verify(gemini,never()).classify(anyString());
  assertThat(pipeline.applyGemini(id,1,new GeminiClient.Decision("CUSTOMER",true))).isFalse();
 }

 @Test void geminiUncertainAndMissingRouteNeverCreateCustomer() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("CUSTOMER",false),new GeminiClient.Decision("CUSTOMER",true));
  UUID first=receive(-1001,11L,t,"Bitta odam");
  UUID second=receive(-1002,22L,t.plusSeconds(1),"Bir narsa bor");
  db.update("update sources set route_id=null where chat_id=-1002");
  geminiWorker.processOne();geminiWorker.processOne();
  assertThat(db.count("select count(*) from reviews where message_id in (?,?) and state='PENDING'",first,second)).isEqualTo(2);
  assertThat(count("requests")).isZero();
 }


 @Test void adminDecisionDuringGeminiNetworkCallIsNeverOverwritten() {
  when(gemini.enabled()).thenReturn(true);
  UUID id=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  when(gemini.classify(anyString())).thenAnswer(invocation->{
    pipeline.review(id,1,false,null,null,auth.actor(1001),"OTHER");
    return new GeminiClient.Decision("CUSTOMER",true);
  });
  geminiWorker.processOne();
  assertThat(db.one("select category from messages where id=?",id).get("category")).isEqualTo("OTHER");
  assertThat(db.one("select state from gemini_review_jobs where message_id=?",id).get("state")).isEqualTo("FALLBACK");
  assertThat(count("requests")).isZero();
 }


 @Test void gemini503IsDelayedWhileOtherMessagesContinueThenRetried() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenThrow(new GeminiClient.Retryable(0))
    .thenReturn(new GeminiClient.Decision("ADVERTISEMENT",true),new GeminiClient.Decision("DRIVER",true));
  UUID first=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  UUID second=receive(-1002,22L,t.plusSeconds(1),"Batafsil yozaman keyin");
  geminiWorker.processOne();
  assertThat(db.one("select state,attempts,outcome from gemini_review_jobs where message_id=?",first))
    .containsEntry("state","PENDING").containsEntry("attempts",1).containsEntry("outcome","retry");
  assertThat(db.count("select count(*) from gemini_review_jobs where message_id=? and due_at>now()",first)).isEqualTo(1);
  geminiWorker.processOne();
  assertThat(db.one("select category from messages where id=?",second).get("category")).isEqualTo("ADVERTISEMENT");
  db.update("update gemini_review_jobs set due_at=now()-interval '1 second' where message_id=?",first);
  geminiWorker.processOne();
  assertThat(db.one("select category from messages where id=?",first).get("category")).isEqualTo("DRIVER_OFFER");
  assertThat(db.one("select attempts,state from gemini_review_jobs where message_id=?",first)).containsEntry("attempts",2).containsEntry("state","DONE");
 }

 @Test void geminiRepeated503LeavesMessageForAdminAfterThreeAttempts() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenThrow(new GeminiClient.Retryable(0));
  UUID id=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  for(int i=0;i<3;i++){db.update("update gemini_review_jobs set due_at=now()-interval '1 second' where message_id=?",id);geminiWorker.processOne();}
  assertThat(db.one("select state,attempts,outcome from gemini_review_jobs where message_id=?",id))
   .containsEntry("state","FALLBACK").containsEntry("attempts",3).containsEntry("outcome","retry_exhausted");
  assertThat(db.one("select state from reviews where message_id=?",id).get("state")).isEqualTo("PENDING");
  verify(gemini,times(3)).classify(anyString());
 }

 @Test void adminActionDuringRetryPreventsAnotherGeminiRequest() {
  when(gemini.enabled()).thenReturn(true);when(gemini.classify(anyString())).thenThrow(new GeminiClient.Retryable(0));
  UUID id=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");geminiWorker.processOne();
  pipeline.review(id,1,false,null,null,auth.actor(1001),"OTHER");
  db.update("update gemini_review_jobs set due_at=now()-interval '1 second' where message_id=?",id);geminiWorker.processOne();
  verify(gemini,times(1)).classify(anyString());
  assertThat(db.one("select category from messages where id=?",id).get("category")).isEqualTo("OTHER");
 }


 @Test void relayedCustomerOrderIsNeverDiscardedOrForwardedWithTheBotsIdentity() {
  when(gemini.enabled()).thenReturn(true);
  String text="⏰ BUYURTMA 10 DAQIQADA OLINMADI\n\n🚕 BUYURTMA MA’LUMOTLARI\n📍 Yo‘nalish: Samarqanddan Toshkentga\n👥 Buyurtma: 2 ta odam\n📞 Telefon: 901234567\n👤 Mijoz: Test\n🔗 Username: yo‘q\n🆔 ID: 12345678";
  assertThat(Classifier.relayedOrder(text)).isTrue();
  UUID id=receive(-1001,33L,t,text);
  assertThat(db.one("select category,payload from messages where id=?",id)).containsEntry("category","UNCERTAIN").doesNotContainEntry("payload",null);
  for(String category:List.of("OTHER","ADVERTISEMENT","DRIVER","CUSTOMER"))
   assertThat(pipeline.applyGemini(id,1,new GeminiClient.Decision(category,true))).as(category).isFalse();
  assertThat(db.one("select state from reviews where message_id=?",id).get("state")).isEqualTo("PENDING");
  assertThat(count("requests")).isZero();assertThat(count("deliveries")).isZero();
 }

 @Test void relayProtectionDoesNotChangeUsualCustomerDriverAndBotNotice() {
  for(String text:List.of("Samarqanddan Toshkentga 2 odam bor taksi kerak", "Toshkentdan Urgutga pochta bor"))
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("CUSTOMER_REQUEST");
  for(String text:List.of("Urgutdan Toshkentga 2 odam olaman mashina Kobalt", "Samarqanddan Toshkentga 2 kshi kerak avto Malibu"))
   assertThat(classifier.classify(text,route,null,false).category()).as(text).isEqualTo("DRIVER_OFFER");
  String ack="Sizning zakazingiz shafyorlar guruhiga tushdi. Telefon raqamingizni yozib qoldiring.";
  assertThat(Classifier.relayedOrder(ack)).isFalse();
  assertThat(classifier.classify(ack,route,null,false).category()).isEqualTo("OTHER");
 }


 @Test void geminiContinuesAfterMoreThanHundredRequests() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenReturn(new GeminiClient.Decision("ADVERTISEMENT",true));
  UUID id=receive(-1001,11L,t,"Noaniq sinov matni");
  db.update("insert into gemini_review_jobs(message_id,revision,state,attempts,attempted_at) select ?,n,'DONE',1,now() from generate_series(2,101) n",id);
  geminiWorker.processOne();
  verify(gemini,times(1)).classify(anyString());
  assertThat(db.one("select state from gemini_review_jobs where message_id=? and revision=1",id)).containsEntry("state","DONE");
 }
 @Test void gemini429PausesAllRequestsAndHonorsProviderDelay() {
  when(gemini.enabled()).thenReturn(true);
  when(gemini.classify(anyString())).thenThrow(new GeminiClient.Retryable(90,true)).thenReturn(new GeminiClient.Decision("ADVERTISEMENT",true));
  UUID first=receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");
  UUID second=receive(-1002,22L,t.plusSeconds(1),"Batafsil yozaman keyin");
  geminiWorker.processOne();
  assertThat(db.count("select count(*) from settings where key='gemini_next_request_at' and value::timestamptz>=now()+interval '89 seconds' ")).isEqualTo(1);
  assertThat(db.count("select count(*) from gemini_review_jobs where message_id=? and state='PENDING' and due_at>=now()+interval '89 seconds'",first)).isEqualTo(1);
  geminiWorker.processOne();verify(gemini,times(1)).classify(anyString());
  assertThat(db.one("select state from reviews where message_id=?",second).get("state")).isEqualTo("PENDING");
  db.update("update settings set value=(now()-interval '1 second')::text where key='gemini_next_request_at'");
  geminiWorker.processOne();verify(gemini,times(2)).classify(anyString());
  assertThat(db.one("select category from messages where id=?",second).get("category")).isEqualTo("ADVERTISEMENT");
 }

 @Test void geminiMinimumIntervalPreventsBursts() {
  when(gemini.enabled()).thenReturn(true);when(gemini.classify(anyString())).thenReturn(null);
  var tx=new org.springframework.transaction.support.TransactionTemplate(db.jdbc.getDataSource()==null?null: new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.jdbc.getDataSource()));
  var worker=new GeminiReviewWorker(db,vault,gemini,pipeline,tx,30);
  try {
   receive(-1001,11L,t,"Toshkentdan Urgutga yuramiz 901234567");receive(-1002,22L,t.plusSeconds(1),"Batafsil yozaman keyin");
   worker.processOne();worker.processOne();verify(gemini,times(1)).classify(anyString());
   assertThat(db.count("select count(*) from gemini_review_jobs where state='PENDING'")).isEqualTo(1);
  } finally {worker.stop();}
 }

}
