package uz.yolchi.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class GeminiClientTest {
 @Test void sendsRedactedTextAndRejectsMalformedAndFailedResponses() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  var captured=new AtomicReference<String>();var response=new AtomicReference<String>("{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"{\\\"category\\\":\\\"CUSTOMER\\\",\\\"certain\\\":true}\"}]}}]}");
  server.createContext("/",exchange->{captured.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));byte[] bytes=response.get().getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
  try {
   URI endpoint=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/");
   var client=new GeminiClient(new ObjectMapper(),true,"synthetic-test-key","gemini-3.1-flash-lite"){@Override protected URI endpoint(){return endpoint;}};
   assertThat(client.classify("Toshkentdan Urgutga 2 kishi 901234567 @name https://t.me/example ID: 123456789"))
     .isEqualTo(new GeminiClient.Decision("CUSTOMER",true));
   assertThat(captured.get()).contains("Toshkentdan Urgutga 2 kishi","[telefon]","[username]","[havola]","[id]")
     .doesNotContain("901234567","@name","t.me/example","123456789","synthetic-test-key");
   response.set("{\\\"candidates\\\":[]}");assertThat(client.classify("xabar")).isNull();
   response.set("{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"{\\\"category\\\":\\\"CUSTOMER\\\",\\\"certain\\\":true}\"}]}}]}");
   assertThat(client.classify("xabar")).isNull();
  } finally {server.stop(0);}
 }
 @Test void acceptsAResponseSlowerThanThePreviousTwelveSecondDeadline() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/",exchange->{
   exchange.getRequestBody().readAllBytes();
   try {Thread.sleep(13000);} catch(InterruptedException e){Thread.currentThread().interrupt();exchange.close();return;}
   byte[] body="{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"{\\\"category\\\":\\\"ADVERTISEMENT\\\",\\\"certain\\\":true}\"}]}}]}".getBytes(StandardCharsets.UTF_8);
   exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
  });server.start();
  try {
   URI endpoint=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/");
   var client=new GeminiClient(new ObjectMapper(),true,"synthetic","gemini-3.1-flash-lite"){@Override protected URI endpoint(){return endpoint;}};
   assertThat(client.classify("xabar")).isEqualTo(new GeminiClient.Decision("ADVERTISEMENT",true));
  } finally {server.stop(0);}
 }
 @Test void onlyTransientHttpStatusesAreRetried() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  var status=new java.util.concurrent.atomic.AtomicInteger(503);
  server.createContext("/",exchange->{exchange.getRequestBody().readAllBytes();exchange.getResponseHeaders().set("Retry-After","7");exchange.sendResponseHeaders(status.get(),-1);exchange.close();});server.start();
  try {
   URI endpoint=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/");
   var client=new GeminiClient(new ObjectMapper(),true,"synthetic-test-key","gemini-3.1-flash-lite"){@Override protected URI endpoint(){return endpoint;}};
   assertThatThrownBy(()->client.classify("message")).isInstanceOf(GeminiClient.Retryable.class).satisfies(e->assertThat(((GeminiClient.Retryable)e).retryAfterSeconds).isEqualTo(7));
   status.set(429);assertThatThrownBy(()->client.classify("message")).isInstanceOf(GeminiClient.Retryable.class);
   status.set(401);assertThat(client.classify("message")).isNull();
  } finally {server.stop(0);}
 }

 @Test void honorsRetryDelayFromHeadersAndGoogleDetailsWithoutCuttingLongWaits() {
  var client=new GeminiClient(new ObjectMapper(),true,"synthetic","gemini-3.1-flash-lite");
  String body="{\"error\":{\"details\":[{\"@type\":\"type.googleapis.com/google.rpc.RetryInfo\",\"retryDelay\":\"85.25s\"}]}}";
  assertThat(client.retryDelay("",body)).isEqualTo(86);
  assertThat(client.retryDelay("120",body)).isEqualTo(120);
  assertThat(client.retryDelay("bad","{}")).isZero();
 }

}
