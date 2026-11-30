package uz.yolchi.bot;

import com.fasterxml.jackson.databind.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.springframework.stereotype.Service;

@Service
public class Classifier {
  private static final String PEOPLE = "(?:odam|kishi|yolovchi|yulovchi)";
  private static final String PARCEL = "(?:po(?:ch|sh|s)ta|pu(?:sh|ch)t[ai]|posilka|yuk)(?:lar)?";
  private static final String OFFER_CONDITION = "(?:b[ou]l?sa|bilsa)";
  private static final String PICKUP_ACTION = "(?:ola(?:man|miz)|olib\\s+(?:keta|yura)(?:man|miz))";
  private static final String PHONE = "(?:\\+?998[ .-]*)?(?:\\(\\d{2}\\)|\\d{2})[ .-]*\\d{3}[ .-]*\\d{2}[ .-]*\\d{2}";
  private static final Pattern PHONE_ONLY = Pattern.compile(PHONE + "(?:[ ,;/]+" + PHONE + ")*");
  private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<![\\p{L}\\d])" + PHONE + "(?![\\p{L}\\d])");
  private static final String VEHICLE =
      "(?:mashina(?:m|miz)?da|moshina(?:m|miz)?da|moshinda|salon(?:im|imiz)?da|mashina(?:m|miz)? ichida)";
  private static final String OCCUPANTS =
      "(?:(?:\\d+\\s*(?:ta)?|bir(?:ta)?|ikki(?:ta)?|uch(?:ta)?|tort(?:ta)?|besh(?:ta)?)\\s*)?"
          + "(?:" + PEOPLE + "|(?:ayol|erkak)(?:\\s+" + PEOPLE + ")?)\\s+bor(?:yapti|moqda)?";
  private static final Pattern VEHICLE_OCCUPANCY = Pattern.compile(
      "\\b(?:" + VEHICLE + "\\s+" + OCCUPANTS + "|" + OCCUPANTS + "\\s+" + VEHICLE + ")\\b");
  private static final Pattern DRIVER_OFFER = Pattern.compile(
      "\\b(?:(?:mashina|moshina|taksi|taxi|salon)\\s+bor|(?:mashinam|moshinam)\\s+(?:bor|tayyor|bosh)"
          + "|[1-9]\\d?\\s*kishilik\\s+(?:largus|kobalt|kobolt|cobalt|jentra|gentra|malibu|epica)\\s+bor"
          + "|" + PEOPLE + "\\s+kerak"
          + "|(?:yolovchi|yulovchi)\\s+izlayapman"
          + "|joy(?:imiz|larimiz)\\s+(?:bor|mavjud)"
          + "|bosh\\s+joy(?:lar)?(?:\\s*[:–—-]\\s*|\\s+)[1-9]\\d*\\s*ta"
          + "(?!\\s+(?:kerak\\b|bor\\s*(?:mi\\b|\\?)))"
          + "|" + PARCEL + "(?:\\s*[:–—-]\\s*|\\s+)qabul\\s+qilinadi"
          + "|" + PARCEL + "\\s+uchun\\s+tom(?:da|dagi)?\\s+bagaj\\s+bor"
          + "|" + PARCEL + "\\s+xizmati(?:\\s+(?:ham|xam))?\\s+bor)\\b");
  private static final Pattern PASSENGER_SOUGHT = Pattern.compile(
      "\\b(?:[1-9]\\d?\\s*(?:ta)?|bir|ikki|uch|tort|besh)\\s*(?:odam|kishi|yolovchi|yulovchi)\\s+(?:kerak|kk|krk|kirak)\\b");
  private static final Pattern PICKUP_OFFER = Pattern.compile(
      "\\b(?:" + PEOPLE + "|" + PARCEL + ")(?:\\s+(?:" + OFFER_CONDITION + "|ham|xam|bor)){0,2}"
          + "(?:\\s*[,;:]\\s*|\\s+)" + PICKUP_ACTION + "\\b");
  private static final Pattern SPACED_WORD = Pattern.compile(
      "(?<![\\p{L}])(?:sh|ch|ng|[a-z])(?: +(?:sh|ch|ng|[a-z])){2,}(?![\\p{L}])");
  private static final Pattern QUOTED_DRIVER_OFFER = Pattern.compile(
      "(?:" + DRIVER_OFFER.pattern() + "|" + VEHICLE_OCCUPANCY.pattern() + "|" + PICKUP_OFFER.pattern()
          + ")\\s+(?:degan|deydi|dedi)\\b");
  private static final Pattern TRANSPORT_SHORTHAND = Pattern.compile(
      "\\b(?:mashina|moshina|taksi|taxi)\\s+(?:kk|krk|kirak)\\b");
  private static final Pattern PARCEL_REQUEST = Pattern.compile(
      "\\b(?:pochta|poshta|posilka|yuk)\\s+(?:yuboraman|yubormoqchiman|jonataman|jonatmoqchiman)\\b");
  private static final Pattern TRANSPORT_QUESTION = Pattern.compile(
      "\\b(?:mashina|moshina|taksi(?:lar)?|taxi(?:lar)?|salon|joy)\\s+bor(?:mi\\b|\\s*\\?)");
  private static final Pattern QUESTION_OR_NEGATION = Pattern.compile("\\s*(?:[?❓❔⁉]|(?:emas|yoq)\\b)");
  // Structured orders relayed by another bot may carry a real customer; preserve them for review.
  private static final Pattern RELAY_ORDER_HEADER = Pattern.compile("\\b(?:buyurtma|zakaz)\\b");
  private static final Pattern RELAY_ROUTE = Pattern.compile("\\b(?:yonalish|marshrut)\\s*[:：]\\s*[^\\n]{3,}");
  private static final Pattern RELAY_PASSENGER = Pattern.compile("\\b(?:buyurtma|zakaz|yolovchi|odam|kishi)\\s*[:：]?\\s*[1-9]\\d?\\s*(?:ta\\s*)?(?:odam|kishi|yolovchi)?\\b");
  static boolean relayedOrder(String original) {
    String text=normalizeCharacters(original);
    return RELAY_ORDER_HEADER.matcher(text).find() && RELAY_ROUTE.matcher(text).find()
        && RELAY_PASSENGER.matcher(text).find();
  }
  private static final Pattern GROUP_BOT_ACKNOWLEDGEMENT = Pattern.compile(
      "\\b(?:zakazingiz|buyurtmangiz)\\s+(?:shafyorlar|shofyorlar|shoferlar|haydovchilar)"
          + "\\s+guruhiga\\s+(?:tushdi|yuborildi|uzatildi)\\b");
  private static final Pattern COMMERCIAL_ADVERTISEMENT = Pattern.compile(
      "\\b(?:(?:uy\\s+joy|tomor[qk]a|yer\\s+uchastkasi)\\b[^.!?]{0,100}\\bsotiladi"
          + "|antiradar(?:lar)?(?:ni)?\\b[^.!?]{0,100}\\b(?:proshivka|bazasi(?:ni)?)"
          + "\\b[^.!?]{0,60}\\b(?:yangilaymiz|qilamiz|ornatamiz))\\b");
  private static final Pattern BOT_PROMOTION = Pattern.compile(
      "\\bbot\\s+orqali\\b.{0,100}\\b(?:taksi|taxi)\\s+toping\\b");
  private static final Pattern BUTTON_PROMPT = Pattern.compile("\\btugma(?:ni|sini)\\s+bosing\\b");
  private static final Pattern SERVICE_PROMOTION_BUTTON = Pattern.compile("\\btugma(?:ni|sini)?\\s+bosing\\b");
  private static final Pattern SERVICE_PROMOTION_DELIVERY = Pattern.compile("\\b(?:buyurtmangizni|zakazingizni)\\b.{0,100}\\b(?:haydovchi|shafyor|shofyor)\\p{L}*\\b.{0,60}\\b(?:yetkazamiz|yuboramiz|uzatamiz)\\b");
  private static final Pattern INCOME_SPAM = Pattern.compile(
      "\\b(?:(?:lutat|zarabatyvat)\\s+(?:babki|dengi)\\s+(?:ot\\s+)?\\d[\\d ]*\\s+(?:v\\s+)?den"
          + "|kuniga\\s+\\d[\\d ]*\\s*(?:ming|mln|million)?\\s+topasiz)\\b");
  private static final Pattern DEPARTURE_OFFER = Pattern.compile("\\b([a-z]+?)\\s*dan\\s+yuramiz\\b");
  private static final Pattern ARRIVAL_OFFER = Pattern.compile(
      "\\b([a-z]+?)\\s*ga\\s+yuramiz\\b(?!\\s+(?:degan|deydi|dedi)\\b)");
  private static final Pattern PICKUP_LIST = Pattern.compile(
      "(?m)^((?:[a-z]+(?: +dan)? *\\R(?: *\\R){0,3}){2,30}[a-z]+ *dan) +([a-z]+)ga +yuramiz\\b"
          + "(?! +(?:degan|deydi|dedi)\\b)");

  private static final Pattern PASSENGER_COUNT = Pattern.compile(
      "\\b([1-9][0-9]?|bir|ikki|uch|tort|besh|olti|yetti|sakkiz|toqqiz|on)"
          + "(?:\\s*ta)?\\s*(?:kishi|odam|yolovchi|yulovchi|chelovek)\\b");
  private static final Pattern TRAVEL_TIME = Pattern.compile(
      "\\b(?:bugun|ertaga|segodnya|zavtra|hozir|hoziroq|shoshilinch|ertalab|kechqurun|tushdan keyin|abeddan keyin|obeddan keyin"
          + "|(?:soat\\s+(?:[01]?\\d|2[0-3])(?::[0-5]\\d)?|(?:[01]?\\d|2[0-3]):[0-5]\\d)"
          + "(?:\\s*(?:ga|da|gacha))?)\\b(?!\\d|:\\d)");
  private static final Pattern DRIVER_SCHEDULE = Pattern.compile(
      "\\b(?:(?:mijoz|klient|klent|kilent|kilint)\\s+vaqtiga\\s+qarab"
          + "|(?:zakaz|buyurtma)ga\\s*(?:ham|xam)?\\s+yuramiz)\\b");
  private static final Pattern DEPARTURE_SERVICE = Pattern.compile(
      "\\byuramiz\\b(?!\\s+(?:degan|deydi|dedi)\\b)");
  private static final List<String> PASSENGER_NUMBERS =
      List.of("bir", "ikki", "uch", "tort", "besh", "olti", "yetti", "sakkiz", "toqqiz", "on");

  public record Trip(
      Long origin,
      Long destination,
      Long contextRoute,
      boolean directionKnown,
      Integer passengers,
      String time,
      String fingerprint) {}

  public record Result(String category, long version, List<Trip> trips, String reason) {}

  private record Place(long id, int at, int end, String suffix) {}

  private final Db db;
  private final ReviewLearning learning;
  private final ObjectMapper json;
  private volatile List<Map<String, Object>> regions = List.of();
  private volatile JsonNode rules;
  private volatile long version;
  private volatile long loaded;

  public Classifier(Db db, ObjectMapper json, ReviewLearning learning) {
    this.learning = learning;
    this.db = db;
    this.json = json;
  }

  public synchronized void refresh() {
    loaded = 0;
    learning.refresh();
  }

  private synchronized void load() {
    if (System.currentTimeMillis() - loaded < 10000 && rules != null) return;
    try {
      regions = db.rows("select * from regions order by length(aliases) desc");
      var r = db.one("select id,rules::text as rules from rule_sets where active");
      rules = json.readTree((String) r.get("rules"));
      version = Db.num(r.get("id"));
      loaded = System.currentTimeMillis();
    } catch (Exception e) {
      throw new IllegalStateException("Filter configuration unavailable");
    }
  }

  public static String normalize(String text) {
    return normalizeCharacters(text).replaceAll("\\s+", " ").strip();
  }

  private static String normalizeCharacters(String text) {
    String s =
        Normalizer.normalize(text, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[‘’ʻʼ`'ъь]", "");
    String[] from = {
      "ё", "ю", "я", "щ", "ш", "ч", "ғ", "қ", "ў", "ҳ", "а", "б", "в", "г", "д", "е", "ж", "з", "и", "й",
      "к", "л", "м", "н", "о", "п", "р", "с", "т", "у", "ф", "х", "ц", "э", "ы"
    };
    String[] to = {
      "yo", "yu", "ya", "shch", "sh", "ch", "g", "q", "o", "h", "a", "b", "v", "g", "d", "e", "j", "z", "i",
      "y", "k", "l", "m", "n", "o", "p", "r", "s", "t", "u", "f", "x", "ts", "e", "i"
    };
    for (int i = 0; i < from.length; i++) s = s.replace(from[i], to[i]);
    return s;
  }

  private boolean has(JsonNode activeRules, String text, String category) {
    for (JsonNode phrase : activeRules.path(category))
      if (text.contains(normalize(phrase.asText()))) return true;
    return false;
  }

  private boolean hasDriverPhrase(JsonNode activeRules, String text) {
    for (JsonNode entry : activeRules.path("driver")) {
      String phrase = normalize(entry.asText());
      if (phrase.isEmpty()) continue;
      for (int start = text.indexOf(phrase); start >= 0; start = text.indexOf(phrase, start + 1)) {
        int end = start + phrase.length();
        if ((start == 0 || !Character.isLetterOrDigit(text.charAt(start - 1)))
            && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)))
            && !questionedOrNegated(text, end)) return true;
      }
    }
    return false;
  }

  private static boolean hasAffirmativeMatch(Pattern pattern, String text) {
    Matcher matcher = pattern.matcher(text);
    while (matcher.find()) {
      if (!questionedOrNegated(text, matcher.end())) return true;
    }
    return false;
  }

  private static boolean questionedOrNegated(String text, int end) {
    return QUESTION_OR_NEGATION.matcher(text).region(end, text.length()).lookingAt();
  }

  private boolean offersMultiplePickups(String original, String intent) {
    if (!intent.contains("yuramiz") || !PHONE_IN_TEXT.matcher(intent).find()) return false;
    boolean hasArrival = ARRIVAL_OFFER.matcher(intent).results().anyMatch(arrival ->
        !questionedOrNegated(intent, arrival.end()) && !places(arrival.group(1)).isEmpty());
    if (!hasArrival) return false;
    long departures = DEPARTURE_OFFER.matcher(intent).results()
        .filter(departure -> !questionedOrNegated(intent, departure.end()))
        .map(departure -> departure.group(1)).distinct().limit(2).count();
    if (departures == 2) return true;
    String lines = String.join("\n", original.lines().map(Classifier::normalize).toList());
    var list = PICKUP_LIST.matcher(lines);
    while (list.find()) {
      if (questionedOrNegated(lines, list.end()) || places(list.group(2)).isEmpty()) continue;
      if (places(list.group(1)).stream().map(Place::id).filter(id -> id > 0).distinct().count() >= 2)
        return true;
    }
    return false;
  }

  private boolean isSpecialDepartureOffer(String text) {
    // Departure alone can be a passenger. Require a specific service plus a route and contact.
    if(!PHONE_IN_TEXT.matcher(text).find() || text.contains("?")
        || Pattern.compile("\\b(?:degan|deydi|dedi|emas|yoq)\\b").matcher(text).find()
        || PASSENGER_COUNT.matcher(text).find() || places(text).size()<2
        || !hasAffirmativeMatch(DEPARTURE_SERVICE,text)) return false;
    return Pattern.compile("\\bfaqat\\s+(?:pochta|poshta|posilka|yuk)(?:lar)?\\b").matcher(text).find()
        || Pattern.compile("\\b(?:tamojni|tamojna|bojxona)(?:si)?dan\\b").matcher(text).find();
  }

  private boolean isScheduledDriverOffer(String text) {
    return hasAffirmativeMatch(DRIVER_SCHEDULE, text)
        && hasAffirmativeMatch(DEPARTURE_SERVICE, text)
        && places(text).stream().anyMatch(place -> place.id > 0 && place.suffix.equals("ga"));
  }

  private boolean isShortPassengerRequest(String text) {
    if(text.length()>600) return false;
    var locations=places(text);
    if(locations.isEmpty() || locations.size()>2 || locations.stream().anyMatch(p->p.id<=0)) return false;
    if(locations.size()==2 && locations.get(0).id==locations.get(1).id) return false;
    if(locations.stream().noneMatch(p->p.suffix.equals("ga") || p.suffix.equals("dan"))) return false;
    var count=PASSENGER_COUNT.matcher(text);
    boolean counted=count.find();
    if(counted && count.find()) return false;
    boolean stated=Pattern.compile("\\b(?:odam|kishi|yolovchi|yulovchi|pochta|poshta|posilka|yuk)\\s+bor\\b(?!\\s*(?:[?]|emas\\b|yoq\\b))").matcher(text).find();
    // Bare '2 people' remains ambiguous. '2 people available' or a single timed itinerary is useful intent.
    if(!stated && !(counted && TRAVEL_TIME.matcher(text).find() && locations.size()==2)) return false;
    String remaining=text;
    var allLocations=places(text,false);
    for(int i=allLocations.size()-1;i>=0;i--){var place=allLocations.get(i);remaining=remaining.substring(0,place.at)+" "+remaining.substring(place.end);}
    remaining=PHONE_IN_TEXT.matcher(remaining).replaceAll(" ");
    remaining=PASSENGER_COUNT.matcher(remaining).replaceAll(" ");
    remaining=TRAVEL_TIME.matcher(remaining).replaceAll(" ");
    remaining=remaining.replaceAll("@[a-z0-9_]+", " ");
    // One unnamed departure/destination (e.g. Chilonzordan) may use the configured route context.
    remaining=remaining.replaceAll("\\b[a-z]{3,}(?:dan|ga)\\b", " ");
    return remaining.replaceAll("\\b(?:assalomu alaykum|assalomu aleykum|salom|tel|telefon|odam|kishi|yolovchi|yulovchi|pochta|poshta|posilka|yuk|bor|faqat|hozir|hoziroq|hozircha|shoshilinch|tezroq|qaytadigan|ekan|ayol|erkak)\\b|[\\s,.:;!–—-]", "").isEmpty();
  }

  private boolean hasCustomerPhrase(JsonNode activeRules,String text) {
    for(var entry:activeRules.path("customer")) {
      String phrase=normalize(entry.asText());
      if(!phrase.isBlank() && Pattern.compile("(?<![a-z0-9])"+Pattern.quote(phrase)+"(?![a-z0-9])").matcher(text).find()) return true;
    }
    return false;
  }

  public Result classify(String original, Long routeId, String replyContext, boolean approved) {
    load();
    var context=approved?null:ConversationContext.decode(replyContext,json);
    var answer=context==null?null:ConversationContext.reply(original);
    if(!approved && ConversationContext.statusReply(original))
      return new Result("OTHER",version,List.of(),"Buyurtma holati haqida qisqa javob");
    if(!approved && ConversationContext.contactReply(original) && (context==null || !context.sameAuthor()))
      return new Result("OTHER",version,List.of(),"Aloqa javobi; yangi mijoz so‘rovi emas");
    if(!approved && relayedOrder(original))
      return new Result("UNCERTAIN",version,List.of(),"Boshqa bot yuborgan buyurtma: mijoz ma’lumotini tekshiring");
    if(answer!=null) {
      var parent=context.trip();
      Integer count=answer.passengers()!=null?answer.passengers():context.sameAuthor()?parent.passengers():null;
      String time=answer.time()!=null?answer.time():parent.time();
      var trip=new Trip(parent.origin(),parent.destination(),parent.contextRoute(),parent.directionKnown(),count,time,
          Auth.hash(parent.origin()+":"+parent.destination()+":"+count+":"+time+":"+normalize(original)));
      return new Result("CUSTOMER_REQUEST",version,List.of(trip),"Tasdiqlangan so‘rovga suhbat javobi");
    }
    var baseline = evaluate(original, routeId, replyContext, approved, rules, version);
    if (approved) return baseline;
    var learned = learning.match(original, regions);
    if (learned == null) {
      // AI patterns may only resolve otherwise uncertain messages, never override a clear rule.
      if (!baseline.category().equals("UNCERTAIN") || !baseline.reason().equals("Admin tekshiruvi kerak")) return baseline;
      var ai=learning.matchGemini(original,regions);
      if(ai==null) return baseline;
      if(ai.category().equals("CUSTOMER_REQUEST")) {
        var customer=evaluate(original,routeId,replyContext,true,rules,version);
        if(!customer.category().equals("CUSTOMER_REQUEST") || customer.trips().size()!=1
            || customer.trips().getFirst().origin()==null || customer.trips().getFirst().destination()==null) return baseline;
        return new Result(customer.category(),version,customer.trips(),"Gemini tasdiqlagan o‘xshash namunalardan");
      }
      return new Result(ai.category(),version,List.of(),"Gemini tasdiqlagan o‘xshash namunalardan");
    }
    if (learned.conflict()) return new Result("UNCERTAIN", version, List.of(), "O‘xshash xabarlarga admin qarorlari zid");
    if (baseline.category().equals(learned.category())) return baseline;
    if (Set.of("DRIVER_OFFER","ADVERTISEMENT","SPAM","OTHER").contains(baseline.category())
        && Set.of("DRIVER_OFFER","ADVERTISEMENT","OTHER").contains(learned.category()))
      return new Result(learned.category(),version,List.of(),"Admin qaroridan o‘rganildi; mijoz emas");
    if (!baseline.category().equals("UNCERTAIN"))
      return new Result("UNCERTAIN", version, List.of(), "Admin namunasi va filtr xulosasi mos kelmadi");
    if (learned.category().equals("CUSTOMER_REQUEST")) {
      var customer = evaluate(original, routeId, replyContext, true, rules, version);
      return new Result(customer.category(), version, customer.trips(), "Admin tasdiqlagan mijoz xabariga o‘xshash");
    }
    return new Result(learned.category(), version, List.of(), "Admin qaroridan o‘rganildi");
  }

  public Result preview(String original, JsonNode candidate) {
    load();
    return evaluate(original, null, null, false, candidate, 0);
  }

  private Result evaluate(
      String original,
      Long routeId,
      String replyContext,
      boolean approved,
      JsonNode activeRules,
      long version) {
    String normalized = MessageIntent.spelling(normalizeCharacters(original));
    String text = normalized.replaceAll("\\s+", " ").strip();
    boolean shortPassengerRequest = false;
    if (!approved) {
      String intent = Normalizer.normalize(normalized.replace('ӯ', 'o'), Normalizer.Form.NFD)
          .replaceAll("(?<=\\p{IsLatin})\\p{M}+", "")
          .replaceAll("[❓❔⁉]", "?")
          .replaceAll("!+\\s*\\?", "?")
          .replaceAll("[\\p{So}\\p{Sk}\\p{M}\\p{Cf}\"«»“”„]+", " ")
          .replaceAll("\\h+", " ");
      intent = SPACED_WORD.matcher(intent).replaceAll(word -> word.group().replace(" ", ""))
          .replaceAll("\\s+", " ").strip();
      if (SERVICE_PROMOTION_BUTTON.matcher(intent).find() && SERVICE_PROMOTION_DELIVERY.matcher(intent).find())
        return new Result("ADVERTISEMENT", version, List.of(), "Taksi xizmati reklamasi");
      if (MessageIntent.moderationNotice(intent))
        return new Result("OTHER", version, List.of(), "Guruh moderatsiyasi xabari");
      if (PHONE_ONLY.matcher(intent).matches())
        return new Result("OTHER", version, List.of(), "Faqat telefon raqami");
      if (GROUP_BOT_ACKNOWLEDGEMENT.matcher(text.replaceAll("[^a-z0-9]+", " ")).find())
        return new Result("OTHER", version, List.of(), "Guruh botining avtomatik bildirishnomasi");
      if (has(activeRules, intent, "cancel"))
        return new Result("OTHER", version, List.of(), "Ehtiyoj tugagan");
      if (QUOTED_DRIVER_OFFER.matcher(intent).find())
        return new Result("UNCERTAIN", version, List.of(), "Haydovchining gapi keltirilgan");
      boolean customer = hasCustomerPhrase(activeRules, intent)
          || hasAffirmativeMatch(TRANSPORT_SHORTHAND, intent)
          || TRANSPORT_QUESTION.matcher(intent).find()
          || MessageIntent.asksForVehicle(intent)
          || hasAffirmativeMatch(PARCEL_REQUEST, intent);
      var evidence=MessageIntent.analyze(intent,places(intent,false).size());
      boolean driver = hasDriverPhrase(activeRules, intent)
          || hasAffirmativeMatch(DRIVER_OFFER, intent)
          || hasAffirmativeMatch(PASSENGER_SOUGHT, intent)
          || hasAffirmativeMatch(VEHICLE_OCCUPANCY, intent)
          || hasAffirmativeMatch(PICKUP_OFFER, intent)
          || isScheduledDriverOffer(intent)
          || (!customer && (offersMultiplePickups(original, intent) || isSpecialDepartureOffer(intent)))
          || evidence.driverScore()>=7;
      if (customer && driver)
        return new Result("UNCERTAIN", version, List.of(), "Qarama-qarshi niyatlar");
      if (driver) return new Result("DRIVER_OFFER", version, List.of(),
          evidence.driverScore()>=7 ? evidence.driverReason() : "Haydovchi taklifi");
      if(!customer && evidence.advertisementScore()>=6)
        return new Result("ADVERTISEMENT",version,List.of(),evidence.advertisementReason());
      if (!customer && (has(activeRules, text, "advertisement")
          || hasAffirmativeMatch(COMMERCIAL_ADVERTISEMENT, intent)
          || (BOT_PROMOTION.matcher(intent).find() && BUTTON_PROMPT.matcher(intent).find())))
        return new Result("ADVERTISEMENT", version, List.of(), "Reklama");
      if (!customer && INCOME_SPAM.matcher(intent).find())
        return new Result("SPAM", version, List.of(), "Daromad va’dasi");
      if (!customer && has(activeRules, text, "spam"))
        return new Result("SPAM", version, List.of(), "Tashqi havola");
      if (!customer && replyContext != null && intent.matches("(men ham|biz ham|\\+|[1-9]\\s*(kishi|odam))"))
        customer = replyContext.startsWith("[CONFIRMED_CUSTOMER]") || has(activeRules, normalize(replyContext), "customer");
      shortPassengerRequest = !customer && isShortPassengerRequest(intent);
      if (shortPassengerRequest) text = intent;
      if (!customer && !shortPassengerRequest)
        return new Result(
            replyContext==null && text.length()<2 ? "OTHER" : "UNCERTAIN",
            version,
            List.of(),
            "Admin tekshiruvi kerak");
    }
    List<Trip> trips = new ArrayList<>();
    Long carriedOrigin = null;
    String[] parts = shortPassengerRequest ? new String[] {text} : text.split("[,;\\n]+|\\b(?:va yana|yana)\\b");
    for (String part : parts) {
      List<Place> places = places(part);
      if(places.isEmpty()&&replyContext!=null&&!replyContext.isBlank())places=places(normalize(replyContext));
      if(places.stream().anyMatch(place->place.id<0))return new Result("UNCERTAIN",version,List.of(),"Hudud nomi bir nechta joyga mos");
      if (parts.length > 1 && places.isEmpty() && !part.matches(".*[1-9]\\s*(kishi|odam).*"))
        continue;
      Long origin = null, destination = null;
      boolean direction = false;
      for (Place place : places) {
        if (place.suffix.startsWith("dan")) origin = place.id;
        else if (place.suffix.startsWith("ga")) destination = place.id;
      }
      if (origin == null && part.matches(".*\\biz\\s+.*") && places.size() >= 1)
        origin = places.getFirst().id;
      if (destination == null && part.matches(".*\\bv\\s+.*") && places.size() >= 2)
        destination = places.getLast().id;
      if (origin == null && destination == null && places.size() == 2) {
        origin = places.get(0).id;
        destination = places.get(1).id;
        direction = false;
      } else direction = origin != null || destination != null;
      if (places.size() > 2)
        return new Result(
            "UNCERTAIN", version, List.of(), "Bir nechta safarni aniqlashtirish kerak");
      if (origin == null && destination != null && carriedOrigin != null) origin = carriedOrigin;
      if (origin != null) carriedOrigin = origin;
      Long context = null;
      if (routeId != null) {
        var route = db.one("select a,b from routes where id=?", routeId);
        long a = Db.num(route.get("a")), b = Db.num(route.get("b"));
        if (origin == null && destination == null) {
          origin = a;
          destination = b;
          context = routeId;
          direction = false;
        } else if (origin == null) {
          if (ancestor(destination, a)) origin = b;
          else if (ancestor(destination, b)) origin = a;
          if (origin != null) context = routeId;
        } else if (destination == null) {
          if (ancestor(origin, a)) destination = b;
          else if (ancestor(origin, b)) destination = a;
          if (destination != null) context = routeId;
        }
      }
      Matcher passengers = PASSENGER_COUNT.matcher(part);
      Integer count = null;
      if (passengers.find()) {
        String number = passengers.group(1);
        count = Character.isDigit(number.charAt(0))
            ? Integer.valueOf(number) : PASSENGER_NUMBERS.indexOf(number) + 1;
      }
      List<String> times = TRAVEL_TIME.matcher(part).results().map(MatchResult::group).toList();
      if (times.isEmpty() && replyContext != null)
        times = TRAVEL_TIME.matcher(normalize(replyContext)).results().map(MatchResult::group).toList();
      String time = times.isEmpty() ? null : String.join(" ", times);
      String fingerprint =
          Auth.hash(
              origin
                  + ":"
                  + destination
                  + ":"
                  + direction
                  + ":"
                  + time
                  + ":"
                  + count
                  + ":"
                  + normalize(original));
      trips.add(new Trip(origin, destination, context, direction, count, time, fingerprint));
    }
    if (trips.isEmpty()) trips.add(new Trip(null, null, null, false, null, null, Auth.hash(text)));
    return new Result("CUSTOMER_REQUEST", version, trips, shortPassengerRequest ? "Qisqa safar so‘rovi: manzil va yo‘lovchi/pochta ehtiyoji"
        : replyContext!=null&&!replyContext.isBlank()?"DB reply konteksti":"Matn va manba konteksti");
  }

  private List<Place> places(String text) {return places(text,true);}

  private List<Place> places(String text,boolean collapseParents) {
    List<Place> found = new ArrayList<>();
    for (var r : regions) {
      Set<String> names = new HashSet<>(Arrays.asList(((String) r.get("aliases")).split(",")));
      names.add((String) r.get("name"));
      for (String name : names) {
        String alias = normalize(name);
        if (alias.isEmpty()) continue;
        Matcher m =
            Pattern.compile("(?<![a-z])" + Pattern.quote(alias) + "(?:\\s+(?:shahar|shahr|tuman|tumani|viloyat|viloyati))?\\s*(danmi|idan|dan|gacha|iga|ga|ka|qa|ning|ni|dagi|da)?(?![a-z])")
                .matcher(text);
        while (m.find()) {
          int at = m.start(), end = m.end();
          long regionId=Db.num(r.get("id"));
          var overlaps=found.stream().filter(p->at<p.end&&end>p.at).toList();
          if(overlaps.isEmpty())found.add(new Place(regionId,at,end,placeSuffix(m.group(1))));
          else if(overlaps.stream().anyMatch(p->p.id!=regionId)){
            found.removeAll(overlaps);found.add(new Place(-1,at,end,""));
          }
        }
      }
    }
    found.sort(Comparator.comparingInt(Place::at));
    if(!collapseParents) return found;
    var detailed=new ArrayList<Place>();
    for(var place:found) {
      boolean parentLabel=place.id>0 && place.suffix.isEmpty() && found.stream().anyMatch(child->
          child.id>0 && child.id!=place.id && ancestor(child.id,place.id) && child.at>=place.end
          && child.at-place.end<40 && !text.substring(place.end,child.at).matches("(?s).*\\b(?:va|yoki|yana)\\b.*"));
      if(!parentLabel) detailed.add(place);
    }
    return detailed;
  }

  private static String placeSuffix(String value) {
    if(value==null) return "";
    return switch(value) {case "idan"->"dan";case "iga","qa","ka"->"ga";
      case "ni","ning","dagi","da"->"";default->value;};
  }

  public boolean ancestor(Long child, long parent) {
    if (child == null) return false;
    Set<Long> seen = new HashSet<>();
    Long at = child;
    while (at != null && seen.add(at)) {
      if (at == parent) return true;
      Long current = at;
      var r = regions.stream().filter(x -> Db.num(x.get("id")) == current).findFirst();
      if (r.isEmpty()) return false;
      at = r.get().get("parent_id") == null ? null : Db.num(r.get().get("parent_id"));
    }
    return false;
  }

  public List<Map<String, Object>> destinations(Trip trip) {
    load();
    return db.rows("select * from routes order by id for share").stream()
        .filter(
            r -> {
              long a = Db.num(r.get("a")), b = Db.num(r.get("b"));
              return ancestor(trip.origin, a) && ancestor(trip.destination, b)
                  || ancestor(trip.origin, b) && ancestor(trip.destination, a);
            })
        .toList();
  }
}
