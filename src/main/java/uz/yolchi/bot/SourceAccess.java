package uz.yolchi.bot;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SourceAccess {
  public enum Kind { TEMPORARY, NOT_MEMBER, FORBIDDEN, INVALID_SOURCE }

  public static class Failure extends ApiError {
    final Kind kind;
    final String code;
    final int retrySeconds;

    public Failure(Kind kind, String code, String detail, int retrySeconds) {
      super(kind == Kind.TEMPORARY ? 503 : 422, detail);
      this.kind = kind;
      this.code = code;
      this.retrySeconds = Math.max(0, retrySeconds);
    }
  }

  static Failure telegramFailure(int errorCode, String errorMessage) {
    String message = errorMessage == null ? "" : errorMessage;
    String code = message.strip().replaceAll("[^A-Za-z0-9_]+", "_");
    if (code.length() > 100) code = code.substring(0, 100);
    Kind kind = switch (message) {
      case "USER_NOT_PARTICIPANT", "USER_BANNED_IN_CHANNEL" -> Kind.NOT_MEMBER;
      case "CHANNEL_PRIVATE", "CHAT_FORBIDDEN", "CHAT_ACCESS_DENIED" -> Kind.FORBIDDEN;
      default -> Kind.TEMPORARY;
    };
    String detail = switch (kind) {
      case NOT_MEMBER -> "Telegram Userbot guruhga a’zo emasligini yoki chetlatilganini tasdiqladi.";
      case FORBIDDEN -> "Telegram guruhga kirishni rad etdi. Guruh maxfiyligi va ruxsatini tekshiring.";
      default -> "Telegram so‘rovni hozir bajara olmadi. Qayta uriniladi.";
    };
    int delay = 30;
    var flood = java.util.regex.Pattern.compile("(?:FLOOD_WAIT_|retry after )(\\d+)",
        java.util.regex.Pattern.CASE_INSENSITIVE).matcher(message);
    if (flood.find()) {
      try { delay = Math.max(30, Integer.parseInt(flood.group(1))); }
      catch (NumberFormatException ignored) { delay = 3600; }
    }
    return new Failure(kind, "TELEGRAM_" + errorCode + "_" + code,
        detail + " Telegram kodi " + errorCode + " (" + code + ").", delay);
  }

  private final Db db;
  private final Alerts alerts;
  private final TransactionTemplate tx;

  public SourceAccess(Db db, Alerts alerts, TransactionTemplate tx) {
    this.db = db;
    this.alerts = alerts;
    this.tx = tx;
  }

  public void failed(long chat, Failure failure) {
    tx.executeWithoutResult(transaction -> {
      lockNotifications();
      var sources = db.rows("select * from sources where chat_id=? and enabled for update", chat);
      if (sources.isEmpty()) return;
      var source = sources.getFirst();
      boolean sameIncident = failure.kind.name().equals(source.get("access_error_kind"))
          && source.get("access_failure_since") != null;
      int failures = sameIncident ? Math.min(((Number) source.get("access_failures")).intValue() + 1, 1000000) : 1;
      var since = sameIncident ? (Timestamp) source.get("access_failure_since") : Timestamp.from(Instant.now());
      int delay = failure.kind == Kind.TEMPORARY
          ? Math.max(failure.retrySeconds, Math.min(300, 30 << Math.min(failures - 1, 4))) : 300;
      String access = failure.kind.name();
      // A timeout cannot disprove a previously confirmed loss of membership or permissions.
      if (failure.kind == Kind.TEMPORARY
          && java.util.Set.of("NOT_MEMBER", "FORBIDDEN", "INVALID_SOURCE").contains(source.get("access")))
        access = (String) source.get("access");
      db.update("""
          update sources set access=?,access_checked_at=now(),access_error_kind=?,access_error_code=?,
            access_error_detail=?,access_error_at=now(),access_failures=?,
            access_failure_since=?,
            access_retry_at=now()+make_interval(secs=>?) where chat_id=?
          """, access, failure.kind.name(), failure.code, failure.getMessage(), failures, since, delay, chat);
      if (failure.kind != Kind.TEMPORARY) {
        alerts.raiseOnce("source_" + chat, source.get("title") + ": " + failure.getMessage());
      } else {
        if (failures >= 3 && since.toInstant().isBefore(Instant.now().minusSeconds(180)))
          alerts.raiseOnce("source_connection",
              "Telegram bilan vaqtinchalik ulanish muammosi 3 daqiqadan oshdi. Manbalardagi tekshiruv sababini ko‘ring.");
      }
    });
  }

  public boolean verified(long chat, boolean recoveryComplete) {
    return Boolean.TRUE.equals(tx.execute(transaction -> {
      lockNotifications();
      var sources = db.rows("select access,access_failures,access_error_code from sources where chat_id=? and enabled for update", chat);
      if (sources.isEmpty()) return false;
      var source = sources.getFirst();
      boolean recovered = !"OK".equals(source.get("access")) || Db.num(source.get("access_failures")) > 0;
      if (!recoveryComplete && String.valueOf(source.get("access_error_code")).startsWith("RECOVERY_")) {
        db.update("update sources set access_checked_at=now() where chat_id=?", chat);
        return recovered;
      }
      db.update("""
          update sources set access='OK',access_checked_at=now(),access_failures=0,
            access_failure_since=null,access_retry_at=null where chat_id=?
          """, chat);
      resolveAlert("source_" + chat);
      if (db.count("""
          select count(*) from sources where enabled and access_error_kind='TEMPORARY'
            and access_failures>=3 and access_failure_since<=now()-interval '3 minutes'
          """) == 0) resolveAlert("source_connection");
      return recovered;
    }));
  }

  public void connectionUnavailable(String state) {
    for (var source : db.rows("""
        select chat_id from sources where enabled
          and (access_retry_at is null or access_retry_at<=now())
        """))
      failed(Db.num(source.get("chat_id")), new Failure(Kind.TEMPORARY, state,
          "Telegram bilan ulanish tayyor emas. Qayta ulanish kutilmoqda (" + state + ").", 30));
  }

  private void lockNotifications() {
    db.jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, Publisher.NOTIFICATION_LOCK);
  }

  private void resolveAlert(String code) {
    // Obsolete queued notices must not be sent after the connection has already recovered.
    db.update("""
        update deliveries d set state='CANCELLED',version=version+1
        where d.kind='ALERT' and d.state in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION')
          and exists(select 1 from alert_receipts r join alerts a on a.id=r.alert_id
            where r.delivery_id=d.id and a.code=? and a.active)
        """, code);
    alerts.resolve(code);
  }
}
