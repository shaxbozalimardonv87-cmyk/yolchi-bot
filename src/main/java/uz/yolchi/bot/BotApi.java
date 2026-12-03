package uz.yolchi.bot;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class BotApi {
  public record Response(boolean ok, int code, JsonNode result, int retryAfter, String description, long migrateToChatId) {
    public Response(boolean ok,int code,JsonNode result,int retryAfter,String description) { this(ok,code,result,retryAfter,description,0); }
    public Response(boolean ok,int code,JsonNode result,int retryAfter) { this(ok,code,result,retryAfter,""); }
  }

  private final ObjectMapper json;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final String token = System.getenv().getOrDefault("TELEGRAM_BOT_TOKEN", "");
  private volatile String username = "";

  public BotApi(ObjectMapper json) {
    this.json = json;
  }

  public boolean configured() {
    return !token.isBlank() && "true".equals(System.getenv("YOLCHI_BOT_ENABLED"));
  }

  protected URI endpoint(String method){return URI.create("https://api.telegram.org/bot"+token+"/"+method);}

  public Response call(String method, Map<String, Object> body) {
    if (!configured()) return new Response(false, 0, null, 0);
    try {
      var request =
          HttpRequest.newBuilder(endpoint(method))
              .timeout(Duration.ofSeconds(35))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
              .build();
      var response = http.send(request, HttpResponse.BodyHandlers.ofString());
      var parsed = json.readTree(response.body());
      return new Response(
          parsed.path("ok").asBoolean(false),
          parsed.path("error_code").asInt(response.statusCode()),
          parsed.path("result"),
          parsed.path("parameters").path("retry_after").asInt(0),
          parsed.path("description").asText(""),
          parsed.path("parameters").path("migrate_to_chat_id").asLong(0));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new Response(false, 0, null, 0);
    } catch (Exception e) {
      // Only the exception type is logged; message text and credentials are never logged.
      org.slf4j.LoggerFactory.getLogger(BotApi.class).warn("Telegram API {} request failed: {}", method, e.getClass().getSimpleName());
      return new Response(false, 0, null, 0);
    }
  }

  public String verifyDestination(long chat) {
    if (chat >= 0) throw new ApiError(400, "Natija guruhini tanlang");
    var me = call("getMe", Map.of());
    if (!me.ok) throw new ApiError(503, "Bot Telegram’ga ulanmagan");
    var group = call("getChat", Map.of("chat_id", chat));
    if (!group.ok) throw new ApiError(422, "Bot guruhni ko‘ra olmayapti");
    if (!Set.of("group", "supergroup").contains(group.result.path("type").asText()))
      throw new ApiError(422, "Guruh yoki superguruh tanlang");
    var member =
        call("getChatMember", Map.of("chat_id", chat, "user_id", me.result.path("id").asLong()));
    String status = member.ok ? member.result.path("status").asText() : "";
    boolean writable =
        status.equals("creator")
            || status.equals("administrator")
            || status.equals("member")
                && group.result.path("permissions").path("can_send_messages").asBoolean()
            || status.equals("restricted")
                && member.result.path("is_member").asBoolean()
                && member.result.path("can_send_messages").asBoolean();
    if (!writable) throw new ApiError(422, "Botga guruhda yozish huquqini bering");
    return group.result.path("title").asText();
  }

  public String username() {
    if (!username.isEmpty()) return username;
    var me = call("getMe", Map.of());
    if (me.ok() && me.result() != null) {
      String name = me.result().path("username").asText();
      if (name.matches("[A-Za-z0-9_]{5,32}")) username = name;
    }
    return username;
  }
}
