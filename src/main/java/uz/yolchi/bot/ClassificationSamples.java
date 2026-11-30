package uz.yolchi.bot;

import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Short-lived, encrypted samples of automatic non-customer decisions. */
@Service
public class ClassificationSamples {
  private final Db db; private final PayloadVault vault; private final ReviewLearning learning;
  private final TransactionTemplate tx;
  public ClassificationSamples(Db db,PayloadVault vault,ReviewLearning learning,TransactionTemplate tx) {
    this.db=db;this.vault=vault;this.learning=learning;this.tx=tx;
  }
  void store(UUID id,long revision,String category,String reason,String text) {
    if (!Set.of("DRIVER_OFFER","ADVERTISEMENT").contains(category) || text==null || text.isBlank()) return;
    UUID key=UUID.randomUUID();
    byte[] encrypted=vault.seal(key,text);
    int inserted=db.update("insert into classification_samples(message_id,revision,predicted_category,predicted_reason,payload,payload_key) values (?,?,?,?,?,?) on conflict do nothing",id,revision,category,reason,encrypted,key);
    if(inserted==0)vault.eraseAfterCommit(key);
  }
  void removeForMessage(UUID id) {
    for(var row:db.rows("delete from classification_samples where message_id=? returning payload_key",id))
      vault.eraseAfterCommit((UUID)row.get("payload_key"));
  }
  @Scheduled(fixedDelay=60000)
  public void expire() {
    tx.executeWithoutResult(s->{
      for(var row:db.rows("delete from classification_samples where expires_at<=now() returning payload_key"))
        vault.eraseAfterCommit((UUID)row.get("payload_key"));
    });
  }
  void decide(UUID id,long revision,String category,Auth.Actor actor) {
    actor.require("admin");
    if(!Set.of("CUSTOMER_REQUEST","DRIVER_OFFER","ADVERTISEMENT","OTHER").contains(category))throw new ApiError(400,"Xabar turini tanlang");
    tx.executeWithoutResult(s->{
      var rows=db.rows("select * from classification_samples where message_id=? and revision=? and expires_at>now() for update",id,revision);
      if(rows.isEmpty())throw new ApiError(409,"Xabar allaqachon tekshirilgan yoki saqlash vaqti tugagan");
      var row=rows.getFirst();
      var message=db.one("select revision,deleted from messages where id=? for update",id);
      if(Db.num(message.get("revision"))!=revision || (boolean)message.get("deleted"))throw new ApiError(409,"Xabar o‘zgargan yoki o‘chirilgan");
      String text=vault.open((UUID)row.get("payload_key"),(byte[])row.get("payload"));
      db.update("insert into filter_feedback(message_id,revision,predicted_category,predicted_reason,final_category,actor) values (?,?,?,?,?,?) on conflict(message_id,revision) do nothing",id,revision,row.get("predicted_category"),row.get("predicted_reason"),category,actor.id());
      learning.remember(id,revision,text,category,actor.id());
      db.audit(actor.id(),"CLASSIFICATION_CHECK",id);
      db.update("delete from classification_samples where message_id=? and revision=?",id,revision);
      vault.eraseAfterCommit((UUID)row.get("payload_key"));
    });
  }
}
