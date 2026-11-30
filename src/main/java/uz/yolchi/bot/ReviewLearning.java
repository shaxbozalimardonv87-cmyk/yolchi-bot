package uz.yolchi.bot;

import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Conservative whole-message templates learned only from completed admin decisions.
 * Stores hashed language features, never rejected originals or their contact details. */
@Service
public class ReviewLearning {
  private final Db db;
  private volatile List<Map<String,Object>> examples = List.of();
  private volatile long loaded;
  private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?998[ .-]*)?\\d{2}[ .-]*\\d{3}[ .-]*\\d{2}[ .-]*\\d{2}(?!\\d)");
  private static final Set<String> INTENT = Set.of("kerak","emas","yoq","bor","bormi","olaman","olamiz",
      "yuramiz","yuraman","ketamiz","ketaman","beraman","beramiz","izlayapman","topdim","bosh",
      "mashina","taksi","salon","joy","joyimiz","joylarimiz","pochta","yuboraman","yubormoqchiman","jonataman","jonatmoqchiman","sotiladi","bosing","qoshing","ochirish");
  record Shape(String signature, Set<String> features, String anchors, int words) {}
  public record Match(String category, boolean conflict) {}

  public ReviewLearning(Db db) { this.db=db; }
  public synchronized void refresh() { loaded=0; }
  private synchronized List<Map<String,Object>> examples() {
    if (loaded==0 || System.currentTimeMillis()-loaded>10000) {
      examples=db.rows("select signature,features,anchors,category from review_examples order by id desc limit 10000");
      loaded=System.currentTimeMillis();
    }
    return examples;
  }

  public void remember(UUID message, long revision, String text, String category, long actor) {
    if (text.length()>4000) return;
    Shape shape=shape(text,db.rows("select name,aliases from regions"));
    // An underspecified reply such as '+' or 'boramizmi?' must never become a general rule.
    if (shape.words<4) return;
    db.update("insert into review_examples(message_id,revision,category,signature,features,anchors,actor)"
        + " values (?,?,?,?,?,?,?) on conflict(message_id,revision) do nothing",
        message,revision,category,shape.signature,String.join(",",shape.features),shape.anchors,actor);
    if (TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { refresh(); }
      });
    else refresh();
  }

  public Match match(String text,List<Map<String,Object>> regions) {
    if (text.length()>4000) return null;
    var rows=examples();
    if (rows.isEmpty()) return null;
    Shape shape=shape(text,regions);
    if (shape.words<4) return null;
    Set<String> categories=new HashSet<>();
    // Exact templates remain available even after the bounded fuzzy cache has rotated.
    for (var row:db.rows("select distinct category from review_examples where signature=?",shape.signature))
      categories.add((String)row.get("category"));
    if (!categories.isEmpty())
      return new Match(categories.size()==1?categories.iterator().next():null,categories.size()>1);
    for (var row:rows) {
      boolean exact=shape.signature.equals(row.get("signature"));
      // Negation, offers and requests must not become interchangeable in fuzzy matches.
      if (!exact && !shape.anchors.equals(row.get("anchors"))) continue;
      Set<String> known=new HashSet<>(Arrays.asList(((String)row.get("features")).split(",")));
      int intersection=0;
      for(String word:shape.features) if(known.contains(word)) intersection++;
      double score=(double)intersection/(known.size()+shape.features.size()-intersection);
      boolean nonCustomer=Set.of("DRIVER_OFFER","ADVERTISEMENT","OTHER").contains(row.get("category"));
      double coverage=(double)intersection/Math.max(known.size(),shape.features.size());
      boolean detailedTemplate=nonCustomer && shape.words>=20 && score>=0.84 && coverage>=0.91;
      if(exact || (shape.words>=8 && score>=0.92) || detailedTemplate) categories.add((String)row.get("category"));
    }
    if(categories.isEmpty()) return null;
    return new Match(categories.size()==1?categories.iterator().next():null,categories.size()>1);
  }

  // Gemini patterns require agreement across independent senders and source groups.
  // Only normalized hashes are retained, and a single conflicting answer disables the pattern.
  public void rememberGemini(UUID message,long revision,String text,String category,Long sender,long source) {
    if(sender==null || text.length()>4000) return;
    Shape shape=shape(text,db.rows("select name,aliases from regions"));
    if(shape.words<8) return;
    db.update("insert into gemini_learning_examples(message_id,revision,category,signature,sender_fingerprint,source_fingerprint) values (?,?,?,?,?,?) on conflict do nothing",
      message,revision,category,shape.signature,Auth.hash("gemini-sender:"+sender),Auth.hash("gemini-source:"+source));
  }

  public Match matchGemini(String text,List<Map<String,Object>> regions) {
    if(text.length()>4000) return null;
    Shape shape=shape(text,regions);
    if(shape.words<8) return null;
    var rows=db.rows("select category,count(distinct sender_fingerprint) as senders,count(distinct source_fingerprint) as sources from gemini_learning_examples where signature=? and created_at>=now()-interval '30 days' group by category",shape.signature);
    if(rows.size()!=1) return null;
    var row=rows.getFirst();
    if(Db.num(row.get("senders"))<3 || Db.num(row.get("sources"))<2) return null;
    return new Match((String)row.get("category"),false);
  }

  static Shape shape(String original,List<Map<String,Object>> regions) {
    String text=Classifier.normalize(original)
        .replaceAll("^[^\\p{L}]*[\\p{L}]+\\s+(?=guruhda yozish uchun)", " ")
        .replaceAll("https?://\\S+|t\\.me/\\S+|@[a-z0-9_]+", " contactslot ");
    text=PHONE.matcher(text).replaceAll(" contactslot ");
    var aliases=new TreeSet<String>(Comparator.comparingInt(String::length).reversed().thenComparing(String::compareTo));
    for(var region:regions) {
      aliases.add(Classifier.normalize((String)region.get("name")));
      for(String alias:((String)region.get("aliases")).split(",")) if(!alias.isBlank()) aliases.add(Classifier.normalize(alias));
    }
    for(String alias:aliases) {
      text=text.replaceAll("(?<![\\p{L}])"+Pattern.quote(alias)+"\\s*(dan|ga|da)?(?![\\p{L}])", " placeslot$1 ");
    }
    text=text.replaceAll("\\bmoshina\\b|\\bmoshna\\b", "mashina")
        .replaceAll("\\btaxi\\b|\\btaxs\\b", "taksi")
        .replaceAll("\\byulovchi\\b|\\bodam\\b|\\bchelovek\\b", "kishi")
        .replaceAll("\\b(?:assalomu aleykum|assalomu alaykum|salom|tel|telefon)\\b", " ")
        .replaceAll("\\b(?:bir|ikki|uch|tort|besh|olti|yetti|sakkiz|toqqiz|on)\\b", " numslot ")
        .replaceAll("[0-9]+", " numslot ")
        .replaceAll("[^\\p{L}]+", " ").strip().replaceAll(" +", " ");
    List<String> words=text.isEmpty()?List.of():Arrays.asList(text.split(" "));
    Set<String> features=new TreeSet<>(), anchors=new TreeSet<>();
    boolean question=original.matches("(?s).*[?❓❔⁉].*");
    if (question) anchors.add("question");
    for(int i=0;i<words.size();i++) {
      String word=words.get(i);
      features.add(Auth.hash("word:"+word));
      if(i>0) features.add(Auth.hash("pair:"+words.get(i-1)+":"+word));
      if(INTENT.contains(word)) anchors.add(word);
    }
    // Hashes allow matching without retaining names, rejected message text or contact details.
    return new Shape(Auth.hash(text+"|question:"+question),features,Auth.hash(String.join(" ",anchors)),
        (int)words.stream().filter(w->!w.equals("contactslot")&&!w.equals("numslot")).count());
  }
}
