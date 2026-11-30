package uz.yolchi.bot;

import org.springframework.stereotype.Service;

@Service
public class Alerts {
  private final Db db;

  public Alerts(Db db) {
    this.db = db;
  }

  public void raise(String code, String summary) {
    db.update(
        "insert into alerts(code,summary) values (?,?) on conflict(code) do update set"
            + " occurrences=alerts.occurrences+1,summary=excluded.summary,updated_at=case when not"
            + " alerts.active or alerts.updated_at<now()-interval '15 minutes' then now() else"
            + " alerts.updated_at end,active=true",
        code,
        summary);
  }

  public void raiseOnce(String code, String summary) {
    db.update("""
        insert into alerts(code,summary) values (?,?) on conflict(code) do update set
          occurrences=alerts.occurrences+1,summary=excluded.summary,updated_at=now(),active=true
          where not alerts.active
        """, code, summary);
  }

  public void resolve(String code) {
    db.update(
        "update alerts set active=false,summary='Tiklandi: '||summary,updated_at=now() where code=?"
            + " and active",
        code);
  }

  // Called in the same transaction as the operator decision or the notification scan.
  void reconcileDeliveryReviews() {
    if (db.count("select count(*) from deliveries where state in ('RETRY_WAIT','SENDING') and error='AUTO_RETRY_UNCONFIRMED'")==0)
      resolve("delivery_retry");
    var active = db.rows("select code from alerts where active and code in"
        + " ('unknown_delivery','delivery_invalid') order by code for update");
    for (var alert : active) {
      String code = (String) alert.get("code");
      boolean unknown = code.equals("unknown_delivery");
      if (db.count("select count(*) from deliveries where state=?", unknown ? "UNKNOWN" : "FAILED") > 0)
        continue;
      db.update("update alerts set active=false,summary=?,updated_at=now() where code=?",
          unknown ? "Hal qilindi: tekshirilishi kerak bo‘lgan yuborish qolmadi."
              : "Hal qilindi: Telegram rad etgan yuborishlar ko‘rib chiqildi.", code);
      db.update("update deliveries d set state='CANCELLED',version=version+1 where d.kind='ALERT'"
          + " and d.state in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION') and d.id in"
          + " (select ar.delivery_id from alert_receipts ar join alerts a on a.id=ar.alert_id where a.code=?)", code);
    }
  }
}
