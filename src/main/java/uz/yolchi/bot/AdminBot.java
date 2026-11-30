package uz.yolchi.bot;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AdminBot {
  private final Db db;
  private final BotApi api;
  private final Auth auth;
  private final Pipeline pipeline;
  private final TransactionTemplate tx;
  private final Alerts alerts;
  private final MiniAppRecovery recovery;

  public AdminBot(Db db, BotApi api, Auth auth, Pipeline pipeline, TransactionTemplate tx, Alerts alerts, MiniAppRecovery recovery) {
    this.db = db;
    this.api = api;
    this.auth = auth;
    this.pipeline = pipeline;
    this.tx = tx;
    this.alerts = alerts;
    this.recovery = recovery;
  }

  @Scheduled(fixedDelay = 1500)
  public void poll() {
    if (!api.configured()) return;
    try {
      tx.executeWithoutResult(
          s -> {
            if (!Boolean.TRUE.equals(
                db.jdbc.queryForObject(
                    "select pg_try_advisory_xact_lock(91234563)", Boolean.class))) return;
            long offset = Long.parseLong(db.setting("bot_update_offset"));
            var response =
                api.call(
                    "getUpdates",
                    Map.of(
                        "offset",
                        offset,
                        "timeout",
                        0,
                        "limit",
                        100,
                        "allowed_updates",
                        java.util.List.of("message","callback_query")));
            if (!response.ok() || response.result() == null || !response.result().isArray()) {
              alerts.raise("admin_bot", "Admin Bot yangilanishlarini olishda muammo. Ulanishni tekshiring.");
              return;
            }
            alerts.resolve("admin_bot");
            for (var update : response.result()) {
              long next = update.path("update_id").asLong() + 1;
              try {
                if(update.has("callback_query")) handleCallback(update.path("callback_query"));
                else handlePrivateMessage(update.path("message"));
              }
              catch (ApiError ignored) { /* Unauthorized or unrelated message. */ }
              offset = Math.max(offset, next);
            }
            db.update(
                "update settings set value=? where key='bot_update_offset'", Long.toString(offset));
          });
    } catch (Exception ignored) {
      try { alerts.raise("admin_bot", "Admin Bot ishlovchisi uzildi. Keyingi urinish kutilmoqda."); }
      catch (Exception unavailable) { /* DB outage is retried on the next tick. */ }
    }
  }

  private void handlePrivateMessage(JsonNode message) {
    long id = message.path("from").path("id").asLong();
    var chat = message.path("chat");
    if (!chat.path("type").asText().equals("private") || id <= 0
        || chat.path("id").asLong(id) != id) return;

    var command = message.path("text").asText().strip().split("\\s+", 2);
    if (command[0].equals("/recover")) {
      recovery.request(auth.actor(id),null);
      return;
    }
    if (command[0].equals("/start")) {
      var actor = auth.actor(id);
      if (command.length == 2) {
        for (var picker : TelegramPicker.values()) {
          if (!command[1].equals("pick_" + picker.key)) continue;
          actor.require(picker.permission);
          pipeline.enqueue(null, null, id, picker.deliveryKind(), 1,
              "Quyidagi tugmadan tanlang, keyin Mini App’da tanlovni yangilang.", null, null);
          return;
        }
      }
      pipeline.enqueue(null, null, id, "MENU", 1,
          "Yolchi Bot boshqaruvi. Quyidagi tugma orqali Mini App’ni oching.", null, null);
      db.update("update deliveries set state='PENDING',error=null,due_at=now() where"
          + " chat_id=? and state='BLOCKED_PERMISSION'", id);
      return;
    }

    var people = message.path("users_shared");
    if (people.path("request_id").asInt() == TelegramPicker.PERSON.requestId
        && people.path("users").size() == 1) {
      var user = people.path("users").get(0);
      long person = user.path("user_id").asLong();
      if (person <= 0 || person == auth.owner()) return;
      String name = (user.path("first_name").asText() + " " + user.path("last_name").asText()).strip();
      remember(id, TelegramPicker.PERSON, person, name, user.path("username").asText());
    }
    var group = message.path("chat_shared");
    if (group.path("request_id").asInt() == TelegramPicker.DESTINATION.requestId
        && group.path("chat_id").asLong() < 0)
      remember(id, TelegramPicker.DESTINATION, group.path("chat_id").asLong(),
          group.path("title").asText(), "");
  }

  private void handleCallback(JsonNode callback) {
    if(!callback.path("data").asText().equals(MiniAppRecovery.CALLBACK)) return;
    long user=callback.path("from").path("id").asLong();
    var message=callback.path("message");
    String response="Bu tugma faqat bot egasi uchun.";
    boolean authorized=user==auth.owner() && user>0
        && message.path("chat").path("type").asText().equals("private")
        && message.path("chat").path("id").asLong()!=0
        && message.path("chat").path("id").asLong()==user
        && message.path("message_id").asLong()>0;
    if(authorized) response=recovery.request(auth.actor(user),message.path("message_id").asLong());
    api.call("answerCallbackQuery",Map.of("callback_query_id",callback.path("id").asText(),
        "text",response,"show_alert",!authorized));
  }

  private void remember(long actor, TelegramPicker picker, long choice, String title, String username) {
    auth.actor(actor).require(picker.permission);
    String label = title.isBlank() ? username.isBlank() ? "Tanlangan " +
        (picker == TelegramPicker.PERSON ? "odam" : "guruh") : "@" + username : title;
    db.update("insert into telegram_picks(actor_id,kind,choice_id,title,username) values (?,?,?,?,?)"
        + " on conflict(actor_id,kind) do update set choice_id=excluded.choice_id,title=excluded.title,"
        + " username=excluded.username", actor, picker.key, choice, label,
        username.isBlank() ? null : username);
    pipeline.enqueue(null, null, actor, "MENU", 1,
        "Tanlov saqlandi. Mini App’ni oching yoki ochiq oynadagi tanlovni yangilang.", null, null);
  }
}
