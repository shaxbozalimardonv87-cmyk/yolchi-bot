package uz.yolchi.bot;

import java.util.*;
import java.util.regex.Pattern;

/** Independent groups of evidence; length/emoji never decide a category by themselves. */
final class MessageIntent {
  private MessageIntent() {}
  record Evidence(int driverScore, int advertisementScore, String driverReason, String advertisementReason) {}
  private static final String MODELS="(?:kobalt|kobolt|cobalt|jentra|gentra|jintira|malibu|largus|epica|epka|nexia|nuksiya|damas|spark|onix)";
  private static final Pattern CUSTOMER_VEHICLE=Pattern.compile("\\b"+MODELS+"\\s+(?:kerak|kk|bormi)\\b");
  static boolean asksForVehicle(String text) { return CUSTOMER_VEHICLE.matcher(text).find(); }
  private static final Pattern MODEL=Pattern.compile("\\b"+MODELS+"\\b");
  private static final Pattern VEHICLE_OFFER=Pattern.compile("\\b(?:(?:avto|avtomobil|mashina)\\s*[:.-]?\\s*"+MODELS+"|"+MODELS+"\\s+(?:bor|tayyor|bosh))\\b");
  private static final Pattern CAPACITY=Pattern.compile("\\b[1-9]\\d?\\s*kishilik\\b");
  private static final Pattern BAGGAGE=Pattern.compile("\\b(?:tom(?:da|dagi)?\\s*[,.:]?\\s*bagaj|bagaj(?:imiz)?\\s+(?:bor|katta)|konditsioner\\s+bor)\\b");
  private static final Pattern SERVICE=Pattern.compile("\\b(?:manzildan\\s+manzilgacha|eshikdan\\s+eshikkacha|(?:mijoz|klient|klent|kilent|kilint)\\s+vaqti(?:ga|da)\\s+(?:qarab|bilan)|(?:buyurtma|zakaz)ga\\s*(?:ham|xam)?\\s+(?:yuramiz|chiqamiz)|xizmat(?:ingiz)?da(?:miz)?|xizmat\\s+korsatamiz)\\b");
  private static final Pattern DEPARTURE=Pattern.compile("\\b(?:yuraman|yuramiz|ketamiz|chiqamiz|yolga\\s+chiqamiz)\\b");
  private static final Pattern VACANCY=Pattern.compile("\\b(?:(?:bosh\\s+)?joy(?:lar)?\\s+(?:bor|mavjud)|(?:odam|kishi|yolovchi|mijoz|klient)\\s+(?:olamiz|olaman|kerak)|(?:pochta|poshta|posilka|yuk)\\s+(?:qabul\\s+qilamiz|yetkazamiz|yetkazib\\s+beramiz))\\b");
  private static final Pattern PHONE=Pattern.compile("(?<!\\d)(?:\\+?998[ .-]*)?\\d{2}[ .-]*\\d{3}[ .-]*\\d{2}[ .-]*\\d{2}(?!\\d)");
  private static final Pattern GROUP_NOTICE=Pattern.compile("\\bguruhda\\s+yozish\\s+uchun\\b.{0,100}\\b(?:odam|azo)\\b.{0,40}\\bqosh\\p{L}*\\b");
  private static final Pattern PRODUCTS=Pattern.compile("\\b(?:kredit|mikroqarz|qarz|antiradar|telefon|kvartira|xonadon|tomorqa|uchastka|mebel|kiyim|mahsulot|tovar|kurs(?:lar)?|sertifikat|plastik\\s+karta)\\b");
  private static final Pattern SALES=Pattern.compile("\\b(?:sotiladi|sotamiz|sotuvda|rasmiylashtiramiz|beramiz|yetkazib\\s+berish|buyurtma\\s+bering|xarid\\s+qiling|royxatdan\\s+oting|qabul\\s+boshlandi)\\b");
  private static final Pattern INVITATION=Pattern.compile("\\b(?:(?:kanal|guruh|bot)(?:imiz|ga|imizga)?\\s+(?:azo\\s+boling|obuna\\s+boling|qoshiling|kiring)|tugma(?:ni|sini)\\s+bosing|havola\\s+orqali|bizga\\s+murojaat\\s+qiling)\\b");
  private static final Pattern INCOME=Pattern.compile("\\b(?:daromad|pul\\s+ishlash|pul\\s+topish|kuniga\\s+\\d+|zarabotok|zarabatyva[yt]\\p{L}*)\\b");
  private static final Pattern JOB=Pattern.compile("\\b(?:ishga\\s+taklif|ishchilar\\s+kerak|vakansiya|vazifa|royxatdan|registratsiya|investitsiya|kripto|stavka|depozit)\\b");
  private static final Pattern RUSSIAN_JOB=Pattern.compile("\\b(?:trebuetsya|nuzhen|nuzhna|nujen|nujna|ishchut)\\b.{0,100}\\b(?:pomoshchnik\\p{L}*|sotrudnik\\p{L}*|cheloveka)\\b");
  private static final Pattern JOB_TERMS=Pattern.compile("\\b(?:za\\s+(?:den|vykhod)|podrobnosti\\s+v|pishi|upakovk\\p{L}*|sortirovat\\p{L}*|proveryat\\p{L}*)\\b");
  private static final Pattern RUSSIAN_JOB_CONTEXT=Pattern.compile("\\b(?:rabota|rabotu|vakansiya|trudoustroystvo)\\b");
  private static final Pattern RUSSIAN_JOB_OFFER=Pattern.compile("\\b(?:oplachivaem|oplata|zarabotok|zarplata|aviaperelet|rasshody|raskhody)\\b");
  private static final Pattern WORK_OFFER=Pattern.compile("\\b(?:razdacha\\s+listovok|nabor\\s+na\\s+sklad\\p{L}*|podpiska\\s+na\\s+(?:[0-9]+\\s+)?kanal\\p{L}*|proverk\\p{L}*\\s+internet[ -]katalog\\p{L}*)\\b");
  private static final Pattern WORK_COMPENSATION=Pattern.compile("\\b(?:oplata|oplachivaem|zarabotok|zarplata|smen[ay]\\p{L}*|poluchit|platim|vyp(l|ł)at\\p{L}*)\\b|[0-9]+\\s*(?:r|rub|ruble[y])\\b");
  private static final Pattern GROUP_PROMO=Pattern.compile("\\bguruh\\p{L}*\\b.{0,120}\\b(?:qosh\\p{L}*|qush\\p{L}*)\\b.{0,120}\\b(?:admin\\p{L}*|lichk\\p{L}*|narx\\p{L}*)\\b");
  private static final Pattern MODERATION_WARNING=Pattern.compile("\\breklama\\s+(?:tarqatmang|yubormang|tarqatish\\s+taqiqlangan|yuborish\\s+taqiqlangan)\\b");
  private static final Pattern MUTED_NOTICE=Pattern.compile("\\b(?:mute|mut)\\s+qilindi\\b");
  static boolean moderationNotice(String text) {return MODERATION_WARNING.matcher(text).find() || (MUTED_NOTICE.matcher(text).find() && text.matches("(?s).*(?:soat|daqiqa|xabar|habar).*?"));}
  private static final Pattern REPORT=Pattern.compile("\\b(?:degan|deydi|dedi)\\b");
  private static final Pattern NEGATION=Pattern.compile("\\s*[,.:;-]?\\s*(?:[?❓❔⁉]|emas\\b|yoq\\b|kerak\\b|bormi\\b)");

  static String spelling(String text) {
    return text.replaceAll("\\b(?:toshken(?:d|t)?|toshkint|toshket)(?=dan|ga|ni|$|\\s)","toshkent")
      .replaceAll("\\b(?:samrqand|samarqan|samarqand|samarkand)(?=dan|ga|$|\\s)","samarqand")
      .replaceAll("\\b(?:biri|bir|bitta|birta)\\s*(?:kshi|kishi)\\b", "bir kishi")
      .replaceAll("(?<=\\d)\\s*kshi\\b", " kishi")
      .replaceAll("\\b(?:bochta|pochta|pochtaaa)(?=lar\\b|\\b)","pochta")
      .replaceAll("\\b(?:moshin|moshna|moshina|mashna)(?=\\b)","mashina")
      .replaceAll("\\b(?:taxs|taksi|taxi)(?=\\b)","taksi")
      .replaceAll("\\b(?:bitta|birta|bitto|bittto)\\b","bir")
      .replaceAll("\\b(?:ikkita|ikta)\\b","ikki")
      .replaceAll("\\bucht[ae]\\b","uch")
      .replaceAll("\\b(?:srochni|srochno|srochniroq|srochniga|sirochniroq|surochni|srroshni)\\b","shoshilinch");
  }

  private static boolean affirmative(Pattern pattern,String text) {
    var matches=pattern.matcher(text);
    while(matches.find()) if(!NEGATION.matcher(text).region(matches.end(),text.length()).lookingAt()) return true;
    return false;
  }

  static Evidence analyze(String text,int locations) {
    List<String> driver=new ArrayList<>(),advertisement=new ArrayList<>();
    int d=0,a=0;
    boolean reported=REPORT.matcher(text).find();
    if(!reported) {
      if(affirmative(VEHICLE_OFFER,text)){d+=3;driver.add("avtomobil taklifi");}
      if(affirmative(CAPACITY,text) && MODEL.matcher(text).find()){d+=2;driver.add("mashina sig‘imi");}
      if(affirmative(BAGGAGE,text)){d+=3;driver.add("bagaj imkoniyati");}
      if(affirmative(SERVICE,text)){d+=3;driver.add("haydovchi xizmati");}
      if(affirmative(VACANCY,text)){d+=5;driver.add("odam olish yoki bo‘sh joy");}
      if(affirmative(DEPARTURE,text) && locations>0){d+=2;driver.add("yo‘lga chiqish taklifi");}
      if(locations>=3){d++;driver.add("bir nechta manzil");}
      if(PHONE.matcher(text).find() && d>=3){d++;driver.add("bog‘lanish raqami");}
      if(text.length()>=180 && d>=6){d++;driver.add("batafsil xizmat e’loni");}
    }
    if(WORK_OFFER.matcher(text).find() && WORK_COMPENSATION.matcher(text).find()){a+=8;advertisement.add("ish yoki haq to‘lanadigan vazifa reklamasi");}
    if(RUSSIAN_JOB_CONTEXT.matcher(text).find() && RUSSIAN_JOB_OFFER.matcher(text).find()){a+=8;advertisement.add("ish va daromad e’loni");}
    if(RUSSIAN_JOB.matcher(text).find() && JOB_TERMS.matcher(text).find()){a+=8;advertisement.add("ish e’loni");}
    if(GROUP_PROMO.matcher(text).find()){a+=8;advertisement.add("guruhga a’zo qo‘shish reklamasi");}
    if(GROUP_NOTICE.matcher(text).find()){a+=8;advertisement.add("guruhning avtomatik talabi");}
    if(affirmative(PRODUCTS,text) && affirmative(SALES,text)){a+=6;advertisement.add("mahsulot yoki xizmat savdosi");}
    if(INVITATION.matcher(text).find()){a+=2;advertisement.add("targ‘ibot chaqirig‘i");}
    if(INCOME.matcher(text).find() && JOB.matcher(text).find()){a+=6;advertisement.add("ish yoki daromad targ‘iboti");}
    if((text.contains("https://")||text.contains("t.me/")) && a>=4){a++;advertisement.add("targ‘ibot havolasi");}
    return new Evidence(d,a,"Haydovchi belgilari: "+String.join(", ",driver),
        "Reklama belgilari: "+String.join(", ",advertisement));
  }
}
