package uz.yolchi.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class Auth {
  private final Db db;
  private final TransactionTemplate tx;
  private final ObjectMapper json;
  private final long owner = Long.parseLong(System.getenv().getOrDefault("YOLCHI_OWNER_ID", "0"));
  private final String token = System.getenv().getOrDefault("TELEGRAM_BOT_TOKEN", "");

  public record Actor(long id, String role, boolean manageDestinations) {
    public boolean superadmin() {
      return role.equals("OWNER") || role.equals("SUPERADMIN");
    }

    public void require(String permission) {
      boolean allowed =
          switch (permission) {
            case "read" -> true;
            case "owner" -> role.equals("OWNER");
            case "super" -> superadmin();
            case "destinations" -> superadmin() || role.equals("ADMIN") && manageDestinations;
            default -> !role.equals("MODERATOR");
          };
      if (!allowed) throw new ApiError(403, "Bu amal uchun vakolat yetarli emas");
    }
  }

  public Auth(Db db, TransactionTemplate tx, ObjectMapper json) {
    this.db = db;
    this.tx = tx;
    this.json = json;
  }

  public long owner() {
    return owner;
  }

  public Actor actor(long id) {
    if (id > 0 && id == owner) return new Actor(id, "OWNER", true);
    var rows = db.rows("select * from team where user_id=? and active", id);
    if (rows.isEmpty()) throw new ApiError(403, "Boshqaruvga kirish ruxsati yo‘q");
    var row = rows.getFirst();
    return new Actor(id, (String) row.get("role"), (boolean) row.get("manage_destinations"));
  }

  public Actor require(HttpServletRequest request, String permission) {
    String h = request.getHeader("Authorization");
    if (h == null || !h.startsWith("Bearer ") || h.length() > 200)
      throw new ApiError(401, "Telegram orqali qayta kiring");
    var rows =
        db.rows(
            "select user_id from sessions where token_hash=? and expires_at>now()",
            hash(h.substring(7)));
    if (rows.isEmpty()) throw new ApiError(401, "Sessiya tugagan. Mini App’ni qayta oching");
    var a = actor(Db.num(rows.getFirst().get("user_id")));
    a.require(permission);
    return a;
  }

  public Map<String, Object> login(String data) {
    if (token.isBlank() || owner <= 0)
      throw new ApiError(503, "Bot egasi va token hali sozlanmagan");
    if (data == null || data.length() > 16384)
      throw new ApiError(400, "Telegram kirish ma’lumoti noto‘g‘ri");
    try {
      Map<String, String> fields = new TreeMap<>();
      for (String item : data.split("&")) {
        String[] p = item.split("=", 2);
        if (p.length != 2
            || fields.put(
                    URLDecoder.decode(p[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(p[1], StandardCharsets.UTF_8))
                != null) throw new ApiError(401, "Kirish ma’lumoti noto‘g‘ri");
      }
      String signature = fields.remove("hash");
      if (signature == null) throw new ApiError(401, "Telegram imzosi yo‘q");
      String check =
          String.join(
              "\n", fields.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList());
      byte[] expected = hmac(hmac("WebAppData".getBytes(StandardCharsets.UTF_8), token), check);
      if (!MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature)))
        throw new ApiError(401, "Telegram imzosi noto‘g‘ri");
      long date = Long.parseLong(fields.get("auth_date")), now = Instant.now().getEpochSecond();
      if (date > now + 30 || date < now - 300)
        throw new ApiError(401, "Kirish muddati tugagan. Mini App’ni qayta oching");
      var user = json.readTree(fields.get("user"));
      long id = user.path("id").asLong();
      String name = (user.path("first_name").asText() + " " + user.path("last_name").asText()).strip();
      String username = user.path("username").asText();
      Actor actor = actor(id);
      byte[] bytes = new byte[32];
      new SecureRandom().nextBytes(bytes);
      String session = HexFormat.of().formatHex(bytes);
      tx.executeWithoutResult(
          s -> {
            if (db.update(
                    "insert into auth_replays(hash,expires_at) values (?,now()+interval '6"
                        + " minutes') on conflict do nothing",
                    HexFormat.of().formatHex(expected))
                == 0)
              throw new ApiError(401, "Kirish ma’lumoti ishlatilgan. Mini App’ni qayta oching");
            db.update(
                "insert into sessions values (?,?,now()+interval '30 minutes')", hash(session), id);
            if (!name.isBlank()) db.update("update team set display_name=?,username=? where user_id=?",
                name, username.isBlank() ? null : username, id);
          });
      return Map.of("token", session, "actor", actor, "expiresIn", 1800);
    } catch (ApiError e) {
      throw e;
    } catch (Exception e) {
      throw new ApiError(401, "Telegram kirish ma’lumoti noto‘g‘ri");
    }
  }

  static byte[] hmac(byte[] key, String data) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key, "HmacSHA256"));
    return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
  }

  public static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
