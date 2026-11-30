package uz.yolchi.bot;
import org.junit.jupiter.api.*;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
class BotTransportTest {
 HttpServer server;BotApi api;ObjectMapper json=new ObjectMapper();AtomicReference<JsonNode> captured=new AtomicReference<>();int status;String body;
 @BeforeEach void setup()throws Exception{status=200;body="{\"ok\":true,\"result\":{\"message_id\":99}}";server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/",exchange->{captured.set(json.readTree(exchange.getRequestBody()));byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(status,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}});server.start();api=new BotApi(json){@Override public boolean configured(){return true;}@Override protected URI endpoint(String method){return URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/"+method);}};}
 @AfterEach void stop(){server.stop(0);}
 @Test void sendsExactUnicodeAsPlainTextAndReadsMessageId(){String text="Asl xabar: 😀 <b>taksi kerak</b>";var r=api.call("sendMessage",Map.of("chat_id",-1001,"text",text));assertThat(r.ok()).isTrue();assertThat(r.result().path("message_id").asLong()).isEqualTo(99);assertThat(captured.get().path("text").asText()).isEqualTo(text);assertThat(captured.get().has("parse_mode")).isFalse();}
 @Test void preservesRetryAfter(){status=429;body="{\"ok\":false,\"error_code\":429,\"parameters\":{\"retry_after\":39}}";var r=api.call("sendMessage",Map.of());assertThat(r.ok()).isFalse();assertThat(r.code()).isEqualTo(429);assertThat(r.retryAfter()).isEqualTo(39);}
 @Test void recognizesExplicitForbidden(){status=403;body="{\"ok\":false,\"error_code\":403}";assertThat(api.call("sendMessage",Map.of()).code()).isEqualTo(403);}
 @Test void malformedSuccessResponseIsUnknown(){body="this is not JSON";var r=api.call("sendMessage",Map.of());assertThat(r.ok()).isFalse();assertThat(r.code()).isZero();}
 @Test void serverFailureIsNotReportedAsSent(){status=503;body="{\"ok\":false}";var r=api.call("sendMessage",Map.of());assertThat(r.ok()).isFalse();assertThat(r.code()).isEqualTo(503);}
 @Test void productionTransportIsDisabledWithoutExplicitSwitch(){BotApi disabled=new BotApi(json);assertThat(disabled.configured()).isFalse();assertThat(disabled.call("sendMessage",Map.of()).ok()).isFalse();assertThat(captured.get()).isNull();}

 @Test void sendsClickableContactEntityWithoutParsingCustomerMarkup() {
  String original="😀 <b>taksi kerak</b>";
  var contact=CustomerContact.render("Yangi mijoz\nMijoz: Mijoz profilini ochish\n\nAsl xabar:\n"+original,"tg://user?id=123456789");
  api.call("sendMessage",Map.of("chat_id",-1001,"text",contact.text(),"entities",contact.entities()));
  assertThat(captured.get().path("text").asText()).endsWith(original);
  assertThat(captured.get().path("entities").path(0).path("url").asText()).isEqualTo("tg://user?id=123456789");
  assertThat(captured.get().has("parse_mode")).isFalse();
 }

 @Test void preservesExplicitProfileRejectionReason() {
  status=400;body="{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: USER_ID_INVALID\"}";
  var response=api.call("sendMessage",Map.of());
  assertThat(CustomerContact.profileRejected(response)).isTrue();
  assertThat(CustomerContact.profileRejected(new BotApi.Response(false,400,null,0,"Bad Request: chat not found"))).isFalse();
 }
}
