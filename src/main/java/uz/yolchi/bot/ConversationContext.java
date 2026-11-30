package uz.yolchi.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Only stored, recent, confirmed single-trip messages may supply conversational context. */
@Service
public class ConversationContext {
  static final String PREFIX="[TRIP_CONTEXT]";
  public record Context(UUID parent, boolean sameAuthor, Classifier.Trip trip) {}
  record Reply(Integer passengers,String time,boolean contact) {}
  private static final Pattern CONTACT=Pattern.compile("^(?:tel(?:efon)?\\s+qiling|qongiroq\\s+qiling)\\s*[:.-]?\\s*(?:\\+?998[ .-]*)?\\d{2}[ .-]*\\d{3}[ .-]*\\d{2}[ .-]*\\d{2}[.! ]*$");
  static boolean contactReply(String original) {return CONTACT.matcher(MessageIntent.spelling(Classifier.normalize(original))).matches();}
  static boolean statusReply(String original) {return Classifier.normalize(original).matches("(?:olindi|olingan|band qilindi)[.! ]*");}
  private static final String NUM="([1-9][0-9]?|bir|ikki|uch|tort|besh|olti|yetti|sakkiz|toqqiz|on)";
  private static final Pattern COUNT=Pattern.compile("^(?:(?:men|biz)\\s+)?"+NUM+"\\s*(?:ta\\s*)?(?:kishimiz|odammiz|kishimizmiz|kishi|odam|tamiz)(?:\\s+bor)?\\b");
  private static final Pattern TIME=Pattern.compile("^(?:hozir|hoziroq|bugun|ertaga|ertalab|kechqurun|shoshilinch|soat\\s+(?:[01]?\\d|2[0-3])(?::[0-5]\\d)?(?:\\s*(?:ga|da))?)$");
  private static final List<String> NUMBERS=List.of("bir","ikki","uch","tort","besh","olti","yetti","sakkiz","toqqiz","on");
  private final Db db;private final ObjectMapper json;
  public ConversationContext(Db db,ObjectMapper json) {this.db=db;this.json=json;}

  static Reply reply(String original) {
    if(contactReply(original)) return new Reply(null,null,true);
    String text=MessageIntent.spelling(Classifier.normalize(original)).replaceAll("[,!.]+"," ").strip().replaceAll(" +"," ");
    if(text.length()>100) return null;
    var count=COUNT.matcher(text);
    Integer passengers=null;
    if(count.find()) {
      String number=count.group(1);passengers=Character.isDigit(number.charAt(0))?Integer.valueOf(number):NUMBERS.indexOf(number)+1;
      text=text.substring(count.end()).strip();
    }
    if(TIME.matcher(text).matches()) return new Reply(passengers,text,false);
    if(text.isBlank() && passengers!=null) return new Reply(passengers,null,false);
    if(passengers==null && text.matches("\\+|men ham|biz ham")) return new Reply(null,null,false);
    if(passengers==null && text.matches("ha\\s+(?:(?:mashina|taksi)\\s+)?kerak")) return new Reply(null,null,false);
    return null;
  }

  public String resolve(Pipeline.Incoming incoming) {
    if(reply(incoming.text())==null) return null;
    boolean explicit=incoming.replyTo()!=null;
    if(!explicit && (incoming.sender()==null || incoming.sender()<=0)) return null;
    Instant since=incoming.sent().minusSeconds(explicit?7200:900);
    String select="select distinct m.id,m.sender_id,m.sent_at,a.analysis::text as analysis from messages m join message_analysis a on a.message_id=m.id and a.revision=m.revision ";
    List<Map<String,Object>> rows;
    if(explicit) rows=db.rows(select+"where m.account_id=? and m.chat_id=? and m.message_id=? and m.category='CUSTOMER_REQUEST' and not m.deleted and m.payload is not null and m.sent_at between ? and ?",
        incoming.account(),incoming.chat(),incoming.replyTo(),Timestamp.from(since),Timestamp.from(incoming.sent()));
    else rows=db.rows(select+"join requests r on r.latest_message=m.id and r.status='ACTIVE' where m.account_id=? and m.chat_id=? and m.sender_id=? and m.message_id<>? and m.category='CUSTOMER_REQUEST' and not m.deleted and m.payload is not null and m.sent_at between ? and ? order by m.sent_at desc limit 2",
        incoming.account(),incoming.chat(),incoming.sender(),incoming.message(),Timestamp.from(since),Timestamp.from(incoming.sent()));
    if(rows.size()!=1) return "";
    var row=rows.getFirst();
    try {
      var result=json.readValue((String)row.get("analysis"),Classifier.Result.class);
      if(result.trips().size()!=1) return "";
      boolean same=incoming.sender()!=null && incoming.sender().equals(row.get("sender_id"));
      var answer=reply(incoming.text());
      if(answer!=null && answer.contact() && (!same || db.count("select count(*) from request_sources rs join requests r on r.id=rs.request_id where rs.message_id=? and r.status='ACTIVE' and r.sender_id=?",row.get("id"),incoming.sender())!=1)) return "";
      if(!same && answer!=null && answer.passengers()==null && answer.time()!=null) return "";
      return PREFIX+json.writeValueAsString(new Context((UUID)row.get("id"),same,result.trips().getFirst()));
    } catch(Exception error) {return "";}
  }

  static Context decode(String value,ObjectMapper json) {
    if(value==null || !value.startsWith(PREFIX)) return null;
    try{return json.readValue(value.substring(PREFIX.length()),Context.class);}
    catch(Exception error){return null;}
  }

  public void attach(UUID child,String value) {
    var context=decode(value,json);
    if(context==null || context.parent().equals(child)) return;
    db.update("insert into conversation_links(message_id,parent_id,same_author) values (?,?,?) on conflict(message_id) do nothing",child,context.parent(),context.sameAuthor());
  }
}
